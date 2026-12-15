# REVIEW：B3 音频引擎专项审查（第二轮）

审查日期：2026-12-14
审查对象：`docs/PLAN-B3-音频引擎重写.md`（500 行，已含第一轮 F1/F2/F3/F13/F17 的修正）
审查依据：
1. `docs/DESIGN-生产级重构-Android.md`
2. 代码实测（`gang-refactor` HEAD `724fa54`）
3. Oboe 官方文档（低延迟音频、构建设置）
4. FluidSynth 官方 wiki（Using prebuilt libraries on Android）

结论：**第一轮修掉的 5 条都是「计划内部不一致」，这一轮查出的是「计划与现实不符」。**
4 条阻塞级（其中 B3-1 是架构自相矛盾，不先定架构就开工会做不完）、8 条重要遗漏、8 条事实/一致性问题。

---

## 一、阻塞级

### B3-1 · 架构自相矛盾：Kotlin 写的调度器和合成器进不了 C++ 音频回调

**计划里的三句话互相排斥**：

| 位置 | 写了什么 |
|---|---|
| 第二节 目标形状 | `onAudioReady 回调（音频线程，零分配、零加锁、零 JNI 调用）` 里跑 `SampleAccurateScheduler` 和 FluidSynth |
| 任务 1 / 任务 4 | `SampleAccurateScheduler` 是 `domain/audio/` 的**纯 Kotlin**，签名 `fun advance(frames: Int, speed: Float): List<AudioEvent>` |
| 任务 6 | `ui/playback/PianoSynth.kt` 模态合成重写，**「渲染也在 Oboe 回调里」** |

`onAudioReady` 是 `oboe::AudioStreamDataCallback` 的 **C++ 虚函数**。回调里既然禁 JNI，Kotlin 对象就进不去——`SampleAccurateScheduler` 和 `PianoSynth` 都不可能在那个回调里执行。

**而且 `advance` 的签名本身就违反零分配铁律**：返回 `List<AudioEvent>`，而 `AudioEvent` 是 `sealed interface` + 三个 `data class`——每帧至少分配一个 ArrayList + 每个事件一个对象。铁律 2 写的是「渲染回调里零内存分配」。

**现状证据**（这正是现在能跑起来的原因）：
- `PianoSynth.kt`：Kotlin 渲染（`Voice.render`）+ 自建 `Thread` + `AudioTrack.write()`
- `SoundFontSynth.kt`：Kotlin 渲染线程，循环调 `nativeRender(jshortArray, frames)`——**每帧一次 JNI 数组拷贝**，这才是计划想删掉的东西

**必须先定架构，三选一**：

| 方案 | 做法 | 代价 | 采样点精度 |
|---|---|---|---|
| **A（推荐）· 调度器用 C++ 重写** | `load()` 时把音符表一次性经 JNI 传给 C++（不在热路径）；C++ 侧持有调度器；Kotlin 侧保留一份**纯 Kotlin 等价实现仅供单测** | 双实现有不一致风险，需要对拍测试 | 真·采样点精确 |
| **B · Kotlin 预计算 + C++ 消费** | Kotlin 侧提前算好「下一段 buffer 内的事件」，经 `DirectByteBuffer` 提交；C++ 回调只消费 ByteBuffer | 提前量（1–2 个 buffer）引入固定延迟；调度器仍在 Kotlin 线程跑，零分配要靠预分配数组 | 精确（提前量是常数） |
| **C · 维持现状架构，只换输出层** | 保留 Kotlin 渲染线程，只把 `AudioTrack` 换成 Oboe 的阻塞写 | 拿不到采样点调度，B3 的核心目标落空 | 仍是每帧 16ms 量化 |

**注意 B 方案和计划里 `nativeSubmitEvents(ByteBuffer)` 的设计吻合**——但计划没意识到这个设计和「调度器在回调里跑」是互斥的。这个决策不定，B3 的任务 1/2/4/6 全都要返工。

