# REVIEW：B2～B8 计划审查

审查日期：2026-12-14
审查依据：
1. `docs/DESIGN-生产级重构-Android.md`（2026-12-14 确认的设计文档）
2. `docs/PLAN-B0-工具链与质量网.md`、`docs/PLAN-B1-领域层重写.md`（已执行批次的事实）
3. superpowers 方法论 `references/01-workflow.md`、`references/02-writing-plans.md`
4. 代码实测（`gang-refactor` 分支 HEAD `724fa54`）

结论：**7 份计划方向正确，但有 4 处阻塞级缺陷、10 处重要遗漏、4 处跨批次不一致、2 处事实错误、2 处方法论偏差。** 本报告逐条给出问题、证据、修正方案。

**修正状态（2026-12-14 落盘）**：22 条发现中 **20 条已修进 7 份计划**，F19 / F20（任务粒度 + 任务级验证）按建议留到每批开工时展开。修正后 7 份计划从 2516 行增加到 2852 行，逐条的落点见第七节。

---

## 一、阻塞级（不解决就开工会返工）

### F1 · B3 依赖一个服务器上不存在的端点

**问题**：B3 任务 8 要求 `GET <base>/app/soundfont/manifest.json`（含 `sha256` / `size`），用来做 SF2 的 SHA-256 校验。

**证据**（实测 `server/app/main.py`）：

| 端点 | 存在 | 返回字段 |
|---|---|---|
| `GET /app/soundfonts` | ✅ 第 1628 行 | `filename` / `size` / `label` / `description` / `downloadUrl` —— **无 sha256** |
| `GET /app/soundfont/{filename}` | ✅ 第 1649 行 | `FileResponse`，支持 Range |
| `GET /app/soundfont/manifest.json` | ❌ | 不存在 |

**冲突**：设计文档写明「Server / Web 本轮不动」，但 SHA-256 校验必须有可信来源。音色文件是管理员通过 `POST /soundfont/upload` 上传的，客户端无法预知哈希。

**修正**：两条路，需要你定（见 B3 第九节）：
- **A（推荐）**：服务器在 `/app/soundfonts` 每项里加一个 `sha256` 字段（服务端 `hashlib.sha256` 算一次，可缓存）。这是**最小服务器改动**，一行字段。
- **B**：B3 不做 SHA-256，只做大小 + RIFF 头校验。**放弃设计文档要求的"校验后本地缓存"**，需要你明确接受降级。

---

### F2 · B3 的 `PlaybackController` 签名与「单例」自相矛盾

**问题**：B3 任务 7 的代码草图把 `timeline` 放在**构造参数**：

```kotlin
class PlaybackController @Inject constructor(
    private val audioEngine: AudioEngine,
    private val exoPlayerFactory: ExoPlayerFactory,
    private val timeline: ScoreTimeline,   // ← 构造参数
    private val scope: CoroutineScope,
)
```

但同一份计划又说它是 `@Singleton`，B6 又说「跟练页 ↔ 五线谱页共用一个 controller，播放不中断」。

**为什么矛盾**：构造参数带 `timeline` 意味着一个 `PlaybackController` 实例只服务一首曲子，无法单例，也做不到「换曲继续用同一个 controller」。B5 的详情页试听、B6 的两个屏幕、B7 的迷你播放条/全屏播放页**全都共用它**，跨曲目切换是必然的。

**修正**：改成运行时加载。

```kotlin
@Singleton
class PlaybackController @Inject constructor(
    private val audioEngine: AudioEngine,
    private val exoPlayerFactory: ExoPlayerFactory,
    private val scope: CoroutineScope,
) {
    /** 换曲：卸载旧时间轴、停音频、装新时间轴。不抛异常，失败走 state。 */
    fun load(timeline: ScoreTimeline, audioResolver: AudioResolver)
    fun release()
    // play / pause / seekTo / setSpeed / setAudioSource / setMetronome / setLoop 不变
}
```

**连带影响**：B5 的详情页试听（换曲时 `load`）、B6 的两个屏幕（进入时 `load`）、B7 的播放条（跟随当前曲目）都要按这个签名写。已在三份计划里同步。

---

### F3 · `AudioSource` 加 `SF2` 会打断 B2 的 Repository 签名

