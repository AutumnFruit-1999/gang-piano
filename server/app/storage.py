"""Published snapshots and failure-safe maintenance. Public resources never read drafts."""

import contextlib
import json
import os
import shutil
import sqlite3
import tempfile
import threading
from pathlib import Path

from app.db import DATA_DIR, DB_PATH, FILES_DIR, LIBRARY_DIR, PACKAGES_DIR, SOUNDFONT_DIR, UPLOADS_DIR, engine

_thread_lock = threading.RLock()


@contextlib.contextmanager
def maintenance_lock():
    """Serialize mutations across processes; lock sits outside restored directories."""
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    with _thread_lock, (DATA_DIR / ".maintenance.lock").open("a+b") as handle:
        handle.seek(0)
        if os.name == "nt":
            import msvcrt

            if handle.read(1) == b"":
                handle.write(b"0")
                handle.flush()
            handle.seek(0)
            msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
        else:
            import fcntl

            fcntl.flock(handle.fileno(), fcntl.LOCK_EX)
        try:
            yield
        finally:
            if os.name == "nt":
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(handle.fileno(), fcntl.LOCK_UN)


def snapshot_directory(version):
    return LIBRARY_DIR / "snapshots" / str(version)


def write_snapshot(version, files):
    root = snapshot_directory(version)
    staging = root.with_name(root.name + ".tmp")
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    try:
        for name, data in files.items():
            target = staging / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        if root.exists():
            shutil.rmtree(root)
        staging.rename(root)
    finally:
        if staging.exists():
            shutil.rmtree(staging)


def restore_database(source, target):
    with (
        contextlib.closing(sqlite3.connect(source)) as source_conn,
        contextlib.closing(sqlite3.connect(target)) as target_conn,
    ):
        source_conn.backup(target_conn)


def restore_staged(root):
    """Validate and stage everything before touching live data; undo all completed swaps on failure."""
    source_db = root / "piano.db"
    with contextlib.closing(sqlite3.connect(source_db)) as conn:
        if conn.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("数据库完整性校验失败")
        count = conn.execute("SELECT COUNT(*) FROM scores").fetchone()[0]
        for (name,) in conn.execute("SELECT name FROM sqlite_master WHERE type='table'"):
            if name not in {
                "scores",
                "score_files",
                "admin_user",
                "import_jobs",
                "validation_results",
                "releases",
                "release_files",
                "release_deleted",
                "settings",
                "sqlite_sequence",
                "auth_sessions",
            }:
                raise ValueError("备份包含未知数据表")
        for (relative,) in conn.execute("SELECT path FROM score_files"):
            path = Path(relative)
            if path.is_absolute() or ".." in path.parts or "\\" in relative:
                raise ValueError("备份资源路径无效")
            if not (root / "files" / path).is_file():
                raise ValueError(f"备份缺少资源：{relative}")
        # Rebase old absolute release paths when moving the backup to a different machine.
        for release_id, old in conn.execute("SELECT id, package_path FROM releases").fetchall():
            conn.execute(
                "UPDATE releases SET package_path=? WHERE id=?",
                (str(PACKAGES_DIR / Path(old.replace("\\", "/")).name), release_id),
            )
        conn.execute(
            "CREATE TABLE IF NOT EXISTS auth_sessions ("
            "token_hash VARCHAR(64) PRIMARY KEY, username VARCHAR(64) NOT NULL, expires_at INTEGER NOT NULL)"
        )
        conn.execute("DELETE FROM auth_sessions")
        conn.commit()
    destinations = [
        ("files", FILES_DIR),
        ("packages", PACKAGES_DIR),
        ("soundfont", SOUNDFONT_DIR),
        ("uploads", UPLOADS_DIR),
        ("snapshots", LIBRARY_DIR / "snapshots"),
    ]
    with tempfile.TemporaryDirectory(prefix="restore-", dir=DATA_DIR) as temp:
        work = Path(temp)
        for name, _ in destinations:
            source = root / name
            staging = work / (name + "-new")
            if source.is_dir():
                shutil.copytree(source, staging)
            else:
                staging.mkdir()
        manifest = root / "library" / "manifest.json"
        if manifest.is_file():
            json.loads(manifest.read_text("utf-8"))
        old_manifest = (
            (LIBRARY_DIR / "manifest.json").read_bytes() if (LIBRARY_DIR / "manifest.json").exists() else None
        )
        engine.dispose()
        restore_database(DB_PATH, work / "old.db")
        swaps = []
        try:
            for name, destination in destinations:
                backup = work / (name + "-old")
                existed = destination.exists()
                if existed:
                    destination.rename(backup)
                swaps.append((destination, backup, existed))
                (work / (name + "-new")).rename(destination)
            restore_database(source_db, DB_PATH)
            manifest_target = LIBRARY_DIR / "manifest.json"
            if manifest.is_file():
                manifest_target.write_bytes(manifest.read_bytes())
            else:
                manifest_target.unlink(missing_ok=True)
        except Exception:
            restore_database(work / "old.db", DB_PATH)
            for destination, backup, existed in reversed(swaps):
                if destination.exists():
                    shutil.rmtree(destination)
                if existed:
                    backup.rename(destination)
            manifest_target = LIBRARY_DIR / "manifest.json"
            if old_manifest is not None:
                manifest_target.write_bytes(old_manifest)
            else:
                manifest_target.unlink(missing_ok=True)
            raise
        finally:
            engine.dispose()
    return count
