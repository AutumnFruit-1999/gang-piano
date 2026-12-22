"""后台预览：五线谱原文、下落音符与完整时间轴。"""

import os
from pathlib import Path

from fastapi.testclient import TestClient

from app.main import app
from app.preview import build_timeline

client = TestClient(app)
ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT.parent / "tools" / "fixture" / "ode-to-joy.musicxml"
DATA_DIR = Path(os.environ["PIANO_DATA_DIR"])


def login():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200, r.text
    return {"Authorization": "Bearer " + r.json()["token"]}


def new_score(headers):
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    confirm = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers)
    return confirm.json()


def test_时间轴解析出音符与小节():
    data = build_timeline(FIXTURE.read_text("utf-8"))
    assert data["bpm"] == 100
    assert data["notes"]
    assert data["measures"]
    assert data["durationSec"] > 0
    first = data["notes"][0]
    assert first["startSec"] >= 0
    assert first["durSec"] > 0
    assert 21 <= first["midi"] <= 108
    assert first["hand"] in ("left", "right")


def test_五线谱预览返回原始谱面():
    headers = login()
    score = new_score(headers)
    r = client.get(f"/api/scores/{score['id']}/preview/score", headers=headers)
    assert r.status_code == 200, r.text
    data = r.json()
    assert data["title"] == "欢乐颂"
    assert "<score-partwise" in data["musicxml"]


def test_下落预览只返回需要的字段():
    headers = login()
    score = new_score(headers)
    r = client.get(f"/api/scores/{score['id']}/preview/falling", headers=headers)
    assert r.status_code == 200, r.text
    data = r.json()
    assert data["notes"]
    note = data["notes"][0]
    assert set(note.keys()) == {"startSec", "durSec", "midi", "hand", "measure"}


def test_完整时间轴预览带小节信息():
    headers = login()
    score = new_score(headers)
    r = client.get(f"/api/scores/{score['id']}/preview/timeline", headers=headers)
    assert r.status_code == 200, r.text
    data = r.json()
    assert data["measures"][0]["index"] == 1
    assert data["durationSec"] > 0


def test_多part和延音与客户端时序一致():
    data = build_timeline(FIXTURE.with_name("polyphonic-ties.musicxml").read_text("utf-8"))
    assert data["durationSec"] == 6.0
    assert len(data["measures"]) == 2
    assert data["measures"][1]["startSec"] == 2.0
    assert len(data["notes"]) == 5
    tied = next(note for note in data["notes"] if note["midi"] == 60)
    assert tied["durSec"] == 6.0
    assert next(note for note in data["notes"] if note["midi"] == 48)["hand"] == "left"
