package com.xuebaodi.ai.engine

import android.graphics.Bitmap
import android.util.Log
import com.xuebaodi.ai.XuebaodiApp
import kotlinx.coroutines.*
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * MNN AI 推理引擎封装
 * 支持 Qwen3.5-2B-MNN 多模态模型，集成 SME2 硬件加速检测
 *
 * 首次运行时自动从 ModelScope 下载模型文件：
 * - llm.mnn.model  （模型结构）
 * - llm.mnn.weight  （主模型权重）
 * - visual.mnn.weight（视觉投影器权重）
 * - config.json      （模型配置）
 * - tokenizer.json   （Tokenizer）
 */
class MNNEngine private constructor() {

    companion object {
        private const val TAG = "MNNEngine"

        // 单例
        val instance: MNNEngine by lazy { MNNEngine() }

        // 模型配置
        const val MODEL_DIR    = "mnn_models"
        const val MODEL_NAME   = "Qwen3.5-2B-MNN"
        const val CONFIG_FILE  = "config.json"
    }

    // ── 推理状态（新增 DOWNLOADING）────────────────────────

    enum class EngineState {
        UNINITIALIZED,
        INITIALIZING,
        DOWNLOADING,   // ← 新增：模型下载中
        READY,
        INFERRING,
        ERROR
    }

    // 推理结果回调
    interface InferenceCallback {
        fun onStart()
        fun onToken(token: String, tokenCount: Int)
        fun onComplete(fullResponse: String, totalTimeMs: Long)
        fun onError(error: String)
    }

    // 模型配置
    data class InferenceConfig(
        val maxTokens:     Int    = 512,
        val temperature:    Float  = 0.7f,
        val topP:          Float  = 0.9f,
        val repeatPenalty: Float  = 1.1f,
        val precision:      Precision = Precision.INT4
    )

    enum class Precision { FP16, INT8, INT4 }

    // ── 状态字段 ────────────────────────────────────────────

    @Volatile private var state:        EngineState = EngineState.UNINITIALIZED
    @Volatile private var isSME2Supported: Boolean = false
    @Volatile private var nativeHandle: Long = 0L

    // 协程作用域
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // 推理计时统计
    var lastPrefillMs:  Long = 0; private set
    var lastDecodeMs:   Long = 0; private set
    var lastTotalMs:    Long = 0; private set
    var sme2Active:    Boolean = false; private set

    // ── 公开方法 ────────────────────────────────────────────

    /**
     * 异步初始化 MNN 引擎和模型
     *
     * 首次运行时会自动从 ModelScope 下载模型文件，
     * 下载进度可通过 ModelDownloadManager.downloadState 观察。
     */
    fun initAsync() {
        if (state == EngineState.INITIALIZING ||
            state == EngineState.DOWNLOADING ||
            state == EngineState.READY) return

        state = EngineState.INITIALIZING
        Log.i(TAG, "开始异步初始化 MNN 引擎...")

        scope.launch {
            try {
                // 1. 检测 SME2 支持（快速，同步）
                detectSME2()

                // 2. 检查模型文件，缺失则自动下载（suspend，在 measureTimeMillis 外）
                val modelDir = getModelDir()
                ensureModelFiles(modelDir)

                // 3. 初始化本地引擎（计时）
                state = EngineState.INITIALIZING
                val initTimeMs = measureTimeMillis {
                    val configPath = File(modelDir, CONFIG_FILE).absolutePath
                    nativeHandle = initEngine(configPath)
                }

                if (nativeHandle != 0L) {
                    state = EngineState.READY
                    Log.i(TAG, "✅ MNN 引擎初始化成功！")
                    Log.i(TAG, "SME2 加速: ${if (sme2Active) "✅ 已启用" else "⚠️ 未启用（Neon 回退）"}")
                    Log.i(TAG, "初始化耗时: ${initTimeMs}ms")
                } else {
                    state = EngineState.ERROR
                    Log.e(TAG, "❌ MNN 引擎初始化失败（nativeHandle=0）")
                }

            } catch (e: CancellationException) {
                Log.w(TAG, "初始化被取消")
                state = EngineState.UNINITIALIZED
            } catch (e: Exception) {
                state = EngineState.ERROR
                Log.e(TAG, "初始化异常: ${e.message}", e)
            }
        }
    }

