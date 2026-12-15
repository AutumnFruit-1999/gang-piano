# 🏗️ Architecture — Android 客户端

> 本文描述 `android/` 模块经过 B0–B8 重构后的架构。

## 分层总览

```
┌──────────────────────────────────────────┐
│  UI 层 (Jetpack Compose)                 │
│  Screen → ViewModel → StateFlow/State    │
├──────────────────────────────────────────┤
│  Domain 层 (纯 Kotlin)                   │
│  ScoreTimeline · HandSplitter · Parser   │
├──────────────────────────────────────────┤
│  Data 层 (Room / DataStore / HTTP)       │
│  Repository → DAO / DataStore / API      │
├──────────────────────────────────────────┤
│  Audio 层 (Oboe + FluidSynth NDK)       │
│  PlaybackController · NativeAudioEngine  │
└──────────────────────────────────────────┘
```

## 包结构

```
com.gang.piano
├── PianoApplication         # Hilt Application, Sentry 初始化, Timber
├── data/
│   ├── audio/               # PlaybackController (@Singleton), TrackInfo
│   ├── local/               # Room 数据库 (AppDatabase, ScoreDao)
│   ├── remote/              # HTTP 客户端, 更新检查
│   └── repository/          # Repository 实现 (Settings, Score, SoundFont, UserScore)
├── di/                      # Hilt Module (AppModule, SentryTree)
├── domain/
│   ├── audio/               # AudioSource enum, SynthEngine 接口
│   ├── midi/                # MidiParser, SmfReader, MidiToMusicXml
│   ├── musicxml/            # MusicXmlParser, TempoMap, XmlDocument
│   ├── repository/          # Repository 接口
│   ├── search/              # PinyinIndex, SearchMatcher
│   ├── AppError.kt          # sealed interface (8 子类)
│   ├── HandSplitter.kt      # 自动分手算法
│   ├── Outcome.kt           # Result 包装
│   ├── PianoLayout.kt       # 88 键布局
│   └── ScoreTimeline.kt     # 核心时间轴 (NoteEvent, BeatLine, Measure)
├── ui/
│   ├── component/           # GangMiniPlayer, GangErrorPane, OfflineBanner, Shimmer
│   ├── detail/              # ScoreDetailScreen
│   ├── error/               # ServerSetupGuide
│   ├── library/             # LibraryScreen, LibraryViewModel
│   ├── navigation/          # GangNavHost, Routes
│   ├── playback/            # SoundFontSynth (legacy), FallingNotes, Keyboard
│   ├── player/              # FullScreenPlayer
│   ├── practice/            # PracticeScreen, PracticeViewModel
│   ├── score/               # ScoreScreen (五线谱 WebView)
│   ├── settings/            # SettingsScreen → AudioSection / CacheSection / ...
│   └── theme/               # GangTheme, Color, Typography
```

## 依赖注入 (Hilt)

| Scope | 绑定 | 说明 |
|-------|------|------|
| `@Singleton` | `PlaybackController` | 全局唯一播放控制器，StateFlow 驱动 |
| `@Singleton` | `AppDatabase` | Room 数据库 |
| `@Singleton` | `SettingsRepository` | DataStore 持久化 |
| `@Singleton` | `ScoreRepository` | 曲谱 CRUD |
| `@Singleton` | `SoundFontSynth` | SoundFont 合成器 (legacy, 待删除) |
| `@HiltViewModel` | `LibraryViewModel` | 曲库页状态 |
| `@HiltViewModel` | `PracticeViewModel` | 跟练/阅谱页状态 |
| `@HiltViewModel` | `SettingsViewModel` | 设置页状态 |

## 播放架构

```
PlaybackController (@Singleton)
├── state: StateFlow<PlayState>     # Loading → Ready → Playing ⇄ Paused → Finished
├── positionMs: StateFlow<Long>     # 当前播放位置 (ms)
├── trackInfo: StateFlow<TrackInfo?> # 曲目信息 (scoreId, title, composer, durationMs)
├── load(uri, info?)                # 加载音频
├── play() / pause() / seekTo()     # 控制
└── release()                       # 释放资源
```

Mini Player 通过 `PlaybackController` 的 StateFlow 观察状态，在 `practice`、`score`、`player` 路由下自动隐藏。

## 错误处理

```kotlin
sealed interface AppError {
    data class Network(val cause: Throwable?) : AppError
    data class Parse(val reason: ParseReason) : AppError
    data class Audio(val message: String) : AppError
    data class Storage(val message: String) : AppError
    data class Config(val key: String) : AppError
    data class Permission(val permission: String) : AppError
    data class NotFound(val resource: String) : AppError
    data class Unknown(val cause: Throwable?) : AppError
}
```

UI 层通过 `GangErrorPane` 统一展示，支持 compact / full 两种模式。

## 零兜底策略

Domain 层所有解析函数都要求：
- 拒绝而非静默钳制越界值
- 使用类型化的 `ParseReason` 层级
- 合法例外需注释说明

详见 [`docs/ZERO-FALLBACK.md`](ZERO-FALLBACK.md)

## 质量网

CI 自动执行以下检查（全部通过才允许合并）：

| 步骤 | 工具 | 说明 |
|------|------|------|
| 格式检查 | ktlint | 代码格式一致性 |
| 静态分析 | detekt (带类型解析) | `detektMain` + `detektTest` |
| 单元测试 | JUnit 4 + MockK | 52 个测试文件 |
| 覆盖率 | JaCoCo | domain 层报告 (不卡门禁) |
| 截图回归 | Paparazzi | 273 张快照基线 |
| 构建 | Gradle | Debug APK |

## 技术栈版本

| 依赖 | 版本 |
|------|------|
| Gradle | 9.6.0 |
| AGP | 9.5.3 |
| Kotlin | 2.3.21 |
| Compose BOM | 2026.12.00 |
| Hilt | 2.61 |
| Room | 2.8.5 |
| Navigation Compose | 2.10.2 |
| Media3 (ExoPlayer) | 1.11.1 |
| Oboe | 1.11.2 |
| Coil 3 | 3.1.0 |
| Sentry | 8.68.0 |
| detekt | 2.0.0-alpha.8 |
| Paparazzi | 2.0.0-alpha05.1 |
| NDK | 28.2.13676358 |
