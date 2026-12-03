#!/usr/bin/env python3
"""
切片 1 夹具包生成器。

输入：tools/fixture/ode-to-joy.musicxml
输出：一份符合需求文档第 7 章的 full 曲库包
      - library_full_v100.zip
      - android/app/src/main/assets/library/（解包后的内容）

它做四件事：
1. 解析 MusicXML，算出每个音的开始时间、时长、左右手
2. 用正弦波合成示范音频 / 伴奏 / 节拍器，再用 ffmpeg 转 m4a
3. 画一张封面，转 webp
4. 写 catalog.json 与 pack.json（含每个文件的 sha256），打包

跑法：python3 tools/build_fixture_pack.py
"""

import hashlib
import json
import math
import os
import shutil
import struct
import subprocess
import sys
import wave
import xml.etree.ElementTree as ET
import zipfile
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MUSICXML = os.path.join(ROOT, "tools", "fixture", "ode-to-joy.musicxml")
BUILD = os.path.join(ROOT, "build", "fixture")
OUT_ZIP = os.path.join(BUILD, "library_full_v100.zip")
ASSETS = os.path.join(ROOT, "android", "app", "src", "main", "assets", "library")

SCORE_ID = "ode-to-joy"
LIBRARY_ID = "gang-piano-library"
VERSION_CODE = 100
VERSION_NAME = "1.0.0"

SAMPLE_RATE = 44100

# 音名到半音，用来算 MIDI 编号
STEP_SEMITONE = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def midi_of(step, alter, octave):
    return (int(octave) + 1) * 12 + STEP_SEMITONE[step] + int(alter)


def hz_of(midi):
    return 440.0 * (2.0 ** ((midi - 69) / 12.0))


# ---------------------------------------------------------------- 解析谱面

def parse_score(path):
    """
    把 MusicXML 摊平成一条时间轴。
    返回 dict：divisions、tempo、measures（每小节的起始秒与时长）、notes。
    notes 里每项：start_sec、dur_sec、midi、hand、fingering、bar
    """
    tree = ET.parse(path)
    root = tree.getroot()

    divisions = 1
    tempo = 120
    notes = []
    measures = []

    # 全局时间轴，单位是 divisions，跨小节连续累加
    now = 0          # 当前写入位置
    max_pos = 0      # 本小节最远写到的位置
    bar_index = 0

    for measure in root.iter("measure"):
        bar_index += 1
        bar_start = now

        for child in measure:
            tag = child.tag

            if tag == "attributes":
                div = child.find("divisions")
                if div is not None:
                    divisions = int(div.text)
                continue

            if tag == "direction":
                sound = child.find("sound")
                if sound is not None and sound.get("tempo"):
                    tempo = float(sound.get("tempo"))
                continue

            if tag == "backup":
                now -= int(child.find("duration").text)
                continue

            if tag == "forward":
                now += int(child.find("duration").text)
                max_pos = max(max_pos, now)
                continue

            if tag != "note":
                continue

            dur = int(child.find("duration").text) if child.find("duration") is not None else 0
            is_chord = child.find("chord") is not None
            is_rest = child.find("rest") is not None

            # 和弦音与上一个音同起点，不推进时间轴
            if is_chord:
                start = now - dur
            else:
                start = now

            if not is_chord:
                now += dur
                max_pos = max(max_pos, now)

            if is_rest:
                continue

            pitch = child.find("pitch")
            if pitch is None:
                continue
            alter = pitch.find("alter")
            midi = midi_of(
                pitch.find("step").text,
                alter.text if alter is not None else 0,
                pitch.find("octave").text,
            )

            staff = child.find("staff")
            staff_no = int(staff.text) if staff is not None else 1

            fingering = None
            f = child.find("./notations/technical/fingering")
            if f is not None and f.text:
                fingering = int(f.text)

            notes.append({
                "start_div": start,
                "dur_div": dur,
                "midi": midi,
                "staff": staff_no,
                "fingering": fingering,
                "bar": bar_index,
                "div_at": divisions,
            })

        beats = 4
        for attr in measure.iter("time"):
            b = attr.find("beats")
            if b is not None:
                beats = int(b.text)

        measures.append({
            "index": bar_index,
            "start_div": bar_start,
            "dur_div": now - bar_start,
            "beats": beats,
        })
        max_pos = max(max_pos, now)

    # 统一换算成秒：先按每小节自己的 divisions 还原拍数
    def div_to_sec(div, div_base):
        quarter_ms = 60000.0 / tempo
        return div / div_base * quarter_ms / 1000.0

    out_notes = []
    for n in notes:
        base = n["div_at"]
        start_sec = div_to_sec(n["start_div"], base)
        dur_sec = div_to_sec(n["dur_div"], base)
        out_notes.append({
            "startSec": round(start_sec, 4),
            "durSec": round(dur_sec, 4),
            "midi": n["midi"],
            "hand": "left" if n["staff"] == 2 else "right",
            "fingering": n["fingering"],
            "bar": n["bar"],
        })

    out_measures = []
    for m in measures:
        out_measures.append({
            "index": m["index"],
            "startSec": round(div_to_sec(m["start_div"], divisions), 4),
            "durSec": round(div_to_sec(m["dur_div"], divisions), 4),
            "beats": m["beats"],
        })

    return {
        "divisions": divisions,
        "tempo": tempo,
        "notes": out_notes,
        "measures": out_measures,
        "durationSec": round(max((n["startSec"] + n["durSec"]) for n in out_notes), 4),
    }


