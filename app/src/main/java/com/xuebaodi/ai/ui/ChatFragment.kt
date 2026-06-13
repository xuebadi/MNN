package com.xuebaodi.ai.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.util.Base64
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.xuebaodi.ai.R
import com.xuebaodi.ai.databinding.FragmentChatBinding
import com.xuebaodi.ai.engine.MNNEngine
import com.xuebaodi.ai.model.ChatMessage
import com.xuebaodi.ai.model.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 对话 Fragment — 支持文本 + 图片多模态输入
 */
class ChatFragment : Fragment() {

    private var _binding: FragmentChatBinding? = null
    private val binding get() = _binding!!

    private lateinit var chatAdapter: ChatAdapter
    private val messages = mutableListOf<ChatMessage>()

    // 当前选中的图片
    private var currentImageBase64: String? = null
    private var currentImageBitmap: Bitmap? = null

    // MNN 引擎
    private val engine = MNNEngine.instance

    // 临时相机拍照文件
    private var tempPhotoUri: Uri? = null

    // 图片选择 Launcher
    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { loadImageFromUri(it) }
    }

    // 相机拍照 Launcher
    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        bitmap?.let {
            currentImageBitmap = it
            currentImageBase64 = engine.processImage(it)
            showImagePreview(it)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
        setupInputBar()
        observeEngineState()
    }

    private fun setupRecyclerView() {
        chatAdapter = ChatAdapter(
            messages = messages,
            onCopy = { msg -> copyToClipboard(msg.content) },
            onShare = { msg -> shareMessage(msg.content) },
            onRegenerate = { msg -> regenerateMessage(msg) }
        )

        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(requireContext()).apply {
                stackFromEnd = true
            }
            adapter = chatAdapter
            itemAnimator = null // 避免动画导致滚动位置错误
        }
    }

    private fun setupInputBar() {
        // 发送按钮
        binding.btnSend.setOnClickListener { sendMessage() }

        // 输入框回车发送
        binding.editText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else false
        }

        // 输入变化监听
        binding.editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                binding.btnSend.isEnabled = !s.isNullOrBlank() || currentImageBitmap != null
            }
        })

        // 拍照
        binding.btnCamera.setOnClickListener { launchCamera() }

        // 相册
        binding.btnGallery.setOnClickListener { galleryLauncher.launch("image/*") }

        // 移除图片
        binding.btnRemoveImage.setOnClickListener {
            currentImageBitmap = null
            currentImageBase64 = null
            binding.imagePreviewContainer.isVisible = false
            binding.btnSend.isEnabled = !binding.editText.text.isNullOrBlank()
        }

        binding.btnSend.isEnabled = false
    }

    private fun observeEngineState() {
        viewLifecycleOwner.lifecycleScope.launch {
            while (true) {
                updateEngineStatusUI()
                kotlinx.coroutines.delay(500)
            }
        }
    }

    private fun updateEngineStatusUI() {
        val state = engine.getState()
        when (state) {
            MNNEngine.EngineState.UNINITIALIZED,
            MNNEngine.EngineState.INITIALIZING -> {
                binding.modelStatusCard.isVisible = true
                binding.modelStatusText.text = getString(R.string.loading_model)
            }
            MNNEngine.EngineState.DOWNLOADING -> {
                binding.modelStatusCard.isVisible = true
                binding.modelStatusText.text = "正在下载模型文件…"
            }
            MNNEngine.EngineState.READY -> {
                binding.modelStatusCard.isVisible = false
            }
            MNNEngine.EngineState.INFERRING -> {
                binding.modelStatusCard.isVisible = true
                binding.modelStatusText.text = getString(R.string.thinking)
            }
            MNNEngine.EngineState.ERROR -> {
                binding.modelStatusCard.isVisible = true
                binding.modelStatusText.text = getString(R.string.error_model_load)
                binding.btnDownloadModel.setOnClickListener {
                    // 跳转模型页
                }
            }
        }
    }

    private fun sendMessage() {
        val text = binding.editText.text?.toString()?.trim() ?: ""

        if (text.isBlank() && currentImageBitmap == null) {
            Toast.makeText(requireContext(), "请输入内容或选择图片", Toast.LENGTH_SHORT).show()
            return
        }

        if (!engine.isReady()) {
            Toast.makeText(requireContext(), R.string.model_loading, Toast.LENGTH_SHORT).show()
            return
        }

        // 添加用户消息
        val userMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = Role.USER,
            content = text,
            imageBase64 = currentImageBase64,
            imageBitmap = currentImageBitmap,
            timestamp = System.currentTimeMillis()
        )
        addMessage(userMessage)

        // 清空输入
        binding.editText.text?.clear()
        currentImageBitmap = null
        currentImageBase64 = null
        binding.imagePreviewContainer.isVisible = false

        // 发起推理
        runInference(userMessage)
    }

    private fun runInference(userMessage: ChatMessage) {
        // 添加一个 AI loading 消息
        val loadingId = UUID.randomUUID().toString()
        val loadingMessage = ChatMessage(
            id = loadingId,
            role = Role.ASSISTANT,
            content = "",
            isLoading = true,
            timestamp = System.currentTimeMillis()
        )
        addMessage(loadingMessage)
        scrollToBottom()

        engine.inferText(
            prompt = buildPrompt(userMessage),
            imageBase64 = userMessage.imageBase64,
            callback = object : MNNEngine.InferenceCallback {
                private val responseBuilder = StringBuilder()

                override fun onStart() {
                    Log.d(TAG, "推理开始")
                }

                override fun onToken(token: String, tokenCount: Int) {
                    responseBuilder.append(token)
                    // 更新 loading 消息为实际内容
                    updateLoadingMessage(loadingId, responseBuilder.toString())
                    scrollToBottom()
                }

                override fun onComplete(fullResponse: String, totalTimeMs: Long) {
                    // 替换 loading 消息为完整回复
                    replaceLoadingMessage(loadingId, fullResponse, totalTimeMs)
                    Log.i(TAG, "推理完成: ${fullResponse.length} 字, 耗时: ${totalTimeMs}ms")
                }

                override fun onError(error: String) {
                    replaceLoadingMessage(loadingId, "⚠️ $error", 0)
                    Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun buildPrompt(userMessage: ChatMessage): String {
        val hasImage = !userMessage.imageBase64.isNullOrBlank()
        val text = userMessage.content

        return if (hasImage) {
            // 多模态提示
            "请仔细看图并回答问题：$text"
        } else {
            text
        }
    }

    private fun addMessage(msg: ChatMessage) {
        messages.add(msg)
        chatAdapter.notifyItemInserted(messages.size - 1)
        binding.emptyState.isVisible = messages.isEmpty()
    }

    private fun updateLoadingMessage(id: String, content: String) {
        val index = messages.indexOfFirst { it.id == id }
        if (index >= 0) {
            messages[index] = messages[index].copy(content = content, isLoading = false)
            chatAdapter.notifyItemChanged(index)
        }
    }

    private fun replaceLoadingMessage(id: String, content: String, totalTimeMs: Long) {
        val index = messages.indexOfFirst { it.id == id }
        if (index >= 0) {
            messages[index] = messages[index].copy(
                content = content,
                isLoading = false,
                inferenceTimeMs = totalTimeMs,
                sme2Active = engine.sme2Active
            )
            chatAdapter.notifyItemChanged(index)
        }
    }

    private fun scrollToBottom() {
        binding.recyclerView.post {
            if (messages.isNotEmpty()) {
                binding.recyclerView.smoothScrollToPosition(messages.size - 1)
            }
        }
    }

    private fun showImagePreview(bitmap: Bitmap) {
        binding.imagePreview.setImageBitmap(bitmap)
        binding.imagePreviewContainer.isVisible = true
        binding.btnSend.isEnabled = true
    }

    private fun loadImageFromUri(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    requireContext().contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "加载图片失败: ${e.message}")
                    null
                }
            }
            bitmap?.let {
                currentImageBitmap = it
                currentImageBase64 = engine.processImage(it)
                showImagePreview(it)
            }
        }
    }

    fun launchCamera() {
        cameraLauncher.launch(null)
    }

    private fun copyToClipboard(text: String) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("学霸帝AI", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show()
    }

    private fun shareMessage(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "分享回复"))
    }

    private fun regenerateMessage(msg: ChatMessage) {
        val index = messages.indexOfLast { it.role == Role.USER }
        if (index >= 0) {
            val userMsg = messages[index]
            // 移除当前 AI 消息和用户消息
            messages.remove(msg)
            messages.remove(userMsg)
            chatAdapter.notifyDataSetChanged()
            // 重新发送
            runInference(userMsg)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "ChatFragment"
    }
}
