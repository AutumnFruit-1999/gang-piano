import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.parser import ScoreParseError, inspect_xml

FIXTURE = Path(__file__).resolve().parents[2] / "tools" / "fixture" / "ode-to-joy.musicxml"


def test_解析夹具谱面():
    meta = inspect_xml(FIXTURE.read_text(encoding="utf-8"))

    assert meta["title"] == "欢乐颂"
    assert meta["notes"] == 87
    assert meta["measures"] == 16
    assert meta["bpm"] == 100
    assert meta["duration_sec"] > 38
    assert meta["pitch_low"] == 43
    assert meta["pitch_high"] == 67
    assert meta["has_fingering"] is True
    assert meta["has_pedal"] is True


def test_标题缺失时用文件名兜底():
    xml = """
    <score-partwise>
      <part-list><score-part id="P1"><part-name>P</part-name></score-part></part-list>
      <part id="P1"><measure number="1">
        <attributes><divisions>1</divisions></attributes>
        <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration></note>
      </measure></part>
    </score-partwise>
    """
    meta = inspect_xml(xml, fallback_title="我的曲")
    assert meta["title"] == "我的曲"
    assert meta["notes"] == 1
    assert meta["has_fingering"] is False
    assert meta["has_pedal"] is False


def test_坏XML抛出可读错误():
    with pytest.raises(ScoreParseError) as e:
        inspect_xml("<score-partwise><part>")
    assert "谱面" in str(e.value)


def test_没有音符时抛出可读错误():
    xml = """
    <score-partwise>
      <part-list><score-part id="P1"><part-name>P</part-name></score-part></part-list>
      <part id="P1"><measure number="1">
        <attributes><divisions>1</divisions></attributes>
        <note><rest/><duration>4</duration></note>
      </measure></part>
    </score-partwise>
    """
    with pytest.raises(ScoreParseError) as e:
        inspect_xml(xml)
    assert "音符" in str(e.value)


def test_多声部对齐和速度变化():
    fixture = FIXTURE.with_name("polyphonic-ties.musicxml")
    meta = inspect_xml(fixture.read_text("utf-8"))
    assert meta["duration_sec"] == 6.0
    assert meta["measures"] == 2
    assert meta["bpm"] == 120
    assert meta["pitch_low"] == 43


def test_反复记号需展开后导入():
    xml = FIXTURE.read_text("utf-8").replace(
        "</measure>", '<barline><repeat direction="backward"/></barline></measure>'
    )
    with pytest.raises(ScoreParseError, match="展开"):
        inspect_xml(xml)
