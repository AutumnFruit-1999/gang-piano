"""MIDI → MusicXML 转换器（Python 移植版）。

将标准 MIDI 文件转为单声部双谱表（piano grand staff）的 MusicXML，
量化到十六分音符网格；C 大调记谱（黑键用升号）；力度、音色、踏板不保留。
"""

import struct
from dataclasses import dataclass
from html import escape
from typing import List, Optional


# ------------------------------------------------------------------ MIDI 解析

class MidiException(Exception):
    pass


@dataclass
class MidiNote:
    midi: int
    start_tick: int
    duration_tick: int
    channel: int
    track: int


@dataclass
class MidiSong:
    ppq: int
    notes: List[MidiNote]
    bpm: float
    beats_per_measure: int
    beat_type: int
    track_name: Optional[str]


class _Reader:
    def __init__(self, data: bytes):
        self.data = data
        self.pos = 0

    @property
    def remaining(self):
        return len(self.data) - self.pos

    def peek(self):
        if self.remaining < 1:
            raise MidiException("MIDI 文件提前结束")
        return self.data[self.pos]

    def skip(self, n):
        if n < 0 or n > self.remaining:
            raise MidiException("MIDI 文件提前结束")
        self.pos += n

    def u8(self):
        if self.remaining < 1:
            raise MidiException("MIDI 文件提前结束")
        v = self.data[self.pos]
        self.pos += 1
        return v

    def bytes(self, n):
        if n < 0 or n > self.remaining:
            raise MidiException("MIDI 文件提前结束")
        out = self.data[self.pos : self.pos + n]
        self.pos += n
        return out

    def ascii(self, n):
        return self.bytes(n).decode("ascii", errors="replace")

    def int16(self):
        return (self.u8() << 8) | self.u8()

    def int32(self):
        return (self.int16() << 16) | self.int16()

    def vlq(self):
        value = 0
        count = 0
        while True:
            b = self.u8()
            value = (value << 7) | (b & 0x7F)
            count += 1
            if b & 0x80 == 0:
                break
            if count > 4:
                raise MidiException("MIDI 变长整数异常")
        return value


_MAX_NOTES = 20_000
_PERCUSSION = 9