**问题**：B3 要给 `AudioSource` 加一个 `SF2` 值。但现在 `AudioSource.key` **兼任两个语义**：

- 「用哪条音轨」（`demo` / `accompaniment`）—— `ScoreMeta.audioPath(kind)` 和 `PlaybackEngine.uriForKind: (String) -> String?` 都用它
- 「用哪种发声方式」（`SYNTH` 合成 / `OFF` 仅节拍器）

B2 任务 4 写的 `ScoreRepository.audioUri(scoreId: String, kind: AudioSource)` 直接沿用了这个混用。加了 `SF2` 之后 `audioUri(scoreId, SF2)` 语义不存在——SF2 不是一条音轨。

**修正**：拆成两个枚举。

```kotlin
/** 曲目配套的音轨类型。决定去服务器/本地拿哪个文件。 */
enum class AudioTrackKind(val key: String) { DEMO("demo"), ACCOMPANIMENT("accompaniment") }

/** 跟练时实际用哪种声音。B1 已有 4 个值，B3 加 SF2。 */
enum class AudioSource(val key: String) {
    DEMO("demo"), ACCOMPANIMENT("accompaniment"),
    SYNTH("synth"),      // 模态合成（B3 重写）
    SF2("sf2"),          // FluidSynth + 音色库（B3 新增）
    OFF("off"),          // 仅节拍器
}
```

`ScoreRepository.audioUri(scoreId, kind: AudioTrackKind)`；`PlaybackController.setAudioSource(source: AudioSource)`。映射关系：`DEMO`/`ACCOMPANIMENT` → 取对应音轨；`SYNTH`/`SF2` → 本地合成；`OFF` → 只有节拍器。

**连带影响**：B1 的 `Mappers.kt`（`audioSourceKey`）不用改（`AudioSource` 的 key 没变）；B2 的 Repository 签名改；B7 设置页的「默认播放类型」从 3 个选项变 5 个。

---

### F4 · B4 把 Compose `Color` 放进 domain，违反「domain 零 Android 依赖」

**问题**：B4 任务 1 的草图：

```kotlin
// 放在 domain/PracticeOptions.kt
enum class HandColorScheme(val key: String, val right: Color, val left: Color) { ... }
```

`Color` 是 `androidx.compose.ui.graphics.Color`。

**证据**（实测 `domain/` 的全部非本包 import）：

```
org.xml.sax.InputSource / SAXException
org.w3c.dom.Element / Node
javax.xml.parsers.DocumentBuilder / DocumentBuilderFactory / ParserConfigurationException
java.io.IOException / InputStream / StringReader
kotlin.math.roundToInt / roundToLong
```

**全是 JVM 标准库，零 Android / 零 Compose。** 加 `Color` 会破掉这条约束，B2 的完成判据 `grep -rn "android\." domain/` 也会红。

**修正**：拆成两半。

```kotlin
// domain/PracticeOptions.kt —— 只有持久化用的 key
enum class HandColorScheme(val key: String) {
    BLUE_ORANGE("blue_orange"), GREEN_PURPLE("green_purple"), RED_TEAL("red_teal");
    companion object { fun ofKey(key: String): HandColorScheme = ... ?: throw IllegalArgumentException(...) }
}

// ui/theme/Color.kt —— 颜色值在 ui 侧
val HandColorScheme.colors: HandColors get() = when (this) {
    HandColorScheme.BLUE_ORANGE -> HandColors(Color(0xFF1D6FF2), Color(0xFFE8642B))
    HandColorScheme.GREEN_PURPLE -> HandColors(Color(0xFF16A34A), Color(0xFF9333EA))
    HandColorScheme.RED_TEAL -> HandColors(Color(0xFFDC2626), Color(0xFF0D9488))
}
```

---

## 二、重要遗漏（会让批次做不完或返工）

### F5 · B2 漏了 6 个 data 文件，其中 3 个会让任务 3 编译失败

B2 任务 3 说「`org.json` → `kotlinx.serialization`」，验证是「删掉 `testImplementation(libs.org.json)` 后 `testDebugUnitTest` 仍全绿」。

**实测 `org.json` 在 main 源码里有 9 个文件**，B2 只提到 4 个：

