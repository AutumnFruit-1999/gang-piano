"""后台数据库：需求文档 8.2 的 9 张表，SQLite WAL 模式。

路径全部来自环境变量，测试可以指向临时目录：
  PIANO_DB               数据库文件
  PIANO_DATA_DIR         文件、上传、包的根目录
  PIANO_ADMIN_USERNAME   首次建库时的管理员用户名
  PIANO_ADMIN_PASSWORD   首次建库时的管理员密码
"""

import os
from datetime import UTC, datetime
from pathlib import Path

from sqlalchemy import (
    Boolean,
    ForeignKey,
    Integer,
    String,
    Text,
    UniqueConstraint,
    create_engine,
    event,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship, sessionmaker

LIBRARY_ID = "gang-piano-library"
BASE_VERSION = 100
DEFAULT_ADMIN = (
    os.environ.get("PIANO_ADMIN_USERNAME") or "admin",
    os.environ.get("PIANO_ADMIN_PASSWORD") or "admin123",
)
PORT = 9999

SERVER_DIR = Path(__file__).resolve().parents[1]
DATA_DIR = Path(os.environ.get("PIANO_DATA_DIR", str(SERVER_DIR / "data")))
DB_PATH = Path(os.environ.get("PIANO_DB", str(DATA_DIR / "piano.db")))

FILES_DIR = DATA_DIR / "files"
UPLOADS_DIR = DATA_DIR / "uploads"
LIBRARY_DIR = DATA_DIR / "library"
PACKAGES_DIR = LIBRARY_DIR / "packages"
SOUNDFONT_DIR = DATA_DIR / "soundfont"


def now_iso():
    return datetime.now(UTC).replace(microsecond=0).isoformat().replace("+00:00", "Z")


engine = create_engine(
    "sqlite:///" + str(DB_PATH),
    connect_args={"check_same_thread": False},
)


@event.listens_for(engine, "connect")
def _sqlite_pragmas(dbapi_connection, _):
    cur = dbapi_connection.cursor()
    cur.execute("PRAGMA journal_mode=WAL")
    cur.execute("PRAGMA foreign_keys=ON")
    cur.close()


SessionLocal = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)


class Base(DeclarativeBase):
    pass


class AdminUser(Base):
    __tablename__ = "admin_user"

    id: Mapped[int] = mapped_column(primary_key=True)
    username: Mapped[str] = mapped_column(String(64), unique=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String(128), nullable=False)
    created_at: Mapped[str] = mapped_column(String(32), default=now_iso)


class AuthSession(Base):
    __tablename__ = "auth_sessions"

    token_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(64), nullable=False, index=True)
    expires_at: Mapped[int] = mapped_column(Integer, nullable=False, index=True)


class Score(Base):
    __tablename__ = "scores"

    id: Mapped[str] = mapped_column(String(80), primary_key=True)
    title: Mapped[str] = mapped_column(String(200), nullable=False)
    composer: Mapped[str] = mapped_column(String(200), default="未知作曲家")
    arranger: Mapped[str | None] = mapped_column(String(200))
    difficulty: Mapped[str] = mapped_column(String(32), default="beginner")
    key_signature: Mapped[str] = mapped_column(String(64), default="C major")
    time_signature: Mapped[str] = mapped_column(String(32), default="4/4")
    bpm: Mapped[int] = mapped_column(Integer, default=120)
    duration_sec: Mapped[int] = mapped_column(Integer, default=0)
    pitch_low: Mapped[int] = mapped_column(Integer, default=21)
    pitch_high: Mapped[int] = mapped_column(Integer, default=108)
    tags_json: Mapped[str] = mapped_column(Text, default="[]")
    cover_path: Mapped[str | None] = mapped_column(String(255))
    score_path: Mapped[str] = mapped_column(String(255), nullable=False)
    midi_path: Mapped[str | None] = mapped_column(String(255))
    audio_json: Mapped[str] = mapped_column(Text, default="{}")
    has_fingering: Mapped[bool] = mapped_column(Boolean, default=False)
    has_pedal: Mapped[bool] = mapped_column(Boolean, default=False)
    copyright: Mapped[str] = mapped_column(String(200), default="")
    sort_weight: Mapped[int] = mapped_column(Integer, default=100)
    status: Mapped[str] = mapped_column(String(32), default="draft")
    created_at: Mapped[str] = mapped_column(String(32), default=now_iso)
    updated_at: Mapped[str] = mapped_column(String(32), default=now_iso)

    files: Mapped[list["ScoreFile"]] = relationship(back_populates="score", cascade="all, delete-orphan")