---

### B3-2 · Oboe 根本没接进来：gradle 缺 3 处、CMake 缺 2 处

计划任务 2 写「依赖：`libs.versions.toml` 已声明 `oboe = "1.11.2"`」——**声明了，但没用**。实测 `app/build.gradle.kts` 的 `dependencies` 块里**没有 `implementation(libs.oboe)`**。

按 Oboe 官方文档，接入需要 5 步，计划只做了 1 步（CMakeLists 里的 `target_link_libraries`，而且写错了）：

| 步骤 | 官方要求 | 计划 / 现状 |
|---|---|---|
| 1 | `dependencies { implementation("com.google.oboe:oboe:1.11.2") }` | ❌ **缺失**（`libs.oboe` 已声明未引用） |
| 2 | `android { buildFeatures { prefab = true } }` | ❌ **缺失** |
| 3 | `defaultConfig { externalNativeBuild { cmake { arguments("-DANDROID_STL=c++_shared") } } }` | ❌ **缺失**（现状 `externalNativeBuild` 只配了 `path` + `version`） |
| 4 | `find_package(oboe REQUIRED CONFIG)` | ❌ **缺失** |
| 5 | `target_link_libraries(<lib> log oboe::oboe)` | ⚠️ 计划写的是裸 `oboe`，**链接会失败** |

第 3 步还连带影响 FluidSynth：官方 Android 预编译包要求 `c++_shared`，否则 `libc++_shared.so` 不会被打进 APK。

---

### B3-3 · FluidSynth 的引入方案不可行

计划任务 3：「首选 CMake `FetchContent` 拉 FluidSynth 源码」，风险表写「FluidSynth 交叉编译失败（glib 依赖）概率**高**」——**风险识别对了，但没给解法**，等于把最大风险留成开放式。

**为什么 FetchContent 走不通**：
- FluidSynth 2.x 依赖 glib（`g_atomic` / `g_async_queue` / `g_slist` / `GList`）
- glib 用 **meson / autotools**，不是 CMake，`FetchContent` 拉不了
- 历史上的 Android 交叉编译脚本要**先编 libiconv → libffi → gettext → glib → oboe → 最后才是 fluidsynth**（见社区脚本），是周级别工作量，不是「CMake 拉一下」

**官方其实提供了 Android 预编译包**（`fluidsynth--android24.zip`，API 24+、16KB 页对齐、c++_shared、无 OpenMP），但计划把它当「备选」且只写了一句「体积大但构建快」，严重低估：

1. **必须同时打包 8–10 个 `.so`**：`libfluidsynth` / `libfluidsynth-assetloader` / `libFLAC` / `liboboe` / `libogg` / `libopus` / `libsndfile` / `libvorbis` / `libvorbisenc` / `libvorbisfile`（旧版还包括 `libgio-2.0` / `libglib-2.0` / `libgmodule-2.0` / `libgobject-2.0` / `libgthread-2.0` / `libinstpatch-1.0` / `libpcre`）
2. 官方原话：**「如果你不这么做，项目可能能编译通过，但运行时会因为缺依赖而失败」**
3. **预编译包自带 `liboboe`**——和我们要链的 `oboe::oboe` 1.11.2 是两个 Oboe，会冲突。源码编译时应该 `-Denable-oboe=0 -Denable-opensles=0`，因为我们**不用 FluidSynth 的音频驱动**（自己开 Oboe 流，只调 `fluid_synth_write_float`）
4. 必须 `-DANDROID_STL=c++_shared` 让 NDK 打包 `libc++_shared.so`

**修正方向**：把「官方 Android 预编译包」提为**首选**，`FetchContent` 降为「不推荐，预计失败」。任务 3 要写出完整的接入清单（哪些 `.so`、怎么 `find_package(FluidSynth REQUIRED CONFIG PATHS ...)`、怎么进 `jniLibs`、怎么避免 Oboe 重复链接）。

---

