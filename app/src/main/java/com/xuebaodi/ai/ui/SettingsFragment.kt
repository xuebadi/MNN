package com.xuebaodi.ai.ui

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.xuebaodi.ai.BuildConfig
import com.xuebaodi.ai.R
import com.xuebaodi.ai.databinding.FragmentSettingsBinding
import com.xuebaodi.ai.engine.MNNEngine
import java.io.File

/**
 * 设置 Fragment — 推理参数、AI 引擎配置、关于
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val engine = MNNEngine.instance

    // 推理参数
    private var maxTokens = 512
    private var temperature = 0.7f
    private var topP = 0.9f
    private var precision = MNNEngine.Precision.INT4

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadSettings()
        setupUI()
        setupListeners()
    }

    private fun loadSettings() {
        // 从 SharedPreferences 加载用户配置
        val prefs = requireContext().getSharedPreferences("xuebaodi_settings", 0)
        maxTokens = prefs.getInt("max_tokens", 512)
        temperature = prefs.getFloat("temperature", 0.7f)
        topP = prefs.getFloat("top_p", 0.9f)
        precision = MNNEngine.Precision.valueOf(
            prefs.getString("precision", "INT4") ?: "INT4"
        )
    }

    private fun saveSettings() {
        val prefs = requireContext().getSharedPreferences("xuebaodi_settings", 0)
        prefs.edit().apply {
            putInt("max_tokens", maxTokens)
            putFloat("temperature", temperature)
            putFloat("top_p", topP)
            putString("precision", precision.name)
        }.apply()
    }

    private fun setupUI() {
        // 版本信息
        binding.versionText.text = "版本 ${BuildConfig.VERSION_NAME}"

        // 设备信息
        val abi = Build.SUPPORTED_ABIS.joinToString(", ")
        binding.cpuArchText.text = "${Build.HARDWARE} · $abi"

        // SME2 状态
        if (engine.sme2Active) {
            binding.sme2StatusText.text = getString(R.string.setting_sme2_supported)
            binding.sme2StatusText.setTextColor(resources.getColor(R.color.success, null))
            binding.sme2Indicator.setBackgroundResource(R.drawable.bg_sme2_indicator)
        } else {
            binding.sme2StatusText.text = getString(R.string.setting_sme2_unsupported)
            binding.sme2StatusText.setTextColor(resources.getColor(R.color.warning, null))
        }

        // 推理参数显示
        binding.maxTokensValue.text = "$maxTokens"
        binding.maxTokensSeekbar.progress = maxTokens / 8 // 8~2048

        binding.temperatureValue.text = String.format("%.1f", temperature)
        binding.temperatureSeekbar.progress = (temperature * 10).toInt()

        binding.topPValue.text = String.format("%.2f", topP)
        binding.topPSeekbar.progress = (topP * 100).toInt()

        // 精度选项
        val precisionOptions = listOf("FP16", "INT8", "INT4")
        binding.precisionSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            precisionOptions
        )
        binding.precisionSpinner.setSelection(precision.ordinal)

        // 关于信息
        binding.aboutEngine.text = getString(R.string.about_engine)
        binding.aboutModel.text = getString(R.string.about_model)
        binding.aboutTech.text = getString(R.string.about_tech)
    }

    private fun setupListeners() {
        // Max Tokens
        binding.maxTokensSeekbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                maxTokens = progress * 8
                binding.maxTokensValue.text = "$maxTokens"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                saveSettings()
                Toast.makeText(requireContext(), "最大长度已设为 $maxTokens", Toast.LENGTH_SHORT).show()
            }
        })

        // Temperature
        binding.temperatureSeekbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                temperature = progress / 10f
                binding.temperatureValue.text = String.format("%.1f", temperature)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                saveSettings()
            }
        })

        // Top-P
        binding.topPSeekbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                topP = progress / 100f
                binding.topPValue.text = String.format("%.2f", topP)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                saveSettings()
            }
        })

        // 清空历史
        binding.btnClearHistory.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("清空对话历史")
                .setMessage("确定要清空所有对话记录吗？此操作不可恢复。")
                .setPositiveButton("清空") { _, _ ->
                    clearChatHistory()
                }
                .setNegativeButton("取消", null)
                .show()
        }

        // 关于
        binding.aboutCard.setOnClickListener {
            showAboutDialog()
        }
    }

    private fun clearChatHistory() {
        try {
            val chatHistoryFile = File(requireContext().filesDir, "chat_history.json")
            if (chatHistoryFile.exists()) {
                chatHistoryFile.delete()
            }
            Toast.makeText(requireContext(), "对话历史已清空", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e(TAG, "清空历史失败: ${e.message}")
        }
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle("关于 学霸帝AI")
            .setMessage("""
                学霸帝AI · 本地多模态AI助手

                推理引擎：MNN ${BuildConfig.VERSION_NAME}
                模型：Qwen3-VL-4B-Instruct
                加速技术：Armv9 SME2 / KleidiAI

                特点：
                · 模型完全运行在本地，数据不上传
                · 支持 SME2 硬件加速（Armv9 旗舰手机）
                · 多模态理解：文本 + 图片
                · INT4 量化，仅需 ~2.4GB 存储

                技术支持：Alibaba MNN 开源团队
                模型来源：ModelScope / Qwen
            """.trimIndent())
            .setPositiveButton("确定", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "SettingsFragment"
    }
}
