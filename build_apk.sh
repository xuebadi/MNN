#!/bin/bash
# ═══════════════════════════════════════════════════════════════
# 学霸帝AI - 完整构建脚本
# 
# 用法:
#   ./build_apk.sh              # 构建 debug APK（含模拟 MNN 引擎）
#   ./build_apk.sh --full      # 下载 MNN 源码并构建完整引擎
#   ./build_apk.sh --release   # 构建 release APK
#
# 依赖:
#   - Android SDK: ~/Library/Android/sdk
#   - Android NDK: ~/Library/Android/sdk/ndk/27.0.12077973
#   - Gradle 8.7 (会自动下载)
# ═══════════════════════════════════════════════════════════════

set -e
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

# 颜色输出
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

info()    { echo -e "${BLUE}[INFO]${NC} $1"; }
success() { echo -e "${GREEN}[✅]${NC} $1"; }
warn()    { echo -e "${YELLOW}[⚠️]${NC} $1"; }
error()   { echo -e "${RED}[❌]${NC} $1"; exit 1; }

# ═══════════════════════════════════════════════════════════════
# 解析参数
# ═══════════════════════════════════════════════════════════════
BUILD_MODE="mock"  # mock | full
BUILD_TYPE="debug"

while [[ $# -gt 0 ]]; do
    case $1 in
        --full)
            BUILD_MODE="full"
            shift
            ;;
        --release)
            BUILD_TYPE="release"
            shift
            ;;
        --help|-h)
            echo "用法: $0 [--full] [--release]"
            echo "  --full    下载 MNN 源码并构建完整引擎（含 SME2 优化）"
            echo "  --release 构建 release 版本"
            exit 0
            ;;
        *)
            shift
            ;;
    esac
done

# ═══════════════════════════════════════════════════════════════
# 环境检测
# ═══════════════════════════════════════════════════════════════
info "检测 Android 环境..."

if [ -z "$ANDROID_HOME" ]; then
    if [ -d "$HOME/Library/Android/sdk" ]; then
        export ANDROID_HOME="$HOME/Library/Android/sdk"
        info "自动设置 ANDROID_HOME=$ANDROID_HOME"
    else
        error "未找到 Android SDK，请安装 Android Studio 或命令行工具"
    fi
fi

