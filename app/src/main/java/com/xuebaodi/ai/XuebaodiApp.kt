package com.xuebaodi.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.xuebaodi.ai.engine.MNNEngine

/**
 * 学霸帝AI Application
 * 负责全局初始化、MNN 引擎预加载、通知渠道注册
 */
class XuebaodiApp : Application() {

    companion object {
        private const val TAG = "XuebaodiApp"
        lateinit var instance: XuebaodiApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        // 创建通知渠道
        createNotificationChannels()

        // 检测并打印设备 SME2 支持情况
        detectHardwareFeatures()

        // 预初始化 MNN 引擎（后台线程）
        MNNEngine.instance.initAsync()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java)

            // 模型下载渠道
            val downloadChannel = NotificationChannel(
                CHANNEL_DOWNLOAD,
                "模型下载",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "模型文件下载进度通知"
                setShowBadge(false)
            }

            // AI 推理渠道
            val inferenceChannel = NotificationChannel(
                CHANNEL_INFERENCE,
                "AI 推理",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "AI 推理运行时通知"
                setShowBadge(false)
            }

            notificationManager.createNotificationChannels(
                listOf(downloadChannel, inferenceChannel)
            )
        }
    }

    private fun detectHardwareFeatures() {
        val cpuInfo = android.os.Build.SUPPORTED_ABIS.joinToString(", ")
        Log.i(TAG, "CPU ABI: $cpuInfo")

        // 检测 /proc/cpuinfo 中的硬件特性标志
        try {
            val cpuinfo = java.io.File("/proc/cpuinfo").readText()
            val sme2Match = Regex("Features.*:\\s*(.+)").find(cpuinfo)
            if (sme2Match != null) {
                val features = sme2Match.groupValues[1].lowercase()
                Log.i(TAG, "CPU Features: ${sme2Match.groupValues[1]}")
                if (features.contains("sme2")) {
                    Log.i(TAG, "✅ SME2 指令集已检测到！MNN 将自动启用加速路径")
                } else if (features.contains("sme")) {
                    Log.w(TAG, "⚠️ 检测到 SME 但非 SME2，部分优化可用")
                } else if (features.contains("i8mm") || features.contains("fp16")) {
                    Log.i(TAG, "ℹ️ Armv9 特性 (i8mm/fp16)，但无 SME2，将使用 Neon/i8mm 回退")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "无法读取 /proc/cpuinfo: ${e.message}")
        }
    }
}

private const val CHANNEL_DOWNLOAD = "model_download"
private const val CHANNEL_INFERENCE = "ai_inference"
