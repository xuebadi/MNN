package com.xuebaodi.ai.model

/**
 * 聊天消息数据模型
 */
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val imageBase64: String? = null,
    val imageBitmap: android.graphics.Bitmap? = null,
    val isLoading: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val inferenceTimeMs: Long = 0,
    val sme2Active: Boolean = false
)

enum class Role {
    USER,
    ASSISTANT,
    SYSTEM
}
