"""Web 后台：登录 → 上传解析 → 确认 → 音频转码 → 打包 → 局域网服务。

对应 `需求文档.md` 第 8 章、`docs/DESIGN-切片5-后台最小闭环.md` 与 `docs/DESIGN-切片6-音频上传与转码.md`。
"""

import hashlib
import io
import json
import os
import re
import secrets
import shutil
import socket
import sqlite3
import tempfile
import uuid
import zipfile
from contextlib import asynccontextmanager, closing
from pathlib import Path

import anyio
import uvicorn
from fastapi import APIRouter, Body, Depends, FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from fastapi.routing import APIRoute
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from app import __version__
from app.audio import AudioError, normalize_bitrate, probe_audio, transcode_to_m4a
from app.db import (
    DB_PATH,
    FILES_DIR,
    LIBRARY_DIR,
    LIBRARY_ID,
    PACKAGES_DIR,
    PORT,
    SOUNDFONT_DIR,
    UPLOADS_DIR,
    AdminUser,
    AuthSession,
    ImportJob,
    Release,
    ReleaseDeleted,
    ReleaseFile,
    Score,
    ScoreFile,
    SessionLocal,
    Setting,
    ValidationResult,
    init_db,
    now_iso,
)
from app.packer import build_full_pack, build_manifest, build_patch_pack, sha256_of
from app.parser import ScoreParseError, inspect_midi, inspect_xml
from app.preview import build_timeline
from app.schemas import (
    ChangePasswordRequest,
    CreateScoreRequest,
    LoginRequest,
    LoginResponse,
    PatchAudioRequest,
    PatchScoreRequest,
    PatchSettingsRequest,
    ResolveValidationRequest,
)
from app.storage import maintenance_lock, restore_staged, snapshot_directory, write_snapshot
from app.validator import validate_score

SESSION_TTL_SECONDS = int(os.environ.get("SESSION_TTL", "86400"))  # 默认 24 小时


def _session_user(token):
    import time

    if not token:
        return None
    with SessionLocal() as session:
        row = session.get(AuthSession, sha256_of(token.encode()))
        if row is None or row.expires_at <= time.time():
            return None
        return row.username


security = HTTPBearer(auto_error=False)


def _print_banner():
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("8.8.8.8", 80))
        lan_ip = sock.getsockname()[0]
        sock.close()
    except Exception:
        lan_ip = "127.0.0.1"

    with SessionLocal() as session:
        row = session.query(Setting).filter_by(key="current_version").first()
        version = row.value if row else "-"

    print("=" * 56)
    print("钢琴曲库后台已启动")
    print(f"  本机访问：http://127.0.0.1:{PORT}")
    print(f"  局域网  ：http://{lan_ip}:{PORT}")
    print(f"  App 更新地址填：http://{lan_ip}:{PORT}")
    print(f"  当前版本：{version}")
    print("  如无法访问，请在防火墙放行 TCP 端口 " + str(PORT))
    print("=" * 56, flush=True)


@asynccontextmanager
async def lifespan(_app):
    _print_banner()
    yield


app = FastAPI(title="钢琴曲库后台", version=__version__, lifespan=lifespan)

CORS_ORIGINS = os.environ.get(
    "CORS_ORIGINS",
    "http://localhost:5173,http://127.0.0.1:5173",
).split(",")

COOKIE_NAME = "piano_session"
COOKIE_SECURE = os.environ.get("COOKIE_SECURE", "false").lower() == "true"

app.add_middleware(
    CORSMiddleware,
    allow_origins=CORS_ORIGINS,
    allow_credentials=True,
    allow_methods=["GET", "POST", "PATCH", "DELETE"],
    allow_headers=["Authorization", "Content-Type", "X-Requested-With"],
)
_maintenance_limiter = anyio.CapacityLimiter(1)


class MaintenanceRoute(APIRoute):
    def get_route_handler(self):
        handler = super().get_route_handler()

        async def serialized(request):
            if request.method in {"GET", "HEAD", "OPTIONS"} and request.url.path != "/api/backup/export":
                return await handler(request)

            def locked():
                with maintenance_lock():
                    return anyio.from_thread.run(handler, request)

            return await anyio.to_thread.run_sync(locked, limiter=_maintenance_limiter)

        return serialized


api = APIRouter(prefix="/api", route_class=MaintenanceRoute)


def _extract_token(request: Request, credentials: HTTPAuthorizationCredentials | None) -> str | None:
    """优先 Bearer header，再 HttpOnly Cookie — 兼容 Android（Bearer）和 Web（Cookie）"""
    if credentials and credentials.credentials:
        return credentials.credentials
    return request.cookies.get(COOKIE_NAME)


def require_login(
    request: Request,
    credentials: HTTPAuthorizationCredentials | None = Depends(security),
):
    username = _session_user(_extract_token(request, credentials))
    if username is None:
        raise HTTPException(status_code=401, detail="会话已过期或尚未登录，请重新登录")
    return username


def _decode(text, fallback):
    if not text:
        return fallback
    try:
        return json.loads(text)
    except (TypeError, ValueError):
        return fallback


def _setting(session, key, default):
    row = session.query(Setting).filter_by(key=key).first()
    return row.value if row else default


def _audio_settings(session):
    bitrate = normalize_bitrate(
        _setting(session, "audio_bitrate", "128k"),
        int(_setting(session, "audio_max_bitrate_kbps", "320")),
    )
    warn_mb = int(_setting(session, "pack_size_warn_mb", "300"))
    return bitrate, warn_mb


def score_dict(score):
    return {
        "id": score.id,
        "title": score.title,
        "composer": score.composer,
        "arranger": score.arranger,
        "difficulty": score.difficulty,
        "keySignature": score.key_signature,
        "timeSignature": score.time_signature,
        "bpm": score.bpm,
        "durationSec": score.duration_sec,
        "pitchLow": score.pitch_low,
        "pitchHigh": score.pitch_high,
        "tags": _decode(score.tags_json, []),
        "coverPath": score.cover_path,
        "scorePath": score.score_path,
        "midiPath": score.midi_path,
        "audio": _decode(score.audio_json, {}),
        "hasFingering": score.has_fingering,
        "hasPedal": score.has_pedal,
        "copyright": score.copyright,
        "sortWeight": score.sort_weight,
        "status": score.status,
        "createdAt": score.created_at,
        "updatedAt": score.updated_at,
    }


def job_dict(job):
    return {
        "id": job.id,
        "filename": job.filename,
        "status": job.status,
        "parsed": _decode(job.parsed_json, None),
        "error": job.error,
        "scoreId": job.score_id,
        "createdAt": job.created_at,
    }


def _release_diff_summary(release) -> str:
    """从 manifest_json 生成差异摘要：新增/修改/删除了多少曲目文件。"""
    snapshot = _decode(release.manifest_json, {})
    added = snapshot.get("added", [])
    modified = snapshot.get("modified", [])
    deleted = snapshot.get("deleted", [])
    parts = []
    if added:
        parts.append(f"+{len(added)} 新增")
    if modified:
        parts.append(f"~{len(modified)} 修改")
    if deleted:
        parts.append(f"-{len(deleted)} 删除")
    return "，".join(parts) if parts else ("全量包" if release.type == "full" else "无变更")


def release_dict(release):
    with SessionLocal() as session:
        row = session.query(Setting).filter_by(key="active_release_id").first()
        active_id = int(row.value) if row and str(row.value).isdigit() else None
    return {
        "id": release.id,
        "active": release.id == active_id,
        "versionCode": release.version_code,
        "versionName": release.version_name,
        "type": release.type,
        "baseVersionCode": release.base_version_code,
        "package": Path(release.package_path).name,
        "notes": release.notes,
        "diffSummary": _release_diff_summary(release),
        "createdAt": release.created_at,
    }


def _range_response(data, request, media_type, download_name=None):
    """统一的 Range 响应：支持 bytes=start-end 和 bytes=-suffix。"""
    size = len(data)
    headers = {"Accept-Ranges": "bytes"}
    if download_name:
        headers["Content-Disposition"] = f'attachment; filename="{download_name}"'

    header = request.headers.get("range", "")
    match = re.match(r"bytes=(\d*)-(\d*)", header)
    if match:
        start_text, end_text = match.groups()
        if start_text:
            start = int(start_text)
            end = int(end_text) if end_text else size - 1
        else:
            suffix = int(end_text or "0")
            start = max(0, size - suffix)
            end = size - 1
        if start >= size or end < start:
            return Response(status_code=416, headers={"Content-Range": f"bytes */{size}"})
        end = min(end, size - 1)
        return Response(
            content=data[start : end + 1],
            status_code=206,
            media_type=media_type,
            headers={
                **headers,
                "Content-Range": f"bytes {start}-{end}/{size}",
                "Content-Length": str(end - start + 1),
            },
        )
    return Response(
        content=data,
        media_type=media_type,
        headers={**headers, "Content-Length": str(size)},
    )


