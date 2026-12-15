#!/usr/bin/env bash
# B3 Task 10: 真机验证脚本
# 用法: ./scripts/verify-device.sh [DEVICE_SERIAL]
#
# 此脚本自动检查可自动化的项目，人工项目会打印检查清单提示。
# 要求：已安装 adb，设备已连接并授权。

set -euo pipefail

SERIAL="${1:-}"
ADB="adb"
if [[ -n "$SERIAL" ]]; then
    ADB="adb -s $SERIAL"
fi

GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m'
BOLD='\033[1m'

pass() { echo -e "  ${GREEN}✓${NC} $1"; }
fail() { echo -e "  ${RED}✗${NC} $1"; FAILURES=$((FAILURES + 1)); }
warn() { echo -e "  ${YELLOW}⚠${NC} $1"; }
manual() { echo -e "  ${YELLOW}👋${NC} [人工] $1"; MANUAL=$((MANUAL + 1)); }

FAILURES=0
MANUAL=0

echo -e "\n${BOLD}═══════════════════════════════════════════════${NC}"
echo -e "${BOLD}  B3 Task 10: 真机验证${NC}"
echo -e "${BOLD}═══════════════════════════════════════════════${NC}\n"

# --- 0. 检查设备连接 ---
echo -e "${BOLD}[0] 设备连接${NC}"
DEVICE_INFO=$($ADB shell getprop ro.product.model 2>/dev/null || echo "")
if [[ -z "$DEVICE_INFO" ]]; then
    fail "无法连接设备。请确保 adb 已连接并授权。"
    echo -e "\n${RED}无法继续，请先连接设备。${NC}"
    exit 1
fi
ANDROID_VER=$($ADB shell getprop ro.build.version.release 2>/dev/null || echo "unknown")
SDK_VER=$($ADB shell getprop ro.build.version.sdk 2>/dev/null || echo "unknown")
MANUFACTURER=$($ADB shell getprop ro.product.manufacturer 2>/dev/null || echo "unknown")
pass "设备已连接: $MANUFACTURER $DEVICE_INFO (Android $ANDROID_VER, API $SDK_VER)"

# --- 1. 安装 APK ---
echo -e "\n${BOLD}[1] 安装 Debug APK${NC}"
APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
if [[ ! -f "$APK_PATH" ]]; then
    warn "Debug APK 未找到，正在构建..."
    ./gradlew :app:assembleDebug --console=plain
fi
if [[ -f "$APK_PATH" ]]; then
    $ADB install -r "$APK_PATH" 2>/dev/null && pass "APK 已安装" || fail "APK 安装失败"
else
    fail "APK 构建失败"
fi

# --- 2. 检查 native 库 ---
echo -e "\n${BOLD}[2] Native 库检查${NC}"
ABI=$($ADB shell getprop ro.product.cpu.abi 2>/dev/null || echo "unknown")
pass "设备 ABI: $ABI"

LIBS=$($ADB shell "run-as com.gang.piano ls lib/$ABI/ 2>/dev/null || ls /data/app/*/com.gang.piano*/lib/$ABI/ 2>/dev/null" 2>/dev/null || echo "")
if echo "$LIBS" | grep -q "libpiano_synth.so"; then
    pass "libpiano_synth.so 存在"
else
    warn "无法验证 libpiano_synth.so（可能需要 root 权限），跳过"
fi
if echo "$LIBS" | grep -q "libfluidsynth.so"; then
    pass "libfluidsynth.so 存在"
else
    warn "无法验证 libfluidsynth.so（可能需要 root 权限），跳过"
fi

# --- 3. 启动 App 并捕获 logcat ---
echo -e "\n${BOLD}[3] 启动 App & Logcat 分析${NC}"
LOGCAT_FILE="/tmp/gang_verify_logcat_$(date +%s).txt"
$ADB logcat -c 2>/dev/null
$ADB shell am start -n com.gang.piano/.ui.MainActivity 2>/dev/null && pass "App 已启动" || fail "App 启动失败"

