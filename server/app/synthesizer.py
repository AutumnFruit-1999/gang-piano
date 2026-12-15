"""MusicXML → MIDI → FluidSynth + SF2 → 音频文件。

流水线：
1. 解析 MusicXML 获取音符时间轴（复用 preview.build_timeline）
2. 用 mido 生成标准 MIDI 文件
3. 调用 fluidsynth CLI 配合 SF2 音色渲染为 WAV
4. 调用 ffmpeg 转码为 M4A（AAC）
"""

import shutil
import subprocess
import tempfile
from pathlib import Path

import mido

from app.preview import build_timeline


class SynthError(Exception):
    pass


def xml_to_midi(xml_text: str) -> bytes:
    """MusicXML → MIDI bytes。"""
    tl = build_timeline(xml_text)
    bpm = tl["bpm"]
    notes = tl["notes"]

    if not notes:
        raise SynthError("曲谱中没有音符")

    mid = mido.MidiFile(type=0, ticks_per_beat=480)
    track = mido.MidiTrack()
    mid.tracks.append(track)

    track.append(mido.MetaMessage("set_tempo", tempo=mido.bpm2tempo(bpm)))
    track.append(mido.Message("program_change", program=0, channel=0))

    events: list[tuple[float, str, int, int]] = []
    for n in notes:
        start_sec = n["startSec"]
        end_sec = start_sec + n["durSec"]
        midi = n["midi"]
        velocity = 80
        events.append((start_sec, "on", midi, velocity))
        events.append((end_sec, "off", midi, 0))

    events.sort(key=lambda e: (e[0], 0 if e[1] == "off" else 1))

    ticks_per_sec = 480 * bpm / 60.0
    last_tick = 0
    for sec, kind, midi_note, vel in events:
        abs_tick = int(round(sec * ticks_per_sec))
        delta = max(0, abs_tick - last_tick)
        if kind == "on":
            track.append(mido.Message("note_on", note=midi_note, velocity=vel, time=delta, channel=0))
        else:
            track.append(mido.Message("note_off", note=midi_note, velocity=0, time=delta, channel=0))
        last_tick = abs_tick

    track.append(mido.MetaMessage("end_of_track", time=int(ticks_per_sec)))

    with tempfile.NamedTemporaryFile(suffix=".mid", delete=False) as f:
        mid.save(f.name)
        return Path(f.name).read_bytes()


def _find_fluidsynth() -> str:
    path = shutil.which("fluidsynth")
    if not path:
        raise SynthError("fluidsynth 未安装，请运行 brew install fluid-synth")
    return path


def _find_ffmpeg() -> str:
    path = shutil.which("ffmpeg")
    if not path:
        raise SynthError("ffmpeg 未安装")
    return path


def render_midi_to_wav(midi_bytes: bytes, sf2_path: str | Path, wav_path: str | Path) -> Path:
    """MIDI + SF2 → WAV（使用 fluidsynth CLI）。"""
    sf2 = Path(sf2_path)
    if not sf2.is_file():
        raise SynthError(f"SF2 文件不存在：{sf2}")

    fs = _find_fluidsynth()
    wav = Path(wav_path)
    wav.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.NamedTemporaryFile(suffix=".mid", delete=False) as tmp:
        tmp.write(midi_bytes)
        tmp.flush()
        midi_path = tmp.name

    try:
        cmd = [
            fs,
            "-ni",           # no interactive, no MIDI-in
            "-F", str(wav),  # output WAV file (must precede positional args)
            "-r", "44100",   # sample rate
            "-g", "1.0",     # gain
            str(sf2),        # soundfont (positional)
            str(midi_path),  # MIDI input (positional)
        ]
        result = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
        if result.returncode != 0:
            raise SynthError(f"fluidsynth 渲染失败：{result.stderr[:500]}")
        if not wav.is_file() or wav.stat().st_size < 100:
            raise SynthError("fluidsynth 未生成有效 WAV 文件")
        return wav
    finally:
        Path(midi_path).unlink(missing_ok=True)


def wav_to_m4a(wav_path: str | Path, m4a_path: str | Path, bitrate: str = "192k") -> Path:
    """WAV → M4A/AAC（使用 ffmpeg）。"""
    ffmpeg = _find_ffmpeg()
    wav = Path(wav_path)
    m4a = Path(m4a_path)
    m4a.parent.mkdir(parents=True, exist_ok=True)

    cmd = [
        ffmpeg,
        "-y",              # overwrite
        "-i", str(wav),    # input
        "-c:a", "aac",     # AAC codec
        "-b:a", bitrate,   # bitrate
        "-movflags", "+faststart",
        str(m4a),
    ]
    result = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    if result.returncode != 0:
        raise SynthError(f"ffmpeg 转码失败：{result.stderr[:500]}")
    if not m4a.is_file() or m4a.stat().st_size < 100:
        raise SynthError("ffmpeg 未生成有效 M4A 文件")
    return m4a


def synthesize(xml_text: str, sf2_path: str | Path, output_path: str | Path,
               bitrate: str = "192k") -> Path:
    """完整流水线：MusicXML → MIDI → WAV → M4A。"""
    output = Path(output_path)

    with tempfile.TemporaryDirectory(prefix="synth-") as tmp:
        wav = Path(tmp) / "render.wav"
        midi_bytes = xml_to_midi(xml_text)
        render_midi_to_wav(midi_bytes, sf2_path, wav)
        wav_to_m4a(wav, output, bitrate)

    return output