| 文件 | B2 提到 | 说明 |
|---|---|---|
| `data/LibraryPack.kt` | ✅ | |
| `data/UserScoreStore.kt` | ✅ | |
| `data/UpdateChecker.kt` | ❌ | `UpdateInfo.fromJson` 手写解析，`optInt(key, 0)` 静默默认值 |
| `data/PackMerger.kt` | ❌ | 另有 `newCatalog!!`（第 109 行） |
| `data/ScorePackageMerger.kt` | ❌ | |
| `ui/AppViewModel.kt` | ✅ | `testConnection`，B2 说要删 |
| `ui/playback/SoundFontSynth.kt` | ❌ | `fetchAvailableSoundFonts`，B3 重写时才能清 |
| `ui/score/ScoreWebView.kt` | ❌ | B6 任务 10 才清 |

**另有两个 data 文件 B2 完全没提**：`PackImporter`（113 行）、`PackReader`（71 行）、`PackVerifier`（65 行）。B2 任务 13 说要清 `PackImporter.check` 的 LongMethod，但问题表和任务表里没有这个文件。

**修正**：B2 任务 3 的文件清单补全；`libs.org.json` 的删除**从 B2 移到 B6**（最后一个 `org.json` 用户是 `ScoreWebView`）。

---

### F6 · B2 没说 `LibrarySource` 接口的去留

现状是一个完整的抽象：`LibrarySource` 接口 + 4 个实现（`OnlineLibrarySource` / `ImportedLibrarySource` / `CompositeLibrarySource` / `EmptyLibrarySource`），7 个文件引用。

B2 引入 `ScoreRepository` 之后，这个接口是：
- 保留为 data 层内部抽象（`ScoreRepositoryImpl` 内部仍用 `LibrarySource` 组装）？
- 还是删掉，Repository 直接读文件 + HTTP？

**计划里没写。** 这决定了 `CompositeLibrarySource` / `ImportedLibrarySource` 是留还是删。

**修正**：B2 加一条决策（建议：保留 `LibrarySource` 作为 data 层内部抽象，删掉 `EmptyLibrarySource`，`ScoreRepositoryImpl` 内部仍用 `CompositeLibrarySource` 组装——改动面最小，`PackReader`/`PackVerifier` 的校验逻辑不用重写）。

---

### F7 · B2 任务 9 的「6 处静默 catch」实际是 8 处

B2 任务 9 的表格列了 6 条，实测 `catch (_:` 有 6 处，但**还有 2 处没进表**：

| 位置 | B2 提到 | 现状 |
|---|---|---|
| `data/OnlineLibrarySource.kt:66` | ✅ | 写缓存失败吞掉 |
| `data/OnlineLibrarySource.kt:232` | ❌ | `httpGet` 读 `errorStream` 的 `catch (_: Exception) { null }` |
| `ui/AppViewModel.kt:381` | ❌ | `checkDiskSpace` 的 `catch (_: Exception) { null }` —— **磁盘空间检查失败当成"空间够"** |
| `ui/playback/PianoSynth.kt:381` | B3 | |
| `ui/playback/SoundFontSynth.kt:147` | B3 | |
| `ui/playback/SoundFontSynth.kt:455` | B3 | |

`checkDiskSpace` 那处最严重：**`StatFs` 抛异常时返回 `null`（= 空间足够），导入会继续写磁盘**。这是真正的数据风险。

**修正**：B2 任务 9 补 2 条；`checkDiskSpace` 改成 `Outcome.Failure(AppError.StorageInsufficient)`。

---

### F8 · B8 的「合法例外清单」不完整，判据无法达成

B8 任务 2 说「任何不在上表里的匹配都是违规」，但表里只有 3 条。

**实测 `coerceIn` / `coerceAtLeast` / `coerceAtMost` 共 38 处。** 其中 12 处在 B2～B7 之后**仍会存活**（domain 6 + data 3 + ui 1 + 待定 2）：

