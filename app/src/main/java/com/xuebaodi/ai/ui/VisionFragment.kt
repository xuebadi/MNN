package com.xuebaodi.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.xuebaodi.ai.R
import com.xuebaodi.ai.databinding.FragmentVisionBinding
import com.xuebaodi.ai.engine.MNNEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * 视觉分析 Fragment — 专门用于图片分析和 OCR
 */
class VisionFragment : Fragment() {

    private var _binding: FragmentVisionBinding? = null
    private val binding get() = _binding!!

    private var selectedBitmap: Bitmap? = null
    private val engine = MNNEngine.instance

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        bitmap?.let { processImage(it) }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openInputStream(it)?.use { s ->
                        BitmapFactory.decodeStream(s)
                    }
                }
                bitmap?.let { bmp -> processImage(bmp) }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVisionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupButtons()
    }

    private fun setupButtons() {
        binding.btnSelectImage.setOnClickListener {
            galleryLauncher.launch("image/*")
        }

        binding.btnTakePhoto.setOnClickListener {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                cameraLauncher.launch(null)
            } else {
                requestPermissions(arrayOf(Manifest.permission.CAMERA), 100)
            }
        }

        binding.btnAnalyze.setOnClickListener {
            analyzeImage()
        }

        binding.btnClear.setOnClickListener {
            selectedBitmap = null
            binding.imagePreview.setImageBitmap(null)
            binding.imagePreview.visibility = View.GONE
            binding.resultCard.visibility = View.GONE
            binding.btnAnalyze.isEnabled = false
        }
    }

    private fun processImage(bitmap: Bitmap) {
        selectedBitmap = bitmap
        binding.imagePreview.setImageBitmap(bitmap)
        binding.imagePreview.visibility = View.VISIBLE
        binding.btnAnalyze.isEnabled = true
        binding.resultCard.visibility = View.GONE
    }

    private fun analyzeImage() {
        val bitmap = selectedBitmap ?: return

        if (!engine.isReady()) {
            Toast.makeText(requireContext(), R.string.model_loading, Toast.LENGTH_SHORT).show()
            return
        }

        binding.progressIndicator.visibility = View.VISIBLE
        binding.resultText.text = ""
        binding.btnAnalyze.isEnabled = false

        val imageBase64 = engine.processImage(bitmap, maxSize = 768)

        engine.inferText(
            prompt = "请详细分析这张图片的内容。如果是数学题，请给出解题步骤；如果是文字，请识别并翻译；如果是图表，请描述数据趋势。",
            imageBase64 = imageBase64,
            callback = object : MNNEngine.InferenceCallback {
                override fun onStart() {}

                override fun onToken(token: String, tokenCount: Int) {
                    binding.resultText.append(token)
                }

                override fun onComplete(fullResponse: String, totalTimeMs: Long) {
                    binding.progressIndicator.visibility = View.GONE
                    binding.btnAnalyze.isEnabled = true
                    binding.resultCard.visibility = View.VISIBLE
                    Log.i(TAG, "视觉分析完成: ${totalTimeMs}ms")
                }

                override fun onError(error: String) {
                    binding.progressIndicator.visibility = View.GONE
                    binding.btnAnalyze.isEnabled = true
                    binding.resultText.text = "⚠️ $error"
                    Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "VisionFragment"
    }
}
