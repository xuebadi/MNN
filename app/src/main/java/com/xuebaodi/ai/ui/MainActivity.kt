package com.xuebaodi.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayoutMediator
import com.xuebaodi.ai.R
import com.xuebaodi.ai.databinding.ActivityMainBinding
import com.xuebaodi.ai.engine.MNNEngine

/**
 * 主界面：Tab 导航（对话 / 视觉 / 模型 / 设置）
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val tabTitles = listOf(
        R.string.tab_chat,
        R.string.tab_vision,
        R.string.tab_models,
        R.string.tab_settings
    )

    private val tabIcons = listOf(
        android.R.drawable.ic_menu_edit,
        android.R.drawable.ic_menu_camera,
        android.R.drawable.ic_menu_manage,
        android.R.drawable.ic_menu_preferences
    )

    // 权限请求 Launcher
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Log.d(TAG, "相机权限已授予")
            openCamera()
        } else {
            Toast.makeText(this, R.string.error_no_camera, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupViewPager()
        setupSME2Status()
        setupFab()

        // 触发引擎初始化（首次运行会自动下载模型文件）
        MNNEngine.instance.initAsync()
        Log.i(TAG, "🚀 已触发 MNNEngine.initAsync()")
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(true)
    }

    private fun setupViewPager() {
        binding.viewPager.adapter = ViewPagerAdapter(this)
        binding.viewPager.offscreenPageLimit = 3 // 预加载所有页面

        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            tab.setText(tabTitles[position])
            tab.setIcon(tabIcons[position])
        }.attach()
    }

    /**
     * 初始化 SME2 状态指示器
     */
    private fun setupSME2Status() {
        val engine = MNNEngine.instance

        // 监听引擎状态变化
        binding.root.postDelayed(object : Runnable {
            override fun run() {
                if (engine.isReady()) {
                    updateSME2Indicator(engine.sme2Active)
                } else {
                    binding.root.postDelayed(this, 1000)
                }
            }
        }, 500)
    }

    private fun updateSME2Indicator(active: Boolean) {
        val indicator = binding.sme2Indicator
        val statusText = binding.sme2StatusText

        if (active) {
            indicator.setBackgroundResource(R.drawable.bg_sme2_indicator)
            statusText.text = "SME2 ✅"
            statusText.setTextColor(ContextCompat.getColor(this, R.color.sme2_active))
            Log.i(TAG, "SME2 加速已启用！")
        } else {
            indicator.setBackgroundColor(ContextCompat.getColor(this, R.color.sme2_inactive))
            statusText.text = "Neon ⚠️"
            statusText.setTextColor(ContextCompat.getColor(this, R.color.sme2_inactive))
            Log.i(TAG, "SME2 不可用，使用 Neon 回退")
        }
    }

    private fun setupFab() {
        binding.fabCamera.setOnClickListener {
            launchCameraWithPermission()
        }
    }

    private fun launchCameraWithPermission() {
        when {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED -> {
                openCamera()
            }
            shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) -> {
                Toast.makeText(this, "需要相机权限来拍照提问", Toast.LENGTH_SHORT).show()
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            else -> {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    private fun openCamera() {
        // 切换到对话页并触发相机
        binding.viewPager.setCurrentItem(0, true)
        val chatFragment = supportFragmentManager.fragments
            .filterIsInstance<ChatFragment>()
            .firstOrNull()
        chatFragment?.launchCamera()
    }

    // ─── ViewPager Adapter ───────────────────────────────────────

    private inner class ViewPagerAdapter(activity: AppCompatActivity) :
        FragmentStateAdapter(activity) {

        override fun getItemCount(): Int = 4

        override fun createFragment(position: Int): Fragment {
            return when (position) {
                0 -> ChatFragment()
                1 -> VisionFragment()
                2 -> ModelsFragment()
                3 -> SettingsFragment()
                else -> ChatFragment()
            }
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
