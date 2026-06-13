plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.xuebaodi.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xuebaodi.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
            // SME2 需要 arm64-v8a，vivovivo X300 等旗舰机使用 Armv9 Cortex-X4/A720
        }

        // 外部 NDK 路径（通过 local.properties 指定）
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17 -fno-rtti -fno-exceptions"
                arguments += listOf(
                    "-DMNN_SME2=ON",
                    "-DMNN_KLEIDIAI=ON",
                    "-DMNN_LOW_MEMORY=true",
                    "-DMNN_CPU_WEIGHT_DEQUANT_GEMM=true",
                    "-DMNN_BUILD_LLM=true",
                    "-DMNN_SUPPORT_TRANSFORMER_FUSE=true",
                    "-DMNN_ARM82=true",
                    "-DLLM_SUPPORT_VISION=true"
                )
            }
        }
    }

    signingConfigs {
        create("release") {
            // 用户需替换为实际签名配置
            storeFile = file("xuebaodi.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "xuebaodi2024"
            keyAlias = "xuebaodi"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "xuebaodi2024"
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // 同步 NDK 版本到本地路径
    ndkVersion = "27.0.12077973"
}

dependencies {
    // ── AndroidX Core ──────────────────────────────────────────
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")

    // ── Material Design 3 ──────────────────────────────────────
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // ── Coroutines ─────────────────────────────────────────────
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    // ── Networking ─────────────────────────────────────────────
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // ── JSON ───────────────────────────────────────────────────
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // ── Image Loading (本地离线缓存用) ─────────────────────────
    implementation("io.coil-kt:coil:2.6.0")

    // ── MNN 引擎说明 ──────────────────────────────────────────
    // 本项目使用 CMake 本地编译 MNN 引擎（cpp/CMakeLists.txt）
    // 两种构建方式：
    //
    // 方式1 - 本地源码编译（完整 SME2 优化，推荐）:
    //   1. git clone https://github.com/alibaba/MNN.git cpp/mnn
    //   2. ./build_apk.sh --full
    //
    // 方式2 - 使用预编译 AAR（无 SME2，优化较差）:
    //   1. 从 ModelScope 下载 MNN-Android-AAR
    //   2. 将 .aar 放到 app/libs/ 并取消下面注释
    //   implementation(files("libs/mnn-2.9.6.aar"))
    //
    // 当前使用 Mock 模式（cpp/MNNEngineJni.cpp），包含基础 JNI 框架
    // 无需外部依赖即可编译 APK，实际推理需要配置模型文件
}
