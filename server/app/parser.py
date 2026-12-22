"""后台的 MusicXML / MIDI 解析器：只抽元数据与统计，不生成时间轴文件。

App 端已经有一份 Kotlin 解析器；后台这份只负责告诉管理员
"这个文件能不能用、大概多长、有没有指法和踏板"。
"""

import xml.etree.ElementTree as ET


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

    parts = [list(part.findall("measure")) for part in root.findall("part")]
    if not parts or any(not part for part in parts):
        raise ScoreParseError("谱面缺少声部或小节")
    if root.find(".//repeat") is not None or root.find(".//ending") is not None:
        raise ScoreParseError("暂不支持反复记号，请先展开反复段落")
    if any(
        any(key in sound.attrib for key in ("dacapo", "dalsegno", "tocoda", "fine")) for sound in root.iter("sound")
    ):
        raise ScoreParseError("暂不支持 D.C./D.S./Coda，请先展开跳转段落")
    divisions = [1.0] * len(parts)
    note_count = 0
    pitch_low, pitch_high = None, None
    has_fingering = root.find(".//fingering") is not None
    has_pedal = root.find(".//pedal") is not None
    position = 0.0
    tempo_changes = {0.0: 120.0}
    for index in range(max(map(len, parts))):
        measure_end = position
        for part_index, part in enumerate(parts):
            if index >= len(part):
                continue
            cursor = position
            last_start = position
            for child in part[index]:
                if child.tag == "attributes":
                    div = _text(child, "divisions")
                    if div:
                        divisions[part_index] = max(1.0, float(div))
                elif child.tag == "direction":
                    sound = child.find("sound")
                    if sound is not None and sound.get("tempo"):
                        value = float(sound.get("tempo"))
                        if not 0 < value < 1000:
                            raise ScoreParseError("谱面速度无效")
                        offset = float(_text(child, "offset", "0")) / divisions[part_index]
                        tempo_changes[max(position, cursor + offset)] = value
                elif child.tag in {"backup", "forward"}:
                    duration = float(_text(child, "duration", "0")) / divisions[part_index]
                    cursor += duration * (-1 if child.tag == "backup" else 1)
                    measure_end = max(measure_end, cursor)
                elif child.tag == "note":
                    duration = float(_text(child, "duration", "0")) / divisions[part_index]
                    start = last_start if child.find("chord") is not None else cursor
                    if child.find("chord") is None:
                        last_start = start
                        cursor += duration
                    measure_end = max(measure_end, cursor, start + duration)
                    if child.find("rest") is not None:
                        continue
                    pitch = child.find("pitch")
                    if pitch is None:
                        continue
                    step, octave = _text(pitch, "step"), _text(pitch, "octave")
                    if not step or not octave:
                        raise ScoreParseError("谱面音符缺少音高")
                    midi = _midi_of(step, _text(pitch, "alter", "0"), octave)
                    if not 0 <= midi <= 127:
                        raise ScoreParseError("谱面音高超出 MIDI 范围")
                    pitch_low = midi if pitch_low is None else min(pitch_low, midi)
                    pitch_high = midi if pitch_high is None else max(pitch_high, midi)
                    note_count += 1
        position = measure_end
    if note_count == 0:
        raise ScoreParseError("谱面里没有可演奏的音符，请检查是否选错了文件")
    duration_sec, previous, tempo = 0.0, 0.0, 120.0
    for quarter, bpm in sorted(tempo_changes.items()):
        if quarter > position:
            break
        duration_sec += (quarter - previous) * 60 / tempo
        previous, tempo = quarter, bpm
    duration_sec = round(duration_sec + (position - previous) * 60 / tempo, 3)
    tempo = tempo_changes[0.0]

    return {
        "title": title,
        "composer": composer or "未知作曲家",
        "bpm": round(tempo),
        "notes": note_count,
        "measures": max(map(len, parts)),
        "duration_sec": duration_sec,
        "pitch_low": pitch_low if pitch_low is not None else 21,
        "pitch_high": pitch_high if pitch_high is not None else 108,
        "has_fingering": has_fingering,
        "has_pedal": has_pedal,
    }


def inspect_midi(data: bytes, fallback_title="未命名曲目"):
    """Use mido's merged tempo map and note-off/end-of-track duration."""
    import io

    import mido

    try:
        midi = mido.MidiFile(file=io.BytesIO(data))
        if midi.type == 2 or midi.ticks_per_beat <= 0:
            raise ScoreParseError("暂不支持 MIDI Type 2 或 SMPTE 时间码")
        messages = list(midi)
    except (OSError, EOFError, ValueError, KeyError, IndexError) as exc:
        raise ScoreParseError(f"MIDI 文件无效：{exc}") from exc
    notes = [msg.note for msg in messages if msg.type == "note_on" and msg.velocity > 0]
    if not notes:
        raise ScoreParseError("MIDI 里没有可演奏的音符，请检查是否选错了文件")
    tempo = next((msg.tempo for msg in messages if msg.type == "set_tempo"), 500000)
    title = next((msg.name for msg in messages if msg.type == "track_name" and msg.name.strip()), fallback_title)
    return {
        "title": title,
        "composer": "未知作曲家",
        "bpm": round(60_000_000 / tempo),
        "notes": len(notes),
        "measures": 0,
        "duration_sec": round(sum(msg.time for msg in messages), 3),
        "pitch_low": min(notes),
        "pitch_high": max(notes),
        "has_fingering": False,
        "has_pedal": False,
    }
