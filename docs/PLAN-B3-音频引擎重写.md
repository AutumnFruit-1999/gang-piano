# PLAN-B3：音频引擎重写（Oboe + FluidSynth + 采样点调度）

分支：`refactor/production-grade`（接 B2）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> **这是整个重构里风险最高的一批。** 音频引擎出问题的表现是"声音不对/音画不同步/偶发爆音"，单元测试很难覆盖，真机才暴露。所以本批的顺序是：**先推 CI、先建测试网、再动引擎**。

---

## 一、有哪些问题

现状：`PlaybackEngine` 435 行 + `PianoSynth` 423 行 + `SoundFontSynth` 514 行 + `soundfont_synth_jni.c` 166 行 + `tsf.h` 2079 行。**`PlaybackEngine` 零单元测试**——15 个测试文件全在 data/domain，最危险的播放引擎裸奔。

### 1.1 时钟：两条独立时钟互相追

`PlaybackEngine.startTicking()` 用 `delay(16)` 协程推进 `playheadMs`，音频是**跟随者**：

```kotlin
// 现状，PlaybackEngine.kt:347-356
// 音频跟随 playhead，漂移超过 250ms 才拉回，避免频繁 seek 卡顿
val drift = abs(player.currentPosition - expectedPos)
if (drift > 250) runCatching { player.seekTo(expectedPos) }
```

- `delay(16)` 的抖动来自协程调度 + UI 线程负载，**掉一帧就永久漂移**（`playheadMs` 用增量累加，不是绝对时间）。
- 250ms 阈值等于**默认容忍 250ms 音画不同步**。人耳对音画偏差的感知阈值约 40ms。
- `practicedMs` 也在同一个循环里累加，暂停/恢复时容易算错。

### 1.2 节拍器用 `ToneGenerator`

```kotlin
tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
tone?.startTone(if (isDownbeat) TONE_PROP_BEEP2 else TONE_PROP_BEEP, 40)
```

- `ToneGenerator` 有自身延迟和不确定调度，**节拍声和视觉节拍对不上**。
- 音色刺耳，音量固定 70，无法做重音层次。
- `runCatching { }.getOrNull()` 是兜底：创建失败就**静默没有节拍器**。

### 1.3 `PianoSynth` 是玩具

- 5 个固定谐波，幅度写死 `floatArrayOf(1.0f, 0.5f, 0.3f, 0.2f, 0.12f)`。
- 单一指数衰减（`decayRate` 按音高分 5 档），**没有非谐性**（真实钢琴泛音会随频率拉伸）。
- 无琴槌噪声、无音板共鸣、**力度不影响音色**。
- `AudioTrack` + 自建 `Thread`（`THREAD_PRIORITY_URGENT_AUDIO`），不受音频系统调度保护；`track.write()` 阻塞写，underrun 时直接爆音。

### 1.4 合成引擎是 TinySoundFont + 裸 `AudioTrack`

- `tsf.h`（2079 行单头文件库）能工作，但音色质量、复音管理、混响/合唱都不如 FluidSynth。
- `soundfont_synth_jni.c` 的 `g_tsf` 是**全局单例 + `pthread_mutex`**：`nativeNoteOn` / `nativeNoteOff` / `nativeRender` 全部抢同一把锁。这意味着**渲染线程和 UI 线程在音频热路径上互相阻塞**——`nativeRender` 持锁期间 UI 线程调 `nativeNoteOn` 会等。
- `nativeRender` 每次都 `GetShortArrayElements` / `ReleaseShortArrayElements`，**每帧一次 JNI 数组拷贝 + 可能的 pinning**。

### 1.5 变速范围 0.5–1.0x

```kotlin
fun updateSpeed(value: Float) { speed = value.coerceIn(0.5f, 1.0f) }
```

慢练是钢琴练习的**核心场景**，下限 0.5 太保守。设计文档要求 0.25–1.5x。

### 1.6 零兜底违规（设计文档明令禁止）

| 位置 | 现状 |
|---|---|
| `PlaybackEngine.prepareAudio()` | 找不到音频 → `audioSource = AudioSource.SYNTH`（静默切合成），还把 `audioFailed` 先置 true 再置 false 抹掉 |
| `PlaybackEngine` 的 `onPlayerError` | 音频出错 → `audioFailed = true; audioSource = OFF; metronomeEnabled = true`（静默降级节拍器） |
| `PlaybackEngine.startPlaying()` | `runCatching { player.play() }.onFailure { ... 静默切合成 }` |
| `AppViewModel.preloadSoundFont()` | SF2 失败 → `sf2Status = "未加载（使用合成音色）"`，然后 `PlaybackEngine` 用 `PianoSynth` 兜底 |
| `PlaybackEngine` 构造 | `if (soundFontSynth?.sf2Loaded == true) soundFontSynth else PianoSynth(context)` —— 合成器选择本身就是兜底 |
| `SoundFontSynth.loadSoundFont()` 结尾 | 注释明写"不在这里设置 sf2Loaded = false……调用方负责回退" |