# ---------------------------------------------------------------- 合成音频

def write_wav(path, samples):
    with wave.open(path, "wb") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(SAMPLE_RATE)
        frames = bytearray()
        for s in samples:
            v = int(max(-1.0, min(1.0, s)) * 32000)
            frames += struct.pack("<h", v)
        f.writeframes(bytes(frames))


def synth_score(score, only_hand=None, gain=0.45):
    """把音符渲染成正弦波叠加的信号，带简单起落包络。"""
    total = score["durationSec"] + 1.0
    buf = [0.0] * int(total * SAMPLE_RATE)

    for n in score["notes"]:
        if only_hand is not None and n["hand"] != only_hand:
            continue
        start = int(n["startSec"] * SAMPLE_RATE)
        length = int(n["durSec"] * SAMPLE_RATE)
        f0 = hz_of(n["midi"])
        # 左手压低一点音量，听起来更像伴奏
        amp = gain * (0.55 if n["hand"] == "left" else 1.0)

        for i in range(length):
            pos = start + i
            if pos >= len(buf):
                break
            t = i / SAMPLE_RATE
            # 包络：5ms 上升，结尾 40ms 衰减，避免爆音
            attack = 0.005
            release = 0.04
            env = 1.0
            if t < attack:
                env = t / attack
            left = (length - i) / SAMPLE_RATE
            if left < release:
                env *= left / release
            # 基频 + 二次、三次谐波，让音色不那么单薄
            v = (
                math.sin(2 * math.pi * f0 * t)
                + 0.32 * math.sin(2 * math.pi * f0 * 2 * t)
                + 0.14 * math.sin(2 * math.pi * f0 * 3 * t)
            )
            buf[pos] += amp * env * v

    return buf


def synth_metronome(score):
    """按拍打点，每小节第一拍高一点。"""
    total = score["durationSec"] + 1.0
    buf = [0.0] * int(total * SAMPLE_RATE)
    beat_sec = 60.0 / score["tempo"]

    for m in score["measures"]:
        for b in range(m["beats"]):
            t0 = m["startSec"] + b * beat_sec
            freq = 1600.0 if b == 0 else 1000.0
            start = int(t0 * SAMPLE_RATE)
            length = int(0.05 * SAMPLE_RATE)
            for i in range(length):
                pos = start + i
                if pos >= len(buf):
                    break
                t = i / SAMPLE_RATE
                env = math.exp(-t * 60.0)
                buf[pos] += 0.5 * env * math.sin(2 * math.pi * freq * t)

    return buf


def to_m4a(wav_path, m4a_path):
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", wav_path,
         "-c:a", "aac", "-b:a", "128k", "-ar", "44100", m4a_path],
        check=True,
    )
    os.remove(wav_path)