### B3-4 · 变速的定点算法写反了，而且计划自己的判据正好会打脸

计划任务 4 原文：

> `advance(frames, speed)` 内部把 `speed` 乘进采样点推进量（`renderedFrames += frames * speed` 用定点数累加，避免浮点漂移），音符起始位置换算成"变速后的采样点"。用 `Long` 定点（`frames * 1000 / speed`）保证长时间播放不累积误差。

**三个错误叠在一起**：

| 问题 | 说明 |
|---|---|
| **方向反了** | `frames * 1000 / speed`：speed=0.5 → 推进 ×2000（快 2 倍）；speed=1.5 → ×666（慢 1.5 倍）。慢练变成快进 |
| **不是定点** | `frames * speed` 是浮点乘，和「用定点数累加」自相矛盾 |
| **会累积误差** | 定点除法必须**保留余数**。`frames * speedMilli / 1000` 每帧最多丢 1/1000 帧，100 万帧累积 1000 帧 ≈ **21ms @48kHz**——超过计划自己定的「连续推进 100 万帧后误差 < 1ms」判据 |

正确写法（示意）：

```kotlin
// 乐谱位置以「输出帧」为单位推进；speedMilli = (speed * 1000).toLong()
val delta = frames * speedMilli
scoreFrames += delta / 1000
remainder += delta % 1000          // ← 余数必须留着，否则 100 万帧后漂 21ms
if (remainder >= 1000) { scoreFrames += 1; remainder -= 1000 }
```

变速是钢琴练习的**核心场景**，而这是 B3 唯一能自动化验证的核心指标——算法写错，判据形同虚设。

---

## 二、重要遗漏

### B3-5 · 采样率是运行时才知道的，但调度器把它当构造参数

- 调度器签名 `SampleAccurateScheduler(sampleRate: Int, ...)`——构造参数
- JNI 桥 `nativeStart(sampleRate, framesPerCallback)`——**Kotlin 往 C++ 传采样率**
- 但 Oboe 官方明确：**「避免采样率转换——使用设备的自然采样率，方法是不指定采样率」**。采样率是**开流后**由 `stream->getSampleRate()` 决定的

更硬的问题：**B7 设置页可以在没播放时预下载并加载 SF2**，那时流没开、没有采样率。而现状 `nativeLoadFile(path, sampleRate)` 正是在加载时传采样率（`SoundFontSynth.kt:74` 的 `sampleRate` 默认 44100）。

现状还有一处兜底：`PianoSynth.kt:136` `if (sampleRate < 44100) sampleRate = 44100`。

**正确顺序**：`nativeStart()` **不传采样率** → 开流 → C++ 读 `stream->getSampleRate()` / `getFramesPerCallback()` / `getSharingMode()` → `nativeStreamInfo()` 回传 Kotlin → 才构造调度器 / 重建 fluid synth。

---

### B3-6 · JNI 桥「只暴露 4 个方法」不够

实测现状 **9 个** JNI 方法（`soundfont_synth_jni.c`）：
`nativeLoadFile` / `nativeLoadMemory` / `nativeClose` / `nativeNoteOn` / `nativeNoteOff` / `nativeAllNotesOff` / `nativeRender` / `nativeActiveVoices` / `nativeSetVolume`

计划只留 4 个（`nativeStart` / `nativeStop` / `nativeFramesRendered` / `nativeSubmitEvents`），**缺**：

| 缺的方法 | 谁需要 |
|---|---|
| `nativeLoadSoundFont(path)` | 任务 3 / 任务 8 必需 |
| `nativeAllNotesOff()` | 任务 8 明确要 `fluid_synth_all_notes_off()`；AB 循环跳回也要 |
| `nativeSetVolume(gain)` | 现状 `SoundFontSynth.kt:445` 在用 |
| `nativeActiveVoices()` | 任务 3 的验证步骤要用 `fluid_synth_get_active_voice_count()` |
| 音源切换（SYNTH / SF2 同流） | 任务 7 要求两种音源并列可选 |

