"""V1.1 音频：转码、上传、试听、对齐、体积统计。"""

import os
import subprocess
import tempfile
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.audio import AudioError, probe_audio, transcode_to_m4a
from app.main import app

client = TestClient(app)
ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT.parent / "tools" / "fixture" / "ode-to-joy.musicxml"
DATA_DIR = Path(os.environ["PIANO_DATA_DIR"])


def login():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200, r.text
    return {"Authorization": "Bearer " + r.json()["token"]}


def login_token():
    r = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"})
    assert r.status_code == 200, r.text
    return r.json()["token"]


def new_score(headers):
    upload = client.post(
        "/api/import/upload",
        headers=headers,
        files={"file": ("ode-to-joy.musicxml", FIXTURE.read_bytes(), "application/xml")},
    )
    assert upload.status_code == 200, upload.text
    job = upload.json()
    confirm = client.post(f"/api/import/jobs/{job['id']}/confirm", headers=headers)
    assert confirm.status_code == 200, confirm.text
    return confirm.json()


def make_wav(path, seconds=1):
    subprocess.run(
        [
            "ffmpeg",
            "-y",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency=440:duration={seconds}",
            "-ar",
            "44100",
            str(path),
        ],
        check=True,
    )


def test_转码输出是44100的AAC_M4A():
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "demo.wav"
        m4a = Path(tmp) / "demo.m4a"
        make_wav(wav, seconds=1)

        info = transcode_to_m4a(wav, m4a, bitrate="128k")

        assert m4a.is_file()
        assert info["codec"] == "aac"
        assert info["sampleRate"] == 44100
        assert info["durationSec"] > 0
        assert info["size"] == len(m4a.read_bytes())
        assert m4a.read_bytes()[4:8] == b"ftyp"


def test_探测坏文件给出明确原因():
    with tempfile.TemporaryDirectory() as tmp:
        bad = Path(tmp) / "bad.mp3"
        bad.write_bytes(b"not an audio file")
        with pytest.raises(AudioError) as exc:
            probe_audio(bad)
        assert "音频" in str(exc.value)


def test_上传音频自动转码并写进曲目清单():
    headers = login()
    score = new_score(headers)

    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "demo.wav"
        make_wav(wav, seconds=1)
        r = client.post(
            f"/api/scores/{score['id']}/audio",
            headers=headers,
            data={"track": "demo", "offsetMs": "120"},
            files={"file": ("demo.wav", wav.read_bytes(), "audio/wav")},
        )

    assert r.status_code == 200, r.text
    result = r.json()
    assert result["track"] == "demo"
    assert result["codec"] == "aac"
    assert result["sampleRate"] == 44100
    assert result["path"] == f"audio/{score['id']}/demo.m4a"

    stored = DATA_DIR / "files" / result["path"]
    assert stored.is_file()
    assert stored.read_bytes()[4:8] == b"ftyp"

    files = client.get(f"/api/scores/{score['id']}/files", headers=headers).json()
    entry = next(f for f in files if f["path"] == result["path"])
    assert entry["sha256"] == result["sha256"]
    assert entry["size"] == result["size"]

    detail = client.get(f"/api/scores/{score['id']}", headers=headers).json()
    assert detail["audio"]["demo"] == result["path"]
    assert detail["audio"]["offsetMs"] == 120


def test_试听支持Range请求():
    headers = login()
    score = new_score(headers)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "metro.wav"
        make_wav(wav, seconds=2)
        r = client.post(
            f"/api/scores/{score['id']}/audio",
            headers=headers,
            data={"track": "metronome"},
            files={"file": ("metro.wav", wav.read_bytes(), "audio/wav")},
        )
    assert r.status_code == 200, r.text
    size = r.json()["size"]
    token = login_token()

    full = client.get(f"/api/scores/{score['id']}/audio/metronome/stream", headers={"Authorization": "Bearer " + token})
    assert full.status_code == 200
    assert full.headers["content-type"].startswith("audio/mp4")
    assert len(full.content) == size

    part = client.get(
        f"/api/scores/{score['id']}/audio/metronome/stream",
        headers={"Authorization": "Bearer " + token, "Range": "bytes=0-99"},
    )
    assert part.status_code == 206
    assert len(part.content) == 100
    assert part.headers["content-range"] == f"bytes 0-99/{size}"
    assert part.headers["accept-ranges"] == "bytes"


def test_对齐参数可更新且体积统计反映实际文件():
    headers = login()
    score = new_score(headers)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "acc.wav"
        make_wav(wav, seconds=1)
        r = client.post(
            f"/api/scores/{score['id']}/audio",
            headers=headers,
            data={"track": "accompaniment"},
            files={"file": ("acc.wav", wav.read_bytes(), "audio/wav")},
        )
    assert r.status_code == 200, r.text

    patched = client.patch(
        f"/api/scores/{score['id']}/audio",
        headers=headers,
        json={"offsetMs": -80, "defaultTrack": "accompaniment"},
    )
    assert patched.status_code == 200, patched.text
    audio = patched.json()["audio"]
    assert audio["offsetMs"] == -80
    assert audio["defaultTrack"] == "accompaniment"

    stats = client.get(f"/api/scores/{score['id']}/audio/stats", headers=headers)
    assert stats.status_code == 200, stats.text
    data = stats.json()
    assert data["tracks"]["accompaniment"]["size"] > 0
    assert data["totalBytes"] >= data["tracks"]["accompaniment"]["size"]
    assert "audioDurationSec" in data["tracks"]["accompaniment"]
    assert "scoreDurationSec" in data
    assert data["deltaSec"] == pytest.approx(
        data["tracks"]["accompaniment"]["audioDurationSec"] - data["scoreDurationSec"],
        abs=0.01,
    )


def test_非音频文件上传给出具体原因():
    headers = login()
    score = new_score(headers)
    r = client.post(
        f"/api/scores/{score['id']}/audio",
        headers=headers,
        data={"track": "demo"},
        files={"file": ("bad.wav", b"not audio", "audio/wav")},
    )
    assert r.status_code == 400
    assert "音频" in r.json()["detail"]
    detail = client.get(f"/api/scores/{score['id']}", headers=headers).json()
    assert detail["audio"]["demo"] is None


def test_码率可配置且打包给出体积统计():
    headers = login()
    patched = client.patch("/api/settings", headers=headers, json={"audio_bitrate": "96k"})
    assert patched.status_code == 200
    assert patched.json()["audio_bitrate"] == "96k"

    estimate = client.get("/api/releases/size-estimate", headers=headers)
    assert estimate.status_code == 200, estimate.text
    data = estimate.json()
    assert "totalBytes" in data
    assert "warnThresholdMb" in data
    assert data["audioBitrate"] == "96k"
    assert isinstance(data["overThreshold"], bool)