echo "    等待 5 秒收集日志..."
sleep 5
$ADB logcat -d > "$LOGCAT_FILE" 2>/dev/null

# 检查 Oboe stream
if grep -q "Oboe stream opened" "$LOGCAT_FILE" 2>/dev/null; then
    STREAM_INFO=$(grep "Oboe stream opened" "$LOGCAT_FILE" | head -1)
    pass "Oboe 音频流已打开: $(echo "$STREAM_INFO" | sed 's/.*Oboe stream opened/Oboe stream opened/')"
else
    warn "Logcat 中未找到 'Oboe stream opened'（可能需要触发播放）"
fi

# 检查渲染线程日志（零日志铁律）
RENDER_LOGS=$(grep -c "AudioThread\|RenderThread\|audio_engine" "$LOGCAT_FILE" 2>/dev/null || echo "0")
if [[ "$RENDER_LOGS" -eq 0 ]]; then
    pass "渲染线程零日志输出（零日志铁律 ✓）"
else
    warn "渲染线程发现 $RENDER_LOGS 条日志（需人工确认是否为初始化日志）"
fi

# 检查 crash
CRASHES=$(grep -c "FATAL EXCEPTION\|native crash\|SIGABRT\|SIGSEGV" "$LOGCAT_FILE" 2>/dev/null || echo "0")
if [[ "$CRASHES" -eq 0 ]]; then
    pass "无 crash 日志"
else
    fail "发现 $CRASHES 条 crash 日志！"
    grep "FATAL EXCEPTION\|native crash\|SIGABRT\|SIGSEGV" "$LOGCAT_FILE" | head -5
fi

# --- 4. 内存基线 ---
echo -e "\n${BOLD}[4] 内存基线${NC}"
MEMINFO=$($ADB shell dumpsys meminfo com.gang.piano 2>/dev/null | grep "TOTAL" | head -1 || echo "")
if [[ -n "$MEMINFO" ]]; then
    pass "当前内存: $MEMINFO"
    echo "    稍后播放 10 分钟后再运行此脚本对比内存增长"
else
    warn "无法获取内存信息（App 可能未运行）"
fi

# --- 5. 人工验证清单 ---
echo -e "\n${BOLD}[5] 人工验证清单${NC}"
echo -e "    以下项目需要手动在真机上操作验证："
echo ""
manual "① 合成模式播放 30 秒，音画偏差肉眼不可见"
manual "② 变速 0.25x 慢放，节拍器仍然准"
manual "③ AB 循环跳回 20 次，无爆音、无悬挂音符"
manual "④ 切音源（示范 → 合成 → 伴奏）位置保持"
manual "⑤ 播放中切后台再回来，状态正确恢复"
manual "⑥ 拔耳机 → Failed(AudioUnavailable) + 错误面板（不是静默降级）"
manual "⑦ 来电打断 → Failed(AudioUnavailable) + 错误面板"
manual "⑧ 连续播放 10 分钟后运行: adb shell dumpsys meminfo com.gang.piano"
echo ""
echo -e "    对比 [4] 中的内存基线，${BOLD}增长应 < 5MB${NC}"

# --- 6. 内存增长检查命令 ---
echo -e "\n${BOLD}[6] 10 分钟后内存复查命令${NC}"
echo -e "    运行以下命令查看内存:"
echo -e "    ${YELLOW}$ADB shell dumpsys meminfo com.gang.piano | grep TOTAL${NC}"

# --- 汇总 ---
echo -e "\n${BOLD}═══════════════════════════════════════════════${NC}"
if [[ "$FAILURES" -eq 0 ]]; then
    echo -e "${GREEN}  自动检查全部通过 ✓${NC}"
else
    echo -e "${RED}  自动检查有 $FAILURES 项失败 ✗${NC}"
fi
echo -e "${YELLOW}  人工检查项: $MANUAL 项待验证${NC}"
echo -e "  Logcat 保存在: $LOGCAT_FILE"
echo -e "${BOLD}═══════════════════════════════════════════════${NC}\n"

exit $FAILURES
