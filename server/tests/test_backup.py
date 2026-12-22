"""本地备份导出与恢复。"""

import io
import json
import os
import zipfile
from pathlib import Path

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)
ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT.parent / "tools" / "fixture" / "ode-to-joy.musicxml"
DATA_DIR = Path(os.environ["PIANO_DATA_DIR"])


def login():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200, r.text
    return {"Authorization": "Bearer " + r.json()["token"]}


def ensure_data():
    headers = login()
    if client.get("/api/scores", headers=headers).json()["items"]:
        return headers
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    confirmed = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers)
    assert client.post(f"/api/scores/{confirmed.json()['id']}/publish", headers=headers).status_code == 200
    build = client.post("/api/releases/build", headers=headers, json={"notes": "备份测试"})
    assert build.status_code == 200, build.text
    return headers


def test_导出备份包含数据库与文件():
    headers = ensure_data()
    r = client.get("/api/backup/export", headers=headers)
    assert r.status_code == 200, r.text
    assert r.headers["content-type"].startswith("application/zip")

    with zipfile.ZipFile(io.BytesIO(r.content)) as archive:
        names = archive.namelist()
        assert "piano.db" in names
        assert "library/manifest.json" in names
        assert any(name.startswith("files/scores/") for name in names)
        assert archive.read("piano.db")[:16] == b"SQLite format 3\x00"
        assert json.loads(archive.read("library/manifest.json"))["libraryId"] == "gang-piano-library"


def test_导入备份恢复曲目():
    headers = ensure_data()
    before = client.get("/api/scores", headers=headers).json()["items"]

    exported = client.get("/api/backup/export", headers=headers)
    assert exported.status_code == 200

    # 删掉一首，再用备份恢复
    victim = before[0]
    deleted = client.delete(f"/api/scores/{victim['id']}", headers=headers)
    assert deleted.status_code == 200
    assert len(client.get("/api/scores", headers=headers).json()["items"]) == len(before) - 1

    restored = client.post(
        "/api/backup/import",
        headers=headers,
        files={"file": ("backup.zip", exported.content, "application/zip")},
    )
    assert restored.status_code == 200, restored.text
    result = restored.json()
    assert result["ok"] is True
    assert result["scoreCount"] >= 1

    headers = login()
    after = client.get("/api/scores", headers=headers).json()["items"]
    assert len(after) == len(before)
    assert any(score["id"] == victim["id"] for score in after)


def test_坏备份给出具体原因():
    headers = login()
    r = client.post(
        "/api/backup/import",
        headers=headers,
        files={"file": ("bad.zip", b"not a zip", "application/zip")},
    )
    assert r.status_code == 400
    assert "备份" in r.json()["detail"]
