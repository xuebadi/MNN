#!/bin/bash
# setup_mnn.sh — 克隆 MNN 源码到 app/src/main/cpp/mnn/
# 运行一次即可，构建前必须执行

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
MNN_DIR="$SCRIPT_DIR/app/src/main/cpp/mnn"

if [ -d "$MNN_DIR" ] && [ "$(ls -A "$MNN_DIR")" ]; then
  echo "✅ MNN 源码已存在: $MNN_DIR"
  exit 0
fi

echo "📦 克隆 MNN 官方仓库（depth=1，约 300MB）..."
mkdir -p "$(dirname "$MNN_DIR")"
git clone --depth 1 --single-branch \
  https://github.com/alibaba/MNN.git \
  "$MNN_DIR"

echo "✅ MNN 源码已克隆到: $MNN_DIR"
echo "🚀 现在可以运行 ./gradlew assembleDebug"
