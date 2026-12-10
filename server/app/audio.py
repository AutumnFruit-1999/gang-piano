"""音频转码：统一转成 AAC/M4A、44.1kHz，码率由后台设置控制。

只做纯函数封装，不碰数据库。失败一律抛 AudioError，消息给管理员看。
"""

import re
import shutil
import subprocess
from pathlib import Path


class AudioError(Exception):
    """音频探测或转码失败，消息直接展示给管理员。"""


def _run(command, timeout=300):
    if shutil.which(command[0]) is None:
        raise AudioError(f"缺少 {command[0]}，请先在电脑上安装 ffmpeg")
    try:
        completed = subprocess.run(
            command, capture_output=True, text=True, timeout=timeout
        )
    except subprocess.TimeoutExpired as exc:
        raise AudioError("音频处理超时，请检查源文件是否过大") from exc
    except OSError as exc:
        raise AudioError(f"音频处理无法启动：{exc}") from exc
    if completed.returncode != 0:
        lines = [line.strip() for line in completed.stderr.splitlines() if line.strip()]
        reason = lines[-1] if lines else "未知错误"
        raise AudioError(f"音频处理失败：{reason}")
    return completed


def probe_audio(path):
    """用 ffmpeg 读时长与编码信息（环境里通常只有 ffmpeg，没有 ffprobe）。"""
    target = Path(path)
    if not target.is_file() or target.stat().st_size == 0:
        raise AudioError("音频文件不存在或为空")

    completed = _run(
        [
            "ffmpeg", "-hide_banner", "-nostats",
            "-i", str(target), "-t", "0.1", "-f", "null", "-",
        ]
    )
    text = completed.stderr or ""
    audio_line = next((line for line in text.splitlines() if "Audio:" in line), "")
    if not audio_line:
        raise AudioError("音频文件无法识别：里面没有音频轨道")

    codec_match = re.search(r"Audio:\s*([A-Za-z0-9_]+)", audio_line)
    rate_match = re.search(r"(\d+)\s*Hz", audio_line)

    duration_line = next((line for line in text.splitlines() if "Duration:" in line), "")
    duration_match = re.search(r"Duration:\s*(\d+):(\d+):(\d+\.?\d*)", duration_line)
    duration = 0.0
    if duration_match:
        hours, minutes, seconds = duration_match.groups()
        duration = round(int(hours) * 3600 + int(minutes) * 60 + float(seconds), 3)

    return {
        "codec": codec_match.group(1) if codec_match else "",
        "sampleRate": int(rate_match.group(1)) if rate_match else 0,
        "durationSec": duration,
        "size": target.stat().st_size,
    }


def normalize_bitrate(value, max_kbps=320):
    """把 128k / 128 这类写法规范化，并压到配置上限内。"""
    text = str(value or "128k").strip().lower()
    digits = "".join(ch for ch in text if ch.isdigit())
    if not digits:
        raise AudioError(f"音频码率配置无效：{value}")
    kbps = int(digits)
    if kbps <= 0:
        raise AudioError(f"音频码率必须大于 0：{value}")
    if kbps > max_kbps:
        kbps = max_kbps
    return f"{kbps}k"


def transcode_to_m4a(source, destination, bitrate="128k", max_kbps=320):
    """把任意 ffmpeg 能读的音频转成 M4A/AAC，返回探测结果。"""
    src = Path(source)
    dst = Path(destination)
    if not src.is_file() or src.stat().st_size == 0:
        raise AudioError("上传的音频为空或不存在")

    rate = normalize_bitrate(bitrate, max_kbps)
    dst.parent.mkdir(parents=True, exist_ok=True)
    _run(
        [
            "ffmpeg", "-y", "-loglevel", "error",
            "-i", str(src),
            "-vn", "-c:a", "aac", "-b:a", rate, "-ar", "44100",
            "-movflags", "+faststart",
            str(dst),
        ]
    )
    if not dst.is_file() or dst.stat().st_size == 0:
        raise AudioError("转码结果为空，请检查源文件是否损坏")

    info = probe_audio(dst)
    if info["codec"] != "aac":
        raise AudioError(f"转码结果不是 AAC，而是 {info['codec']}")
    if info["sampleRate"] != 44100:
        raise AudioError(f"转码采样率不对：{info['sampleRate']}")
    info["size"] = dst.stat().st_size
    info["bitrate"] = rate
    return info