| 位置 | 用途 | 是兜底吗 |
|---|---|---|
| `domain/midi/MidiToMusicXml.kt:144` | `start` 量化 `coerceAtLeast(0)` | ⚠️ 见 F10 |
| `domain/midi/MidiToMusicXml.kt:149` | `dur` 量化 `coerceAtLeast(1)` | 量化下限，但**确实改了数据** |
| `domain/midi/SmfReader.kt:73` | `seekTo` 夹到 `[0, size]` | 轨道收尾的定位语义 |
| `domain/HandSplitter.kt:74` | `it.dur.coerceAtLeast(1)` | 除零保护 |
| `domain/HandSplitter.kt:75` | `span.coerceAtLeast(1)` | 除零保护 |
| `domain/HandSplitter.kt:76` | `sounding` 累加 | 除零保护 |
| `domain/HandSplitter.kt:83` | `p.coerceIn(0, 127)` | 128 长数组下标保护 |
| `domain/PianoLayout.kt:38` | `originX.coerceAtLeast(0f)` | 键宽封顶时居中偏移 |
| `data/UserScoreImporter.kt:117` | `bpm.roundToInt().coerceAtLeast(1)` | bpm 下限 |
| `data/UpdateHttpClient.kt:93,143` | 进度百分比 `coerceIn(0,100)` | 整数除法误差 |
| `ui/Format.kt:11` | `(ms/100).coerceAtLeast(0)` | 负时间格式化 |

**修正**：B8 的例外清单补全到 12 条，每条写清「为什么不是兜底」；判据改成「每条匹配都有明确结论」。

---

### F9 · 两处 `runCatching` / `!!` 没人负责

| 位置 | 内容 | 哪批负责 |
|---|---|---|
| `ui/score/ScoreWebView.kt:82` | `onDispose { runCatching { webView.destroy() } }` | **没人** |
| `data/PackMerger.kt:109` | `newCatalog!!.scores.size` | **没人** |

**修正**：前者归 B6（任务 10 已在改 `ScoreWebView`），后者归 B2（任务 3 已在改 `PackMerger`）。

---

### F10 · B8 给 `coerceAtLeast(0)` 的理由是错的

B8 的例外表写：`MidiToMusicXml.prepare` 的 `start` 量化 ——「量化后可能为负，取 0 是算法定义不是兜底」。

**实测**：

```kotlin
// MidiToMusicXml.kt:141-144
start = (note.startTick.toDouble() * DIVISIONS / song.ppq).roundToInt().coerceAtLeast(0),
```

`firstViolation` 已经拒绝 `ppq <= 0`；`startTick` 来自 `MidiParser` 的 VLQ 累加，恒 ≥ 0。**量化结果不可能为负**，这个 `coerceAtLeast(0)` 挡的是「手工构造的 `MidiSong` 传了负 `startTick`」——而 `validate` 并不检查 `startTick`。

**这是对未校验输入的静默钳制，属于兜底。** 两个选择：
- **A**：在 `firstViolation` 加一条 `startTick < 0` / `durationTick < 0` 的校验，越界报错拒绝（和 B1 已定的「音高/BPM/拍号越界报错拒绝」一致）
- **B**：删掉 `coerceAtLeast(0)`，让负值原样传下去

同理 `dur` 的 `coerceAtLeast(1)`：1 tick 的音在 480 ppq 下量化成 0，被抬成 1 —— 这是**真实的数值改写**，不是防御性代码。

**修正**：B8 把这两条从「合法例外」改成「待修项」，并给出 A/B 选项。

---

## 三、跨批次不一致

### F11 · `GangErrorPane`（B4）与 `ErrorPane`（B7）重复

B4 任务 3 在 `ui/component/` 建 `GangErrorPane`；B7 任务 1 在 `ui/error/` 建 `ErrorPane`，自称「`GangErrorPane` 的完整版」。

**修正**：只留一个。B4 建 `ui/component/GangErrorPane.kt` 的**骨架**（接受 `AppError` + 动作回调，`when` 穷举 8 类），B7 **原地扩写**它（加图标、按类别区分动作、内嵌小尺寸版）。B7 不新建文件。

---

### F12 · `Settings` 类型会被后续批次反复改

B2 任务 4 定义 `domain/Settings.kt`；B5 任务 6 加 `libraryPrefs: LibraryPrefs`；B7 的缓存管理、音色选择可能还要加字段。

B2 没写「这个类型会被扩展」，容易在 B2 把它设计成 final / 写死字段。

**修正**：B2 加一句「`Settings` 预期会被 B5/B7 扩展，字段分组要留余量；每次扩展都要同步 `SettingsRepositoryImpl` 的 DataStore 迁移」。