### 1.7 SF2 管理

- `assets/soundfont/` 目录**不存在**（已确认），SF2 只能从服务器下载。
- 下载用 `HttpURLConnection`，**没有 SHA-256 校验**——下载到损坏文件会走"删除重试"，但下载到被篡改的文件不会。
- `loadStatus` 是中文字符串（`"正在下载音色..."` / `"下载中 12.3/45.0 MB"`），状态判断靠字符串。
- `SoundFontSynth.stop()` 里 `nativeClose(); sf2Loaded = false` —— **停止播放会卸载音色**，重新播放要重新加载。

---

## 二、目标形状

```
AudioEngine（Kotlin，@Singleton）
├── 时钟源：Oboe 已渲染采样数 ÷ 采样率 → playheadMs（StateFlow<Long>）
├── Oboe AudioStream（PerformanceMode::LowLatency，SharingMode::Exclusive）
│   └── onAudioReady 回调（音频线程，零分配、零加锁、零 JNI 调用）
│       ├── FluidSynth 渲染（native，纯 C++，无锁）
│       └── SampleAccurateScheduler 混入 noteOn/noteOff/click
└── ExoPlayer 模式（示范/伴奏）：playhead = currentPosition − 校准偏移
```

**铁律**：
1. 音频线程是**唯一时钟源**，UI 只读 `StateFlow<Long>`，不参与驱动。
2. 渲染回调里**零内存分配、零加锁、零 JNI 数组拷贝、零 Timber 日志**。
3. 任何失败都**中断功能 + 报错**，不降级。

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 0 | — | **先推一次 CI**，验证 B0 遗留的 GitHub Actions 真实环境 |
| 1 | `src/test/java/.../audio/` | 先建音频测试网：`FakeClock`、`FakeAudioSink`、调度器断言工具 |
| 2 | `cpp/CMakeLists.txt`、`cpp/audio_engine.cpp` | Oboe 接入（`AudioStream` + 回调），替换 `AudioTrack` + 自建线程 |
| 3 | `cpp/` | FluidSynth 替换 TinySoundFont；CMake 引入 |
| 4 | `domain/audio/SampleAccurateScheduler.kt` | 音符与 click 按**采样点**调度，纯 Kotlin 可单测 |
| 5 | `data/audio/ClickPcm.kt` | 预渲染强拍/弱拍 click PCM，删掉 `ToneGenerator` |
| 6 | `ui/playback/PianoSynth.kt` | 模态合成重写；改成 `AudioSource.SYNTH` 的**独立可选音色** |
| 7 | `ui/playback/PlaybackEngine.kt` → `PlaybackController.kt` | 时钟反转；删 4 处静默降级；变速 0.25–1.5x；改运行时 `load()` + `PlaybackMode` |
| 8 | `data/repository/SoundFontRepositoryImpl.kt` | Salamander Grand Piano + SHA-256 校验（**来源待定，见第九节**）+ 状态机 |
| 9 | `src/test/java/.../audio/` | 音频专项测试：采样点误差 < 1ms、playhead 单调、零分配 |
| 10 | — | 真机验证（**必须真机，模拟器不行**） |
| 11 | — | 收尾提交（分 6 次） |

---

## 四、任务详解

### 任务 0：先推 CI（B0 遗留）

- B0 的 CI 从没在 GitHub 真实环境跑过。runner 是空机器，NDK 28.2 / CMake 3.22.1 / Paparazzi layoutlib 都要它自己下载。
- `git push origin refactor/production-grade`，看 Actions 全绿。
- **如果 NDK 下载失败**：在 workflow 里加 `sdkmanager "ndk;28.2.13676358"`，不要降 NDK 版本。
- **如果 Paparazzi layoutlib 拉不到**：加 `actions/cache` 缓存 `~/.gradle/caches`，不要跳过截图测试。
- 这一步**必须在动引擎之前做完**，否则后面音频改动出问题分不清是引擎还是 CI 环境。

### 任务 1：先建音频测试网

在动任何引擎代码之前先写这几个东西，后面每个任务都用得上：