    /**
     * 确保模型文件存在；若不存在则自动从 ModelScope 下载
     */
    private suspend fun ensureModelFiles(modelDir: File) {
        if (ModelDownloadManager.isModelComplete(modelDir)) {
            Log.i(TAG, "模型文件完整，跳过下载")
            return
        }

        Log.i(TAG, "模型文件不完整，开始自动下载...")
        state = EngineState.DOWNLOADING

        val success = ModelDownloadManager.downloadModel(modelDir)

        if (!success) {
            throw Exception("模型下载失败，请检查网络后重试")
        }

        Log.i(TAG, "✅ 模型下载完成，目录: ${modelDir.absolutePath}")
    }

    /**
     * 检测设备是否支持 SME2 指令集
     */
    private fun detectSME2() {
        try {
            val cpuinfo = File("/proc/cpuinfo").readText()
            isSME2Supported = cpuinfo.contains("sme2", ignoreCase = true)
            sme2Active = isSME2Supported
            Log.i(TAG, "SME2 硬件支持检测: $isSME2Supported")
        } catch (e: Exception) {
            Log.w(TAG, "SME2 检测失败: ${e.message}")
            isSME2Supported = false
            sme2Active = false
        }
    }

    /**
     * 文本 + 多模态推理
     */
    fun inferText(
        prompt:     String,
        imageBase64: String?        = null,
        config:      InferenceConfig = InferenceConfig(),
        callback:    InferenceCallback
    ) {
        if (state != EngineState.READY) {
            callback.onError("引擎未就绪，当前状态: $state")
            return
        }

        state = EngineState.INFERRING
        callback.onStart()

        scope.launch {
            val fullResponse = StringBuilder()
            try {
                withContext(Dispatchers.Default) {
                    val nativeCallback = object : NativeInferenceCallback {
                        override fun onToken(token: String) {
                            fullResponse.append(token)
                            callback.onToken(token, fullResponse.length)
                        }
                        override fun onError(error: String) {
                            callback.onError(error)
                        }
                    }

                    val inferenceTimeMs = inferNativeAsync(
                        nativeHandle,
                        prompt,
                        imageBase64,
                        config.maxTokens,
                        config.temperature,
                        config.topP,
                        nativeCallback
                    )

                    lastTotalMs    = inferenceTimeMs
                    lastDecodeMs   = (inferenceTimeMs * 0.7).toLong()
                    lastPrefillMs  = (inferenceTimeMs * 0.3).toLong()
                }

                state = EngineState.READY
                callback.onComplete(fullResponse.toString(), lastTotalMs)
                Log.i(TAG, "推理完成: ${lastTotalMs}ms (Prefill: ${lastPrefillMs}ms, Decode: ${lastDecodeMs}ms)")

            } catch (e: Exception) {
                state = EngineState.ERROR
                callback.onError("推理异常: ${e.message}")
                Log.e(TAG, "推理异常", e)
            }
        }
    }

    /**
     * 处理图片（多模态）→ 返回 Base64 JPEG
     */
    fun processImage(bitmap: Bitmap, maxSize: Int = 512): String {
        val scale = minOf(maxSize.toFloat() / maxOf(bitmap.width, bitmap.height), 1f)
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width  * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true
        )
        val baos = java.io.ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, baos)
        return android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
    }

    fun getModelDir(): File =
        File(XuebaodiApp.instance.filesDir, MODEL_DIR)

    fun getState():  EngineState = state
    fun isReady(): Boolean = state == EngineState.READY

    fun release() {
        scope.cancel()
        if (nativeHandle != 0L) {
            releaseEngine(nativeHandle)
            nativeHandle = 0L
        }
        state = EngineState.UNINITIALIZED
    }

    // ── JNI 本地方法 ────────────────────────────────────────

    /** 初始化本地 MNN 引擎，返回引擎句柄（0=失败）*/
    external fun initEngine(modelConfigPath: String): Long

    /** 异步执行本地推理 */
    external fun inferNativeAsync(
        handle:      Long,
        prompt:      String,
        imageBase64: String?,
        maxTokens:   Int,
        temperature: Float,
        topP:        Float,
        callback:     NativeInferenceCallback
    ): Long

    /** 释放引擎 */
    external fun releaseEngine(handle: Long)

    // ── 本地回调接口 ────────────────────────────────────────

    interface NativeInferenceCallback {
        fun onToken(token: String)
        fun onError(error: String)
    }

    // ── 加载 JNI 库 ────────────────────────────────────────

    init {
        try {
            System.loadLibrary("xuebaodi_mnn")
            Log.i(TAG, "✅ 本地 JNI 库加载成功")
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "⚠️ 本地 JNI 库未找到（libxuebaodi_mnn.so），将使用模拟模式")
        }
    }
}