**顺带**：计划说要删 `nativeRender` 的每帧 JNI 数组拷贝，但没说清渲染数据走哪条路。Oboe 的 `onAudioReady(stream, audioData, numFrames)` 里 `audioData` **就是输出缓冲**，C++ 直接写它即可，**不需要任何 JNI 往返**——这比 `DirectByteBuffer` 更干净，应该写进计划。

---

### B3-7 · `BeatMark` 不存在，`tempoMap` 在运行路径上拿不到

调度器签名 `SampleAccurateScheduler(notes, tempoMap: TempoMap, beats: List<BeatMark>)`。

**实测 `domain/`**：

| 类型 | 存在 | 说明 |
|---|---|---|
| `NoteEvent` | ✅ `domain/ScoreTimeline.kt:9` | `startMs / durationMs / midi / hand / fingering / measureIndex / voice` |
| `TempoMap` | ⚠️ `domain/musicxml/TempoMap.kt:20`，**`internal class`** | 只在解析时用 |
| `BeatMark` | ❌ **不存在** | 节拍点要从 `MeasureInfo(startMs, durationMs, beats)` 推导 |

**更关键**：`ScoreTimeline` **不持有 `TempoMap`**——它只有 `bpm: Double`（单一速度），时间单位**已经是毫秒**。而 `PlaybackController.load(timeline, audioResolver)` 只传 `ScoreTimeline`，**拿不到 TempoMap**。

而且变速只需要 `ms × speed`，**根本不需要 TempoMap**。这个参数应该删掉。

现状节拍器（`PlaybackEngine.tickMetronome`）：`beatMs = 60_000.0 / timeline.bpm`，`beat = playheadMs / beatMs`，强拍靠 `beat % measures.first().beats`——**没乘 speed，变速时节拍器是原速**（现状 bug，B3 换采样点调度后自然修正，但要写清 `BeatMark` 用乐谱时间推导）。

---

### B3-8 · `NoteEvent` 没有 velocity

`AudioEvent.NoteOn(midi, velocity)` 需要力度，但实测 `NoteEvent` 的字段里**没有 velocity**。

现状是固定值：`PlaybackEngine.tickSynth` 用 `synth.noteOn(note.midi, 80)`，`SynthEngine.noteOn` 默认 `velocity = 90`。

两条路，必须写清：
- **A**：固定力度（保持现状行为），把常量写进计划
- **B**：给 `NoteEvent` 加 `velocity` 字段 → 要改 B1 已完成的 `MusicXmlParser` + `MidiParser` + 全部 domain 测试，**会影响 B1 的 99.6% 覆盖率基线**

---

### B3-9 · 预备拍（count-in）整个功能在 B3 里消失了

**现状**（实测 `PlaybackEngine.kt`）：`countInEnabled` / `countingIn` / `countInBeat` / `startCountIn()`（`delay` 协程 + `ToneGenerator`）；`PracticeScreen.kt:293` 用 `CountInOverlay(beat = engine.countInBeat)` 渲染。

**B3 的 `PlaybackController` 签名里没有任何 count-in 字段**，任务 7「删除的兜底」也没提。B3 删掉 `ToneGenerator` 之后，**预备拍的拍点声没有来源**。

B6 的 Paparazzi 4 态明确含「预备拍」，B8 的功能回归也没有预备拍条目——**这是一条会一路漏到 B8 的功能丢失**。

---

### B3-10 · 「同音高连续音符」的重触发语义没进边界清单

现状 `tickSynth` 的关键逻辑：

```kotlin
} else if (curNote.startMs != prevNote.startMs) {
    // 同音高但是不同的音符（长音→短音重触发）：先 off 再 on
    synth.noteOff(midi)
    synthSounding.remove(midi)
}
```

这是 git `e2df5f0 fix: 相同音高连续音符不发声（长音接短音）` 修的 bug。