# ---------------------------------------------------------------- 封面

def write_cover_png(path, w=600, h=600):
    """画一张竖条渐变封面，纯标准库，不依赖 Pillow。"""
    rows = []
    for y in range(h):
        row = bytearray(b"\x00")  # 每行开头的 filter byte
        for x in range(w):
            # 斜向渐变 + 琴键状竖条纹
            t = (x / w) * 0.6 + (y / h) * 0.4
            r = int(24 + 40 * t)
            g = int(38 + 60 * t)
            b = int(66 + 90 * t)
            if (x // 60) % 2 == 0 and y > h * 0.62:
                r, g, b = 236, 240, 248
            row += bytes((r, g, b))
        rows.append(bytes(row))
    raw = b"".join(rows)

    def chunk(tag, data):
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 6))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def png_to_webp(png_path, webp_path):
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", png_path,
         "-c:v", "libwebp", "-quality", "82", webp_path],
        check=True,
    )
    os.remove(png_path)


def fake_midi(path, score):
    """写一个最小可用的 MIDI 文件（单轨，只放音符），格式 0。"""
    def vlq(n):
        out = [n & 0x7F]
        n >>= 7
        while n:
            out.insert(0, (n & 0x7F) | 0x80)
            n >>= 7
        return bytes(out)

    ticks_per_quarter = 480
    events = []
    for n in score["notes"]:
        on = int(n["startSec"] / (60.0 / score["tempo"]) * ticks_per_quarter)
        off = int((n["startSec"] + n["durSec"]) / (60.0 / score["tempo"]) * ticks_per_quarter)
        ch = 1 if n["hand"] == "left" else 0
        events.append((on, 0, bytes([0x90 | ch, n["midi"], 80])))
        events.append((off, 1, bytes([0x80 | ch, n["midi"], 0])))
    events.sort(key=lambda e: (e[0], e[1]))

    track = b""
    last = 0
    for tick, _, data in events:
        track += vlq(tick - last) + data
        last = tick
    track += vlq(0) + b"\xFF\x2F\x00"

    header = b"MThd" + struct.pack(">IHHH", 6, 0, 1, ticks_per_quarter)
    track_chunk = b"MTrk" + struct.pack(">I", len(track)) + track
    with open(path, "wb") as f:
        f.write(header + track_chunk)


# ---------------------------------------------------------------- 打包

def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(65536), b""):
            h.update(block)
    return h.hexdigest()


