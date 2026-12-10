"""后台的 MusicXML 解析器：只抽元数据与统计，不生成时间轴文件。

App 端已经有一份 Kotlin 解析器；后台这份只负责告诉管理员
"这个文件能不能用、大概多长、有没有指法和踏板"。
"""

import xml.etree.ElementTree as ET
from pathlib import Path


class ScoreParseError(Exception):
    """解析失败，消息直接展示给管理员。"""


def _midi_of(step, alter, octave):
    base = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}
    return (int(octave) + 1) * 12 + base.get(step, 0) + int(alter)


def _text(node, tag, default=None):
    child = node.find(tag)
    if child is None or child.text is None:
        return default
    return child.text.strip()


def inspect_xml(xml_text, fallback_title="未命名曲目"):
    """解析 MusicXML 文本，返回曲目元数据 dict。失败抛 ScoreParseError。"""
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as e:
        raise ScoreParseError(f"谱面损坏：XML 无法解析（{e}）") from e

    if root.tag != "score-partwise":
        raise ScoreParseError(f"谱面格式不支持：只支持 score-partwise（当前 {root.tag}）")

    measures = list(root.iter("measure"))
    if not measures:
        raise ScoreParseError("谱面缺少小节，可能是空文件或已损坏")

    title = _text(root.find("work"), "work-title") if root.find("work") is not None else None
    if not title:
        title = _text(root, "movement-title")
    if not title:
        title = fallback_title

    composer = None
    for creator in root.iter("creator"):
        if creator.get("type") == "composer" and creator.text:
            composer = creator.text.strip()
            break

    divisions = 1
    tempo = 120.0
    note_count = 0
    has_fingering = False
    has_pedal = False
    pitch_low = None
    pitch_high = None
    total_half = 0
    last_half = 0

    for measure in measures:
        attrs = measure.find("attributes")
        if attrs is not None:
            div = _text(attrs, "divisions")
            if div:
                divisions = max(1, int(float(div)))

        for child in measure:
            if child.tag == "direction":
                sound = child.find("sound")
                if sound is not None and sound.get("tempo"):
                    tempo = float(sound.get("tempo"))
                if child.find(".//pedal") is not None:
                    has_pedal = True
                continue

            if child.tag != "note":
                continue

            duration_node = child.find("duration")
            if child.find("chord") is None and duration_node is not None:
                last_half += int(float(duration_node.text))
                total_half = max(total_half, last_half)

            if child.find("rest") is not None:
                continue
            pitch = child.find("pitch")
            if pitch is None:
                continue

            step = _text(pitch, "step")
            octave = _text(pitch, "octave")
            if not step or not octave:
                continue
            alter = _text(pitch, "alter") or "0"
            midi = _midi_of(step, alter, octave)
            pitch_low = midi if pitch_low is None else min(pitch_low, midi)
            pitch_high = midi if pitch_high is None else max(pitch_high, midi)
            note_count += 1

            fingering = child.find("./notations/technical/fingering")
            if fingering is not None and fingering.text:
                has_fingering = True

    if note_count == 0:
        raise ScoreParseError("谱面里没有可演奏的音符，请检查是否选错了文件")

    duration_sec = round(total_half / divisions * 60.0 / tempo, 3)

    return {
        "title": title,
        "composer": composer or "未知作曲家",
        "bpm": round(tempo),
        "notes": note_count,
        "measures": len(measures),
        "duration_sec": duration_sec,
        "pitch_low": pitch_low if pitch_low is not None else 21,
        "pitch_high": pitch_high if pitch_high is not None else 108,
        "has_fingering": has_fingering,
        "has_pedal": has_pedal,
    }