def parse_midi(data: bytes) -> MidiSong:
    r = _Reader(data)
    magic = r.ascii(4)
    if magic != "MThd":
        raise MidiException("不是 MIDI 文件（缺少 MThd 头）")

    header_len = r.int32()
    if header_len < 6:
        raise MidiException("MIDI 头部长度异常")
    fmt = r.int16()
    if fmt == 2:
        raise MidiException("不支持 MIDI format 2（多序列）")
    track_count = r.int16()
    division = r.int16()
    if division & 0x8000:
        raise MidiException("不支持 SMPTE 时间格式的 MIDI")
    if division <= 0:
        raise MidiException(f"MIDI 时间分辨率异常：{division}")
    r.skip(header_len - 6)

    notes: List[MidiNote] = []
    bpm = 120.0
    beats = 4
    beat_type = 4
    name = None
    track_index = 0

    while r.remaining >= 8 and track_index < max(track_count, 1):
        chunk_id = r.ascii(4)
        chunk_len = r.int32()
        if chunk_len < 0 or chunk_len > r.remaining:
            raise MidiException("MIDI 轨道长度异常")
        if chunk_id != "MTrk":
            r.skip(chunk_len)
            continue
        end = r.pos + chunk_len
        tick = 0
        running = 0
        open_notes: dict[int, int] = {}
        track_name = None

        while r.pos < end:
            tick += r.vlq()
            if r.pos >= end:
                break
            status = r.peek()
            if status & 0x80:
                r.skip(1)
            else:
                if running == 0:
                    raise MidiException("MIDI 事件缺少状态字节")
                status = running

            if status == 0xFF:
                meta_type = r.u8()
                length = r.vlq()
                if meta_type == 0x51 and length >= 3:
                    us = (r.u8() << 16) | (r.u8() << 8) | r.u8()
                    r.skip(length - 3)
                    if us > 0:
                        bpm = 60_000_000.0 / us
                elif meta_type == 0x58 and length >= 2:
                    b = r.u8()
                    e = r.u8()
                    r.skip(length - 2)
                    if 1 <= b <= 32:
                        beats = b
                    if 0 <= e <= 6:
                        beat_type = 1 << e
                elif meta_type == 0x03:
                    raw = r.bytes(length)
                    track_name = raw.decode("utf-8", errors="replace").strip() or None
                elif meta_type == 0x2F:
                    r.skip(length)
                    break
                else:
                    r.skip(length)
            elif status in (0xF0, 0xF7):
                r.skip(r.vlq())
            elif status & 0xF0 == 0x80:
                running = status
                pitch = r.u8()
                r.u8()
                start = open_notes.pop(pitch, None)
                if start is not None:
                    notes.append(MidiNote(pitch, start, max(1, tick - start), 0, track_index))
            elif status & 0xF0 == 0x90:
                running = status
                pitch = r.u8()
                vel = r.u8()
                channel = status & 0x0F
                if channel == _PERCUSSION:
                    continue
                if vel == 0:
                    start = open_notes.pop(pitch, None)
                    if start is not None:
                        notes.append(MidiNote(pitch, start, max(1, tick - start), 0, track_index))
                else:
                    open_notes[pitch] = tick
            elif status & 0xF0 in (0xA0, 0xB0, 0xE0):
                running = status
                r.skip(2)
            elif status & 0xF0 in (0xC0, 0xD0):
                running = status
                r.skip(1)
            else:
                raise MidiException(f"不认识的 MIDI 事件：0x{status:02X}")

            if len(notes) > _MAX_NOTES:
                raise MidiException(f"MIDI 音符太多（超过 {_MAX_NOTES} 个）")

        for pitch, start in open_notes.items():
            notes.append(MidiNote(pitch, start, max(1, tick - start), 0, track_index))
        if name is None:
            name = track_name
        r.pos = end
        track_index += 1

    notes.sort(key=lambda n: (n.start_tick, n.midi))
    return MidiSong(division, notes, bpm, beats, beat_type, name)


# ------------------------------------------------------------------ 分手

_DEFAULT_THRESHOLD = 60
_SINGLE_HAND_MEDIAN = 55
_CHORD_ONSET_RATIO = 0.25
_SOUNDING_DENSITY = 2.0
_MIN_SIDE_RATIO = 0.15
_MIN_GAP = 3


def _looks_polyphonic(starts, durs):
    from collections import Counter
    by_start = Counter(starts)
    chord_onsets = sum(1 for v in by_start.values() if v >= 2)
    if chord_onsets / max(len(by_start), 1) >= _CHORD_ONSET_RATIO:
        return True
    from_t = min(starts)
    to_t = max(s + max(d, 1) for s, d in zip(starts, durs))
    span = max(to_t - from_t, 1)
    sounding = sum(max(d, 1) for d in durs)
    return sounding / span >= _SOUNDING_DENSITY


def _otsu(pitches):
    counts = [0] * 128
    for p in pitches:
        counts[min(max(p, 0), 127)] += 1
    total = len(pitches)
    sum_all = sum(i * counts[i] for i in range(128))

    weight_below = 0.0
    sum_below = 0.0
    best = -1.0
    best_t = _DEFAULT_THRESHOLD

    for t in range(1, 128):
        weight_below += counts[t - 1]
        if weight_below == 0:
            continue
        sum_below += (t - 1) * counts[t - 1]
        weight_above = total - weight_below
        if weight_above == 0:
            break
        mean_below = sum_below / weight_below
        mean_above = (sum_all - sum_below) / weight_above
        between = weight_below * weight_above * (mean_below - mean_above) ** 2
        if between > best:
            best = between
            best_t = t
    return best_t