---

### F13 · B5 要的 `previewMode`，B3 的 `PlaybackController` 没有

B5 任务 9 说「改用 B3 的 `PlaybackController`，加一个 `previewMode`（只播不跟练、不显示键盘）」。

B3 任务 7 的 `PlaybackController` 草图里没有这个概念。

**修正**：B3 的 `PlaybackController` 加 `enum class PlaybackMode { PRACTICE, PREVIEW }`，`PREVIEW` 下不启动下落区/键盘/节拍器，只播音频。

---

### F14 · 「音源置灰」规则漏了跟练页

设计文档的零兜底语义：「没有示范音频的曲目 → `示范` 音源选项置灰 + 明确标注，不自动切合成」。

| 批次 | 覆盖 |
|---|---|
| B5 详情页预设 | ✅ |
| B7 设置页默认音源 | ✅ |
| **B6 跟练页音源切换** | ❌ 跟练页的 `ControlBar` 也有音源切换，计划里没提置灰 |

**修正**：B6 加一条——跟练页的音源选项同样按曲目能力置灰（`ScoreRepository.audioUri` 返回 `Failure` 时置灰 + 标注），和 B5 详情页共用同一个判断。

---

## 四、与设计文档 / 服务器现状的偏差

### F15 · B5 的拼音索引没指定数据来源

B5 任务 4 写「数据来源必须查证，不能凭印象写码点区间」——方向对，但**没写来源是什么**。执行时会卡在「从哪抄」。

**修正**：B5 写死可核验的来源：GB2312 一级汉字（3755 字）按拼音排序的 Unicode 区间表，用 `iconv` 从 GB2312 编码表本地生成一次，落成 Kotlin 常量文件并附生成脚本。**不引第三方拼音库**（体积大且只用到首字母）。

---

### F16 · 服务器 `difficulty` 无校验，Android 排序会错

**实测 `server/app/main.py:1523`**：

```python
"difficulty": s.difficulty or "beginner",
```

非法值和空值**静默降级成 `beginner`**。

B5 的排序用 `DIFFICULTIES.indexOfFirst { d -> d.first == it.difficulty }`，未知值返回 `-1`，排在最前——排序结果错。

**修正**：B5 加一条——`ScoreMeta.difficulty` 解析时用 `Difficulty.ofKey()`，认不出来就抛（和 B1 的枚举策略一致）；同时把这条作为「Server 侧的 W1 批次问题」记进 B8 的遗留项。

---

### F17 · B3 没说 FluidSynth 版本要 pin

B3 任务 3 说「CMake `FetchContent` 拉 FluidSynth 源码」，但没指定版本或 commit。不 pin 的构建不可复现，CI 会随机失败。

**修正**：B3 写死「pin 到具体 release tag（执行时查最新稳定版并写进 `CMakeLists.txt` 的 `GIT_TAG`），不 pin 不合并」。

---

### F18 · B7 没说 Sentry DSN 怎么进 `BuildConfig`

B7 任务 8 说「`options.dsn = BuildConfig.SENTRY_DSN`（从 `local.properties` / CI secret 注入）」，但没说 `buildConfigField` 怎么配、`local.properties` 怎么读、`.gitignore` 怎么加。

**修正**：B7 补上：`app/build.gradle.kts` 加 `buildConfigField("String", "SENTRY_DSN", "\"" + (project.findProperty("sentryDsn") ?: "") + "\"")`；`local.properties` 加 `sentryDsn=...`（已在 `.gitignore`）；CI 用 `-PsentryDsn=${{ secrets.SENTRY_DSN }}`。

---

## 五、与 superpowers 方法论的偏差

### F19 · 任务粒度远超「2-5 分钟」

`02-writing-plans.md` 要求：

> 把工作拆成**每个 2-5 分钟可完成**的小任务。每个任务必须包含：文件路径（精确到文件）/ 要做的（完整、可粘贴的代码或明确改法）/ 验证（具体命令或断言）

B0 的计划基本符合（15 个任务，每个有 文件 / 要做的 / 验证）。我的 B2～B8 是「任务表 + 详解」，一个任务动辄改 5–10 个文件、耗 1–2 小时。

