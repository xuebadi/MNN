package com.xuebaodi.ai.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.xuebaodi.ai.databinding.ItemMessageAssistantBinding
import com.xuebaodi.ai.databinding.ItemMessageUserBinding
import com.xuebaodi.ai.model.ChatMessage
import com.xuebaodi.ai.model.Role
import java.text.SimpleDateFormat
import java.util.*

/**
 * 对话列表 Adapter，支持 USER / ASSISTANT 两种气泡类型
 */
class ChatAdapter(
    private val messages: List<ChatMessage>,
    private val onCopy: (ChatMessage) -> Unit,
    private val onShare: (ChatMessage) -> Unit,
    private val onRegenerate: (ChatMessage) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_USER = 0
        private const val VIEW_TYPE_ASSISTANT = 1
    }

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    override fun getItemViewType(position: Int): Int {
        return when (messages[position].role) {
            Role.USER -> VIEW_TYPE_USER
            Role.ASSISTANT, Role.SYSTEM -> VIEW_TYPE_ASSISTANT
        }
    }

    override fun getItemCount(): Int = messages.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            VIEW_TYPE_USER -> {
                val binding = ItemMessageUserBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
                UserMessageViewHolder(binding)
            }
            else -> {
                val binding = ItemMessageAssistantBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
                AssistantMessageViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messages[position]
        when (holder) {
            is UserMessageViewHolder -> holder.bind(message)
            is AssistantMessageViewHolder -> holder.bind(message)
        }
    }

    // ─── 用户消息 ViewHolder ────────────────────────────────────

    inner class UserMessageViewHolder(
        private val binding: ItemMessageUserBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(msg: ChatMessage) {
            binding.userMessageText.text = msg.content

            // 显示时间
            binding.userTimestamp.text = timeFormat.format(Date(msg.timestamp))

            // 显示附加图片
            if (msg.imageBitmap != null || msg.imageBase64 != null) {
                binding.userImageCard.isVisible = true
                if (msg.imageBitmap != null) {
                    binding.userImage.setImageBitmap(msg.imageBitmap)
                }
            } else {
                binding.userImageCard.isVisible = false
            }
        }
    }

    // ─── AI 消息 ViewHolder ────────────────────────────────────

    inner class AssistantMessageViewHolder(
        private val binding: ItemMessageAssistantBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(msg: ChatMessage) {
            // Loading 状态
            binding.loadingIndicator.isVisible = msg.isLoading
            binding.assistantMessageText.isVisible = !msg.isLoading
            binding.actionButtons.isVisible = !msg.isLoading && msg.content.isNotBlank()

            if (msg.isLoading) return

            // 消息内容
            binding.assistantMessageText.text = msg.content

            // 时间戳
            binding.assistantTimestamp.text = timeFormat.format(Date(msg.timestamp))

            // SME2 标签
            binding.inferenceSpeedTag.isVisible = msg.sme2Active

            // 操作按钮
            binding.btnCopy.setOnClickListener { onCopy(msg) }
            binding.btnShare.setOnClickListener { onShare(msg) }
            binding.btnRegenerate.setOnClickListener { onRegenerate(msg) }
        }
    }
}