```kotlin
// src/test/java/com/gang/piano/audio/FakeClock.kt
class FakeClock(var nanoTime: Long = 0L) {
    fun advanceMs(ms: Long) { nanoTime += ms * 1_000_000L }
    fun advanceFrames(frames: Int, sampleRate: Int)
}

// src/test/java/com/gang/piano/audio/FakeAudioSink.kt
/** 记录每次调度进 buffer 的事件及其采样点位置。 */
class FakeAudioSink(val sampleRate: Int = 48000) {
    val events = mutableListOf<ScheduledEvent>()   // (frame, type, midi/clickId)
    fun render(frames: Int): FloatArray             // 返回静音
}

// src/test/java/com/gang/piano/audio/SchedulerAssertions.kt
fun FakeAudioSink.assertNoteOnWithin(midi: Int, expectedFrame: Long, toleranceFrames: Long)
fun FakeAudioSink.assertMonotonicPlayhead()
```

- `SampleAccurateScheduler` 是**纯 Kotlin**，不依赖 Oboe——这样它能在 JVM 上单测。这是整个 B3 最重要的设计决定：**把"什么时候发声"从"怎么发声"里剥出来**。
- 验证：这两个文件能编译，`testDebugUnitTest` 仍全绿。

### 任务 2：Oboe 接入

**依赖**：`libs.versions.toml` 已声明 `oboe = "1.11.2"`（**1.11.0 有数据回调 SIGABRT 崩溃，勿用**）。

- `cpp/CMakeLists.txt`：

```cmake
cmake_minimum_required(VERSION 3.22.1)
project(piano_synth CXX)

set(CMAKE_CXX_STANDARD 17)

add_library(piano_synth SHARED
    audio_engine.cpp
    jni_bridge.cpp
)

target_link_libraries(piano_synth
    android
    log
    oboe
)
```

- `audio_engine.cpp` 要点：
  - `oboe::AudioStreamBuilder().setPerformanceMode(PerformanceMode::LowLatency).setSharingMode(SharingMode::Exclusive).setFormat(Format::Float).setChannelCount(2)`
  - `setDataCallback(this)` + `setErrorCallback(this)`
  - `onAudioReady(stream, audioData, numFrames)` 里**只做三件事**：推进采样计数、跑调度器、渲染音频。**不许 new、不许加锁、不许打日志**。
  - `onErrorAfterClose` 触发 → 通过无锁队列通知 Kotlin 层 → `AudioEngine` 抛 `AppError.AudioUnavailable`。
  - 采样计数用 `std::atomic<int64_t>`，Kotlin 侧读它换算 `playheadMs`。
- **JNI 桥只暴露 4 个方法**：`nativeStart(sampleRate, framesPerCallback)` / `nativeStop()` / `nativeFramesRendered(): Long` / `nativeSubmitEvents(ByteBuffer)`。
  - **事件提交用 `DirectByteBuffer`**，不在回调里跨 JNI。
  - `nativeFramesRendered()` 是个原子读，Kotlin 每帧调一次（UI 线程读，音频线程写，无锁）。
- 验证：`./gradlew :app:assembleDebug` 通过；四个 ABI 的 `libpiano_synth.so` 都生成；真机 `adb logcat` 能看到 `Oboe stream opened: sampleRate=48000 framesPerCallback=192`。

### 任务 3：FluidSynth 替换 TinySoundFont

- 引入方式（**先查再选，不要凭印象**）：
  - 首选：CMake `FetchContent` 拉 FluidSynth 源码，静态链接。需要 CMake 3.22+（已满足）和 NDK 28.2 的 C++17 支持。
  - 备选：预编译 `.so` 放 `src/main/cpp/prebuilt/<abi>/`。体积大但构建快。
  - **如果两者都失败**：停下来报告，不要退回 TinySoundFont 假装做完了。
- **必须 pin 版本**（审查 F17）：`FetchContent_Declare(fluidsynth GIT_REPOSITORY ... GIT_TAG <具体 release tag 或 commit sha>)`。**不 pin 不合并**——不 pin 的构建不可复现，上游一个 push 就能让 CI 随机失败，而这类失败会以「音频引擎坏了」的形式出现，极难定位。执行时查最新稳定版，把 tag 写死进 `CMakeLists.txt`，并在 `README` 记一行「FluidSynth 版本 = X，升级需重跑真机验证」。
  - 预编译 `.so` 方案同样要 pin：文件名带版本号（`libfluidsynth-2.3.4.so`），并在 `CMakeLists.txt` 注释里写来源 URL 与下载日期。
- FluidSynth 配置（`fluid_settings_t`）：
  - `synth.sample-rate` = Oboe 实际采样率
  - `synth.polyphony` = 64
  - `synth.reverb.active` = 1（钢琴需要一点厅堂感）
  - `synth.chorus.active` = 0
  - `audio.period-size` 由 Oboe 决定，FluidSynth 不管