**修正**：每份计划增加「任务展开」章节，把任务表里的每一行拆到 2-5 分钟粒度，带精确文件路径 + 验证命令。这是本次审查里**改动量最大**的一项。

---

### F20 · 任务级别缺「验证」

superpowers 要求「每个任务都有『怎么知道做完了』的办法」。我的计划只有批次级的完成判据，任务级没有。

**修正**：同上，随「任务展开」一起补。

---

## 六、事实性错误

### F21 · B0 计划与实际不符（不影响 B2～B8，但引用时要注意）

| 项 | B0 计划写的 | 实际 |
|---|---|---|
| compileSdk | 36 | `compileSdk = 37` + `compileSdkMinor = 2` |
| KGP | 2.4.21 | `kotlin = "2.3.21"` |
| KSP | 匹配 KGP 2.4.21 | `ksp = "2.3.15"` |

B2～B8 引用的是 `libs.versions.toml` 的**实际值**，没有这个问题。但 B8 回归时如果拿 B0 文档当基线会误判。

**修正**：B8 加一句「B0 计划里的版本矩阵已过期，以 `gradle/libs.versions.toml` 为准」。

---

### F22 · B2 的「波及面」估算偏小

B2 问题表沿用了 B1 的「只有 5 个 ui/data 文件引用 domain」，但 B2 要拆 `AppViewModel`（757 行），实际波及 `AppRoot` + 6 个屏幕文件 + `ScoreWebView` + `PlaybackEngine` 等，**远超 5 个**。

**修正**：B2 重算波及面，列全。

---

## 七、审查结论与修正状态

修正已全部落盘。下表「落点」列写的是这条改到了哪份计划的哪一节。

| 编号 | 级别 | 状态 | 落点 |
|---|---|---|---|
| F1 SF2 sha256 端点 | 阻塞 | ✅ 已改 | B3 任务 8（补服务器实测表 + A/B 方案 + 明确拒绝「自算自验」）；B3 第九节决策表 |
| F2 `PlaybackController` 签名 | 阻塞 | ✅ 已改 | B3 任务 7（`@Singleton` + `load()` / `release()` / `current` + `AudioResolver`）；B5 任务 9、B6 任务 1、B7 任务 7 连带 |
| F3 `AudioSource` / `AudioTrackKind` 拆分 | 阻塞 | ✅ 已改 | B2 任务 4（新增 `AudioTrackKind` 枚举 + 映射表）；B3 任务 7；B5 任务 8、B7 任务 6（音源 5 选项） |
| F4 domain 里的 `Color` | 阻塞 | ✅ 已改 | B4 任务 1（`HandColorScheme.colors` 扩展移到 ui 侧 + 实测 import 证据）；B4 任务 2 + 判据 6 |
| F5 B2 漏 6 个 data 文件 | 重要 | ✅ 已改 | B2 任务 3（7 个文件逐条表 + 各自要清的兜底）；B2 任务 13；`libs.org.json` 删除移到 B6 任务 10 |
| F6 `LibrarySource` 去留 | 重要 | ✅ 已改 | B2 任务 5（保留为 `internal`，`ScoreRepositoryImpl` 内部仍用 `CompositeLibrarySource`）；B2 第九节决策表 |
| F7 静默 catch 8 处非 6 处 | 重要 | ✅ 已改 | B2 任务 9（补 `OnlineLibrarySource.kt:232` 与 `AppViewModel.kt:381`，后者标为本批最严重） |
| F8 例外清单不完整 | 重要 | ✅ 已改 | B8 任务 2（例外清单补到 12 条，每条写清理由 + 负责批次；实测总数 40 处） |
| F9 两处无人负责 | 重要 | ✅ 已改 | `ScoreWebView.kt:82` 的 `runCatching` → B6 任务 10；`PackMerger.kt:109` 的 `!!` → B2 任务 3 |
| F10 `coerceAtLeast(0)` 理由错 | 重要 | ✅ 已改 | B8 任务 2（改成待修项 + 给出实测反证 + A/B）；B8 第七节决策表 |
| F11 `GangErrorPane` / `ErrorPane` 重复 | 不一致 | ✅ 已改 | B4 任务 3（B4 建骨架 / B7 原地扩写的分工表）；B7 目标形状、任务 1、任务 3、判据 14；B8 回归表同步改名 |
| F12 `Settings` 跨批扩展 | 不一致 | ✅ 已改 | B2 任务 4（字段分组留余量 + 每次扩展同步 DataStore 迁移）；B2 跨批次连带 |
| F13 `previewMode` 缺失 | 不一致 | ✅ 已改 | B3 任务 7（`enum class PlaybackMode { PRACTICE, PREVIEW }`）；B5 任务 9 改成消费 B3 的 mode，不再自建 |
| F14 音源置灰漏跟练页 | 不一致 | ✅ 已改 | B6 任务 7（更多面板加音源 5 选项 + 置灰规则与 B5 共用同一个 `audioUri` 判断）；B6 判据 13 |
| F15 拼音数据来源 | 偏差 | ✅ 已改 | B5 任务 4（写死 `tools/gen_pinyin_index.py` 生成脚本 + `pinyin_first_char.txt` 作为测试数据源） |
| F16 服务器 difficulty 无校验 | 偏差 | ✅ 已改 | B5 任务 6b（`Difficulty` 枚举 + `ordinal` 排序 + 认不出就抛）；B8 遗留项第 8 条 |
| F17 FluidSynth 版本 pin | 偏差 | ✅ 已改 | B3 任务 3（`GIT_TAG` 必须 pin + 预编译方案同样 pin + README 记版本） |
| F18 Sentry DSN 注入 | 偏差 | ✅ 已改 | B7 任务 8（`buildConfigField` / `local.properties` / CI `-P` 三处完整配置 + 空 DSN 的语义） |
| F19 任务粒度 | 方法论 | ⚠️ **未改** | 见下 |
| F20 任务级验证 | 方法论 | ⚠️ **未改** | 见下 |
| F21 B0 版本矩阵过期 | 事实 | ✅ 已改 | B8 遗留项第 9 条 + 实测版本基线清单 |
| F22 B2 波及面偏小 | 事实 | ✅ 已改 | B2 第一节「波及面（重算）」 |

