"""后台预览数据：把 MusicXML 摊平成时间轴，供五线谱/下落预览使用。

只产出 JSON 友好的 dict；App 端仍从包内读谱面，不依赖这里的输出。
"""

import xml.etree.ElementTree as ET

from app.parser import ScoreParseError

STEP_SEMITONE = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def _text(node, tag, default=None):
    child = node.find(tag)
    if child is None or child.text is None:
        return default
    return child.text.strip()


def build_timeline(xml_text):
    """解析成 {bpm, durationSec, measures, notes}。"""
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as exc:
        raise ScoreParseError(f"谱面损坏：XML 无法解析（{exc}）") from exc

    if root.tag != "score-partwise":
        raise ScoreParseError(f"谱面格式不支持：只支持 score-partwise（当前 {root.tag}）")

    measure_nodes = list(root.iter("measure"))
    if not measure_nodes:
        raise ScoreParseError("谱面缺少小节，可能是空文件或已损坏")

    divisions = 1.0
    tempo = 120.0
    cursor = 0.0
    max_pos = 0.0
    raw_notes = []
    measures = []

    for index, measure in enumerate(measure_nodes, start=1):
        start = cursor
        beats = 4
        for child in measure:
            tag = child.tag
            if tag == "attributes":
                div = _text(child, "divisions")
                if div:
                    divisions = max(1.0, float(div))
                time_node = child.find("time")
                if time_node is not None:
                    b = _text(time_node, "beats")
                    if b:
                        beats = int(float(b))
                continue
            if tag == "direction":
                sound = child.find("sound")
                if sound is not None and sound.get("tempo"):
                    tempo = float(sound.get("tempo"))
                continue
            if tag == "backup":
                duration = _text(child, "duration")
                if duration:
                    cursor -= float(duration)
                continue
            if tag == "forward":
                duration = _text(child, "duration")
                if duration:
                    cursor += float(duration)
                    max_pos = max(max_pos, cursor)
                continue
            if tag != "note":
                continue

            duration_text = _text(child, "duration") or "0"
            duration = float(duration_text)
            is_chord = child.find("chord") is not None
            note_start = cursor - duration if is_chord else cursor
            if not is_chord:
                cursor += duration
                max_pos = max(max_pos, cursor)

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
            midi = (int(octave) + 1) * 12 + STEP_SEMITONE.get(step, 0) + int(float(alter))
            staff = _text(child, "staff") or "1"
            fingering_node = child.find("./notations/technical/fingering")
            fingering = None
            if fingering_node is not None and fingering_node.text:
                fingering = fingering_node.text.strip()

            raw_notes.append(
                {
                    "start_div": note_start,
                    "dur_div": duration,
                    "div_base": divisions,
                    "midi": midi,
                    "hand": "left" if staff == "2" else "right",
                    "fingering": fingering,
                    "measure": index,
                }
            )
        measures.append(
            {
                "index": index,
                "start_div": start,
                "dur_div": cursor - start,
                "div_base": divisions,
                "beats": beats,
            }
        )

    def to_sec(div, base):
        return round(div / base * 60.0 / tempo, 4)

    notes = [
        {
            "startSec": to_sec(item["start_div"], item["div_base"]),
            "durSec": to_sec(item["dur_div"], item["div_base"]),
            "midi": item["midi"],
            "hand": item["hand"],
            "fingering": item["fingering"],
            "measure": item["measure"],
        }
        for item in raw_notes
    ]
    out_measures = [
        {
            "index": item["index"],
            "startSec": to_sec(item["start_div"], item["div_base"]),
            "durSec": to_sec(item["dur_div"], item["div_base"]),
            "beats": item["beats"],
        }
        for item in measures
    ]
    return {
        "bpm": round(tempo),
        "durationSec": to_sec(max_pos, divisions),
        "measures": out_measures,
        "notes": notes,
    }