def _decide_hand(qnotes):
    if not qnotes:
        return ("split", _DEFAULT_THRESHOLD)
    pitches = sorted(n[2] for n in qnotes)
    starts = [n[0] for n in qnotes]
    durs = [n[1] for n in qnotes]

    if not _looks_polyphonic(starts, durs):
        median = pitches[len(pitches) // 2]
        staff = 2 if median < _SINGLE_HAND_MEDIAN else 1
        return ("single", staff)

    threshold = _otsu([n[2] for n in qnotes])
    below = sum(1 for p in pitches if p < threshold)
    if below == 0 or below == len(pitches):
        return ("split", _DEFAULT_THRESHOLD)
    ratio = below / len(pitches)
    if ratio < _MIN_SIDE_RATIO or ratio > 1 - _MIN_SIDE_RATIO:
        return ("split", _DEFAULT_THRESHOLD)
    highest_below = pitches[below - 1]
    lowest_above = pitches[below]
    if lowest_above - highest_below < _MIN_GAP:
        return ("split", _DEFAULT_THRESHOLD)
    return ("split", threshold)


# ------------------------------------------------------------------ 转换

DIVISIONS = 4
STEPS = ["C", "C", "D", "D", "E", "F", "F", "G", "G", "A", "A", "B"]
ALTERS = [0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0]
ALLOWED = [16, 12, 8, 6, 4, 3, 2, 1]


def _type_xml(units):
    return {
        32: "        <type>breve</type>\n",
        24: "        <type>whole</type>\n        <dot/>\n",
        16: "        <type>whole</type>\n",
        12: "        <type>half</type>\n        <dot/>\n",
        8:  "        <type>half</type>\n",
        6:  "        <type>quarter</type>\n        <dot/>\n",
        4:  "        <type>quarter</type>\n",
        3:  "        <type>eighth</type>\n        <dot/>\n",
        2:  "        <type>eighth</type>\n",
    }.get(units, "        <type>16th</type>\n")


def _split_dur(units):
    if units <= 0:
        return [1]
    out = []
    left = units
    while left > 0:
        piece = next((a for a in ALLOWED if a <= left), 1)
        out.append(piece)
        left -= piece
    return out


def _emit_note(xml, midi_pitch, dur, staff, voice, chord, tie_start, tie_stop):
    p = max(12, min(120, midi_pitch))
    octave = p // 12 - 1
    pc = p % 12
    xml.append("      <note>\n")
    if chord:
        xml.append("        <chord/>\n")
    xml.append(f"        <pitch><step>{STEPS[pc]}</step>")
    if ALTERS[pc] != 0:
        xml.append(f"<alter>{ALTERS[pc]}</alter>")
    xml.append(f"<octave>{octave}</octave></pitch>\n")
    xml.append(f"        <duration>{dur}</duration>\n")
    if tie_stop:
        xml.append('        <tie type="stop"/>\n')
    if tie_start:
        xml.append('        <tie type="start"/>\n')
    xml.append(f"        <voice>{voice}</voice>\n")
    xml.append(_type_xml(dur))
    xml.append(f"        <staff>{staff}</staff>\n")
    if tie_start or tie_stop:
        xml.append("        <notations>")
        if tie_stop:
            xml.append('<tied type="stop"/>')
        if tie_start:
            xml.append('<tied type="start"/>')
        xml.append("</notations>\n")
    xml.append("      </note>\n")


def _write_staff(xml, notes, measure, measure_units, staff, voice):
    ms = measure * measure_units
    me = ms + measure_units
    in_measure = sorted(
        [n for n in notes if n["staff"] == staff and ms <= n["start"] < me],
        key=lambda n: (n["start"], n["midi"]),
    )
    if not in_measure:
        xml.append(f"      <note><rest/><duration>{measure_units}</duration>")
        xml.append(f"<voice>{voice}</voice>\n")
        xml.append(_type_xml(measure_units))
        xml.append(f"        <staff>{staff}</staff>\n")
        xml.append("      </note>\n")
        return

    cursor = ms
    idx = 0
    while idx < len(in_measure):
        note = in_measure[idx]
        if note["start"] < cursor:
            idx += 1
            continue
        if note["start"] > cursor:
            xml.append(f"      <forward><duration>{note['start'] - cursor}</duration></forward>\n")
            cursor = note["start"]

        group = []
        nxt = idx
        while nxt < len(in_measure) and in_measure[nxt]["start"] == note["start"]:
            group.append(in_measure[nxt])
            nxt += 1
        idx = nxt

        pieces = _split_dur(group[0]["dur"])
        for pi, piece in enumerate(pieces):
            for order, item in enumerate(group):
                _emit_note(
                    xml,
                    item["midi"], piece, staff, voice,
                    chord=order > 0,
                    tie_start=pi < len(pieces) - 1 or item["tie_to"],
                    tie_stop=pi > 0 or item["tie_from"],
                )
            cursor += piece

    if cursor < me:
        xml.append(f"      <forward><duration>{me - cursor}</duration></forward>\n")


def convert(data: bytes, title: str = "未命名曲目") -> str:
    """将 MIDI 二进制数据转为 MusicXML 字符串。"""
    song = parse_midi(data)
    if not song.notes:
        raise MidiException("MIDI 里没有可演奏的音符")

    ppq = song.ppq
    if ppq <= 0:
        raise MidiException("MIDI 时间分辨率异常")

    b = max(1, min(32, song.beats_per_measure))
    bt = max(1, min(16, song.beat_type))
    measure_units = (b * DIVISIONS * 4) // bt
    if measure_units <= 0:
        raise MidiException(f"MIDI 拍号异常：{b}/{bt}")

    qnotes = [
        (
            max(0, round(n.start_tick * DIVISIONS / ppq)),
            max(1, round(n.duration_tick * DIVISIONS / ppq)),
            n.midi,
        )
        for n in song.notes
    ]

    hand_kind, hand_val = _decide_hand(qnotes)

    def staff_of(midi):
        if hand_kind == "split":
            return 2 if midi < hand_val else 1
        return hand_val

    quantized = []
    for start, dur, midi in qnotes:
        staff = staff_of(midi)
        s = start
        remaining = dur
        first = True
        while remaining > 0:
            m_start = (s // measure_units) * measure_units
            m_end = m_start + measure_units
            piece = min(remaining, m_end - s)
            quantized.append({
                "start": s, "dur": piece, "midi": midi, "staff": staff,
                "tie_from": not first, "tie_to": remaining > piece,
            })
            s += piece
            remaining -= piece
            first = False

    max_end = max((n["start"] + n["dur"] for n in quantized), default=measure_units)
    measure_count = max(1, (max_end + measure_units - 1) // measure_units)

    bpm_text = str(max(20, min(300, round(song.bpm))))
    t = escape(title)

    xml = []
    xml.append('<?xml version="1.0" encoding="UTF-8"?>\n')
    xml.append('<score-partwise version="3.1">\n')
    xml.append(f"  <work><work-title>{t}</work-title></work>\n")
    xml.append("  <identification><encoding><software>gang-piano MIDI import</software>")
    xml.append("</encoding></identification>\n")
    xml.append('  <part-list><score-part id="P1"><part-name>Piano</part-name>')
    xml.append("</score-part></part-list>\n")
    xml.append('  <part id="P1">\n')

    for m in range(measure_count):
        xml.append(f'    <measure number="{m + 1}">\n')
        if m == 0:
            xml.append("      <attributes>\n")
            xml.append(f"        <divisions>{DIVISIONS}</divisions>\n")
            xml.append("        <key><fifths>0</fifths></key>\n")
            xml.append(f"        <time><beats>{b}</beats><beat-type>{bt}</beat-type></time>\n")
            xml.append("        <staves>2</staves>\n")
            xml.append('        <clef number="1"><sign>G</sign><line>2</line></clef>\n')
            xml.append('        <clef number="2"><sign>F</sign><line>4</line></clef>\n')
            xml.append("      </attributes>\n")
            xml.append("      <direction placement=\"above\"><direction-type><metronome>")
            xml.append(f"<beat-unit>quarter</beat-unit><per-minute>{bpm_text}")
            xml.append(f"</per-minute></metronome></direction-type><sound tempo=\"")
            xml.append(f'{bpm_text}"/></direction>\n')

        _write_staff(xml, quantized, m, measure_units, staff=1, voice=1)
        xml.append(f"      <backup><duration>{measure_units}</duration></backup>\n")
        _write_staff(xml, quantized, m, measure_units, staff=2, voice=2)
        xml.append("    </measure>\n")

    xml.append("  </part>\n")
    xml.append("</score-partwise>\n")
    return "".join(xml)
