"""Pydantic 请求/响应模型 — W1: 替换所有 dict = Body(...)

原则：
- 所有请求体必须有类型化模型，OpenAPI 自动生成真实 schema
- difficulty 使用 Literal 枚举，与 Android 端 4 级一致
- 可选字段用 None 默认值
"""

from typing import Literal

from pydantic import BaseModel, Field, field_validator

# ------------------------------------------------------------------ 枚举

Difficulty = Literal["beginner", "elementary", "intermediate", "advanced"]
AudioTrack = Literal["demo", "accompaniment", "metronome"]


# ------------------------------------------------------------------ 认证


class LoginRequest(BaseModel):
    username: str = Field(..., min_length=1, max_length=64)
    password: str = Field(..., min_length=1, max_length=128)


class LoginResponse(BaseModel):
    token: str
    username: str


class ChangePasswordRequest(BaseModel):
    current_password: str = Field(..., alias="currentPassword", min_length=1, max_length=128)
    new_password: str = Field(..., alias="newPassword", min_length=8, max_length=128)

    model_config = {"populate_by_name": True}


# ------------------------------------------------------------------ 曲目


class CreateScoreRequest(BaseModel):
    title: str = Field(..., min_length=1, max_length=200, description="曲目标题")
    score_path: str | None = Field(None, alias="scorePath", max_length=255)


class PatchScoreRequest(BaseModel):
    """PATCH /scores/{id} — 所有字段可选"""

    title: str | None = Field(None, min_length=1, max_length=200)
    composer: str | None = Field(None, max_length=200)
    arranger: str | None = Field(None, max_length=200)
    difficulty: Difficulty | None = None
    key_signature: str | None = Field(None, alias="keySignature", max_length=64)
    time_signature: str | None = Field(None, alias="timeSignature", max_length=32)
    bpm: int | None = Field(None, ge=20, le=400)
    duration_sec: int | None = Field(None, alias="durationSec", ge=0)
    pitch_low: int | None = Field(None, alias="pitchLow", ge=0, le=127)
    pitch_high: int | None = Field(None, alias="pitchHigh", ge=0, le=127)
    cover_path: str | None = Field(None, alias="coverPath", max_length=255)
    midi_path: str | None = Field(None, alias="midiPath", max_length=255)
    copyright: str | None = Field(None, max_length=200)
    sort_weight: int | None = Field(None, alias="sortWeight")
    tags: list[str] | None = None

    model_config = {"populate_by_name": True}

    @field_validator(
        "title",
        "composer",
        "difficulty",
        "key_signature",
        "time_signature",
        "bpm",
        "duration_sec",
        "pitch_low",
        "pitch_high",
        "copyright",
        "sort_weight",
        "tags",
    )
    @classmethod
    def reject_explicit_null(cls, value):
        if value is None:
            raise ValueError("该字段不能显式设置为空")
        return value


class ScoreResponse(BaseModel):
    """GET / POST / PATCH /scores 的统一响应"""

    id: str
    title: str
    composer: str
    arranger: str | None
    difficulty: str
    key_signature: str = Field(alias="keySignature")
    time_signature: str = Field(alias="timeSignature")
    bpm: int
    duration_sec: int = Field(alias="durationSec")
    pitch_low: int = Field(alias="pitchLow")
    pitch_high: int = Field(alias="pitchHigh")
    tags: list[str]
    cover_path: str | None = Field(alias="coverPath")
    score_path: str = Field(alias="scorePath")
    midi_path: str | None = Field(alias="midiPath")
    audio: dict = Field(default_factory=dict)
    has_fingering: bool = Field(alias="hasFingering")
    has_pedal: bool = Field(alias="hasPedal")
    copyright: str
    sort_weight: int = Field(alias="sortWeight")
    status: str
    created_at: str = Field(alias="createdAt")
    updated_at: str = Field(alias="updatedAt")
    files: list[dict] = Field(default_factory=list)

    model_config = {"populate_by_name": True}


# ------------------------------------------------------------------ 音频


class PatchAudioRequest(BaseModel):
    offset_ms: int | None = Field(None, alias="offsetMs")
    default_track: AudioTrack | None = Field(None, alias="defaultTrack")
    bpm: int | None = Field(None, ge=20, le=400)

    model_config = {"populate_by_name": True}


# ------------------------------------------------------------------ 校验


class ResolveValidationRequest(BaseModel):
    resolved: bool = True


# ------------------------------------------------------------------ 设置


class PatchSettingsRequest(BaseModel):
    """设置是自由 key-value，但做基本约束"""

    model_config = {"extra": "allow"}