def _version_name(version):
    return f"1.0.{version - 100}"


def _default_audio(bpm):
    return {
        "demo": None,
        "accompaniment": None,
        "metronome": None,
        "defaultTrack": "demo",
        "offsetMs": 0,
        "bpm": bpm,
    }


def _safe_name(name):
    return Path(name or "upload.bin").name


def _save_file(session, score_id, relative_path, data, kind):
    """落盘并写 score_files；同路径覆盖，保证 sha256 与字节一致。"""
    target = FILES_DIR / relative_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)

    row = session.query(ScoreFile).filter_by(path=relative_path).first()
    if row is None:
        row = ScoreFile(score_id=score_id, path=relative_path, kind=kind)
        session.add(row)
    else:
        row.score_id = score_id
        row.kind = kind
    row.sha256 = sha256_of(data)
    row.size = len(data)
    return row


# 封面允许的图片类型（扩展名 → media type），上传与取图共用
_COVER_MEDIA_TYPES = {
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".webp": "image/webp",
    ".gif": "image/gif",
}


def _cover_media_type(path: str) -> str:
    return _COVER_MEDIA_TYPES.get(Path(path).suffix.lower(), "application/octet-stream")


def _resolve_cover_file(session, score) -> Path:
    """封面落盘路径。未设置封面、文件记录缺失、文件丢失分别报明确错误，不静默兜底。"""
    if not score.cover_path:
        raise HTTPException(status_code=404, detail="该曲目没有封面")
    row = session.query(ScoreFile).filter_by(score_id=score.id, path=score.cover_path).first()
    if row is None:
        raise HTTPException(status_code=404, detail="封面文件记录不存在")
    source = FILES_DIR / row.path
    if not source.is_file():
        raise HTTPException(status_code=500, detail="封面文件丢失")
    return source


# ------------------------------------------------------------------ 认证

LOGIN_ATTEMPTS: dict[str, list[float]] = {}  # ip → [timestamps]
LOGIN_MAX_ATTEMPTS = int(os.environ.get("LOGIN_MAX_ATTEMPTS", "5"))
LOGIN_WINDOW_SECONDS = int(os.environ.get("LOGIN_WINDOW_SECONDS", "300"))


def _check_rate_limit(request: Request):
    import time

    ip = request.client.host if request.client else "unknown"
    now = time.time()
    attempts = LOGIN_ATTEMPTS.setdefault(ip, [])
    # 清理窗口外的记录
    LOGIN_ATTEMPTS[ip] = [t for t in attempts if now - t < LOGIN_WINDOW_SECONDS]
    if len(LOGIN_ATTEMPTS[ip]) >= LOGIN_MAX_ATTEMPTS:
        raise HTTPException(status_code=429, detail="登录尝试过于频繁，请稍后再试")
    LOGIN_ATTEMPTS[ip].append(now)


def _verify_password(stored: str, password: str) -> bool:
    """校验 bcrypt / 旧 SHA-256 密码，不修改数据库。"""
    import bcrypt as _bcrypt

    password_bytes = password.encode("utf-8")
    try:
        if stored.startswith("$2"):
            return _bcrypt.checkpw(password_bytes, stored.encode("utf-8"))
        digest = hashlib.sha256(password_bytes).hexdigest()
        return secrets.compare_digest(stored, digest)
    except ValueError:
        # bcrypt 对超过 72 字节的密码会抛 ValueError，按密码错误处理。
        return False


@api.post("/auth/login", response_model=LoginResponse)
def login(payload: LoginRequest, request: Request, response: Response):
    _check_rate_limit(request)
    import bcrypt as _bcrypt

    with SessionLocal() as session:
        user = session.query(AdminUser).filter_by(username=payload.username).first()
        if user is None or not _verify_password(user.password_hash, payload.password):
            raise HTTPException(status_code=401, detail="用户名或密码错误")

        if not user.password_hash.startswith("$2"):
            # 旧 SHA-256 hash 验证通过，升级为 bcrypt。
            user.password_hash = _bcrypt.hashpw(payload.password.encode("utf-8"), _bcrypt.gensalt()).decode("utf-8")
            session.commit()

    import time

    token = secrets.token_urlsafe(32)
    with SessionLocal() as session:
        session.query(AuthSession).filter(AuthSession.expires_at <= time.time()).delete()
        session.add(
            AuthSession(
                token_hash=sha256_of(token.encode()),
                username=payload.username,
                expires_at=int(time.time()) + SESSION_TTL_SECONDS,
            )
        )
        session.commit()

    # 设置 HttpOnly Cookie — Web 端使用 Cookie 认证
    response.set_cookie(
        key=COOKIE_NAME,
        value=token,
        httponly=True,
        samesite="strict",
        secure=COOKIE_SECURE,
        max_age=SESSION_TTL_SECONDS,
        path="/",
    )
    # 同时返回 JSON token — Android 端使用 Bearer 认证
    return LoginResponse(token=token, username=payload.username)


@api.post("/auth/logout")
def logout(
    request: Request,
    response: Response,
    credentials: HTTPAuthorizationCredentials | None = Depends(security),
    _user: str = Depends(require_login),
):
    token = _extract_token(request, credentials)
    if token:
        with SessionLocal() as session:
            session.query(AuthSession).filter_by(token_hash=sha256_of(token.encode())).delete()
            session.commit()
    response.delete_cookie(COOKIE_NAME, path="/")
    return {"ok": True}


@api.get("/auth/me")
def me(user: str = Depends(require_login)):
    return {"username": user}


@api.post("/auth/change-password")
def change_password(
    payload: ChangePasswordRequest,
    response: Response,
    user: str = Depends(require_login),
):
    import bcrypt as _bcrypt

    new_password_bytes = payload.new_password.encode("utf-8")
    if len(new_password_bytes) > 72:
        raise HTTPException(status_code=400, detail="新密码不能超过 72 字节")

    with SessionLocal() as session:
        admin = session.query(AdminUser).filter_by(username=user).first()
        if admin is None:
            raise HTTPException(status_code=404, detail="用户不存在")
        if not _verify_password(admin.password_hash, payload.current_password):
            raise HTTPException(status_code=400, detail="当前密码错误")
        if payload.current_password == payload.new_password:
            raise HTTPException(status_code=400, detail="新密码不能与当前密码相同")
        admin.password_hash = _bcrypt.hashpw(new_password_bytes, _bcrypt.gensalt()).decode("utf-8")
        session.commit()

    # 改密后让该用户所有旧会话立即失效，前端需重新登录。
    with SessionLocal() as session:
        session.query(AuthSession).filter_by(username=user).delete()
        session.commit()
    response.delete_cookie(COOKIE_NAME, path="/")
    return {"ok": True}


# ------------------------------------------------------------------ 导入


@api.post("/import/upload-batch")
async def import_upload_batch(
    files: list[UploadFile] = File(...),
    _user: str = Depends(require_login),
):
    """批量上传：一次选多个谱面，逐个解析，返回所有任务结果。"""
    results = []
    for f in files:
        data = await f.read()
        filename = _safe_name(f.filename)
        job_id = uuid.uuid4().hex
        (UPLOADS_DIR / f"{job_id}-{filename}").write_bytes(data)

        parsed = None
        error = None
        lower = filename.lower()
        if lower.endswith((".mid", ".midi")):
            try:
                parsed = inspect_midi(data, fallback_title=Path(filename).stem)
            except ScoreParseError as exc:
                error = str(exc)
            except Exception as exc:
                error = f"MIDI 解析失败：{exc}"
        elif lower.endswith((".musicxml", ".xml")):
            try:
                parsed = inspect_xml(data.decode("utf-8-sig"), fallback_title=Path(filename).stem)
            except UnicodeDecodeError:
                error = "谱面损坏：文件不是 UTF-8 文本"
            except ScoreParseError as exc:
                error = str(exc)
            except Exception as exc:
                error = f"谱面解析失败：{exc}"
        else:
            error = "谱面格式不支持：请上传 .musicxml、.xml、.mid 或 .midi 文件"

        status = "failed" if error else "parsed"
        with SessionLocal() as session:
            job = ImportJob(
                id=job_id,
                filename=filename,
                status=status,
                parsed_json=json.dumps(parsed, ensure_ascii=False) if parsed else None,
                error=error,
            )
            session.add(job)
            session.commit()
            session.refresh(job)
            results.append(job_dict(job))
    return results


