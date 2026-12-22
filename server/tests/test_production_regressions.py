"""Publication isolation, session consistency, and recovery regressions."""

import io
import zipfile
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app import main
from app.db import AuthSession, SessionLocal
from app.packer import sha256_of

FIXTURE = Path(__file__).resolve().parents[2] / "tools/fixture/ode-to-joy.musicxml"


@pytest.fixture
def admin():
    client = TestClient(main.app)
    result = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert result.status_code == 200
    token = result.json()["token"]
    client.headers["Authorization"] = "Bearer " + token
    return client, token


def score(client):
    upload = client.post(
        "/api/import/upload", files={"file": ("test.musicxml", FIXTURE.read_bytes(), "application/xml")}
    )
    result = client.post(f"/api/import/jobs/{upload.json()['id']}/confirm")
    assert result.status_code == 200, result.text
    return result.json()["id"]


def build(client):
    response = client.post("/api/releases/build", json={})
    assert response.status_code == 200, response.text
    return response.json()


def test_drafts_and_invalid_publication(admin):
    client, _ = admin
    draft = score(client)
    build(client)
    assert draft not in {s["id"] for s in client.get("/app/catalog").json()["scores"]}
    assert client.get(f"/app/scores/{draft}/xml").status_code == 404
    empty = client.post("/api/scores", json={"title": "empty"}).json()["id"]
    assert client.post(f"/api/scores/{empty}/publish").status_code == 400


def test_metadata_snapshot_and_monotonic_rollback(admin):
    client, _ = admin
    target = score(client)
    assert client.post(f"/api/scores/{target}/publish").status_code == 200
    original = build(client)
    original_catalog = client.get("/app/catalog").json()
    original_xml = client.get(f"/app/scores/{target}/xml").content
    client.patch(f"/api/scores/{target}", json={"composer": "new-composer", "tags": []})
    assert client.get("/app/catalog").json() == original_catalog
    assert client.get(f"/app/scores/{target}/xml").content == original_xml
    newer = build(client)
    manifest = client.get("/library/manifest.json").json()
    assert target in manifest["scorePackages"]
    assert (
        next(s for s in client.get("/app/catalog").json()["scores"] if s["id"] == target)["composer"] == "new-composer"
    )
    rolled = client.post(f"/api/releases/{original['id']}/rollback")
    assert rolled.status_code == 200, rolled.text
    version = rolled.json()["versionCode"]
    assert version > newer["versionCode"]
    assert client.get("/library/health").json()["versionCode"] == version
    assert client.get("/library/manifest.json").json()["latestVersionCode"] == version
    restored = client.get("/app/catalog").json()
    assert restored["scores"] == original_catalog["scores"]


def test_commit_failure_does_not_publish(admin, monkeypatch):
    client, _ = admin
    build(client)
    before = client.get("/library/manifest.json").json()

    def fail(*args, **kwargs):
        raise RuntimeError("injected commit failure")

    with monkeypatch.context() as patch:
        patch.setattr(main.SessionLocal.class_, "commit", fail)
        with pytest.raises(RuntimeError, match="injected"):
            client.post("/api/releases/build", json={})
    assert client.get("/library/manifest.json").json() == before


def test_expired_cookie_and_bearer_are_rejected_for_audio(admin):
    client, token = admin
    with SessionLocal() as session:
        session.get(AuthSession, sha256_of(token.encode())).expires_at = 0
        session.commit()
    assert client.get("/api/scores").status_code == 401
    assert client.get("/api/scores/missing/audio/demo/stream").status_code == 401
    anonymous = TestClient(main.app)
    assert anonymous.get(f"/api/scores/missing/audio/demo/stream?token={token}").status_code == 401


@pytest.mark.parametrize(
    "field", ["title", "composer", "bpm", "durationSec", "pitchLow", "pitchHigh", "sortWeight", "tags"]
)
def test_explicit_null_is_validation_error(admin, field):
    client, _ = admin
    assert client.patch("/api/scores/missing", json={field: None}).status_code == 422


def test_invalid_restore_preserves_catalog(admin):
    client, _ = admin
    before = client.get("/app/catalog").json()
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w") as output:
        output.writestr("piano.db", b"broken-database")
    result = client.post("/api/backup/import", files={"file": ("bad.zip", archive.getvalue(), "application/zip")})
    assert result.status_code == 400
    assert client.get("/app/catalog").json() == before


def test_version_pinned_resource_survives_new_release(admin):
    client, _ = admin
    target = score(client)
    client.post(f"/api/scores/{target}/publish")
    first = build(client)
    original = client.get(f"/app/scores/{target}/xml?version={first['versionCode']}").content
    updated = FIXTURE.read_bytes().replace("欢乐颂".encode(), "发布新标题".encode())
    response = client.post(
        f"/api/scores/{target}/files",
        data={"kind": "score"},
        files={"file": ("score.musicxml", updated, "application/xml")},
    )
    assert response.status_code == 200, response.text
    build(client)
    assert client.get(f"/app/scores/{target}/xml").content == updated
    assert client.get(f"/app/scores/{target}/xml?version={first['versionCode']}").content == original


def test_restore_removes_extra_files_and_rolls_back_on_swap_failure(admin, monkeypatch):
    from app import storage

    client, _ = admin
    target = score(client)
    client.post(f"/api/scores/{target}/publish")
    build(client)
    exported = client.get("/api/backup/export")
    assert exported.status_code == 200
    extra = main.FILES_DIR / "extra-unreferenced.txt"
    extra.write_text("keep-until-success", encoding="utf-8")
    before = client.get("/app/catalog").json()
    real_restore = storage.restore_database

    def fail_once(source, destination):
        if source.name == "piano.db" and "piano-restore-" in str(source):
            raise OSError("injected swap failure")
        return real_restore(source, destination)

    with monkeypatch.context() as patch:
        patch.setattr(storage, "restore_database", fail_once)
        failed = client.post("/api/backup/import", files={"file": ("backup.zip", exported.content, "application/zip")})
        assert failed.status_code == 400
    assert client.get("/app/catalog").json() == before
    assert extra.read_text("utf-8") == "keep-until-success"
    restored = client.post("/api/backup/import", files={"file": ("backup.zip", exported.content, "application/zip")})
    assert restored.status_code == 200, restored.text
    assert not extra.exists()
