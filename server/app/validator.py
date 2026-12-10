"""后台校验：从 MusicXML 找指法、踏板、左右手、音域问题。

只产出问题清单，不自动改谱面。修正由管理员在前端确认后写回曲目元数据。
"""

import xml.etree.ElementTree as ET

from app.parser import ScoreParseError, inspect_xml


def _issue(category, level, message, location=""):
    return {
        "category": category,
        "level": level,
        "message": message,
        "location": location,
        "resolved": False,
    }


def validate_score(xml_text):
    """返回问题列表。谱面本身解析不了时抛 ScoreParseError。"""
    meta = inspect_xml(xml_text)
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as exc:
        raise ScoreParseError(f"谱面损坏：XML 无法解析（{exc}）") from exc

    issues = []

    if not root.findall(".//fingering"):
        issues.append(
            _issue("fingering", "warning", "谱面没有指法标记，建议人工补充后再发布")
        )
    if not root.findall(".//pedal"):
        issues.append(
            _issue("pedal", "warning", "谱面没有踏板标记，跟练时不会出现踏板提示")
        )

    staffs = set()
    for note in root.iter("note"):
        staff = note.find("staff")
        if staff is not None and staff.text:
            staffs.add(staff.text.strip())
    if len(staffs) < 2:
        issues.append(
            _issue("hands", "warning", "没有检测到双手分轨，跟练页无法做左右手淡出")
        )

    low = int(meta.get("pitch_low") or 21)
    high = int(meta.get("pitch_high") or 108)
    if low < 21 or high > 108:
        issues.append(
            _issue(
                "pitch",
                "warning",
                f"音域 {low}–{high} 超出标准 88 键（21–108），部分音在 App 上看不到",
                "pitchRange",
            )
        )

    bpm = int(meta.get("bpm") or 120)
    if bpm < 40 or bpm > 240:
        issues.append(
            _issue("tempo", "warning", f"速度 {bpm} BPM 异常，请确认谱面速度标记", "bpm")
        )

    return issues
