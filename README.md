# 学霸帝AI - Android 客户端

基于 MNN 推理引擎的本地大模型应用，支持 SME2（ARM 处理器）加速。

## 功能

- 📱 本地 LLM 推理（Qwen3.5-2B-MNN）
- 📷 图片多模态理解
- 📥 模型文件自动下载（ModelScope）
- ⚙️ 可配置推理参数（精度/温度/max_tokens）
- 🌙 深色主题 + Material3

## 架构

- **平台**：Android（arm64-v8a）
- **语言**：Kotlin
- **推理引擎**：MNN（本地编译）
- **NDK**：27.0（ARMv9/SME2 优化）
- **UI**：Material3 Bottom Navigation（四 Tab）

## 首次构建

### 1. 安装 MNN 源码依赖

```bash
./setup_mnn.sh
```

此脚本会克隆 MNN 官方仓库到 `app/src/main/cpp/mnn/`（约 300MB）。

### 2. 构建 APK

```bash
./gradlew assembleDebug
```

APK 输出到：`app/build/outputs/apk/debug/app-debug.apk`

## 模型下载

首次启动后，App 会自动从 ModelScope 下载模型文件（约 1.4GB），在 **Models** 标签页显示进度。

## 目录结构

```
xuebaodi_app/
├── app/src/main/
│   ├── java/com/xuebaodi/ai/engine/
│   │   ├── MNNEngine.kt          # 推理引擎封装
│   │   ├── ModelDownloadManager.kt # ModelScope 下载
│   │   ├── ChatFragment.kt / ChatAdapter.kt
│   │   └── VisionFragment.kt
│   └── cpp/
│       ├── CMakeLists.txt        # JNI + MNN 编译配置
│       ├── MNNEngineJni.cpp      # JNI 桥接层
│       └── mnn/                   # MNN 源码（git clone 后才有）
├── fragment_*.xml / *.xml
├── build.gradle.kts
└── settings.gradle.kts
```

## 环境要求

- Android SDK 35+
- NDK 27.0+
- Gradle 8.7
- Kotlin 1.9.24
- Android Studio Ladybug 或更新版

## License

MIT