class ScoreFile(Base):
    __tablename__ = "score_files"
    __table_args__ = (UniqueConstraint("path", name="uq_score_file_path"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    score_id: Mapped[str] = mapped_column(String(80), ForeignKey("scores.id", ondelete="CASCADE"), nullable=False)
    kind: Mapped[str] = mapped_column(String(32), nullable=False)
    path: Mapped[str] = mapped_column(String(255), nullable=False)
    sha256: Mapped[str] = mapped_column(String(64), nullable=False)
    size: Mapped[int] = mapped_column(Integer, nullable=False)

    score: Mapped[Score] = relationship(back_populates="files")


class ImportJob(Base):
    __tablename__ = "import_jobs"

    id: Mapped[str] = mapped_column(String(80), primary_key=True)
    filename: Mapped[str] = mapped_column(String(255), nullable=False)
    status: Mapped[str] = mapped_column(String(32), nullable=False)
    parsed_json: Mapped[str | None] = mapped_column(Text)
    error: Mapped[str | None] = mapped_column(Text)
    score_id: Mapped[str | None] = mapped_column(String(80))
    created_at: Mapped[str] = mapped_column(String(32), default=now_iso)


class ValidationResult(Base):
    __tablename__ = "validation_results"

    id: Mapped[int] = mapped_column(primary_key=True)
    score_id: Mapped[str] = mapped_column(String(80), nullable=False)
    category: Mapped[str] = mapped_column(String(64), nullable=False)
    level: Mapped[str] = mapped_column(String(32), nullable=False)
    message: Mapped[str] = mapped_column(Text, nullable=False)
    location: Mapped[str] = mapped_column(String(255), default="")
    resolved: Mapped[bool] = mapped_column(Boolean, default=False)


class Release(Base):
    __tablename__ = "releases"
    __table_args__ = (UniqueConstraint("version_code", name="uq_release_version"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    version_code: Mapped[int] = mapped_column(Integer, nullable=False)
    version_name: Mapped[str] = mapped_column(String(32), nullable=False)
    type: Mapped[str] = mapped_column(String(16), nullable=False)
    base_version_code: Mapped[int] = mapped_column(Integer, default=0)
    package_path: Mapped[str] = mapped_column(String(255), nullable=False)
    manifest_json: Mapped[str] = mapped_column(Text, nullable=False)
    notes: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[str] = mapped_column(String(32), default=now_iso)

    files: Mapped[list["ReleaseFile"]] = relationship(back_populates="release", cascade="all, delete-orphan")
    deleted: Mapped[list["ReleaseDeleted"]] = relationship(back_populates="release", cascade="all, delete-orphan")


class ReleaseFile(Base):
    __tablename__ = "release_files"

    id: Mapped[int] = mapped_column(primary_key=True)
    release_id: Mapped[int] = mapped_column(Integer, ForeignKey("releases.id", ondelete="CASCADE"), nullable=False)
    score_id: Mapped[str] = mapped_column(String(80), default="")
    path: Mapped[str] = mapped_column(String(255), nullable=False)
    sha256: Mapped[str] = mapped_column(String(64), nullable=False)
    size: Mapped[int] = mapped_column(Integer, nullable=False)
    kind: Mapped[str] = mapped_column(String(32), default="")

    release: Mapped[Release] = relationship(back_populates="files")


class ReleaseDeleted(Base):
    __tablename__ = "release_deleted"

    id: Mapped[int] = mapped_column(primary_key=True)
    release_id: Mapped[int] = mapped_column(Integer, ForeignKey("releases.id", ondelete="CASCADE"), nullable=False)
    score_id: Mapped[str] = mapped_column(String(80), nullable=False)
    paths_json: Mapped[str] = mapped_column(Text, default="[]")

    release: Mapped[Release] = relationship(back_populates="deleted")


class Setting(Base):
    __tablename__ = "settings"

    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    value: Mapped[str] = mapped_column(Text, nullable=False)


def init_db():
    for directory in (DATA_DIR, FILES_DIR, UPLOADS_DIR, PACKAGES_DIR, SOUNDFONT_DIR):
        directory.mkdir(parents=True, exist_ok=True)

    Base.metadata.create_all(engine)

    with SessionLocal() as session:
        username, password = DEFAULT_ADMIN
        if session.query(AdminUser).filter_by(username=username).first() is None:
            import bcrypt

            hashed = bcrypt.hashpw(password.encode("utf-8"), bcrypt.gensalt()).decode("utf-8")
            session.add(
                AdminUser(
                    username=username,
                    password_hash=hashed,
                )
            )
        defaults = {
            "current_version": str(BASE_VERSION),
            "library_id": LIBRARY_ID,
            "port": str(PORT),
            "audio_bitrate": "128k",
            "audio_max_bitrate_kbps": "320",
            "pack_size_warn_mb": "300",
        }
        for key, value in defaults.items():
            if session.query(Setting).filter_by(key=key).first() is None:
                session.add(Setting(key=key, value=value))
        session.commit()