B3 任务 4 的边界情况只列了「AB 循环 / seek / 暂停 / 和弦 / 跨循环点」，**没有这条**。重写调度器后很可能回归——而且这个 bug 的表现是「音符偶尔不响」，正是最难在真机上发现的那类。

**同理**：`finishPlayback` 里「延长 1.5 秒让最后一个音自然衰减」也没提。

---

### B3-11 · 零兜底清单漏了 `ui/playback` 里的 7 处

任务 7 只列了 4 处，全在 `PlaybackEngine` / `AppViewModel`。实测 `ui/playback` 和 native 里还有：

| 位置 | 现状 | 性质 |
|---|---|---|
| `PianoSynth.kt:145` | `createAudioTrack(stereo = true) ?: createAudioTrack(stereo = false)` | 立体声失败**降级单声道** |
| `PianoSynth.kt:147-149` | 两种都失败 → `Timber.e("FATAL: ...")` + `active = false; return` | **静默不工作** |
| `PianoSynth.kt:163` | `catch (e: Exception) { Timber.e(e, "AudioTrack.play() failed") }` 后继续 | 吞异常 |
| `PianoSynth.kt:221` | 渲染线程 `catch (e: Exception) { Timber.e(...); break }` | 渲染线程吞异常 |
| `PianoSynth.kt:279` | `createAudioTrack` 内 `catch (e: Exception) { Timber.w(...) }` → 返回 null | 吞异常 |
| `PlaybackEngine.kt:429-430` | `release()` 里 `runCatching { player.release() }` / `runCatching { tone?.release() }` | 吞异常 |
| `soundfont_synth_jni.c:42` | `if (g_piano_preset < 0) g_piano_preset = 0;` | 找不到 Grand Piano preset 就用 0 号（**可能是任意乐器**） |

**完成判据 7 只 grep `runCatching`**——`catch (e: Exception)` / `catch (_: Exception)` / C 侧的 `if (x < 0) x = 0` 都不在判据里，会漏清。

---

### B3-12 · 渲染线程日志和「等锁」没被点名

- `PianoSynth.kt:208`：渲染线程里 `Timber.d("Render: voices=... peak=...")`（每秒一次）——铁律「渲染回调里零 Timber 日志」会命中，但任务 6 只写「模态合成重写」，没点名要删
- Oboe 官方明确回调里禁止：分配/释放内存、文件/网络 IO、**等待互斥锁**、sleep、重计算。B3 铁律 2 漏了「等锁」这条——而 **FluidSynth 内部有 `fluid_rec_mutex`**，`fluid_synth_write_float` 会拿锁
  - 推论：**UI 线程绝不能直接调任何 `fluid_synth_*`**，必须走无锁队列。计划结论对，但「FluidSynth 渲染（native，纯 C++，无锁）」的表述是错的，要改

---

## 三、事实与一致性

### B3-13 · CI 根本不编译 native，任务 0 验证不到 NDK

实测 `.github/workflows/android-ci.yml` 的步骤：`ktlintCheck` → `detektMain detektTest` → `testDebugUnitTest` → `domainCoverage` → `verifyPaparazziDebug`。

**没有 `assembleDebug`，也没有 NDK / CMake 安装步骤。** 这五步都不会触发 `externalNativeBuild`。

任务 0 写「先推一次 CI，验证 B0 遗留的 GitHub Actions 真实环境……NDK 28.2 / CMake 3.22.1 都要它自己下载」——**CI 里没有一步会碰 native**，这一步验证不到任何东西。

**修正**：先给 workflow 加 `assembleDebug` 步骤 + `sdkmanager "ndk;28.2.13676358" "cmake;3.22.1"`，再推。

---

### B3-14 · 「四个 ABI」没有依据，且会放大 FluidSynth 的构建成本

实测 `build.gradle.kts` **没有 `ndk { abiFilters }`** → AGP 默认构建 4 个 ABI。

