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

    assert client.post(f"/api/scores/{score['id']}/publish", headers=headers).status_code == 200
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


def test_封面上传预览与在线取图闭环():
    headers = login()

    created = client.post("/api/scores", headers=headers, json={"title": "封面测试曲"})
    assert created.status_code == 200, created.text
    score = created.json()
    score_id = score["id"]
    assert score["coverPath"] is None

    # 后台预览：未上传封面 → 404
    r = client.get(f"/api/scores/{score_id}/cover", headers=headers)
    assert r.status_code == 404

    # 公开取图：未发布 → 404
    r = client.get(f"/app/scores/{score_id}/cover")
    assert r.status_code == 404

    # 非图片文件冒充封面 → 400
    bad = client.post(
        f"/api/scores/{score_id}/files",
        headers=headers,
        data={"kind": "cover"},
        files={"file": ("cover.txt", b"not-an-image", "text/plain")},
    )
    assert bad.status_code == 400, bad.text

    # 上传 jpg 封面
    jpeg_bytes = b"\xff\xd8\xff\xe0" + b"cover-test" * 8
    up = client.post(
        f"/api/scores/{score_id}/files",
        headers=headers,
        data={"kind": "cover"},
        files={"file": ("cover.jpg", jpeg_bytes, "image/jpeg")},
    )
    assert up.status_code == 200, up.text
    assert up.json()["coverPath"] == f"covers/{score_id}.jpg"

    # 后台预览（草稿可看）→ 200 且字节一致
    preview = client.get(f"/api/scores/{score_id}/cover", headers=headers)
    assert preview.status_code == 200
    assert preview.headers["content-type"].startswith("image/jpeg")
    assert preview.content == jpeg_bytes

    xml = client.post(
        f"/api/scores/{score_id}/files",
        headers=headers,
        data={"kind": "score"},
        files={"file": ("score.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert xml.status_code == 200, xml.text
    # 发布并打包后：公开取图 200、目录带 coverPath
    pub = client.post(f"/api/scores/{score_id}/publish", headers=headers)
    assert pub.status_code == 200, pub.text

    assert client.post("/api/releases/build", headers=headers, json={}).status_code == 200
    pub_cover = client.get(f"/app/scores/{score_id}/cover")
    assert pub_cover.status_code == 200
    assert pub_cover.content == jpeg_bytes

    catalog = client.get("/app/catalog")
    assert catalog.status_code == 200
    item = next(s for s in catalog.json()["scores"] if s["id"] == score_id)
    assert item["coverPath"] == f"covers/{score_id}.jpg"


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

    (tmp_path / "index.html").write_text("<!doctype html><title>admin</title>", encoding="utf-8")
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


def test_修改密码需要验证当前密码():
    headers = login()
    r = client.post(
        "/api/auth/change-password",
        headers=headers,
        json={"currentPassword": "wrong", "newPassword": "newpass123"},
    )
    assert r.status_code == 400
    assert r.json()["detail"] == "当前密码错误"


def test_修改密码后旧密码失效并可改回():
    headers = login()
    changed = client.post(
        "/api/auth/change-password",
        headers=headers,
        json={"currentPassword": "admin123", "newPassword": "newpass123"},
    )
    assert changed.status_code == 200, changed.text

    old = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert old.status_code == 401

    relogin = client.post("/api/auth/login", json={"username": "admin", "password": "newpass123"})
    assert relogin.status_code == 200, relogin.text
    new_headers = {"Authorization": "Bearer " + relogin.json()["token"]}

    restored = client.post(
        "/api/auth/change-password",
        headers=new_headers,
        json={"currentPassword": "newpass123", "newPassword": "admin123"},
    )
    assert restored.status_code == 200, restored.text

    again = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert again.status_code == 200
