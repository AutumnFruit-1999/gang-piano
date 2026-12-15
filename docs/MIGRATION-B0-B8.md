# 📋 Migration Log — B0 → B8

> 重构过程按批次 (Batch) 推进，每批次聚焦一个主题，向前兼容，逐步交付。

## 批次总览

| 批次 | 主题 | 核心产出 |
|------|------|----------|
| **B0** | 工具链与质量网 | Gradle 9.6 / AGP 9.5 / detekt / ktlint / Paparazzi / CI |
| **B1** | 领域层重写 | ScoreTimeline / HandSplitter / PianoLayout / AppError / Outcome |
| **B2** | Data 层与 Hilt | Room / DataStore / Repository 接口+实现 / Hilt DI |
| **B3** | 音频引擎重写 | Oboe + FluidSynth NDK / PlaybackController / 音频调度器 |
| **B4** | 设计系统 | GangTheme / 组件库 / Shimmer / 自适应布局 |
| **B5** | 曲库页与详情页 | LibraryScreen / ScoreDetailScreen / 搜索与筛选 |
| **B6** | 跟练页与五线谱页 | PracticeScreen / ScoreScreen / OSMD / 下落音符 |
| **B7** | 设置 + 播放条 + 错误页 | SettingsScreen 拆分 / GangMiniPlayer / FullScreenPlayer / GangErrorPane / Sentry |
| **B8** | 全量回归与收尾 | 零兜底终检 / 旧 SP 清理 / detekt baseline 刷新 / 文档 / Paparazzi 基线 |

## B0 — 工具链与质量网

- 升级 Gradle 9.6.0 / AGP 9.5.3 / Kotlin 2.3.21
- 引入 detekt (带类型解析) + ktlint + Paparazzi 截图测试
- GitHub Actions CI：ktlint → detekt → 单元测试 → 覆盖率 → 截图回归 → 构建
- JaCoCo domain 层覆盖率报告 (不卡门禁)

## B1 — 领域层重写

- `ScoreTimeline`：核心数据模型 (NoteEvent, BeatLine, Measure)
- `HandSplitter`：自动分手算法 + 回归测试
- `PianoLayout`：88 键布局计算
- `AppError` sealed interface (8 子类) + `ParseReason` 类型层级
- `Outcome<T>` Result 包装
- `MusicXmlParser` / `MidiParser` / `SmfReader` / `MidiToMusicXml`

## B2 — Data 层与 Hilt

- Room 数据库 (`AppDatabase`, `ScoreDao`)
- DataStore 持久化 (`SettingsRepository`)
- Repository 模式 (接口在 `domain/repository/`, 实现在 `data/repository/`)
- Hilt 依赖注入 (AppModule → @Singleton 绑定)
- HTTP 客户端、更新检查器

## B3 — 音频引擎重写

- Oboe C++ 音频输出 + FluidSynth 合成 (NDK)
- `NativeAudioEngine` JNI 桥接
- `PlaybackController` (@Singleton, StateFlow 驱动)
- Sample-accurate 音频调度器
- `SynthEngine` 接口 → 双引擎共存 (FluidSynth + 旧 PianoSynth)

## B4 — 设计系统

- `GangTheme`：Material 3 主题 + 明暗模式
- 组件库：Shimmer 加载骨架 / TopBar / 卡片 / 色弱配色方案
- 自适应布局 (Compact / Medium / Expanded)
- 初版 `GangMiniPlayer` 占位

## B5 — 曲库页与详情页

- `LibraryScreen`：网格/列表视图、搜索、难度筛选、标签筛选、排序
- `LibraryViewModel`：分页加载、缓存管理
- `ScoreDetailScreen`：预设速度、AB 循环、音频源切换
- 拼音搜索 (`PinyinIndex` + `SearchMatcher`)

## B6 — 跟练页与五线谱页

- `PracticeScreen`：下落音符 + 88 键键盘 + 分手显示
- `PracticeViewModel`：播放状态管理、音频源切换
- `ScoreScreen`：OSMD WebView 渲染五线谱
- `FallingNotes`：硬件加速 Canvas 绘制
- `Keyboard`：响应式键盘组件

## B7 — 设置 + 播放条 + 错误页

- `SettingsScreen` 拆分为 Section 组件 (Audio / Cache / SoundFont / Server / About)
- `GangMiniPlayer`：真实实现 (AnimatedVisibility + PlaybackController)
- `FullScreenPlayer`：全屏播放 (seek + speed + 封面)
- `GangErrorPane`：统一错误面板 (compact/full + errorIcon 映射)
- `OfflineBanner` / `ServerSetupGuide`
- `SentryTree`：Timber → Sentry (WARN→breadcrumb, ERROR→captureException)
- 路由感知：Mini Player 在 practice/score/player 路由自动隐藏

## B8 — 全量回归与收尾

- **零兜底终检**：`MidiToMusicXml` 量化校验 (startTick < 0 / durationTick ≤ 0)、`MidiParser` 拍号越界报错
- **死代码清除**：`PlaybackEngine.kt` (435 行) 删除
- **旧 SharedPreferences 迁移代码清除**：`LegacySettings` / `toDomain()` / 迁移测试全删
- **detekt baseline 刷新**：305 → 149 条 (main) + 8 条 (debugUnitTest)
- **Paparazzi 基线**：273 张截图快照
- **文档**：ARCHITECTURE / MIGRATION / TESTING / RELEASE / ZERO-FALLBACK

## 破坏性变更一览

| 变更 | 批次 | 影响 |
|------|------|------|
| SharedPreferences → DataStore | B2 | 旧版设置首次读取使用默认值 |
| ExoPlayer 直调 → PlaybackController | B3 | 所有播放相关代码重写 |
| 旧 SharedPreferences 迁移代码删除 | B8 | 无法从 B2 之前的版本无缝迁移 |
| `MidiReadException.reason` 类型 `ParseReason.Midi` → `ParseReason` | B8 | 调用方 when 分支需更新 |
| `PlaybackEngine.kt` 删除 | B8 | 任何引用需改用 `PlaybackController` |