- **删除 `tsf.h`（2079 行）和 `soundfont_synth_jni.c`（166 行）**。
- **顺带清掉 `SoundFontSynth.kt` 里的 `org.json`**（`fetchAvailableSoundFonts` 手写解析）。B2 保留了这两处 `org.json`（`SoundFontSynth` + `ScoreWebView`），B3 负责前一处：改成 B2 建好的 `kotlinx.serialization` DTO，字段和服务器 `/app/soundfonts` 的返回对齐（`filename` / `size` / `label` / `description` / `downloadUrl`，见任务 8）。
- 关键：**`fluid_synth_write_float()` 是线程安全的吗？** —— 不是。所以事件提交必须走**无锁 SPSC 队列**，渲染线程自己从队列取事件调 `fluid_synth_noteon/noteoff`，UI 线程只往队列塞。
- 验证：真机加载 SF2 后 `fluid_synth_get_active_voice_count()` 有值；`assets/soundfont/` 依然不存在，所以必须先配服务器地址下载 SF2。

### 任务 4：SampleAccurateScheduler（核心）

`domain/audio/SampleAccurateScheduler.kt`，**纯 Kotlin，零 Android 依赖**。

```kotlin
/**
 * 把"在第 N 个采样点发生 X"这件事排进时间线。
 * 纯函数式：给定 (当前帧, 要渲染的帧数, 事件表) → 落在本 buffer 内的事件列表。
 */
class SampleAccurateScheduler(
    private val sampleRate: Int,
    private val notes: List<NoteEvent>,      // 已按 startMs 排序
    private val tempoMap: TempoMap,
    private val beats: List<BeatMark>,        // 节拍点
) {
    /** 游标：下一个待发射事件的索引。 */
    private var noteCursor = 0
    private var beatCursor = 0
    private var renderedFrames = 0L

    /** 推进 [frames] 个采样点，返回这段时间内应该触发的事件。 */
    fun advance(frames: Int, speed: Float): List<AudioEvent>
}

sealed interface AudioEvent {
    data class NoteOn(val midi: Int, val velocity: Int) : AudioEvent
    data class NoteOff(val midi: Int) : AudioEvent
    data class Click(val strong: Boolean) : AudioEvent
}
```

**为什么变速不影响精度**：`advance(frames, speed)` 内部把 `speed` 乘进采样点推进量（`renderedFrames += frames * speed` 用定点数累加，避免浮点漂移），音符起始位置换算成"变速后的采样点"。用 `Long` 定点（`frames * 1000 / speed`）保证长时间播放不累积误差。

**关键断言**（任务 9 写测试）：
- 音符起始的采样点误差 **< 1ms**（即 < 48 帧 @48kHz）
- 变速 0.25x / 1.5x 下同样成立
- 连续推进 100 万帧后 playhead 误差仍 < 1ms（**不累积**）

**边界情况**（每条都要有测试）：
- AB 循环跳回：游标要重置到 `loopStartMs` 对应的帧
- seek：游标要二分定位到目标帧
- 暂停/恢复：`advance` 不推进，`renderedFrames` 不变
- 同一帧多个事件（和弦）：全部按序发射
- 音符跨越循环点：noteOff 要在跳回前发

### 任务 5：预渲染 click PCM，删掉 ToneGenerator

- `data/audio/ClickPcm.kt`：启动时用代码生成两段 PCM（强拍 1.2kHz + 弱拍 800Hz，各 30ms，带 5ms 淡入淡出避免爆音），存成 `FloatArray`。
- `AudioEvent.Click(strong)` 在渲染线程里把对应 PCM 混进 buffer（**按采样点对齐，不是"下一帧开始"**）。
- **彻底删除**：`android.media.ToneGenerator` 的 import、`tone` 字段、`startTone` 调用、`release()` 里的 `tone?.release()`。
- 验证：`grep -rn "ToneGenerator" app/src` 无输出。

### 任务 6：PianoSynth 模态合成重写

改成 `AudioSource.SYNTH` 的**独立可选音色**（用户显式选），不是兜底。

- 物理模型（每泛音独立）：
  - 非谐性：`fₙ = n · f₀ · √(1 + B·n²)`，钢琴 `B ≈ 0.0004`（低音区更大）
  - 每泛音独立衰减：高次泛音衰减更快，`τₙ = τ₀ / (1 + α·n)`
  - 力度映射：力度影响**高频泛音的初始幅度**（轻弹更暗），不只是音量
  - 琴槌噪声：noteOn 后 10ms 内叠加一段带通噪声
  - 音板共鸣：加 2–3 个固定共振峰的弱反馈
- 复音：32（比现在的 16 高，因为现在有 SF2 之外的独立场景）
- **渲染也在 Oboe 回调里**，不再自己开 `AudioTrack` + `Thread`。
- 验证：生成一段 C4 单音的 PCM 落盘做频谱检查——第 2 泛音频率应是 `2·f₀·√(1+4B)` 而不是 `2·f₀`。这是唯一能证明非谐性真的实现了的检查。

