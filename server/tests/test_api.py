from pathlib import Path

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)
ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT.parent / "tools" / "fixture" / "ode-to-joy.musicxml"


def login():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200, r.text
    return {"Authorization": "Bearer " + r.json()["token"]}


def test_未登录访问曲目被拒():
    r = client.get("/api/scores")
    assert r.status_code == 401


def test_登录失败返回错误():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "wrong"})
    assert r.status_code == 401


def test_上传确认发布闭环():
    headers = login()

    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    job = upload.json()
    assert job["status"] == "parsed"
    assert job["parsed"]["title"] == "欢乐颂"
    assert job["parsed"]["notes"] == 87

    jobs = client.get("/api/import/jobs", headers=headers)
    assert jobs.status_code == 200
    assert len(jobs.json()) == 1

    confirm = client.post(f"/api/import/jobs/{job['id']}/confirm", headers=headers)
    assert confirm.status_code == 200, confirm.text
    score = confirm.json()
    assert score["title"] == "欢乐颂"
    assert score["status"] == "draft"

    scores = client.get("/api/scores", headers=headers)
    assert scores.status_code == 200
    assert len(scores.json()["items"]) >= 1

    build = client.post("/api/releases/build", headers=headers, json={"notes": "首个版本"})
    assert build.status_code == 200, build.text
    release = build.json()
    assert release["type"] == "full"
    assert release["versionCode"] >= 100

    health = client.get("/library/health")
    assert health.status_code == 200
    assert health.json()["versionCode"] == release["versionCode"]

    manifest = client.get("/library/manifest.json")
    assert manifest.status_code == 200
    assert manifest.json()["latestVersionCode"] == release["versionCode"]


def test_坏文件上传后任务标记失败():
    headers = login()
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("bad.xml", b"<not-closed", "application/xml")},
    )
    assert upload.status_code == 200
    job = upload.json()
    assert job["status"] == "failed"
    assert "谱面" in job["error"]


def test_未知API路径不会被前端回退吞掉():
    r = client.get("/api/does-not-exist")
    assert r.status_code == 404
    assert r.json()["detail"] == "Not Found"


def test_前端history路由回退到index(tmp_path, monkeypatch):
    from app import main

    (tmp_path / "index.html").write_text(
        "<!doctype html><title>admin</title>", encoding="utf-8"
    )
    monkeypatch.setattr(main, "_WEB_DIST", tmp_path)

    for path in ("/scores", "/scores/demo", "/releases"):
        r = client.get(path)
        assert r.status_code == 200, r.text
        assert "admin" in r.text


def test_缺失静态资源返回404(tmp_path, monkeypatch):
    from app import main

    (tmp_path / "index.html").write_text("<!doctype html>", encoding="utf-8")
    monkeypatch.setattr(main, "_WEB_DIST", tmp_path)

    r = client.get("/missing.js")
    assert r.status_code == 404
    assert r.json()["detail"] == "Not Found"
