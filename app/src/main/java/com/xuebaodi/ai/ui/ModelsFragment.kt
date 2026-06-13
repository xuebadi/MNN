package com.xuebaodi.ai.ui

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.xuebaodi.ai.R
import com.xuebaodi.ai.databinding.FragmentModelsBinding
import com.xuebaodi.ai.engine.MNNEngine
import com.xuebaodi.ai.engine.ModelDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat

/**
 * 模型管理 Fragment
 *
 * 功能：
 * 1. 展示 Qwen3.5-2B-MNN 模型状态
 * 2. 观察 [ModelDownloadManager.downloadState] 实时显示下载进度
 * 3. 首次运行由 [MNNEngine.initAsync] 自动触发下载，此处仅负责 UI 展示
 */
class ModelsFragment : Fragment() {

    private var _binding: FragmentModelsBinding? = null
    private val binding get() = _binding!!

    // 文件大小格式化
    private val sizeFormat = DecimalFormat("0.0")

    // 必需的模型文件（与 ModelDownloadManager 保持一致，用于 UI 展示）
    private val requiredFiles = listOf(
        "llm.mnn.model",
        "llm.mnn.weight",
        "visual.mnn.weight",
        "config.json",
        "tokenizer.json"
    )

    // 逐文件进度（内存维护，用于 UI 刷新）
    private val fileProgressMap = mutableMapOf<String, Int>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentModelsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateUI()
        setupButtons()
        observeDownloadState()
    }

    // ── UI 更新 ─────────────────────────────────────────────

    private fun updateUI() {
        val engine   = MNNEngine.instance
        val modelDir = engine.getModelDir()
        val state    = engine.getState()

        // 模型信息
        binding.modelName.text = "Qwen3.5-2B-MNN"
        binding.modelDesc.text = getString(R.string.model_desc_qwen3_vl)
        binding.modelSize.text  = getString(R.string.model_size)

        // 根据引擎状态更新 UI
        when (state) {
            MNNEngine.EngineState.READY -> {
                binding.modelStatus.text = getString(R.string.model_status_ready)
                binding.modelStatus.setTextColor(requireContext().getColor(R.color.success))
                binding.downloadProgress.visibility = View.GONE
                binding.btnDownload.text = "重新加载"
                binding.btnDownload.isEnabled = true
            }
            MNNEngine.EngineState.DOWNLOADING -> {
                // 下载中：由 observeDownloadState() 更新详细进度
                binding.modelStatus.text = "准备下载…"
                binding.modelStatus.setTextColor(requireContext().getColor(R.color.warning))
                binding.downloadProgress.visibility = View.VISIBLE
                binding.btnDownload.text = "取消下载"
                binding.btnDownload.isEnabled = true
            }
            MNNEngine.EngineState.INITIALIZING -> {
                binding.modelStatus.text = "引擎初始化中…"
                binding.modelStatus.setTextColor(requireContext().getColor(R.color.warning))
                binding.downloadProgress.visibility = View.GONE
                binding.btnDownload.isEnabled = false
            }
            MNNEngine.EngineState.ERROR -> {
                binding.modelStatus.text = "引擎错误，请重试"
                binding.modelStatus.setTextColor(requireContext().getColor(R.color.error))
                binding.downloadProgress.visibility = View.GONE
                binding.btnDownload.text = "重试"
                binding.btnDownload.isEnabled = true
            }
            else -> {
                // UNINITIALIZED — 检查模型文件是否存在
                val hasModel = modelDir.exists() &&
                        requiredFiles.any { File(modelDir, it).exists() }
                if (hasModel) {
                    binding.modelStatus.text = "模型文件已存在，点击加载"
                    binding.modelStatus.setTextColor(requireContext().getColor(R.color.info))
                    binding.btnDownload.text = "加载引擎"
                    binding.btnDownload.isEnabled = true
                } else {
                    binding.modelStatus.text = "首次运行：将自动下载模型文件"
                    binding.modelStatus.setTextColor(requireContext().getColor(R.color.warning))
                    binding.btnDownload.text = "立即下载"
                    binding.btnDownload.isEnabled = true
                }
                binding.downloadProgress.visibility = View.GONE
            }
        }

        // 设备信息
        updateDeviceInfo()
    }

    private fun updateDeviceInfo() {
        val engine = MNNEngine.instance

        // CPU / ABI
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val cpuInfo = "${android.os.Build.HARDWARE} ($abi)"
        binding.cpuInfo.text = cpuInfo

        // 内存
        binding.memoryInfo.text = getAvailableMemory()

        // SME2 状态
        if (engine.sme2Active) {
            binding.sme2Info.text = getString(R.string.setting_sme2_status) + ": ✅ 已启用"
            binding.sme2Info.setTextColor(requireContext().getColor(R.color.success))
        } else {
            binding.sme2Info.text = getString(R.string.setting_sme2_status) + ": ⚠️ 不支持（Neon 回退）"
            binding.sme2Info.setTextColor(requireContext().getColor(R.color.warning))
        }

        // 存储空间
        binding.storageInfo.text = "可用存储: ${getStorageSpace()}"
    }

    // ── 下载状态观察 ────────────────────────────────────────

    private fun observeDownloadState() {
        lifecycleScope.launch {
            ModelDownloadManager.downloadState.collect { state ->
                when (state) {
                    is ModelDownloadManager.DownloadState.Idle -> {
                        // 空闲：不做特殊处理，由 updateUI() 处理
                    }
                    is ModelDownloadManager.DownloadState.Downloading -> {
                        onDownloadProgress(state)
                    }
                    is ModelDownloadManager.DownloadState.Success -> {
                        onDownloadComplete()
                    }
                    is ModelDownloadManager.DownloadState.Failed -> {
                        onDownloadFailed(state.error)
                    }
                }
            }
        }
    }

    /**
     * 下载进度更新
     */
    private fun onDownloadProgress(state: ModelDownloadManager.DownloadState.Downloading) {
        val ctx = requireContext()

        // 显示当前正在下载的文件名
        binding.downloadFileText.text = state.currentFile
        binding.downloadFileText.visibility = View.VISIBLE

        // 更新进度条（总体进度）
        binding.downloadProgress.progress = state.totalProgress
        binding.downloadProgress.visibility = View.VISIBLE

        // 更新状态文字
        val totalInfo = "(${state.fileIndex + 1}/${state.totalFiles})"
        val statusText = "⬇️ 下载中 $totalInfo  ${state.fileProgress}%"
        binding.modelStatus.text = statusText
        binding.modelStatus.setTextColor(ctx.getColor(R.color.warning))

        binding.btnDownload.text = "取消下载"
        binding.btnDownload.isEnabled = true

        fileProgressMap[state.currentFile] = state.fileProgress
        Log.i(TAG, "下载进度: ${state.currentFile}  ${state.fileProgress}%  (总: ${state.totalProgress}%)")
    }

    /**
     * 下载完成
     */
    private fun onDownloadComplete() {
        val ctx = requireContext()
        binding.modelStatus.text = "✅ 模型下载完成，正在初始化引擎…"
        binding.modelStatus.setTextColor(ctx.getColor(R.color.success))
        binding.downloadProgress.progress = 100
        binding.downloadFileText.visibility = View.GONE
        binding.btnDownload.text = "加载引擎"
        binding.btnDownload.isEnabled = true

        Toast.makeText(ctx, "模型文件下载完成！", Toast.LENGTH_LONG).show()
        Log.i(TAG, "✅ 所有模型文件下载完成")

        // 自动触发引擎初始化
        MNNEngine.instance.initAsync()
    }

    /**
     * 下载失败
     */
    private fun onDownloadFailed(error: String) {
        val ctx = requireContext()
        binding.modelStatus.text = "❌ 下载失败：$error"
        binding.modelStatus.setTextColor(ctx.getColor(R.color.error))
        binding.downloadProgress.visibility = View.GONE
        binding.downloadFileText.visibility = View.GONE
        binding.btnDownload.text = "重试"
        binding.btnDownload.isEnabled = true

        Toast.makeText(ctx, "下载失败：$error", Toast.LENGTH_LONG).show()
        Log.e(TAG, "❌ 下载失败: $error")
    }

    // ── 按钮事件 ────────────────────────────────────────────

    private fun setupButtons() {
        binding.btnDownload.setOnClickListener {
            val state = MNNEngine.instance.getState()
            when {
                state == MNNEngine.EngineState.DOWNLOADING -> {
                    // 取消下载（通过重置状态，OkHttp 调用会被取消）
                    ModelDownloadManager.reset()
                    MNNEngine.instance.release()
                    updateUI()
                }
                state == MNNEngine.EngineState.READY -> {
                    // 重新加载
                    MNNEngine.instance.release()
                    MNNEngine.instance.initAsync()
                    updateUI()
                }
                else -> {
                    // 触发下载 / 初始化
                    triggerDownloadOrInit()
                }
            }
        }

        binding.btnOpenFolder.setOnClickListener {
            openModelFolder()
        }
    }

    private fun triggerDownloadOrInit() {
        val modelDir = MNNEngine.instance.getModelDir()

        if (ModelDownloadManager.isModelComplete(modelDir)) {
            // 文件完整，直接初始化
            MNNEngine.instance.initAsync()
        } else {
            // 触发自动下载（由 MNNEngine.initAsync() 内部调用）
            MNNEngine.instance.initAsync()
        }
        updateUI()
    }

    // ── 辅助方法 ────────────────────────────────────────────

    private fun openModelFolder() {
        val modelDir = MNNEngine.instance.getModelDir()
        val path = modelDir.absolutePath
        Toast.makeText(requireContext(), "模型目录: $path", Toast.LENGTH_LONG).show()
        Log.i(TAG, "模型目录: $path")
    }

    private fun getAvailableMemory(): String {
        val runtime = Runtime.getRuntime()
        val usedMem    = runtime.totalMemory() - runtime.freeMemory()
        val maxMem     = runtime.maxMemory()
        val available  = maxMem - usedMem
        return "%.1f GB 可用 / %.1f GB 最大".format(
            available / 1024.0 / 1024.0 / 1024.0,
            maxMem   / 1024.0 / 1024.0 / 1024.0
        )
    }

    private fun getStorageSpace(): String {
        val path = android.os.Environment.getDataDirectory()
        val stat = android.os.StatFs(path.path)
        val available = stat.availableBlocksLong * stat.blockSizeLong
        val gb = available / 1024.0 / 1024.0 / 1024.0
        return "%.1f GB".format(gb)
    }

    override fun onResume() {
        super.onResume()
        updateUI()  // 每次回到此 Fragment 刷新状态
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "ModelsFragment"
    }
}