### 任务 7：PlaybackEngine 时钟反转 + 零兜底

**删除**：`PlaybackEngine.kt` 整个文件。**新建** `ui/playback/PlaybackController.kt`：

```kotlin
@Singleton
class PlaybackController @Inject constructor(
    private val audioEngine: AudioEngine,
    private val exoPlayerFactory: ExoPlayerFactory,
    private val scope: CoroutineScope,
) {
    val playheadMs: StateFlow<Long>          // 只读，来源见下
    val state: StateFlow<PlaybackState>      // Idle / Playing / Paused / Finished / Failed(AppError)
    val practicedMs: StateFlow<Long>
    val current: StateFlow<LoadedScore?>     // 当前装的是哪首（null = 没装）

    /** 换曲：卸载旧时间轴、停音频、装新时间轴。不抛异常，失败走 state。 */
    fun load(timeline: ScoreTimeline, audioResolver: AudioResolver)
    fun release()

    fun play(); fun pause(); fun seekTo(ms: Long); fun setSpeed(v: Float)
    fun setAudioSource(source: AudioSource)
    fun setMode(mode: PlaybackMode)
    fun setMetronome(on: Boolean); fun setLoop(a: Int?, b: Int?)
}

/** PRACTICE = 跟练（下落区 / 键盘 / 节拍器全开）；PREVIEW = 详情页试听，只播音频。 */
enum class PlaybackMode { PRACTICE, PREVIEW }
```

**为什么 `timeline` 不能放构造参数**（审查 F2）：`@Singleton` + 构造参数带 `timeline` 意味着一个实例只服务一首曲子，做不到「换曲继续用同一个 controller」。而 B5 的详情页试听、B6 的跟练页与五线谱页、B7 的迷你播放条/全屏播放页**全都共用这一个单例**，跨曲目切换是必然的。所以 `timeline` 只能运行时 `load()`。

**`AudioResolver` 是什么**：把「这首曲子有没有示范/伴奏音轨」这件事收成一个接口，`load()` 时传进来：

```kotlin
interface AudioResolver {
    suspend fun uriFor(kind: AudioTrackKind): Outcome<String>
}
```

B2 的 `ScoreRepositoryImpl` 提供实现。**`AudioTrackKind`（`DEMO` / `ACCOMPANIMENT`）和 `AudioSource`（`DEMO` / `ACCOMPANIMENT` / `SYNTH` / `SF2` / `OFF`）是两个枚举**（审查 F3）：前者决定「去拿哪个文件」，后者决定「用哪种声音」。`setAudioSource(source: AudioSource)` 内部按映射表决定要不要调 `audioResolver`：

| `AudioSource` | 行为 |
|---|---|
| `DEMO` / `ACCOMPANIMENT` | 取对应音轨；`uriFor` 返回 `Failure` → `state = Failed(AudioUnavailable)`，UI 把该选项置灰 |
| `SYNTH` | 模态合成，不碰网络 |
| `SF2` | FluidSynth；SF2 未就绪 → `Failed(SoundFontUnavailable)`，UI 把该选项置灰 |
| `OFF` | 只有节拍器 |

**`PlaybackMode.PREVIEW`**（审查 F13）：B5 的详情页试听需要「只播不跟练」——不启动下落区、不显示键盘、不开节拍器。`PREVIEW` 下调度器只发射音频事件，`SampleAccurateScheduler` 的节拍事件跳过；UI 侧 B5/B6 按 `mode` 决定画不画键盘。

**`load()` 的失败语义**：`load` 期间 `state` 保持 `Idle`，装成功才转 `Playing`/`Paused`；失败转 `Failed(AppError)`。**不抛异常**——`load` 是 UI 生命周期里调用的，抛异常会绕过错误面板。

**跨批次连带**：B5 详情页试听换曲时调 `load()` + `setMode(PREVIEW)`；B6 跟练页/五线谱页进入时 `load()` + `setMode(PRACTICE)`；B7 迷你播放条跟随 `current` 与 `state`，自己不持有曲目。

**时钟来源（两条，互斥）**：

| 音源 | playhead 怎么算 |
|---|---|
| `SYNTH` / `OFF`（只有节拍器） | `audioEngine.framesRendered() * 1000 / sampleRate` |
| `DEMO` / `ACCOMPANIMENT` | `exoPlayer.currentPosition − audioOffsetMs` |

**删除的兜底**（4 处，逐条对应）：

