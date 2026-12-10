"""V1.1 后台校验与修正：指法、踏板、左右手、音域。"""

import os
import re
from pathlib import Path

from fastapi.testclient import TestClient

from app.main import app
from app.validator import validate_score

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
    assert upload.status_code == 200, upload.text
    confirm = client.post(
        f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers
    )
    assert confirm.status_code == 200, confirm.text
    return confirm.json()


def test_校验夹具谱面没有严重问题():
    issues = validate_score(FIXTURE.read_text("utf-8"))
    categories = {item["category"] for item in issues}
    assert "fingering" not in categories
    assert "pedal" not in categories
    assert not any(item["level"] == "error" for item in issues)


def test_缺失指法与踏板会给出警告():
    text = FIXTURE.read_text("utf-8")
    text = re.sub(r"<fingering>.*?</fingering>", "", text, flags=re.S)
    text = re.sub(r"<pedal\b.*?</pedal>", "", text, flags=re.S)
    text = re.sub(r"<pedal\b[^>]*/>", "", text, flags=re.S)

    issues = validate_score(text)
    categories = {item["category"] for item in issues}
    assert "fingering" in categories
    assert "pedal" in categories
    assert all(item["level"] == "warning" for item in issues)


def test_校验接口落库并可标记已解决():
    headers = login()
    score = new_score(headers)

    r = client.post(f"/api/scores/{score['id']}/validate", headers=headers)
    assert r.status_code == 200, r.text
    issues = r.json()
    assert isinstance(issues, list)

    listed = client.get(f"/api/scores/{score['id']}/validation", headers=headers)
    assert listed.status_code == 200
    assert len(listed.json()) == len(issues)

    summary = client.get("/api/validation/summary", headers=headers)
    assert summary.status_code == 200
    assert "total" in summary.json()

    if issues:
        target = issues[0]["id"]
        patched = client.patch(f"/api/validation/{target}", headers=headers, json={"resolved": True})
        assert patched.status_code == 200, patched.text
        assert patched.json()["resolved"] is True
        remaining = client.get(f"/api/scores/{score['id']}/validation", headers=headers).json()
        assert len(remaining) == len(issues) - 1