完成判据 1 写「四个 ABI 的 `libpiano_synth.so` 齐全」。引入 FluidSynth 后 4 个 ABI 交叉编译，CI 时间 ×4；而 x86 / x86_64 只有模拟器用，计划自己说「模拟器过了不代表能用」。

**建议**：`ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }`，判据改成「两个 ABI」，并在计划里写清理由。

---

### B3-15 · `SharingMode::Exclusive` 是「请求」不是「保证」，验证项把帧数写死了

- Oboe 官方：「您的应用**可能不会**获得独占访问权限」。蓝牙场景实测被协商成 `Shared` + `PerformanceMode::None`（oboe issue #2350）
- 任务 2 验证：「真机 `adb logcat` 能看到 `Oboe stream opened: sampleRate=48000 framesPerCallback=192`」——**192 是 Pixel 的典型值，不是保证**。验证应该断言「`getSampleRate()` / `getFramesPerCallback()` 有值且与 `nativeStreamInfo()` 回传的一致」，而不是写死数字
- B3 没设 `setUsage` / `setContentType`。官方要求声明用途；钢琴应该用 `Usage::Media` + `ContentType::Music`（不是 `Game`）

---

### B3-16 · ExoPlayer 模式下「音频线程是唯一时钟源」不成立

铁律 1 写「音频线程是**唯一**时钟源」，但 `DEMO` / `ACCOMPANIMENT` 模式的 playhead = `exoPlayer.currentPosition − audioOffsetMs`。

ExoPlayer 的 `currentPosition` 更新粒度有几十毫秒抖动，拿它驱动 60fps 下落区会抖。应该是：**ExoPlayer 模式仍用音频帧计数做插值，`currentPosition` 只做低频校准**（例如每 500ms 对齐一次）。

**连带**：`audioOffsetMs` 现状在 `data/SettingsStore.kt`（`-300..300`，设置页有滑块，`ScoreScreen.kt:112` / `PracticeScreen.kt:197` 调 `applyAudioOffset`）。B3 说「`audioOffsetMs` 保留在设置里」——但 **B2 任务 4 的 `Settings` 字段清单里没有 `audioOffsetMs`**，B2 也没提迁移它。

---

### B3-17 · `NoAllocationTest` 的方法不对

任务 9 写「用 `AllocationTracker` 或手动 `-Xno-optimized-callable-references` 断言渲染回调零分配」。

- `-Xno-optimized-callable-references` 是**编译器开关**，和测分配无关
- 而且如果架构定为「渲染全在 C++」（B3-1 的方案 A），Kotlin 侧**没有渲染回调可测**；要测 C++ 分配得在 native 侧重载 `operator new` 计数，或用 `mallinfo2`

---

### B3-18 · `ModalSynthTest` 的频谱检查没给方法

任务 9：「生成一段 C4 单音的 PCM 落盘做频谱检查——第 2 泛音频率应是 `2·f₀·√(1+4B)`」。

JVM 单测里做 FFT 要自己写或引库；「落盘」也不适合单测。应该：**在测试里直接对 PCM 做 Goertzel / 简单 DFT 找第 2 泛音峰值**，断言 `≈ 2·f₀·√(1+4B)` 误差 < 0.5%。

---

### B3-19 · `setLoop` 的表示和 `PracticeState` 不一致

| 位置 | 表示 |
|---|---|
| `PracticeState`（B1 已定） | `loopStart: Int = -1` / `loopEnd: Int = -1`（**小节索引，-1 哨兵**） |
| `PlaybackEngine`（现状） | `loopStartMs: Long?` / `loopEndMs: Long?`（**毫秒**） |
| B3 计划 | `setLoop(a: Int?, b: Int?)`（**小节索引，null**） |

三种表示。要统一，并写清 `PracticeState` 的 `-1` 哨兵怎么和 `Int?` 互转。

---

### B3-20 · `handMode` / `keyboardRange` 不在签名里，行为要写清