@api.post("/import/upload")
async def import_upload(
    file: UploadFile = File(...),
    _user: str = Depends(require_login),
):
    data = await file.read()
    filename = _safe_name(file.filename)
    job_id = uuid.uuid4().hex
    (UPLOADS_DIR / f"{job_id}-{filename}").write_bytes(data)

    parsed = None
    error = None
    lower = filename.lower()
    if lower.endswith((".mid", ".midi")):
        try:
            parsed = inspect_midi(data, fallback_title=Path(filename).stem)
        except ScoreParseError as exc:
            error = str(exc)
        except Exception as exc:
            error = f"MIDI 解析失败：{exc}"
    elif lower.endswith((".musicxml", ".xml")):
        try:
            parsed = inspect_xml(data.decode("utf-8-sig"), fallback_title=Path(filename).stem)
        except UnicodeDecodeError:
            error = "谱面损坏：文件不是 UTF-8 文本"
        except ScoreParseError as exc:
            error = str(exc)
        except Exception as exc:
            error = f"谱面解析失败：{exc}"
    else:
        error = "谱面格式不支持：请上传 .musicxml、.xml、.mid 或 .midi 文件"

    status = "failed" if error else "parsed"
    with SessionLocal() as session:
        job = ImportJob(
            id=job_id,
            filename=filename,
            status=status,
            parsed_json=json.dumps(parsed, ensure_ascii=False) if parsed else None,
            error=error,
        )
        session.add(job)
        session.commit()
        session.refresh(job)
        return job_dict(job)


@api.get("/import/jobs")
def list_jobs(_user: str = Depends(require_login)):
    with SessionLocal() as session:
        jobs = session.query(ImportJob).order_by(ImportJob.created_at.desc()).all()
        return [job_dict(job) for job in jobs]


