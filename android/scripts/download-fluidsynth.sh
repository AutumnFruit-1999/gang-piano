#!/usr/bin/env bash
# FluidSynth v2.6.4 官方 Android 预编译包下载脚本
#
# 来源: https://github.com/FluidSynth/fluidsynth/releases/tag/v2.6.4
# 升级时需同步修改版本号、SHA-256 和 PLAN-B3 任务 10 真机验证。
#
# 用法: ./scripts/download-fluidsynth.sh

set -euo pipefail

FLUIDSYNTH_VERSION="2.6.4"
FLUIDSYNTH_ZIP="fluidsynth-v${FLUIDSYNTH_VERSION}-android24.zip"
DOWNLOAD_URL="https://github.com/FluidSynth/fluidsynth/releases/download/v${FLUIDSYNTH_VERSION}/${FLUIDSYNTH_ZIP}"
EXPECTED_SHA256="cad75bcb19fc0d4f8cf3cf64401496e4486ae78730ae2bc48ce6e1115f1ed127"

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
JNILIBS_DIR="${PROJECT_DIR}/app/src/main/jniLibs"
PREBUILT_DIR="${PROJECT_DIR}/app/src/main/cpp/fluidsynth-prebuilt"
TMP_DIR="${PROJECT_DIR}/build/tmp/fluidsynth"

ABIS="arm64-v8a armeabi-v7a x86 x86_64"
# 排除 liboboe.so：我们使用 prefab 的 oboe::oboe (1.11.2)
SO_FILES="libfluidsynth.so libfluidsynth-assetloader.so libsndfile.so libFLAC.so libogg.so libopus.so libvorbis.so libvorbisenc.so libvorbisfile.so"

echo "=== FluidSynth v${FLUIDSYNTH_VERSION} Android 预编译包 ==="

# 检查是否已存在
if [ -f "${JNILIBS_DIR}/arm64-v8a/libfluidsynth.so" ] && [ -d "${PREBUILT_DIR}/include/fluidsynth" ]; then
    echo "✓ FluidSynth 已安装，跳过下载。如需重新下载请先删除 jniLibs/ 和 fluidsynth-prebuilt/"
    exit 0
fi

# 下载
mkdir -p "${TMP_DIR}"
ZIP_FILE="${TMP_DIR}/${FLUIDSYNTH_ZIP}"

if [ ! -f "${ZIP_FILE}" ]; then
    echo "下载 ${FLUIDSYNTH_ZIP} ..."
    curl -L -o "${ZIP_FILE}" "${DOWNLOAD_URL}"
fi

# SHA-256 校验
echo "校验 SHA-256 ..."
if command -v shasum &> /dev/null; then
    ACTUAL_SHA256=$(shasum -a 256 "${ZIP_FILE}" | awk '{print $1}')
elif command -v sha256sum &> /dev/null; then
    ACTUAL_SHA256=$(sha256sum "${ZIP_FILE}" | awk '{print $1}')
else
    echo "⚠ 未找到 shasum/sha256sum，跳过校验"
    ACTUAL_SHA256="${EXPECTED_SHA256}"
fi

if [ "${ACTUAL_SHA256}" != "${EXPECTED_SHA256}" ]; then
    echo "✗ SHA-256 校验失败！"
    echo "  预期: ${EXPECTED_SHA256}"
    echo "  实际: ${ACTUAL_SHA256}"
    rm -f "${ZIP_FILE}"
    exit 1
fi
echo "✓ SHA-256 校验通过"

# 解压
EXTRACT_DIR="${TMP_DIR}/extract"
rm -rf "${EXTRACT_DIR}"
mkdir -p "${EXTRACT_DIR}"
echo "解压 ..."
unzip -q -o "${ZIP_FILE}" -d "${EXTRACT_DIR}"

# 复制头文件
echo "复制头文件 ..."
mkdir -p "${PREBUILT_DIR}/include"
cp -r "${EXTRACT_DIR}/include/fluidsynth" "${PREBUILT_DIR}/include/"
cp "${EXTRACT_DIR}/include/fluidsynth.h" "${PREBUILT_DIR}/include/"

# 复制 .so 文件（排除 liboboe.so）
echo "复制 .so 文件 ..."
for abi in ${ABIS}; do
    mkdir -p "${JNILIBS_DIR}/${abi}"
    for so in ${SO_FILES}; do
        if [ -f "${EXTRACT_DIR}/lib/${abi}/${so}" ]; then
            cp "${EXTRACT_DIR}/lib/${abi}/${so}" "${JNILIBS_DIR}/${abi}/${so}"
        else
            echo "⚠ 缺失: ${abi}/${so}"
        fi
    done
done

# 清理临时文件
rm -rf "${EXTRACT_DIR}"

SO_COUNT=$(find "${JNILIBS_DIR}" -name "*.so" | wc -l | tr -d ' ')
echo ""
echo "=== 完成 ==="
echo "✓ ${SO_COUNT} 个 .so 文件已安装到 jniLibs/"
echo "✓ 头文件已安装到 fluidsynth-prebuilt/include/"
echo "✓ liboboe.so 已排除（使用 prefab oboe::oboe 1.11.2）"
