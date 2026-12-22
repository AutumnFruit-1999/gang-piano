"""发布链路回归：增量包、静态服务、回滚。"""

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


def ensure_baseline(headers):
    """单独跑本文件时先造一版基线，增量包才有 base 版本可对比。"""
    releases = client.get("/api/releases", headers=headers).json()
    if releases:
        return
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    confirmed = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers)
    assert client.post(f"/api/scores/{confirmed.json()['id']}/publish", headers=headers).status_code == 200
    baseline = client.post("/api/releases/build", headers=headers, json={"notes": "基线"})
    assert baseline.status_code == 200, baseline.text
    assert baseline.json()["type"] == "full"


def test_第二次发布生成增量包且哈希自洽():
    headers = login()
    ensure_baseline(headers)

    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    job = upload.json()
    assert job["status"] == "parsed"

    confirm = client.post(f"/api/import/jobs/{job['id']}/confirm", headers=headers)
    assert confirm.status_code == 200, confirm.text
    assert client.post(f"/api/scores/{confirm.json()['id']}/publish", headers=headers).status_code == 200

    build = client.post("/api/releases/build", headers=headers, json={"notes": "第二首"})
    assert build.status_code == 200, build.text
    release = build.json()
    # 版本号是累计的，测试里不写死具体数字
    base = release["baseVersionCode"]
    assert release["type"] == "patch"
    assert base > 0
    assert release["versionCode"] == base + 1

    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    assert manifest["latestVersionCode"] == release["versionCode"]
    assert manifest["package"] == f"library_patch_{base}_{release['versionCode']}.zip"
    assert manifest["type"] == "patch"

    package_path = DATA_DIR / "library" / "packages" / manifest["package"]
    assert package_path.is_file()
    assert hashlib.sha256(package_path.read_bytes()).hexdigest() == manifest["sha256"]

    with zipfile.ZipFile(package_path) as archive:
        names = archive.namelist()
        assert "pack.json" in names
        assert "catalog.json" in names
        pack = json.loads(archive.read("pack.json"))
        assert pack["type"] == "patch"
        assert pack["baseVersionCode"] == base
        catalog = json.loads(archive.read("catalog.json"))
        assert len(catalog["scores"]) >= 2
        for entry in pack["files"]:
            assert entry["path"] in names
            assert entry["sha256"] == hashlib.sha256(archive.read(entry["path"])).hexdigest()
            assert entry["size"] == len(archive.read(entry["path"]))

    download = client.get(f"/library/packages/{manifest['package']}")
    assert download.status_code == 200
    assert download.content == package_path.read_bytes()


def test_回滚后清单指向旧版本():
    headers = login()
    releases = client.get("/api/releases", headers=headers).json()
    old = min(releases, key=lambda r: r["versionCode"])

    r = client.post(f"/api/releases/{old['id']}/rollback", headers=headers)
    assert r.status_code == 200, r.text
    assert r.json()["versionCode"] > max(item["versionCode"] for item in releases)

    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    assert manifest["latestVersionCode"] == r.json()["versionCode"]
    assert manifest["package"] != old["package"]
    assert manifest["type"] == "full"


def test_发布历史标记当前版本并可切换():
    headers = login()
    releases = client.get("/api/releases", headers=headers).json()
    current = client.get("/api/releases/current", headers=headers).json()

    assert current["active"] is True
    actives = [r for r in releases if r["active"]]
    assert len(actives) == 1
    assert actives[0]["id"] == current["id"]

    target = next(r for r in releases if r["id"] != current["id"])
    r = client.post(f"/api/releases/{target['id']}/rollback", headers=headers)
    assert r.status_code == 200, r.text

    switched = client.get("/api/releases/current", headers=headers).json()
    assert switched["id"] == r.json()["activeReleaseId"]
    assert switched["versionCode"] > max(item["versionCode"] for item in releases)
    assert switched["active"] is True
    after = client.get("/api/releases", headers=headers).json()
    assert len([item for item in after if item["active"]]) == 1


def test_登出后令牌失效():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200
    headers = {"Authorization": "Bearer " + r.json()["token"]}

    assert client.get("/api/auth/me", headers=headers).status_code == 200
    assert client.post("/api/auth/logout", headers=headers).status_code == 200
    assert client.get("/api/auth/me", headers=headers).status_code == 401