@api.get("/import/jobs/{job_id}")
def get_job(job_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        job = session.get(ImportJob, job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="导入任务不存在")
        return job_dict(job)


@api.post("/import/jobs/{job_id}/confirm")
def confirm_job(job_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        job = session.get(ImportJob, job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="导入任务不存在")
        if job.score_id:
            score = session.get(Score, job.score_id)
            if score is not None:
                return score_dict(score)
        if job.status != "parsed":
            raise HTTPException(status_code=400, detail=f"任务不可确认：{job.error or job.status}")

        parsed = _decode(job.parsed_json, {}) or {}
        score_id = f"score-{uuid.uuid4().hex[:10]}"
        source = UPLOADS_DIR / f"{job_id}-{job.filename}"
        if not source.is_file():
            raise HTTPException(status_code=500, detail="上传的谱面文件已丢失，请重新导入")

        lower_name = job.filename.lower()
        is_midi = lower_name.endswith((".mid", ".midi"))

        # MIDI 文件需要转换为 MusicXML，OSMD 只能渲染 MusicXML
        raw_bytes = source.read_bytes()
        if is_midi:
            from .midi_to_musicxml import convert as midi_to_xml

            title_hint = parsed.get("title") or "未命名曲目"
            try:
                xml_text = midi_to_xml(raw_bytes, title_hint)
            except Exception as exc:
                raise HTTPException(
                    status_code=400,
                    detail=f"MIDI 转 MusicXML 失败：{exc}",
                ) from exc
            score_bytes = xml_text.encode("utf-8")
        else:
            score_bytes = raw_bytes

        relative_path = f"scores/{score_id}.musicxml"

        bpm = int(parsed.get("bpm") or 120)
        score = Score(
            id=score_id,
            title=parsed.get("title") or "未命名曲目",
            composer=parsed.get("composer") or "未知作曲家",
            difficulty="beginner",
            key_signature="C major",
            time_signature="4/4",
            bpm=bpm,
            duration_sec=int(round(float(parsed.get("duration_sec") or 0))),
            pitch_low=int(parsed.get("pitch_low") or 21),
            pitch_high=int(parsed.get("pitch_high") or 108),
            tags_json=json.dumps(["后台导入"], ensure_ascii=False),
            score_path=relative_path,
            audio_json=json.dumps(_default_audio(bpm)),
            has_fingering=bool(parsed.get("has_fingering")),
            has_pedal=bool(parsed.get("has_pedal")),
            copyright="未标注",
            status="draft",
        )
        session.add(score)
        _save_file(session, score_id, relative_path, score_bytes, "scores")

        job.status = "confirmed"
        job.score_id = score_id
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.delete("/import/jobs/{job_id}")
def delete_job(job_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        job = session.get(ImportJob, job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="导入任务不存在")
        session.delete(job)
        session.commit()
    return {"ok": True}


# ------------------------------------------------------------------ 曲目


@api.get("/scores")
def list_scores(
    page: int = 1,
    page_size: int = 50,
    search: str | None = None,
    difficulty: str | None = None,
    status: str | None = None,
    _user: str = Depends(require_login),
):
    with SessionLocal() as session:
        query = session.query(Score)
        if search:
            pattern = f"%{search}%"
            query = query.filter(Score.title.ilike(pattern) | Score.composer.ilike(pattern))
        if difficulty:
            query = query.filter(Score.difficulty == difficulty)
        if status:
            query = query.filter(Score.status == status)
        total = query.count()
        scores = query.order_by(Score.sort_weight, Score.id).offset((page - 1) * page_size).limit(page_size).all()
        return {
            "items": [score_dict(score) for score in scores],
            "total": total,
            "page": page,
            "pageSize": page_size,
        }


@api.post("/scores")
def create_score(payload: CreateScoreRequest, _user: str = Depends(require_login)):
    score_id = f"score-{uuid.uuid4().hex[:10]}"
    score = Score(
        id=score_id,
        title=payload.title.strip(),
        score_path=payload.score_path or f"scores/{score_id}.musicxml",
        status="draft",
    )
    with SessionLocal() as session:
        session.add(score)
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.get("/scores/{score_id}")
def get_score(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        return score_dict(score)


EDITABLE = {
    "title": "title",
    "composer": "composer",
    "arranger": "arranger",
    "difficulty": "difficulty",
    "keySignature": "key_signature",
    "timeSignature": "time_signature",
    "bpm": "bpm",
    "durationSec": "duration_sec",
    "pitchLow": "pitch_low",
    "pitchHigh": "pitch_high",
    "coverPath": "cover_path",
    "midiPath": "midi_path",
    "copyright": "copyright",
    "sortWeight": "sort_weight",
}

EDITABLE_BY_FIELD = {
    "title": "title",
    "composer": "composer",
    "arranger": "arranger",
    "difficulty": "difficulty",
    "key_signature": "key_signature",
    "time_signature": "time_signature",
    "bpm": "bpm",
    "duration_sec": "duration_sec",
    "pitch_low": "pitch_low",
    "pitch_high": "pitch_high",
    "cover_path": "cover_path",
    "midi_path": "midi_path",
    "copyright": "copyright",
    "sort_weight": "sort_weight",
}


@api.patch("/scores/{score_id}")
def patch_score(
    score_id: str,
    payload: PatchScoreRequest,
    _user: str = Depends(require_login),
):
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        updates = payload.model_dump(exclude_unset=True, by_alias=False)
        tags = updates.pop("tags", None)
        for field_name, value in updates.items():
            column = EDITABLE_BY_FIELD.get(field_name)
            if column:
                setattr(score, column, value)
        if tags is not None:
            score.tags_json = json.dumps(tags, ensure_ascii=False)
        score.updated_at = now_iso()
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.post("/scores/{score_id}/publish")
def publish_score(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        score_file = session.query(ScoreFile).filter_by(score_id=score_id, path=score.score_path).first()
        if score_file is None or not (FILES_DIR / score.score_path).is_file():
            raise HTTPException(status_code=400, detail="发布前必须上传有效谱面文件")
        try:
            parsed = inspect_xml((FILES_DIR / score.score_path).read_text("utf-8-sig"), fallback_title=score.title)
        except Exception as exc:
            raise HTTPException(status_code=400, detail=f"谱面校验失败：{exc}") from exc
        score.bpm = int(parsed.get("bpm", score.bpm))
        score.duration_sec = int(round(parsed.get("duration_sec", score.duration_sec)))
        score.pitch_low = int(parsed.get("pitch_low", score.pitch_low))
        score.pitch_high = int(parsed.get("pitch_high", score.pitch_high))
        score.has_fingering = bool(parsed.get("has_fingering", score.has_fingering))
        score.has_pedal = bool(parsed.get("has_pedal", score.has_pedal))
        score.status = "published"
        score.updated_at = now_iso()
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.post("/scores/{score_id}/archive")
def archive_score(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        score.status = "archived"
        score.updated_at = now_iso()
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.delete("/scores/{score_id}")
def delete_score(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        paths = [file.path for file in score.files]
        session.delete(score)
        session.commit()
    for relative_path in paths:
        target = FILES_DIR / relative_path
        if target.is_file():
            target.unlink()
    return {"ok": True}


@api.get("/scores/{score_id}/files")
def list_score_files(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        if session.get(Score, score_id) is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        files = session.query(ScoreFile).filter_by(score_id=score_id).all()
        return [{"path": f.path, "kind": f.kind, "sha256": f.sha256, "size": f.size} for f in files]


@api.post("/scores/{score_id}/files")
async def upload_score_file(
    score_id: str,
    kind: str = Form(...),
    track: str | None = Form(None),
    file: UploadFile = File(...),
    _user: str = Depends(require_login),
):
    if kind == "audio":
        raise HTTPException(
            status_code=400,
            detail="音频必须走 /api/scores/{id}/audio，后台会自动转码为 AAC/M4A",
        )
    if kind not in ("score", "cover", "midi"):
        raise HTTPException(status_code=400, detail="文件类型不支持")
    data = await file.read()
    name = _safe_name(file.filename)
    if kind == "score":
        relative_path = f"scores/{score_id}.musicxml"
    elif kind == "cover":
        suffix = Path(name).suffix.lower()
        if suffix and suffix not in _COVER_MEDIA_TYPES:
            raise HTTPException(status_code=400, detail="封面只支持 png/jpg/webp/gif 图片")
        relative_path = f"covers/{score_id}{suffix or '.webp'}"
    else:
        relative_path = f"midi/{score_id}.mid"

    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        _save_file(session, score_id, relative_path, data, kind)
        if kind == "score":
            score.score_path = relative_path
        elif kind == "cover":
            score.cover_path = relative_path
        else:
            score.midi_path = relative_path
        score.updated_at = now_iso()
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.get("/scores/{score_id}/cover")
def admin_score_cover(score_id: str, _user: str = Depends(require_login)):
    """后台预览封面（草稿/归档也可看，便于发布前确认）。"""
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        source = _resolve_cover_file(session, score)
    return FileResponse(
        str(source),
        media_type=_cover_media_type(source.name),
        filename=source.name,
    )


# ------------------------------------------------------------------ 音频

TRACKS = ("demo", "accompaniment", "metronome")


@api.post("/scores/{score_id}/audio")
async def upload_audio(
    score_id: str,
    track: str = Form(...),
    offset_ms: int = Form(0, alias="offsetMs"),
    file: UploadFile = File(...),
    _user: str = Depends(require_login),
):
    """上传音频 → ffmpeg 转 AAC/M4A → 写 score_files 与 audio_json。

    失败时原曲目的 audio_json 不变，管理员可以重试。
    """
    if track not in TRACKS:
        raise HTTPException(status_code=400, detail="音轨必须是 demo/accompaniment/metronome")

    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        bitrate, _warn_mb = _audio_settings(session)

    data = await file.read()
    if not data:
        raise HTTPException(status_code=400, detail="音频文件为空，请选择有效的音频")

    temp_path = UPLOADS_DIR / f"audio-{uuid.uuid4().hex}-{_safe_name(file.filename)}"
    temp_path.write_bytes(data)
    relative_path = f"audio/{score_id}/{track}.m4a"
    target = FILES_DIR / relative_path

    try:
        info = transcode_to_m4a(temp_path, target, bitrate=bitrate)
    except AudioError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    finally:
        temp_path.unlink(missing_ok=True)

    converted = target.read_bytes()
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        _save_file(session, score_id, relative_path, converted, "audio")
        audio = _decode(score.audio_json, _default_audio(score.bpm))
        audio[track] = relative_path
        audio["offsetMs"] = offset_ms
        audio["durationSec"] = info["durationSec"]
        audio["bitrate"] = info["bitrate"]
        score.audio_json = json.dumps(audio, ensure_ascii=False)
        score.updated_at = now_iso()
        session.commit()

    return {
        "ok": True,
        "track": track,
        "path": relative_path,
        "codec": info["codec"],
        "sampleRate": info["sampleRate"],
        "durationSec": info["durationSec"],
        "bitrate": info["bitrate"],
        "size": info["size"],
        "sha256": sha256_of(converted),
    }


@api.patch("/scores/{score_id}/audio")
def patch_audio(
    score_id: str,
    payload: PatchAudioRequest,
    _user: str = Depends(require_login),
):
    """对齐参数：音频延迟 offsetMs、默认音源 defaultTrack、BPM。"""
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        audio = _decode(score.audio_json, _default_audio(score.bpm))
        if payload.offset_ms is not None:
            audio["offsetMs"] = payload.offset_ms
        if payload.default_track is not None:
            audio["defaultTrack"] = payload.default_track
        if payload.bpm is not None:
            score.bpm = payload.bpm
            audio["bpm"] = score.bpm
        score.audio_json = json.dumps(audio, ensure_ascii=False)
        score.updated_at = now_iso()
        session.commit()
        session.refresh(score)
        return score_dict(score)


@api.get("/scores/{score_id}/audio/stats")
def audio_stats(score_id: str, _user: str = Depends(require_login)):
    """单曲音频体积与时长对齐统计。"""
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        audio = _decode(score.audio_json, _default_audio(score.bpm))
        rows = session.query(ScoreFile).filter_by(score_id=score_id, kind="audio").all()
        tracks = {}
        total = 0
        for track in TRACKS:
            path = audio.get(track)
            if not path:
                continue
            row = next((f for f in rows if f.path == path), None)
            duration = 0.0
            if row:
                target = FILES_DIR / row.path
                if target.is_file():
                    try:
                        duration = probe_audio(target)["durationSec"]
                    except AudioError:
                        duration = 0.0
            size = row.size if row else 0
            total += size
            tracks[track] = {
                "path": path,
                "size": size,
                "audioDurationSec": duration,
            }
    score_duration = float(score.duration_sec)
    delta = 0.0
    if tracks:
        deltas = [t["audioDurationSec"] - score_duration for t in tracks.values()]
        delta = max(deltas, key=abs)
    return {
        "scoreId": score_id,
        "scoreDurationSec": score_duration,
        "audioDurationSec": max((t["audioDurationSec"] for t in tracks.values()), default=0.0),
        "deltaSec": round(delta, 3),
        "offsetMs": int(audio.get("offsetMs") or 0),
        "tracks": tracks,
        "totalBytes": total,
    }


@api.get("/scores/{score_id}/audio/{track}/stream")
def stream_audio(
    score_id: str,
    track: str,
    request: Request,
    _user: str = Depends(require_login),
):
    """试听与其余 API 使用同一会话校验，不接受 URL 中的令牌。"""
    if track not in TRACKS:
        raise HTTPException(status_code=404, detail="音轨不存在")

    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        audio = _decode(score.audio_json, _default_audio(score.bpm))
        path = audio.get(track)
    if not path:
        raise HTTPException(status_code=404, detail="这首曲目还没有这个音轨")

    target = FILES_DIR / path
    if not target.is_file():
        raise HTTPException(status_code=404, detail="音频文件已丢失")

    size = target.stat().st_size
    headers = {"Accept-Ranges": "bytes"}
    range_header = request.headers.get("range", "")
    match = re.match(r"bytes=(\d+)-(\d*)", range_header)
    if match:
        start = int(match.group(1))
        end = int(match.group(2)) if match.group(2) else size - 1
        if start >= size or end < start:
            return Response(
                status_code=416,
                headers={"Content-Range": f"bytes */{size}"},
            )
        end = min(end, size - 1)
        length = end - start + 1
        with open(target, "rb") as f:
            f.seek(start)
            chunk = f.read(length)
        return Response(
            content=chunk,
            status_code=206,
            media_type="audio/mp4",
            headers={
                **headers,
                "Content-Range": f"bytes {start}-{end}/{size}",
                "Content-Length": str(length),
            },
        )
    return FileResponse(
        path=target,
        media_type="audio/mp4",
        headers={**headers, "Content-Length": str(size)},
    )


# ------------------------------------------------------------------ 预览


def _score_xml(session, score_id):
    score = session.get(Score, score_id)
    if score is None:
        raise HTTPException(status_code=404, detail="曲目不存在")
    row = session.query(ScoreFile).filter_by(score_id=score_id, path=score.score_path).first()
    if row is None:
        raise HTTPException(status_code=400, detail="曲目还没有谱面文件")
    source = FILES_DIR / row.path
    if not source.is_file():
        raise HTTPException(status_code=500, detail="谱面文件已丢失")
    return score, source.read_text("utf-8")


@api.get("/scores/{score_id}/preview/score")
def preview_score(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        score, text = _score_xml(session, score_id)
    return {
        "scoreId": score.id,
        "title": score.title,
        "composer": score.composer,
        "scorePath": score.score_path,
        "musicxml": text,
    }


@api.get("/scores/{score_id}/preview/falling")
def preview_falling(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        _score, text = _score_xml(session, score_id)
    try:
        timeline = build_timeline(text)
    except ScoreParseError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {
        "bpm": timeline["bpm"],
        "durationSec": timeline["durationSec"],
        "notes": [
            {
                "startSec": item["startSec"],
                "durSec": item["durSec"],
                "midi": item["midi"],
                "hand": item["hand"],
                "measure": item["measure"],
            }
            for item in timeline["notes"]
        ],
    }


@api.get("/scores/{score_id}/preview/timeline")
def preview_timeline(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        _score, text = _score_xml(session, score_id)
    try:
        return build_timeline(text)
    except ScoreParseError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


# ------------------------------------------------------------------ 校验与修正


def _validation_dict(row):
    return {
        "id": row.id,
        "scoreId": row.score_id,
        "category": row.category,
        "level": row.level,
        "message": row.message,
        "location": row.location,
        "resolved": row.resolved,
    }


@api.post("/scores/{score_id}/validate")
def validate_score_endpoint(score_id: str, _user: str = Depends(require_login)):
    """重新校验曲谱，旧结果先清掉；每次校验生成一批新记录。"""
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        row = session.query(ScoreFile).filter_by(score_id=score_id, path=score.score_path).first()
        if row is None:
            raise HTTPException(status_code=400, detail="曲目还没有谱面文件")
        source = FILES_DIR / row.path
        if not source.is_file():
            raise HTTPException(status_code=500, detail="谱面文件已丢失")

        try:
            issues = validate_score(source.read_text("utf-8"))
        except ScoreParseError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        session.query(ValidationResult).filter_by(score_id=score_id).delete()
        results = []
        for item in issues:
            entry = ValidationResult(
                score_id=score_id,
                category=item["category"],
                level=item["level"],
                message=item["message"],
                location=item.get("location", ""),
                resolved=False,
            )
            session.add(entry)
            results.append(entry)
        session.commit()
        return [_validation_dict(item) for item in results]


@api.get("/scores/{score_id}/validation")
def list_validation(score_id: str, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        rows = (
            session.query(ValidationResult)
            .filter_by(score_id=score_id, resolved=False)
            .order_by(ValidationResult.id)
            .all()
        )
        return [_validation_dict(row) for row in rows]


@api.patch("/validation/{result_id}")
def resolve_validation(
    result_id: int,
    payload: ResolveValidationRequest,
    _user: str = Depends(require_login),
):
    with SessionLocal() as session:
        row = session.get(ValidationResult, result_id)
        if row is None:
            raise HTTPException(status_code=404, detail="校验结果不存在")
        row.resolved = payload.resolved
        session.commit()
        session.refresh(row)
        return _validation_dict(row)


@api.get("/validation/summary")
def validation_summary(_user: str = Depends(require_login)):
    with SessionLocal() as session:
        rows = session.query(ValidationResult).all()
        unresolved = [row for row in rows if not row.resolved]
        by_category = {}
        for row in unresolved:
            by_category[row.category] = by_category.get(row.category, 0) + 1
        return {
            "total": len(rows),
            "unresolved": len(unresolved),
            "resolved": len(rows) - len(unresolved),
            "byCategory": by_category,
        }


# ------------------------------------------------------------------ 打包


def _build_catalog(session, version):
    scores = session.query(Score).filter(Score.status == "published").all()
    score_ids = {row.id for row in scores}
    available = {row.path for row in session.query(ScoreFile).filter(ScoreFile.score_id.in_(score_ids)).all()}
    entries = []
    for score in scores:
        # catalog 只能引用真实存在的文件，否则 App 合并后会整库读取失败
        if score.score_path not in available:
            continue
        audio = _decode(score.audio_json, _default_audio(score.bpm))
        for kind in ("demo", "accompaniment", "metronome"):
            if audio.get(kind) and audio[kind] not in available:
                audio[kind] = None
        entries.append(
            {
                "id": score.id,
                "title": score.title,
                "composer": score.composer,
                "arranger": score.arranger or "",
                "difficulty": score.difficulty,
                "keySignature": score.key_signature,
                "timeSignature": score.time_signature,
                "bpm": score.bpm,
                "durationSec": score.duration_sec,
                "pitchRange": {"low": score.pitch_low, "high": score.pitch_high},
                "tags": _decode(score.tags_json, []),
                "coverPath": score.cover_path if score.cover_path in available else "",
                "scorePath": score.score_path,
                "midiPath": score.midi_path if score.midi_path in available else "",
                "audio": audio,
                "hasFingering": score.has_fingering,
                "hasPedal": score.has_pedal,
                "copyright": score.copyright,
                "sortWeight": score.sort_weight,
                "createdAt": score.created_at,
                "updatedAt": score.updated_at,
            }
        )
    return {
        "schemaVersion": 1,
        "libraryId": LIBRARY_ID,
        "versionCode": version,
        "scores": entries,
    }


@api.post("/releases/build")
def build_release(
    payload: dict | None = Body(default=None),
    _user: str = Depends(require_login),
):
    return _build_release(payload or {})


def _build_release(payload, restore_id=None):
    notes = str((payload or {}).get("notes", ""))
    force_full = bool((payload or {}).get("full", False))
    with SessionLocal() as session:
        setting = session.query(Setting).filter_by(key="current_version").first()
        last = session.query(Release).order_by(Release.version_code.desc()).first()
        base_version = max(int(setting.value) if setting else 100, last.version_code if last else 0)
        version = base_version + 1
        version_name = _version_name(version)

        files, owner = {}, {}
        catalog = {}
        if restore_id is None:
            published_ids = [row.id for row in session.query(Score).filter_by(status="published")]
            file_rows = (
                session.query(ScoreFile).filter(ScoreFile.score_id.in_(published_ids)).order_by(ScoreFile.path).all()
            )
            files = {}
            owner = {}
            for row in file_rows:
                target = FILES_DIR / row.path
                if not target.is_file():
                    raise HTTPException(status_code=500, detail=f"曲目文件缺失：{row.path}")
                files[row.path] = target.read_bytes()
                owner[row.path] = row.score_id

            catalog = _build_catalog(session, version)
        if restore_id is not None:
            restored = session.get(Release, restore_id)
            if restored is None:
                raise HTTPException(status_code=404, detail="版本不存在")
            catalog = _decode(restored.manifest_json, {}).get("catalog")
            if not catalog or not snapshot_directory(restored.version_code).is_dir():
                raise HTTPException(status_code=409, detail="旧版没有完整在线快照，请先导入旧版完整曲库后重新发布")
            files, owner = {}, {}
            for row in restored.files:
                if row.path == "catalog.json":
                    continue
                resource = snapshot_directory(restored.version_code) / row.path
                files[row.path] = resource.read_bytes()
                owner[row.path] = row.score_id
            catalog = {**catalog, "versionCode": version}
        for entry in catalog["scores"]:
            related = {path: sha256_of(data) for path, data in files.items() if owner.get(path) == entry["id"]}
            entry["contentVersion"] = sha256_of(json.dumps(related, sort_keys=True).encode())
        catalog_bytes = json.dumps(catalog, ensure_ascii=False, indent=2).encode("utf-8")
        files["catalog.json"] = catalog_bytes
        owner["catalog.json"] = ""

        deleted = []
        if last is None or force_full:
            pack = build_full_pack(LIBRARY_ID, version, version_name, files)
            release_type = "full"
            base_version_code = 0
        else:
            previous = {f.path: f.sha256 for f in last.files}
            previous_owner = {f.path: f.score_id for f in last.files}
            changed = {path: data for path, data in files.items() if previous.get(path) != sha256_of(data)}
            removed = sorted(set(previous) - set(files))
            groups = {}
            for path in removed:
                groups.setdefault(previous_owner.get(path, ""), []).append(path)
            deleted = [{"scoreId": score_id, "paths": paths} for score_id, paths in sorted(groups.items())]
            pack = build_patch_pack(
                LIBRARY_ID,
                last.version_code,
                version,
                version_name,
                changed,
                deleted,
                notes,
            )
            release_type = "patch"
            base_version_code = last.version_code

        package_name = (
            f"library_full_v{version}.zip"
            if release_type == "full"
            else f"library_patch_{base_version_code}_{version}.zip"
        )
        zip_path = PACKAGES_DIR / package_name
        # 增量包只放变更文件 + catalog，别把整库塞进去（否则「增量」等于全量）
        if release_type == "full":
            zip_payload = files
        else:
            zip_payload = dict(changed)
            zip_payload["catalog.json"] = catalog_bytes
        with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as archive:
            for path, data in zip_payload.items():
                archive.writestr(path, data)
            archive.writestr("pack.json", json.dumps(pack, ensure_ascii=False, indent=2).encode("utf-8"))

        manifest = build_manifest(
            LIBRARY_ID,
            version,
            version_name,
            package_name,
            zip_path.read_bytes(),
            notes,
        )

        # 清单里带上包类型，App 才能在「强制全量」时走整库替换而不是逐曲合并。
        manifest["type"] = release_type

        previous_manifest = _decode(last.manifest_json, {}).get("manifest", {}) if last else {}
        score_versions = dict(previous_manifest.get("scoreVersions") or {})
        if last is None or force_full:
            touched = {entry["id"] for entry in catalog["scores"]}
        else:
            touched = {owner[path] for path in changed if owner.get(path)}
        previous_entries = {
            entry["id"]: entry
            for entry in (_decode(last.manifest_json, {}).get("catalog", {}).get("scores", []) if last else [])
        }

        def meaningful(entry):
            return {k: v for k, v in entry.items() if k != "updatedAt"}

        touched.update(
            entry["id"]
            for entry in catalog["scores"]
            if meaningful(entry) != meaningful(previous_entries.get(entry["id"], {}))
        )
        removed_ids = set(previous_entries) - {entry["id"] for entry in catalog["scores"]}
        for score_id in touched:
            score_versions[score_id] = version
        manifest["scoreVersions"] = score_versions
        manifest["changedScores"] = sorted(touched)
        manifest["deletedScores"] = sorted({item["scoreId"] for item in deleted if item["scoreId"]} | removed_ids)

        # 每首变更曲目单独打一个包：只含该曲文件，catalog 仍是完整快照，
        # 这样 App 可以逐曲下载，最后用同一个 PackMerger 一次性合并。
        score_packages = dict(previous_manifest.get("scorePackages") or {})
        score_base = last.version_code if last else 0
        for score_id in sorted(touched):
            payload = {path: data for path, data in files.items() if owner.get(path) == score_id}
            if not payload:
                continue
            payload["catalog.json"] = catalog_bytes
            score_pack = build_patch_pack(
                LIBRARY_ID,
                score_base,
                version,
                version_name,
                payload,
                [],
                notes,
                score_id=score_id,
            )
            safe_id = re.sub(r"[^A-Za-z0-9_-]", "_", score_id)
            score_name = f"library_score_{safe_id}_v{version}.zip"
            score_zip = PACKAGES_DIR / score_name
            with zipfile.ZipFile(score_zip, "w", zipfile.ZIP_DEFLATED) as archive:
                for path, data in payload.items():
                    archive.writestr(path, data)
                archive.writestr(
                    "pack.json",
                    json.dumps(score_pack, ensure_ascii=False, indent=2).encode("utf-8"),
                )
            score_bytes = score_zip.read_bytes()
            score_packages[score_id] = {
                "versionCode": version,
                "baseVersionCode": score_base,
                "package": score_name,
                "sha256": sha256_of(score_bytes),
                "size": len(score_bytes),
            }
        current_ids = {entry["id"] for entry in catalog["scores"]}
        for stale_id in [item for item in score_packages if item not in current_ids]:
            score_packages.pop(stale_id, None)
        manifest["scorePackages"] = score_packages

        write_snapshot(version, files)

        snapshot = json.dumps({"pack": pack, "catalog": catalog, "manifest": manifest}, ensure_ascii=False)
        release = Release(
            version_code=version,
            version_name=version_name,
            type=release_type,
            base_version_code=base_version_code,
            package_path=str(zip_path),
            manifest_json=snapshot,
            notes=notes,
        )
        session.add(release)
        session.flush()
        for path, data in files.items():
            session.add(
                ReleaseFile(
                    release_id=release.id,
                    score_id=owner.get(path, ""),
                    path=path,
                    sha256=sha256_of(data),
                    size=len(data),
                    kind=path.split("/")[0],
                )
            )
        for item in deleted:
            session.add(
                ReleaseDeleted(
                    release_id=release.id,
                    score_id=item["scoreId"],
                    paths_json=json.dumps(item["paths"], ensure_ascii=False),
                )
            )
        if setting is None:
            session.add(Setting(key="current_version", value=str(version)))
        else:
            setting.value = str(version)
        active = session.query(Setting).filter_by(key="active_release_id").first()
        if active is None:
            session.add(Setting(key="active_release_id", value=str(release.id)))
        else:
            active.value = str(release.id)
        session.commit()
        session.refresh(release)
        temporary_manifest = LIBRARY_DIR / "manifest.json.tmp"
        temporary_manifest.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
        temporary_manifest.replace(LIBRARY_DIR / "manifest.json")
        result = release_dict(release)
        result["size"] = len(zip_path.read_bytes())
        return result


@api.get("/releases/size-estimate")
def size_estimate(_user: str = Depends(require_login)):
    """打包前体积统计：总量、音频占比、是否超过预警阈值。"""
    with SessionLocal() as session:
        bitrate, warn_mb = _audio_settings(session)
        rows = session.query(ScoreFile).all()
        audio_bytes = sum(row.size for row in rows if row.kind == "audio")
        other_bytes = sum(row.size for row in rows if row.kind != "audio")
    total_bytes = audio_bytes + other_bytes
    return {
        "totalBytes": total_bytes,
        "audioBytes": audio_bytes,
        "otherBytes": other_bytes,
        "audioRatio": round(audio_bytes / total_bytes, 4) if total_bytes else 0.0,
        "warnThresholdMb": warn_mb,
        "overThreshold": total_bytes > warn_mb * 1024 * 1024,
        "audioBitrate": bitrate,
    }


@api.get("/releases/current")
def current_release(_user: str = Depends(require_login)):
    with SessionLocal() as session:
        row = session.query(Setting).filter_by(key="active_release_id").first()
        release = None
        if row and str(row.value).isdigit():
            release = session.get(Release, int(row.value))
        if release is None:
            release = session.query(Release).order_by(Release.version_code.desc()).first()
        if release is None:
            raise HTTPException(status_code=404, detail="还没有发布过版本")
        return release_dict(release)


@api.get("/releases")
def list_releases(_user: str = Depends(require_login)):
    with SessionLocal() as session:
        releases = session.query(Release).order_by(Release.version_code.desc()).all()
        return [release_dict(release) for release in releases]


@api.get("/releases/{release_id}")
def get_release(release_id: int, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        release = session.get(Release, release_id)
        if release is None:
            raise HTTPException(status_code=404, detail="版本不存在")
        result = release_dict(release)
        result["snapshot"] = _decode(release.manifest_json, {})
        return result


@api.get("/releases/{release_id}/download")
def download_release(release_id: int, _user: str = Depends(require_login)):
    with SessionLocal() as session:
        release = session.get(Release, release_id)
        if release is None:
            raise HTTPException(status_code=404, detail="版本不存在")
        path = Path(release.package_path)
    if not path.is_file():
        raise HTTPException(status_code=404, detail="安装包文件已丢失")
    return FileResponse(path, filename=path.name, media_type="application/zip")


@api.post("/releases/{release_id}/rollback")
def rollback_release(release_id: int, _user: str = Depends(require_login)):
    result = _build_release({"full": True, "notes": f"恢复版本 {release_id} 的内容"}, restore_id=release_id)
    return {"ok": True, "versionCode": result["versionCode"], "activeReleaseId": result["id"]}


# ------------------------------------------------------------------ 备份


@api.get("/backup/export")
def backup_export(_user: str = Depends(require_login)):
    """导出数据库、曲目文件、manifest 与已发布包，供本地留存。"""
    buffer = io.BytesIO()
    with tempfile.TemporaryDirectory(prefix="piano-backup-") as tmp:
        snapshot_db = Path(tmp) / "piano.db"
        if DB_PATH.is_file():
            source = sqlite3.connect(DB_PATH)
            target = sqlite3.connect(snapshot_db)
            source.backup(target)
            target.close()
            source.close()
            with closing(sqlite3.connect(snapshot_db)) as sanitized:
                sanitized.execute("DELETE FROM auth_sessions")
                sanitized.commit()
        with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
            if snapshot_db.is_file():
                archive.write(snapshot_db, "piano.db")
            manifest_path = LIBRARY_DIR / "manifest.json"
            if manifest_path.is_file():
                archive.write(manifest_path, "library/manifest.json")
            for path in sorted(FILES_DIR.rglob("*")):
                if path.is_file():
                    archive.write(path, "files/" + path.relative_to(FILES_DIR).as_posix())
            for path in sorted(PACKAGES_DIR.glob("*.zip")):
                archive.write(path, "packages/" + path.name)
            for folder, prefix in [
                (SOUNDFONT_DIR, "soundfont"),
                (UPLOADS_DIR, "uploads"),
                (LIBRARY_DIR / "snapshots", "snapshots"),
            ]:
                for path in sorted(folder.rglob("*")):
                    if path.is_file():
                        archive.write(path, prefix + "/" + path.relative_to(folder).as_posix())

    return Response(
        content=buffer.getvalue(),
        media_type="application/zip",
        headers={"Content-Disposition": 'attachment; filename="piano-backup.zip"'},
    )


@api.post("/backup/import")
async def backup_import(
    file: UploadFile = File(...),
    _user: str = Depends(require_login),
):
    """从备份恢复：先校验，再整体替换数据库与文件。"""
    data = await file.read()
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            names = archive.namelist()
            if len(names) > 20000 or sum(info.file_size for info in archive.infolist()) > 2 * 1024**3:
                raise ValueError("备份解压大小或文件数超限")
            if any(Path(name).is_absolute() or ".." in Path(name).parts or "\\" in name for name in names):
                raise ValueError("备份包含非法路径")
            if "piano.db" not in names:
                raise ValueError("备份缺少 piano.db")
            with tempfile.TemporaryDirectory(prefix="piano-restore-") as tmp:
                root = Path(tmp)
                archive.extractall(root)
                score_count = restore_staged(root)
    except (zipfile.BadZipFile, ValueError, sqlite3.Error, OSError) as exc:
        raise HTTPException(status_code=400, detail=f"备份文件无效：{exc}") from exc

    return {"ok": True, "scoreCount": score_count}


# ------------------------------------------------------------------ 设置


@api.get("/settings")
def get_settings(_user: str = Depends(require_login)):
    with SessionLocal() as session:
        return {row.key: row.value for row in session.query(Setting).all()}


@api.patch("/settings")
def patch_settings(payload: PatchSettingsRequest, _user: str = Depends(require_login)):
    extras = payload.model_extra or {}
    with SessionLocal() as session:
        for key, value in extras.items():
            row = session.query(Setting).filter_by(key=str(key)).first()
            if row is None:
                session.add(Setting(key=str(key), value=str(value)))
            else:
                row.value = str(value)
        session.commit()
        return {row.key: row.value for row in session.query(Setting).all()}


app.include_router(api)


# ------------------------------------------------------------------ App 静态服务


@app.get("/library/health")
def library_health():
    snapshot, version = _active_snapshot()
    manifest = snapshot.get("manifest", {})
    return {
        "ok": True,
        "libraryId": LIBRARY_ID,
        "versionCode": version or 0,
        "versionName": manifest.get("latestVersionName", ""),
    }


# ------------------------------------------------------------------ App 在线 API
# 这些接口供 App 直接访问（无需管理员登录），实现"在线曲库"功能。
# App 启动时拉取 catalog → 展示列表 → 用户点击时按需下载谱面/音频。


def _active_snapshot():
    with SessionLocal() as session:
        setting = session.get(Setting, "active_release_id")
        release = session.get(Release, int(setting.value)) if setting else None
        if release is None:
            return {"catalog": {"scores": []}}, None
        return _decode(release.manifest_json, {}), release.version_code


def _published_resource(score_id, key, track=None, version=None):
    if version is None:
        snapshot, version = _active_snapshot()
    else:
        with SessionLocal() as session:
            release = session.query(Release).filter_by(version_code=version).first()
            if release is None:
                raise HTTPException(status_code=404, detail="发布版本不存在")
            snapshot = _decode(release.manifest_json, {})
    entry = next((item for item in snapshot.get("catalog", {}).get("scores", []) if item["id"] == score_id), None)
    if entry is None:
        raise HTTPException(status_code=404, detail="曲目不在当前发布版本中")
    relative = (entry.get("audio") or {}).get(track) if track else entry.get(key)
    if not relative:
        raise HTTPException(status_code=404, detail="该曲目没有这个资源")
    root = snapshot_directory(version).resolve()
    path = (root / relative).resolve()
    if not path.is_relative_to(root) or not path.is_file():
        raise HTTPException(status_code=404, detail="发布资源缺失，请重新发布完整曲库")
    return path


@app.get("/app/catalog")
def app_catalog():
    return _active_snapshot()[0].get("catalog", {"scores": []})


@app.get("/app/scores/{score_id}/xml")
def app_score_xml(score_id: str, version: int | None = None):
    return FileResponse(_published_resource(score_id, "scorePath", version=version), media_type="application/xml")


@app.get("/app/scores/{score_id}/cover")
def app_score_cover(score_id: str, version: int | None = None):
    path = _published_resource(score_id, "coverPath", version=version)
    return FileResponse(path, media_type=_cover_media_type(path.name))


@app.get("/app/scores/{score_id}/audio/{track}")
def app_score_audio(score_id: str, track: str, request: Request, version: int | None = None):
    if track not in ("demo", "accompaniment", "metronome"):
        raise HTTPException(status_code=400, detail="无效音轨")
    return FileResponse(_published_resource(score_id, "audio", track, version=version), media_type="audio/mp4")


@app.get("/library/manifest.json")
def library_manifest():
    manifest = _active_snapshot()[0].get("manifest")
    if not manifest:
        raise HTTPException(status_code=404, detail="还没有发布过曲库包")
    return manifest


@app.get("/library/scores/{filename}")
def library_score_package(filename: str, request: Request):
    name = Path(filename).name
    if name != filename or ".." in filename:
        raise HTTPException(status_code=400, detail="非法的单曲包名")
    path = PACKAGES_DIR / name
    if not path.is_file():
        raise HTTPException(status_code=404, detail="单曲包不存在")
    return FileResponse(path, media_type="application/zip", filename=name)


@app.get("/library/packages/{filename}")
def library_package(filename: str, request: Request):
    name = Path(filename).name
    if name != filename or ".." in filename:
        raise HTTPException(status_code=400, detail="非法的包名")
    path = PACKAGES_DIR / name
    if not path.is_file():
        raise HTTPException(status_code=404, detail="曲库包不存在")
    return FileResponse(path, media_type="application/zip", filename=name)


# ------------------------------------------------------------------ SoundFont 音色文件
# App 启动时下载 SF2 钢琴音色，放在 data/soundfont/ 目录下。


@app.get("/app/soundfonts")
def app_soundfont_list():
    """返回服务器上所有可用的 SF2 音色列表。"""
    items = []
    for f in sorted(SOUNDFONT_DIR.iterdir()):
        if f.is_file() and f.suffix.lower() == ".sf2":
            # 尝试读取同名 .json 描述文件
            desc_file = f.with_suffix(".json")
            desc = {}
            if desc_file.is_file():
                desc = _decode(desc_file.read_text("utf-8"), {}) or {}
            items.append(
                {
                    "filename": f.name,
                    "size": f.stat().st_size,
                    "label": desc.get("label", f.stem),
                    "description": desc.get("description", ""),
                    "downloadUrl": f"/app/soundfont/{f.name}",
                }
            )
    return {"soundfonts": items}


@app.get("/app/soundfont/{filename}")
def app_soundfont(filename: str, request: Request):
    """提供 SF2 钢琴音色文件下载，支持 Range 请求。"""
    client = request.client.host if request.client else "unknown"
    print(f"[SF2] 下载请求: {filename} from {client}", flush=True)
    name = Path(filename).name
    if name != filename or ".." in filename:
        print(f"[SF2] 拒绝: 非法文件名 {filename}", flush=True)
        raise HTTPException(status_code=400, detail="非法文件名")
    path = SOUNDFONT_DIR / name
    if not path.is_file():
        print(f"[SF2] 文件不存在: {path}", flush=True)
        raise HTTPException(status_code=404, detail="音色文件不存在，请将 .sf2 文件放入 server/data/soundfont/ 目录")
    size_mb = path.stat().st_size / (1024 * 1024)
    print(f"[SF2] 开始传输: {name} ({size_mb:.1f}MB) → {client}", flush=True)
    return FileResponse(path, media_type="application/octet-stream", filename=name)


@api.post("/soundfont/upload")
async def upload_soundfont(
    file: UploadFile = File(...),
    _user: str = Depends(require_login),
):
    """管理员上传 SF2 音色文件。"""
    data = await file.read()
    if len(data) < 100:
        raise HTTPException(status_code=400, detail="文件太小，不是有效的 SF2")
    # SF2 文件以 RIFF 头开始
    if data[:4] != b"RIFF":
        raise HTTPException(status_code=400, detail="不是有效的 SoundFont 文件（缺少 RIFF 头）")

    name = _safe_name(file.filename)
    if not name.lower().endswith(".sf2"):
        name += ".sf2"
    target = SOUNDFONT_DIR / name
    target.write_bytes(data)

    # 同时保存为 piano.sf2（App 默认下载的文件名）
    piano = SOUNDFONT_DIR / "piano.sf2"
    if target.name != "piano.sf2":
        shutil.copy2(target, piano)

    return {
        "ok": True,
        "filename": name,
        "size": len(data),
        "path": f"/app/soundfont/{name}",
        "defaultPath": "/app/soundfont/piano.sf2",
    }


# ------------------------------------------------------------------ 合成音频
# 把 MusicXML 曲谱用 SF2 渲染成 M4A 音频，供 App 下载播放。

SYNTH_CACHE = FILES_DIR / "synth"


def _default_sf2() -> Path:
    """选择默认 SF2 音色。跳过无法被 fluidsynth 加载的文件。"""
    import struct

    for name in ("fluidr3-gm.sf2", "piano.sf2", "salamander-grand.sf2"):
        p = SOUNDFONT_DIR / name
        if not p.is_file():
            continue
        # 校验 RIFF 头大小是否与实际文件大小匹配（排除 SF3 伪装文件）
        with open(p, "rb") as f:
            header = f.read(12)
        if len(header) < 12:
            continue
        magic, riff_size, form = struct.unpack("<4sI4s", header)
        if magic != b"RIFF" or form != b"sfbk":
            continue
        actual_size = p.stat().st_size
        if abs(actual_size - (riff_size + 8)) > 1024:
            # RIFF 大小与实际不符，可能是 SF3 格式
            continue
        return p
    raise HTTPException(status_code=500, detail="没有可用的 SF2 音色文件")


@api.post("/scores/{score_id}/synthesize")
def synthesize_score(
    score_id: str,
    payload: dict | None = Body(default=None),
    _user: str = Depends(require_login),
):
    """管理后台：为指定曲目合成 SF2 音频。可选指定 sf2 文件名。"""
    from app.synthesizer import SynthError, synthesize

    sf2_name = (payload or {}).get("sf2", None)
    if sf2_name:
        sf2_path = SOUNDFONT_DIR / sf2_name
        if not sf2_path.is_file():
            raise HTTPException(status_code=400, detail=f"SF2 文件不存在：{sf2_name}")
    else:
        sf2_path = _default_sf2()

    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score is None:
            raise HTTPException(status_code=404, detail="曲目不存在")
        row = session.query(ScoreFile).filter_by(score_id=score_id, path=score.score_path).first()
        if row is None:
            raise HTTPException(status_code=400, detail="曲目还没有谱面文件")
        source = FILES_DIR / row.path
        if not source.is_file():
            raise HTTPException(status_code=500, detail="谱面文件丢失")
        xml_text = source.read_text("utf-8")

    SYNTH_CACHE.mkdir(parents=True, exist_ok=True)
    output = SYNTH_CACHE / f"{score_id}.m4a"
    try:
        synthesize(xml_text, sf2_path, output)
    except SynthError as exc:
        raise HTTPException(status_code=500, detail=str(exc)) from exc

    size = output.stat().st_size

    # 注册为曲目的 demo 音轨
    with SessionLocal() as session:
        score = session.get(Score, score_id)
        if score:
            synth_relative = f"synth/{score_id}.m4a"
            _save_file(session, score_id, synth_relative, output.read_bytes(), "audio")
            audio = _decode(score.audio_json, _default_audio(score.bpm))
            audio["demo"] = synth_relative
            score.audio_json = json.dumps(audio, ensure_ascii=False)
            score.updated_at = now_iso()
            session.commit()

    return {
        "ok": True,
        "scoreId": score_id,
        "size": size,
        "sf2": sf2_path.name,
        "path": f"/app/scores/{score_id}/synth",
    }


@app.get("/app/scores/{score_id}/synth")
def app_score_synth(score_id: str, version: int | None = None):
    """Compatibility endpoint: serve only the released demo track."""
    return FileResponse(_published_resource(score_id, "audio", "demo", version=version), media_type="audio/mp4")


init_db()

# ------------------------------------------------------------------ Web 管理前端
# 把 web/dist 挂载为静态文件；Vue Router 使用 history 模式，非 API 路径回退到 index.html。
_WEB_DIST = Path(__file__).resolve().parent.parent.parent / "web" / "dist"
_WEB_ASSETS = _WEB_DIST / "assets"

if _WEB_ASSETS.is_dir():
    from starlette.staticfiles import StaticFiles as _SF

    app.mount("/assets", _SF(directory=str(_WEB_ASSETS)), name="web-assets")

# 这些前缀属于 API/静态资源/下载，未命中时应返回 404，不能回退到前端页面。
_WEB_RESERVED_PREFIXES = {"api", "app", "library", "assets", "download"}


def _web_index_response() -> FileResponse:
    index = _WEB_DIST / "index.html"
    if not index.is_file():
        raise HTTPException(status_code=404, detail="Web 管理后台尚未构建")
    return FileResponse(str(index))


@app.get("/download/apk", include_in_schema=False)
def _download_apk():
    apk = (
        Path(__file__).resolve().parent.parent.parent
        / "android"
        / "app"
        / "build"
        / "outputs"
        / "apk"
        / "debug"
        / "app-debug.apk"
    )
    if not apk.is_file():
        return JSONResponse({"detail": "APK 未构建"}, status_code=404)
    return FileResponse(
        str(apk),
        filename="gang-piano.apk",
        media_type="application/vnd.android.package-archive",
    )


@app.get("/", include_in_schema=False)
def _web_index():
    return _web_index_response()


@app.get("/{full_path:path}", include_in_schema=False)
def _web_spa_fallback(full_path: str):
    """Vue Router history 模式：静态文件未命中时回退到 index.html。"""
    if full_path.split("/", 1)[0] in _WEB_RESERVED_PREFIXES:
        raise HTTPException(status_code=404, detail="Not Found")

    root = _WEB_DIST.resolve()
    candidate = (root / full_path).resolve()
    if root in candidate.parents and candidate.is_file():
        return FileResponse(str(candidate))

    # 带扩展名的资源缺失时应 404，避免把 index.html 当成图片/脚本返回。
    if "." in Path(full_path).name:
        raise HTTPException(status_code=404, detail="Not Found")
    return _web_index_response()


if __name__ == "__main__":
    uvicorn.run("app.main:app", host="0.0.0.0", port=PORT, reload=False)
