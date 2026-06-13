package com.xuebaodi.ai.engine

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 模型下载管理器 — 从 ModelScope 下载 MNN 模型文件
 *
 * 正确用法：
 *   下载地址格式（必须带 www.）：
 *   https://www.modelscope.cn/models/MNN/Qwen3.5-2B-MNN/resolve/master/{filename}
 *
 *   真实文件列表（来自 ModelScope API）：
 *   config.json / tokenizer.txt / visual.mnn / visual.mnn.weight
 *   / llm.mnn / llm.mnn.weight
 *
 * 负责：
 * 1. 从 ModelScope 下载模型权重/配置/Tokenizer
 * 2. 汇报逐文件 + 总体进度（通过 StateFlow）
 * 3. 断点续传（跳过已存在且完整的文件）
 */
object ModelDownloadManager {

    private const val TAG = "ModelDownload"

    // ── ModelScope 下载配置 ───────────────────────────────

    /**
     * 必须带 www.，否则 404
     * 格式：https://www.modelscope.cn/models/{owner}/{repo}/resolve/master/{file}
     */
    private const val BASE_URL  = "https://www.modelscope.cn/models"
    private const val MODEL_REPO = "MNN/Qwen3.5-2B-MNN"

    /**
     * 模型运行必需的文件（小文件优先，最大文件 llm.mnn.weight 放最后）
     * 真实文件列表来自：
     *   curl -s 'https://modelscope.cn/api/v1/models/MNN/Qwen3.5-2B-MNN/repo/files?Recursive=1'
     */
    val REQUIRED_FILES = listOf(
        "config.json",        // 652 B  模型配置
        "tokenizer.txt",      // 6.4 MB  Tokenizer（注意不是 .json）
        "visual.mnn",        // 488 KB  视觉模型结构
        "visual.mnn.weight", // 195 MB  视觉权重
        "llm.mnn",           // 2.1 MB  语言模型结构（注意不是 .model）
        "llm.mnn.weight"     // 1.17 GB 主模型权重（最大，放最后）
    )

    // ── 下载状态 ────────────────────────────────────────────

    data class FileProgress(
        val fileName:       String,
        val downloadedBytes: Long,
        val totalBytes:      Long,
        val progress:        Int,     // 0-100
        val isDone:          Boolean,
        val error:           String?
    )

    sealed class DownloadState {
        object Idle : DownloadState()
        data class Downloading(
            val currentFile:   String,
            val fileIndex:     Int,    // 0-based
            val totalFiles:    Int,
            val fileProgress:  Int,    // 当前文件进度 0-100
            val totalProgress: Int     // 总体进度 0-100
        ) : DownloadState()
        object Success : DownloadState()
        data class Failed(val error: String) : DownloadState()
    }

    // ── StateFlow（UI 可观察）────────────────────────────

    private val _downloadState =
        MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    // ── 公开方法 ────────────────────────────────────────────

    /**
     * 检查模型文件是否完整
     */
    fun isModelComplete(modelDir: File): Boolean =
        REQUIRED_FILES.all { File(modelDir, it).exists() }

    /**
     * 构造 ModelScope 直接下载 URL（resolve/master/ 格式）
     */
    private fun getFileUrl(fileName: String): String =
        "$BASE_URL/$MODEL_REPO/resolve/master/$fileName"