### 未修的两条及原因

**F19 / F20（任务粒度 + 任务级验证）没有在本次修正里做。**

把 7 份计划从「批次级任务表」展开到「2-5 分钟粒度 + 逐任务验证命令」，需要把每份计划从 ~400 行扩到 ~1200 行，7 份合计约 8000 行。而且**展开的时机应该在每个批次开工前**——那时才有真实的文件行号、真实的报错、真实的依赖版本。现在凭想象展开会产生大量「改第 N 行」这种一开工就失效的指令。

**建议**：每个批次开工时，先把该批的计划展开成 2-5 分钟粒度的任务清单（那一步本身就是 superpowers 的第 3 步），再进入子代理驱动开发。B2 开工时先做 B2 的展开。

### 本次修正新增的跨批次约束

修正过程中又固化了两条原审查没写的约束：

1. **`libs.org.json` 的删除从 B2 挪到 B6**——`ScoreWebView` 是最后一个用户（B2 删依赖会编译不过）。B2 的完成判据相应改成「data 层零 `org.json`」。
2. **`PlaybackController` 的生命周期是进程级的**——B6 离开跟练页只停不 `release()`，否则 B7 的迷你播放条「在曲库页音乐不停」做不到。这条同时写进了 B6 任务 1 和 B7 任务 7。

---

## 八、需要你裁决的 4 件事

| # | 问题 | 选项 | 我的建议 |
|---|---|---|---|
| F1 | SF2 的 SHA-256 从哪来 | A 服务器加字段（破「Server 本轮不动」）/ B 放弃校验只验 RIFF 头 | **A**——一行字段，且设计文档明确要求「SHA-256 校验后本地缓存」 |
| F6 | `LibrarySource` 接口去留 | 保留为 data 内部抽象 / 删掉 | **保留**——`PackReader`/`PackVerifier` 的校验逻辑不用重写 |
| F10 | `MidiToMusicXml` 的 `start`/`dur` 量化钳制 | A 加 `startTick`/`durationTick` 校验（越界报错）/ B 删掉 `coerceAtLeast(0)` | **A**——和 B1 已定的「越界报错拒绝」一致 |
| F19/F20 | 何时把计划展开到 2-5 分钟粒度 | 现在全部展开 / 每批开工时展开 | **每批开工时展开** |