| 现在 | 改成 |
|---|---|
| `prepareAudio()` 找不到音频 → 静默切 `SYNTH` | `state = Failed(AppError.AudioUnavailable(...))`；UI 把该音源选项置灰 + 标注"这首曲子没有示范音频" |
| `onPlayerError` → 静默降级节拍器 | `state = Failed(AppError.AudioUnavailable(error))`；播放中断 + 错误面板 + 重试按钮 |
| `startPlaying()` 的 `runCatching { player.play() }.onFailure { 切合成 }` | 去掉 `runCatching`，ExoPlayer 抛就让它抛，ViewModel 层 catch 成 `AppError.AudioUnavailable` |
| 构造时 `if (sf2Loaded) soundFontSynth else PianoSynth` | 音源选择是**用户显式行为**：`AudioSource.SYNTH` 走模态合成，`AudioSource.SF2`（新增）走 FluidSynth；SF2 没加载时 `SF2` 选项置灰 |

**新增音源枚举值**：`AudioSource` 加 `SF2`（B1 已有的枚举加一个值，`key = "sf2"`），变成 5 个值。`Mappers.kt` 的 `ofKey` 认不出来会抛——**老数据里没有 "sf2"，所以不会有兼容问题**，但要确认 `PracticeOptionsTest` 的"每个枚举的 key 都等于常量名的小写"这条测试仍然成立。

**同时引入 `AudioTrackKind`**（B2 任务 4 已定义，B3 在 `AudioResolver` 里消费）。不要把 `SF2` 塞进 `AudioTrackKind`——`AudioTrackKind` 回答「去拿哪个文件」，`AudioSource` 回答「用哪种声音」，混用会让 `audioUri(scoreId, SF2)` 这种不存在的语义再次出现。

**设置页连带**：B7 的「默认播放类型」从 3 个选项（示范 / 伴奏 / 合成）变 5 个（+ SF2 + 仅节拍器），B7 计划里已按 5 个写。

**变速**：`setSpeed(v)` 范围 `0.25f..1.5f`，越界直接抛 `IllegalArgumentException`（不 `coerceIn`）。ExoPlayer 模式用 `PlaybackParameters(speed)`；合成模式传给调度器。

**`practicedMs`**：改成由 `SystemClock.elapsedRealtime()` 差值算，不再在 tick 循环里累加。

### 任务 8：SF2 管理

- 音色库：**Salamander Grand Piano**（CC-BY 3.0，署名必须出现在设置页和关于页）。
- **SHA-256 的来源必须先定**（审查 F1，阻塞级）。实测服务器现状：

| 端点 | 存在 | 返回字段 |
|---|---|---|
| `GET /app/soundfonts` | ✅ `server/app/main.py:1628` | `filename` / `size` / `label` / `description` / `downloadUrl` —— **无 sha256** |
| `GET /app/soundfont/{filename}` | ✅ 第 1649 行 | `FileResponse`，支持 Range |
| `GET /app/soundfont/manifest.json` | ❌ | **不存在** |

  音色文件是管理员通过 `POST /soundfont/upload` 上传的，**客户端无法预知哈希**，所以哈希必须有可信来源。两条路（开工前必须定，见第九节）：
  - **A（推荐）**：服务器在 `/app/soundfonts` 每一项里加一个 `sha256` 字段（服务端 `hashlib.sha256` 算一次并缓存）。这是**最小服务器改动**，一行字段；代价是破掉设计文档「Server / Web 本轮不动」这条约束——但设计文档同时明确要求「SHA-256 校验后本地缓存」，两条冲突时以后者为准。
  - **B**：放弃 SHA-256，只做 `size` + RIFF 头（`RIFF....sfbk`）校验。**这是降级**，需要你明确接受：能挡传输截断，挡不住篡改。
  - **不接受「Android 侧自己算一次然后存本地当基准」**——那等于没有校验，基准值来自被校验对象本身。

- 下载流程（按 A 方案写；选 B 就把第 1、3 步换成 size + RIFF 头）：
  1. 读 `GET /app/soundfonts`，按 `filename` 找到目标项，拿到期望的 `sha256` 和 `size`
  2. 下载到 `<cache>/soundfont/salamander.sf2.tmp`（走 B2 的 `HttpClient.getBytesResumable`，保留断点续传）
  3. **边下边算 SHA-256**（`DigestInputStream`），不要下完再读一遍 40MB
  4. 校验通过 → `renameTo` 正式文件名；**校验失败 → 删 tmp + `AppError.SoundFontUnavailable`**
  5. `size` 不符同样算失败（截断的下载可能刚好 SHA 也不对，但 size 先能挡住大部分）