    /**
     * 异步下载所有模型文件（挂起函数，在 IO 调度器执行）
     *
     * @param modelDir 模型保存目录
     * @return 成功返回 true
     */
    suspend fun downloadModel(modelDir: File): Boolean =
        withContext(Dispatchers.IO) {
            val client = OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            try {
                if (!modelDir.exists()) modelDir.mkdirs()

                val totalFiles = REQUIRED_FILES.size

                for ((index, fileName) in REQUIRED_FILES.withIndex()) {
                    val destFile = File(modelDir, fileName)

                    // 跳过已存在的文件（> 1MB 认为完整）
                    if (destFile.exists() && destFile.length() > 1024 * 1024) {
                        Log.i(TAG, "✅ 跳过已存在: $fileName (${formatSize(destFile.length())})")
                        emitProgress(index, totalFiles, 100, fileName, 100)
                        continue
                    }

                    val url = getFileUrl(fileName)
                    Log.i(TAG, "⬇️ [$fileName] $url")

                    // 通知开始下载此文件
                    _downloadState.value = DownloadState.Downloading(
                        currentFile   = fileName,
                        fileIndex     = index,
                        totalFiles    = totalFiles,
                        fileProgress  = 0,
                        totalProgress = (index * 100) / totalFiles
                    )

                    downloadFile(client, url, destFile, index, totalFiles)
                }

                _downloadState.value = DownloadState.Success
                Log.i(TAG, "🎉 所有模型文件下载完成！目录: ${modelDir.absolutePath}")
                true

            } catch (e: Exception) {
                val msg = e.message ?: "未知错误"
                Log.e(TAG, "❌ 下载失败: $msg", e)
                _downloadState.value = DownloadState.Failed(msg)
                false
            }
        }

    // ── 私有方法 ────────────────────────────────────────────

    /**
     * 下载单个文件（带进度回调）
     */
    private suspend fun downloadFile(
        client: OkHttpClient,
        url: String,
        destFile: File,
        fileIndex: Int,
        totalFiles: Int
    ) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .addHeader("User-Agent", "MNN-LLM-Android")
            .build()

        val response = client.newCall(request).execute()

        if (!response.isSuccessful) {
            throw Exception("HTTP ${response.code}: ${response.message} | $url")
        }

        val body = response.body ?: throw Exception("空响应体: $url")
        val totalBytes = body.contentLength()  // -1 表示未知

        // 临时文件（原子写入）
        val tempFile = File(destFile.parent, "${destFile.name}.tmp")

        var downloadedBytes = 0L
        var lastProgress = -1

        FileOutputStream(tempFile).use { fos ->
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                var bytesRead: Int

                while (input.read(buffer).also { bytesRead = it } != -1) {
                    fos.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    if (totalBytes > 0) {
                        val fileProgress = ((downloadedBytes * 100) / totalBytes).toInt()
                        // 每 5% 更新一次，避免过于频繁
                        if (fileProgress != lastProgress && fileProgress % 5 == 0) {
                            lastProgress = fileProgress
                            val totalProgress =
                                ((fileIndex * 100) + fileProgress) / totalFiles
                            _downloadState.value = DownloadState.Downloading(
                                currentFile   = destFile.name,
                                fileIndex     = fileIndex,
                                totalFiles    = totalFiles,
                                fileProgress  = fileProgress,
                                totalProgress = totalProgress
                            )
                        }
                    }
                }
            }
        }

        // 下载完成：刷新最终进度
        val finalTotalProgress = ((fileIndex + 1) * 100) / totalFiles
        _downloadState.value = DownloadState.Downloading(
            currentFile   = destFile.name,
            fileIndex     = fileIndex,
            totalFiles    = totalFiles,
            fileProgress  = 100,
            totalProgress = finalTotalProgress
        )

        // 原子替换（tmp → 正式文件）
        if (destFile.exists()) destFile.delete()
        tempFile.renameTo(destFile)

        Log.i(TAG, "✅ 完成 [${fileIndex + 1}/$totalFiles]: ${destFile.name} (${formatSize(destFile.length())})")
    }

    /**
     * 通知进度（合并文件 + 总体）
     */
    private fun emitProgress(
        fileIndex:      Int,
        totalFiles:     Int,
        fileProgress:   Int,
        fileName:       String,
        totalProgress:  Int
    ) {
        _downloadState.value = DownloadState.Downloading(
            currentFile   = fileName,
            fileIndex     = fileIndex,
            totalFiles    = totalFiles,
            fileProgress  = fileProgress,
            totalProgress = totalProgress
        )
    }

    /**
     * 格式化文件大小
     */
    private fun formatSize(bytes: Long): String {
        val mb = bytes / 1024.0 / 1024.0
        return when {
            mb < 1024 -> "%.1f MB".format(mb)
            else       -> "%.2f GB".format(mb / 1024.0)
        }
    }

    /**
     * 重置下载状态（允许重新下载）
     */
    fun reset() {
        _downloadState.value = DownloadState.Idle
    }
}