if [ -z "$ANDROID_NDK" ]; then
    # 自动查找最新 NDK
    NDK_CANDIDATE="$ANDROID_HOME/ndk"
    if [ -d "$NDK_CANDIDATE" ]; then
        export ANDROID_NDK=$(ls -d "$NDK_CANDIDATE"/*/ | tail -1 | sed 's/\/$//')
        info "自动设置 ANDROID_NDK=$ANDROID_NDK"
    fi
fi

info "环境: ANDROID_HOME=$ANDROID_HOME"
info "环境: ANDROID_NDK=$ANDROID_NDK"
info "构建模式: $BUILD_MODE"
info "构建类型: $BUILD_TYPE"

# ═══════════════════════════════════════════════════════════════
# 步骤1: 下载 MNN 源码（如需完整模式）
# ═══════════════════════════════════════════════════════════════
if [ "$BUILD_MODE" == "full" ]; then
    MNN_DIR="$SCRIPT_DIR/app/src/main/cpp/mnn"
    
    if [ ! -d "$MNN_DIR" ]; then
        info "正在克隆 MNN 仓库（depth=1，节省时间）..."
        git clone --depth 1 --branch master \
            https://github.com/alibaba/MNN.git \
            "$MNN_DIR" || error "MNN 克隆失败"
        success "MNN 源码克隆完成"
    else
        info "MNN 源码已存在，跳过克隆"
    fi

    # ═══════════════════════════════════════════════════════════════
    # 步骤2: 编译 MNN 引擎
    # ═══════════════════════════════════════════════════════════════
    info "编译 MNN 引擎（带 SME2 优化）..."

    MNN_BUILD="$SCRIPT_DIR/app/src/main/cpp/mnn_build"
    mkdir -p "$MNN_BUILD"
    cd "$MNN_BUILD"

    cmake "$MNN_DIR/project/android" \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
        -DMNN_SME2=ON \
        -DMNN_KLEIDIAI=ON \
        -DMNN_LOW_MEMORY=true \
        -DMNN_CPU_WEIGHT_DEQUANT_GEMM=true \
        -DMNN_BUILD_LLM=true \
        -DMNN_SUPPORT_TRANSFORMER_FUSE=true \
        -DMNN_ARM82=true \
        -DLLM_SUPPORT_VISION=true \
        -DMNN_BUILD_OPENCV=true \
        -DMNN_IMGCODECS=true \
        -DMNN_BUILD_DIFFUSION=OFF \
        -DCMAKE_INSTALL_PREFIX="$MNN_BUILD" \
        -DCMAKE_SHARED_LINKER_FLAGS='-Wl,-z,max-page-size=16384' \
        -DANDROID_ABI="arm64-v8a" \
        -DANDROID_NATIVE_API_LEVEL=26 \
        || error "CMake 配置失败"

    make -j$(nproc) || error "MNN 编译失败"
    make install || error "MNN 安装失败"

    success "MNN 引擎编译完成！"
    ls -la "$MNN_BUILD/lib/" 2>/dev/null || echo "lib 目录"
    ls -la "$MNN_BUILD/llm_demo" 2>/dev/null || echo "llm_demo"

    cd "$SCRIPT_DIR"
fi

# ═══════════════════════════════════════════════════════════════
# 步骤3: 下载模型（用户数据，不含在 APK 中）
# ═══════════════════════════════════════════════════════════════
MODEL_DIR="$SCRIPT_DIR/app/src/main/assets/mnn_models"
mkdir -p "$MODEL_DIR"

if [ ! -f "$MODEL_DIR/config.json" ]; then
    warn "MNN 模型文件不存在！"
    warn "请手动下载 Qwen3-VL-4B-Instruct-MNN 模型到:"
    warn "  $MODEL_DIR"
    warn ""
    warn "下载命令:"
    warn "  modelscope download MNN/Qwen3-VL-4B-Instruct-MNN --local_dir $MODEL_DIR"
    warn ""
    warn "（模型约 2.4GB，首次使用需下载）"
fi

# ═══════════════════════════════════════════════════════════════
# 步骤4: 构建 Android APK
# ═══════════════════════════════════════════════════════════════
info "构建 Android APK..."

# 设置 Gradle daemon 内存
export GRADLE_OPTS="-Xmx4g -XX:+HeapDumpOnOutOfMemoryError"

if [ ! -f "./gradlew" ]; then
    error "gradlew 不存在，请先运行 Gradle 初始化"
fi

chmod +x ./gradlew

# 构建命令
BUILD_TASK="assembleStandardDebug"
if [ "$BUILD_TYPE" == "release" ]; then
    BUILD_TASK="assembleStandardRelease"
    warn "构建 Release 版本需要签名配置，请确保 local.properties 和 keystore 已配置"
fi

./gradlew "$BUILD_TASK" \
    --no-daemon \
    --no-configuration-cache \
    --stacktrace \
    2>&1 | tail -50

# ═══════════════════════════════════════════════════════════════
# 完成
# ═══════════════════════════════════════════════════════════════
APK_PATH="$SCRIPT_DIR/app/build/outputs/apk/standard/debug/app-standard-debug.apk"
if [ "$BUILD_TYPE" == "release" ]; then
    APK_PATH="$SCRIPT_DIR/app/build/outputs/apk/standard/release/app-standard-release.apk"
fi

if [ -f "$APK_PATH" ]; then
    APK_SIZE=$(du -h "$APK_PATH" | cut -f1)
    success "🎉 APK 构建成功！"
    echo ""
    echo "APK 路径: $APK_PATH"
    echo "APK 大小: $APK_SIZE"
    echo ""
    echo "安装到设备: adb install -r $APK_PATH"
    echo "推送模型:   adb push mnn_models/ /data/data/com.xuebaodi.ai/files/mnn_models/"
else
    error "APK 构建失败，请检查上方错误信息"
fi
