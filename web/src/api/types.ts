/**
 * API 类型定义 — 与 Server schemas.py 对齐
 */

export type Difficulty = 'beginner' | 'elementary' | 'intermediate' | 'advanced'
export type AudioTrack = 'demo' | 'accompaniment' | 'metronome'

export interface LoginRequest {
  username: string
  password: string
}

export interface LoginResponse {
  token: string
  username: string
}

export interface Score {
  id: string
  title: string
  composer: string
  arranger: string | null
  difficulty: Difficulty
  keySignature: string
  timeSignature: string
  bpm: number
  durationSec: number
  pitchLow: number
  pitchHigh: number
  tags: string[]
  coverPath: string | null
  scorePath: string
  midiPath: string | null
  audio: Record<string, unknown>
  hasFingering: boolean
  hasPedal: boolean
  copyright: string
  sortWeight: number
  status: string
  createdAt: string
  updatedAt: string
  files: ScoreFile[]
}

export interface ScoreFile {
  id: number
  kind: string
  path: string
  sha256: string
  size: number
}

export interface CreateScoreRequest {
  title: string
  scorePath?: string
}

export interface PatchScoreRequest {
  title?: string
  composer?: string
  arranger?: string
  difficulty?: Difficulty
  keySignature?: string
  timeSignature?: string
  bpm?: number
  durationSec?: number
  pitchLow?: number
  pitchHigh?: number
  coverPath?: string
  midiPath?: string
  copyright?: string
  sortWeight?: number
  tags?: string[]
}

export interface ImportJob {
  id: string
  filename: string
  status: string
  parsed: Record<string, unknown> | null
  error: string | null
  scoreId: string | null
  createdAt: string
}

export interface Release {
  id: number
  versionCode: number
  versionName: string
  type: string
  baseVersionCode: number
  packagePath: string
  notes: string
  diffSummary: string
  createdAt: string
  isCurrent: boolean
}

export interface PaginatedScores {
  items: Score[]
  total: number
  page: number
  pageSize: number
}

export interface HealthResponse {
  libraryId: string
  currentVersion: number
  scoreCount: number
}