def build():
    if shutil.which("ffmpeg") is None:
        sys.exit("缺少 ffmpeg，先 brew install ffmpeg")

    if os.path.isdir(BUILD):
        shutil.rmtree(BUILD)
    pkg = os.path.join(BUILD, "pkg")
    os.makedirs(pkg)

    print("== 解析谱面 ==")
    score = parse_score(MUSICXML)
    print("   音符 %d 个，小节 %d 个，时长 %.2fs，tempo %s"
          % (len(score["notes"]), len(score["measures"]), score["durationSec"], score["tempo"]))

    # 目录骨架
    for d in ["scores", "covers", "midi", "audio/" + SCORE_ID]:
        os.makedirs(os.path.join(pkg, d), exist_ok=True)

    shutil.copy(MUSICXML, os.path.join(pkg, "scores", SCORE_ID + ".musicxml"))

    print("== 合成音频 ==")
    demo = synth_score(score, only_hand=None)
    write_wav(os.path.join(BUILD, "demo.wav"), demo)
    to_m4a(os.path.join(BUILD, "demo.wav"),
           os.path.join(pkg, "audio", SCORE_ID, "demo.m4a"))

    acc = synth_score(score, only_hand="left", gain=0.6)
    write_wav(os.path.join(BUILD, "acc.wav"), acc)
    to_m4a(os.path.join(BUILD, "acc.wav"),
           os.path.join(pkg, "audio", SCORE_ID, "accompaniment.m4a"))

    metro = synth_metronome(score)
    write_wav(os.path.join(BUILD, "metro.wav"), metro)
    to_m4a(os.path.join(BUILD, "metro.wav"),
           os.path.join(pkg, "audio", SCORE_ID, "metronome.m4a"))

    print("== 封面与 MIDI ==")
    write_cover_png(os.path.join(BUILD, "cover.png"))
    png_to_webp(os.path.join(BUILD, "cover.png"),
                os.path.join(pkg, "covers", SCORE_ID + ".webp"))
    fake_midi(os.path.join(pkg, "midi", SCORE_ID + ".mid"), score)

    # 音域
    midis = [n["midi"] for n in score["notes"]]
    low, high = min(midis), max(midis)

    print("== 写 catalog 与 pack ==")
    catalog = {
        "schemaVersion": 1,
        "libraryId": LIBRARY_ID,
        "versionCode": VERSION_CODE,
        "scores": [
            {
                "id": SCORE_ID,
                "title": "欢乐颂",
                "composer": "Ludwig van Beethoven",
                "arranger": "Slice1 Fixture",
                "difficulty": "beginner",
                "keySignature": "C major",
                "timeSignature": "4/4",
                "bpm": int(score["tempo"]),
                "durationSec": int(round(score["durationSec"])),
                "pitchRange": {"low": low, "high": high},
                "tags": ["古典", "双手", "入门"],
                "coverPath": "covers/%s.webp" % SCORE_ID,
                "scorePath": "scores/%s.musicxml" % SCORE_ID,
                "midiPath": "midi/%s.mid" % SCORE_ID,
                "audio": {
                    "demo": "audio/%s/demo.m4a" % SCORE_ID,
                    "accompaniment": "audio/%s/accompaniment.m4a" % SCORE_ID,
                    "metronome": "audio/%s/metronome.m4a" % SCORE_ID,
                    "defaultTrack": "demo",
                    "offsetMs": 0,
                    "bpm": int(score["tempo"]),
                },
                "hands": {
                    "left": [n["midi"] for n in score["notes"] if n["hand"] == "left"],
                    "right": [n["midi"] for n in score["notes"] if n["hand"] == "right"],
                    "hasSeparateTracks": True,
                },
                "hasFingering": any(n["fingering"] is not None for n in score["notes"]),
                "hasPedal": True,
                "copyright": "Public Domain",
                "sortWeight": 100,
                "createdAt": "2026-12-03T00:00:00Z",
                "updatedAt": "2026-12-03T00:00:00Z",
            }
        ],
    }
    catalog_path = os.path.join(pkg, "catalog.json")
    with open(catalog_path, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=2)

    files = []
    total = 0
    for dirpath, _, filenames in os.walk(pkg):
        for name in sorted(filenames):
            full = os.path.join(dirpath, name)
            rel = os.path.relpath(full, pkg).replace(os.sep, "/")
            size = os.path.getsize(full)
            total += size
            files.append({
                "path": rel,
                "sha256": sha256_of(full),
                "size": size,
                "kind": rel.split("/")[0],
            })

    pack = {
        "schemaVersion": 1,
        "libraryId": LIBRARY_ID,
        "type": "full",
        "versionCode": VERSION_CODE,
        "versionName": VERSION_NAME,
        "minAppVersionCode": 1,
        "createdAt": "2026-12-03T00:00:00Z",
        "totalSize": total,
        "fileCount": len(files),
        "catalogPath": "catalog.json",
        "files": files,
        "notes": "切片 1 夹具包：单曲《欢乐颂》",
    }
    with open(os.path.join(pkg, "pack.json"), "w", encoding="utf-8") as f:
        json.dump(pack, f, ensure_ascii=False, indent=2)

    with zipfile.ZipFile(OUT_ZIP, "w", zipfile.ZIP_DEFLATED) as z:
        for item in files:
            z.write(os.path.join(pkg, item["path"]), item["path"])
        z.write(os.path.join(pkg, "pack.json"), "pack.json")

    # 同步进 App assets
    if os.path.isdir(ASSETS):
        shutil.rmtree(ASSETS)
    shutil.copytree(pkg, ASSETS)

    print("== 完成 ==")
    print("   包：%s（%d 个文件，%.1f KB）" % (OUT_ZIP, len(files) + 1, total / 1024.0))
    print("   assets：%s" % ASSETS)


if __name__ == "__main__":
    build()
