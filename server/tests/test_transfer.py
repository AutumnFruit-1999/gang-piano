"""断点续传与细粒度增量清单。"""

import json
import os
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


def ensure_release():
    manifest_path = DATA_DIR / "library" / "manifest.json"
    if manifest_path.is_file():
        return
    headers = login()
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    client.post(
        f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers
    )
    build = client.post(
        "/api/releases/build", headers=headers, json={"notes": "续传测试"}
    )
    assert build.status_code == 200, build.text


def test_曲库包下载支持Range续传():
    ensure_release()
    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    name = manifest["package"]
    path = DATA_DIR / "library" / "packages" / name
    size = path.stat().st_size

    full = client.get(f"/library/packages/{name}")
    assert full.status_code == 200
    assert len(full.content) == size

    part = client.get(f"/library/packages/{name}", headers={"Range": "bytes=10-29"})
    assert part.status_code == 206
    assert len(part.content) == 20
    assert part.headers["content-range"] == f"bytes 10-29/{size}"
    assert part.content == path.read_bytes()[10:30]

    tail = client.get(f"/library/packages/{name}", headers={"Range": "bytes=-10"})
    assert tail.status_code == 206
    assert tail.content == path.read_bytes()[-10:]


def test_manifest带每首曲目的版本清单():
    ensure_release()
    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    assert "scoreVersions" in manifest
    assert isinstance(manifest["scoreVersions"], dict)
    assert all(isinstance(v, int) for v in manifest["scoreVersions"].values())
    assert "changedScores" in manifest
    assert isinstance(manifest["changedScores"], list)
