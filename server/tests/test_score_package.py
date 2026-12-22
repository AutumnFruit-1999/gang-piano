"""按单曲拆包：每首变更曲目一个独立 zip，manifest 带 scorePackages。"""

import hashlib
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


def ensure_release():
    """每次走一次强制全量发布：所有曲目都会被重新打包，单曲包版本号才对齐清单。"""
    headers = login()
    manifest = DATA_DIR / "library" / "manifest.json"
    if not manifest.is_file():
        upload = client.post(
            "/api/import/upload",
            headers=headers,
            files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
        )
        confirmed = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers)
        assert client.post(f"/api/scores/{confirmed.json()['id']}/publish", headers=headers).status_code == 200
    build = client.post("/api/releases/build", headers=headers, json={"notes": "单曲包测试", "full": True})
    assert build.status_code == 200, build.text
    return json.loads(manifest.read_text("utf-8"))


def test_manifest带单曲包清单():
    ensure_release()
    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    packages = manifest.get("scorePackages") or {}
    assert packages, "manifest 应包含 scorePackages"
    for _score_id, item in packages.items():
        assert item["package"].startswith("library_score_")
        assert item["versionCode"] == manifest["latestVersionCode"]
        assert item["size"] > 0
        path = DATA_DIR / "library" / "packages" / item["package"]
        assert path.is_file()
        assert hashlib.sha256(path.read_bytes()).hexdigest() == item["sha256"]


def test_单曲包只含该曲文件但catalog完整():
    ensure_release()
    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    score_id, item = next(iter(manifest["scorePackages"].items()))
    path = DATA_DIR / "library" / "packages" / item["package"]

    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        assert "pack.json" in names
        assert "catalog.json" in names
        pack = json.loads(archive.read("pack.json"))
        assert pack["scoreId"] == score_id
        assert pack["type"] == "patch"
        catalog = json.loads(archive.read("catalog.json"))
        assert len(catalog["scores"]) >= 1
        for entry in pack["files"]:
            assert entry["path"] in names
            if entry["path"] != "catalog.json":
                assert (
                    entry["path"].startswith(f"audio/{score_id}/")
                    or entry["path"].startswith(f"scores/{score_id}")
                    or entry["path"].startswith(f"covers/{score_id}")
                    or entry["path"].startswith(f"midi/{score_id}")
                )


def test_单曲包支持Range下载():
    ensure_release()
    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    item = next(iter(manifest["scorePackages"].values()))
    name = item["package"]
    size = (DATA_DIR / "library" / "packages" / name).stat().st_size

    full = client.get(f"/library/scores/{name}")
    assert full.status_code == 200
    assert len(full.content) == size

    part = client.get(f"/library/scores/{name}", headers={"Range": "bytes=0-49"})
    assert part.status_code == 206
    assert len(part.content) == 50
    assert part.headers["content-range"] == f"bytes 0-49/{size}"