现状 `tickSynth` **不按手过滤**——合成模式全部音符都发声，UI 的「只练右手」只影响显示。

B3 的 `PlaybackController` 签名没有 `setHandMode` / `setKeyboardRange`，行为应保持不变。但**必须写清「合成模式发声不过滤手 / 音域」**，否则实现者会顺手加过滤，悄悄改变现有行为。

---

## 四、审查结论

| 编号 | 级别 | 状态 |
|---|---|---|
| B3-1 架构自相矛盾 | **阻塞** | ❌ 未修 —— **需要你先定架构** |
| B3-2 Oboe 接入缺 4 步 | **阻塞** | ❌ 未修 |
| B3-3 FluidSynth 方案不可行 | **阻塞** | ❌ 未修 |
| B3-4 变速定点算法写反 | **阻塞** | ❌ 未修 |
| B3-5 采样率时机 | 重要 | ❌ 未修 |
| B3-6 JNI 桥方法不够 | 重要 | ❌ 未修 |
| B3-7 `BeatMark` / `TempoMap` | 重要 | ❌ 未修 |
| B3-8 `NoteEvent` 无 velocity | 重要 | ❌ 未修 |
| B3-9 预备拍功能丢失 | 重要 | ❌ 未修 |
| B3-10 同音高重触发语义 | 重要 | ❌ 未修 |
| B3-11 零兜底漏 7 处 | 重要 | ❌ 未修 |
| B3-12 渲染线程日志 / 等锁 | 重要 | ❌ 未修 |
| B3-13 CI 不编译 native | 事实 | ❌ 未修 |
| B3-14 四个 ABI | 事实 | ❌ 未修 |
| B3-15 Exclusive 是请求 | 事实 | ❌ 未修 |
| B3-16 ExoPlayer 时钟 | 事实 | ❌ 未修 |
| B3-17 零分配测试方法 | 事实 | ❌ 未修 |
| B3-18 频谱检查方法 | 事实 | ❌ 未修 |
| B3-19 loop 表示不一致 | 事实 | ❌ 未修 |
| B3-20 手/音域过滤语义 | 事实 | ❌ 未修 |

**这一轮没有直接改 `PLAN-B3`**——B3-1 的架构选择会决定任务 1/2/4/6 的写法，先改了等于赌一个方案。

---

## 五、需要你裁决的 5 件事

| # | 问题 | 选项 | 我的建议 |
|---|---|---|---|
| **B3-1** | 调度器/合成器在哪一侧 | **A** C++ 重写调度器 + Kotlin 留单测等价实现 / **B** Kotlin 预计算 + C++ 消费 ByteBuffer / **C** 维持现状架构只换输出层 | **A**——唯一能同时满足「采样点精确」和「回调零分配」；代价是要写对拍测试防双实现漂移。B 的提前量会引入固定延迟，C 等于放弃 B3 核心目标 |
| **B3-3** | FluidSynth 怎么引 | 官方 Android 预编译包（8–10 个 `.so`）/ 源码交叉编译（要先编 glib）/ 第三方 Prefab AAR | **官方预编译包**——`FetchContent` 预计失败。要接受 APK 增大约 3–6MB，并处理它自带的 `liboboe` 与 `oboe::oboe` 冲突 |
| **B3-8** | 音符力度 | A 固定值（保持现状 80）/ B 给 `NoteEvent` 加 `velocity` | **A**——B 要改 B1 已完成的解析器 + 全部 domain 测试，会动 99.6% 覆盖率基线；力度对钢琴音色影响大，但可以留到后续批次 |
| **B3-14** | 构建哪些 ABI | 4 个（现状默认）/ 只 `arm64-v8a` + `armeabi-v7a` | **2 个**——x86/x86_64 只服务模拟器，而本批明确「模拟器不行」 |
| **B3-9** | 预备拍 | 迁进 `PlaybackController` / 明确不做 | **迁进去**——现在有 `CountInOverlay` UI，删掉是功能回退 |