- **不要假设 `assets/soundfont/` 存在**（实测不存在）——SF2 只能从服务器下载，没有「内置音色」这条退路。
- 状态机（`SoundFontState`）：`Unloaded` / `Downloading(bytesRead, total)` / `Verifying` / `Ready(file, sha256)` / `Failed(AppError)`
- **删掉** `loadStatus: String` 的中文字符串状态。
- **`SoundFontSynth.stop()` 里 `nativeClose()` 改掉**：停止播放不等于卸载音色库。音色库加载一次常驻，播放停止只 `fluid_synth_all_notes_off()`。

### 任务 9：音频专项测试

| 测试 | 断言 |
|---|---|
| `SampleAccurateSchedulerTest` | 每个音符的 noteOn 采样点误差 < 48 帧（1ms @48kHz）；0.25x / 1.0x / 1.5x 三档都测 |
| `SchedulerNoDriftTest` | 连续 `advance` 100 万帧后，累计 playhead 误差 < 1ms |
| `SchedulerLoopTest` | AB 循环跳回后游标正确重置；跨循环点的音符先 noteOff 再跳 |
| `SchedulerSeekTest` | seek 到任意位置后，下一个事件不早于目标帧 |
| `ClockMonotonicTest` | 用 `FakeClock` 断言 playhead 单调不减（除了 seek 与循环跳回） |
| `ClickPcmTest` | 强拍/弱拍 PCM 长度 30ms、淡入淡出无突变（相邻采样差 < 0.1） |
| `ModalSynthTest` | C4 单音的第 2 泛音频率 ≈ `2·f₀·√(1+4B)`（误差 < 0.5%） |
| `NoAllocationTest` | 用 `AllocationTracker` 或手动 `-Xno-optimized-callable-references` 断言渲染回调零分配（**能测就测，测不了就写清为什么**） |

### 任务 10：真机验证（必须真机）

模拟器的音频延迟和调度行为跟真机完全不同，**模拟器过了不代表能用**。

逐项确认：
1. 合成模式播放 30 秒，音画偏差肉眼不可见
2. 变速 0.25x 慢放，节拍器仍然准
3. AB 循环跳回 20 次，无爆音、无悬挂音符
4. 切音源（示范 → 合成 → 伴奏）位置保持
5. 播放中切后台再回来，状态正确恢复
6. 拔耳机 / 来电打断 → `Failed(AudioUnavailable)` + 错误面板，**不是静默降级**
7. 连续播放 10 分钟无内存增长（`adb shell dumpsys meminfo`）
8. `adb logcat` 里渲染线程**没有任何日志输出**（零日志铁律）

### 任务 11：收尾提交（分 6 次）

```
1. ci: 首次在 GitHub 真实环境验证质量网
2. test(audio): 建立 FakeClock / FakeAudioSink 测试基础设施
3. feat(audio): Oboe 接入并替换 AudioTrack 自建线程
4. feat(audio): FluidSynth 替换 TinySoundFont，事件走无锁队列
5. feat(audio): 采样点调度器 + 预渲染 click，删除 ToneGenerator
6. refactor(audio): 时钟反转、删除全部静默降级、变速扩到 0.25–1.5x
```

理由：Oboe、FluidSynth、调度器三块要能各自回滚。**如果 FluidSynth 引入失败，可以只回滚提交 4，前三个提交（Oboe + 调度器 + click）仍然是净收益。**

---

## 五、为什么这么做

**为什么音频线程做时钟源**：`delay(16)` 的抖动来自协程调度和 UI 线程负载，掉一帧就永久漂移。音频系统的回调由内核调度，采样计数是确定性的。反转之后音画误差从"累积漂移"降为"单帧渲染延迟"——这是唯一能到生产级的做法。

**为什么采样点调度**：每帧检查一次意味着音符起始有最多 16ms 的量化误差，节拍器尤其明显。提前按采样点调度进 buffer，误差降到 0。

**为什么把调度器做成纯 Kotlin**：Oboe 回调在 native 层，JVM 单测碰不到。把"什么时候发声"抽成纯 Kotlin 的 `SampleAccurateScheduler`，就能在 CI 上断言采样点误差——这是整个 B3 唯一能自动化验证的核心指标。

**为什么用无锁 SPSC 队列而不是继续用 mutex**：现在的 `pthread_mutex` 让 `nativeRender`（音频线程）和 `nativeNoteOn`（UI 线程）互相阻塞。音频线程被阻塞 = 爆音。SPSC 队列两边都不阻塞。

**为什么渲染回调里禁日志**：`Timber.d` 会分配 String、可能触发 IO。音频回调里一次分配就可能造成 underrun。

**为什么 SF2 要 SHA-256**：音色库是 40MB+ 的可执行数据（会被 native 代码解析）。损坏的 SF2 会让 FluidSynth 崩溃，被篡改的 SF2 更危险。校验成本几乎为零。

