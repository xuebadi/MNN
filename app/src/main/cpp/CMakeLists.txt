cmake_minimum_required(VERSION 3.22.1)

project(xuebaodi_mnn)

# ═══════════════════════════════════════════════════════════════
# CMake 策略（必须放在 project() 之后、add_subdirectory() 之前）
# ═══════════════════════════════════════════════════════════════
cmake_policy(SET CMP0077 NEW)  # option() 不覆盖普通变量

# ═══════════════════════════════════════════════════════════════
# 编译配置
# ═══════════════════════════════════════════════════════════════

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ═══════════════════════════════════════════════════════════════
# MNN 编译选项（通过 IF() 设置，避免覆盖 MNN 的 option()）
# ═══════════════════════════════════════════════════════════════
if(NOT DEFINED MNN_SME2)
    set(MNN_SME2 ON)
endif()
if(NOT DEFINED MNN_KLEIDIAI)
    set(MNN_KLEIDIAI ON)
endif()
if(NOT DEFINED MNN_LOW_MEMORY)
    set(MNN_LOW_MEMORY ON)
endif()
if(NOT DEFINED MNN_BUILD_LLM)
    set(MNN_BUILD_LLM ON)
endif()
if(NOT DEFINED MNN_ARM82)
    set(MNN_ARM82 ON)
endif()
if(NOT DEFINED MNN_BUILD_OPENCV)
    set(MNN_BUILD_OPENCV OFF)
endif()
if(NOT DEFINED MNN_BUILD_DIFFUSION)
    set(MNN_BUILD_DIFFUSION OFF)
endif()

# ═══════════════════════════════════════════════════════════════
# Android ABI 筛选
# ═══════════════════════════════════════════════════════════════
if(NOT DEFINED CMAKE_ANDROID_ARCH_ABI)
    set(CMAKE_ANDROID_ARCH_ABI arm64-v8a)
endif()

# ═══════════════════════════════════════════════════════════════
# 源文件
# ═══════════════════════════════════════════════════════════════
file(GLOB MNN_SOURCES
    "${CMAKE_CURRENT_SOURCE_DIR}/jni/*.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/jni/*.c"
)

# ═══════════════════════════════════════════════════════════════
# MNN 静态库（需要先编译 MNN 引擎）
# 如果 MNN 源码存在则编译，否则使用模拟模式
# ═══════════════════════════════════════════════════════════════
set(MNN_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/mnn")
set(MNN_BUILD_DIR "${CMAKE_CURRENT_SOURCE_DIR}/mnn/build_android")

if(EXISTS "${MNN_ROOT}/CMakeLists.txt")
    message(STATUS "✅ 检测到 MNN 源码，将编译本地引擎（带 SME2 优化）")
    message(STATUS "SME2=${MNN_SME2}, KleidiAI=${MNN_KLEIDIAI}")

    # 包含 MNN CMake
    add_subdirectory("${MNN_ROOT}" "${MNN_BUILD_DIR}" EXCLUDE_FROM_ALL)

    # 我们的 JNI 绑定库
    add_library(xuebaodi_mnn SHARED ${MNN_SOURCES})
    target_link_libraries(xuebaodi_mnn
        MNN
        ${ANDROID_NDK_LIBRARIES}
        log
    )

    target_include_directories(xuebaodi_mnn PRIVATE
        "${MNN_ROOT}/include"
        "${MNN_ROOT}/3rd_party/half/include"
        "${ANDROID_NDK}/sources/android/cpufeatures"
    )

else()
    # ── 模拟模式：无可用 MNN 源码 ──────────────────────────────
    message(WARNING "⚠️ 未找到 MNN 源码，编译模拟模式（不包含实际推理）")
    message(WARNING "如需完整功能，请将 MNN 仓库克隆到 cpp/mnn/ 目录")
    message(WARNING "运行: git clone --depth 1 https://github.com/alibaba/MNN.git cpp/mnn")

    add_library(xuebaodi_mnn SHARED ${MNN_SOURCES})
    target_link_libraries(xuebaodi_mnn
        ${ANDROID_NDK_LIBRARIES}
        log
    )

    target_compile_definitions(xuebaodi_mnn PRIVATE MNN_MOCK_MODE=1)
endif()

# ═══════════════════════════════════════════════════════════════
# NDK 兼容性与警告
# ═══════════════════════════════════════════════════════════════
if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    # Armv9 需要 NDK 23+
    target_compile_options(xuebaodi_mnn PRIVATE
        -march=armv8.2-a+sve2+sme2+i8mm+dotprod
    )
endif()

# ── logcat 输出 ───────────────────────────────────────────────
target_compile_definitions(xuebaodi_mnn PRIVATE
    MNN_USE_LOGGING=1
    TAG=\"MNNEngine\"
)
