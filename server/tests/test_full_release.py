"""强制全量发布：修复历史不一致，且 catalog 不能引用包内不存在的文件。"""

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
    manifest = DATA_DIR / "library" / "manifest.json"
    if manifest.is_file():
        return json.loads(manifest.read_text("utf-8"))
    headers = login()
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    confirmed = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm", headers=headers)
    assert client.post(f"/api/scores/{confirmed.json()['id']}/publish", headers=headers).status_code == 200
    client.post("/api/releases/build", headers=headers, json={"notes": "全量包测试"})
    return json.loads(manifest.read_text("utf-8"))


def test_强制全量发布产出full包():
    ensure_release()
    headers = login()
    build = client.post("/api/releases/build", headers=headers, json={"notes": "强制全量", "full": True})
    assert build.status_code == 200, build.text
    release = build.json()
    assert release["type"] == "full"
    assert release["baseVersionCode"] == 0
    assert release["package"].startswith("library_full_v")

    manifest = json.loads((DATA_DIR / "library" / "manifest.json").read_text("utf-8"))
    # App 靠清单里的 type 决定走整库替换还是逐曲合并
    assert manifest["type"] == "full"
    assert manifest["package"] == release["package"]


def test_catalog不引用包内缺失文件():
    ensure_release()
    headers = login()
    build = client.post("/api/releases/build", headers=headers, json={"notes": "全量一致性", "full": True})
    assert build.status_code == 200, build.text
    package = build.json()["package"]

    with zipfile.ZipFile(DATA_DIR / "library" / "packages" / package) as archive:
        names = set(archive.namelist())
        catalog = json.loads(archive.read("catalog.json"))

    assert catalog["scores"], "catalog 不应为空"
    for entry in catalog["scores"]:
        assert entry["scorePath"] in names, f"谱面缺失：{entry['scorePath']}"
        audio = entry.get("audio") or {}
        for kind in ("demo", "accompaniment", "metronome"):
            path = audio.get(kind)
            if path:
                assert path in names, f"音轨缺失：{kind} -> {path}"


def test_增量包只含变更文件():
    """增量包不应把整库塞进去，否则「增量」和全量一样大。"""
    ensure_release()
    headers = login()
    published = client.get("/app/catalog").json()["scores"][0]
    target = DATA_DIR / "files" / published["scorePath"]
    original = target.read_bytes()
    target.write_bytes(original + b"\n")  # 模拟谱面被修正
    try:
        build = client.post("/api/releases/build", headers=headers, json={"notes": "改一首"})
        assert build.status_code == 200, build.text
        release = build.json()
        assert release["type"] == "patch"
        with zipfile.ZipFile(DATA_DIR / "library" / "packages" / release["package"]) as archive:
            names = set(archive.namelist())
        assert f"scores/{target.name}" in names
        assert "catalog.json" in names and "pack.json" in names
        # 只该有：这一首的谱面 + catalog + pack.json
        assert len(names) <= 3, sorted(names)
    finally:
        target.write_bytes(original)