**为什么删掉 `SoundFontSynth.stop()` 里的 `nativeClose`**：现在停止播放会卸载音色库，下次播放要重新加载 40MB。这是纯粹的浪费。

**为什么必须真机验证**：音频延迟、采样率、underrun 行为都跟硬件强相关。这一批不能只看 CI 绿。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过；四个 ABI 的 `libpiano_synth.so` 齐全
2. `./gradlew :app:testDebugUnitTest` 全绿，**用例数不少于 B2 结束时的数量**
3. `./gradlew ktlintCheck` / `:app:detektMain` / `:app:detektTest` 通过
4. `./gradlew :app:verifyPaparazziDebug` 通过
5. **GitHub Actions 真实环境全绿**（B0 遗留项）
6. `grep -rn "ToneGenerator\|AudioTrack\|tsf\.h" app/src` 无输出
7. `grep -rn "runCatching" app/src/main/java/com/gang/piano/ui/playback` 无输出
8. `grep -rn "org\.json" app/src/main --include=*.kt` **只剩 `ScoreWebView.kt` 一处**（B6 清）
9. `PlaybackController` 是 `@Singleton` 且构造参数里**没有** `ScoreTimeline`；有 `load()` / `release()` / `setMode(PlaybackMode)`
10. 调度器测试断言采样点误差 < 1ms，0.25x / 1.0x / 1.5x 三档都过
11. 真机 8 项验证全部通过
12. 内存：连续播放 10 分钟无增长

---

## 七、明确不做

- 不改 UI 视觉（B4/B5/B6）——`PlaybackController` 只暴露 `StateFlow`，屏幕怎么画是 B6 的事
- 不改曲库/详情页（B5）
- 不接 Sentry（B7）
- 不动 Server / Web —— **唯一例外是 F1 选 A 时的 `/app/soundfonts` 加 `sha256` 字段**，只加一个字段，不动路由结构、不动其他返回
- **不做"降级到 TinySoundFont"这种退路**——FluidSynth 引不进来就停下来报告

---

## 八、风险与回滚

| 风险 | 概率 | 缓解 |
|---|---|---|
| FluidSynth 交叉编译失败（glib 依赖） | **高** | 备选预编译 `.so`；若都不行，停在任务 3 报告，不退回 tsf.h |
| Oboe 1.11.2 在部分 ROM 上崩溃 | 中 | 已在 B0 排除 1.11.0；真机验证覆盖 2 台不同厂商设备 |
| 无锁队列实现有 bug（丢事件/乱序） | 中 | 队列本身单测（多线程压测 100 万事件）；`SchedulerLoopTest` 覆盖跳回 |
| 时钟反转后 ExoPlayer 模式的偏移算错 | 中 | `audioOffsetMs` 保留在设置里；真机验证第 4 项专门测切音源 |
| 零分配要求在 Kotlin 侧做不到 | 中 | 渲染回调全在 C++，Kotlin 只提交事件（走 ByteBuffer），天然零分配 |
| 真机验证需要两台设备 | 低 | 提前准备；只有一台就明确写进遗留项 |

**回滚粒度**：6 个提交。最坏情况回滚到 B2 结束状态，domain/data 层不受影响（`SampleAccurateScheduler` 在 domain，删了也不影响别的）。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| **SF2 的 SHA-256 从哪来**（审查 F1，**阻塞**） | A 服务器 `/app/soundfonts` 加 `sha256` 字段（破「Server 本轮不动」）/ B 放弃校验只验 size + RIFF 头（降级） | **A**——一行字段；设计文档明确要求「SHA-256 校验后本地缓存」，两条冲突时以校验要求为准 |
| FluidSynth 引入方式 | FetchContent 源码编译（**必须 pin tag**）/ 预编译 `.so` | **先试 FetchContent**，失败再预编译。两者都失败就停下来 |
| `AudioSource` 新增 `SF2` | 加 / 不加（SF2 和 SYNTH 合并） | **加**——两个音色是并列的可选项，不是主备关系 |
| `PlaybackController` 的 `timeline` | 构造参数 / 运行时 `load()` | **运行时 `load()`**——单例要跨曲目复用，构造参数做不到 |
| 变速越界 | 抛异常 / `coerceIn` | **抛异常**——和 B1 的越界拒绝一致 |
| SF2 校验失败 | 报错 + 重试 / 报错 + 换合成 | **报错 + 重试**，不换合成（零兜底） |
| 真机验证设备 | 你提供 / 我列清单你自己跑 | **你提供设备**，我出验证脚本和检查项 |

**如果 F1 选 A**：本批要额外提交一次服务器改动（`server/app/main.py` 的 `/app/soundfonts` 加 `sha256` 字段 + 单元测试），单独一个提交，与 Android 侧分开，方便回滚。
