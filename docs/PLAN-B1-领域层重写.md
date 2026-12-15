# PLAN-B1：domain 层重写

分支：`refactor/production-grade`（接 B0 的 7 个提交）

## 有哪些问题

现状：domain/ 5 个文件 1186 行，测试 626 行。逻辑本身不差，但有 6 类问题。

| # | 问题 | 位置 |
|---|---|---|
| 1 | **静默兜底**（违反零兜底原则） | `ScoreTimeline.EMPTY`；`parseXml` 的 `runCatching` 吞掉关 XXE 失败；`writeStaff` 重叠音符直接丢；`MidiToMusicXml` 的 `coerceIn`（音高 12–120、BPM 20–300、拍号）；`typeXml` 的 `else -> 16th`；`split` 的 `?: 1`；`PianoLayout` 越界返回兜底坐标 |
| 2 | **错误处理不一致** | `MusicXmlException` / `MidiException` 抛异常，不是 `AppError` + `Result`；空 MIDI 返回空 song，空 MusicXML 却抛异常 |
| 3 | **每帧线性扫描** | `ScoreTimeline.notesSoundingAt` / `notesInMeasure` / `isPedalDown`；`PianoLayout.whiteKeys.indexOf`；`TempoMap.msAt` 每个音符调 2 次 |
| 4 | **职责过载** | `MusicXmlParser` 386 行单类（XML + tempo 积分 + 踏板 + 时间轴）；`MidiParser.parse` 157 行；`MidiToMusicXml.convert` 巨型函数 |
| 5 | **分层错位** | `PianoLayout`（纯几何）、`countInLibrary`（纯函数）在 ui 包；`PracticeState`（数据模型）在 data 包 |
| 6 | **魔法字符串** | `PracticeState` 的 `handKey="both"` / `audioSourceKey="demo"` / `keyboardRangeKey="full"` |

## 怎么做

波及面：只有 5 个 ui/data 文件引用 domain（`PlaybackEngine` / `AppViewModel` / `PracticeScreen` / `FallingNotes` / `UserScoreImporter`），符号引用均在个位数。

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `domain/AppError.kt`（新建） | `sealed interface AppError`，8 个子类照设计文档。解析器返回 `Result<T>`，不再抛异常 |
| 2 | `domain/ScoreTimeline.kt` | 构造时建索引：`notesByMeasure`、按 `startMs` 排序的 `notesSorted`、踏板区间有序表。`notesSoundingAt` 改二分 + 扫描。删 `EMPTY` |
| 3 | `domain/musicxml/`（拆 3 个文件） | `XmlReader`（只做 DOM 遍历）、`TempoMap`（积分，可单测）、`MusicXmlParser`（编排）。`runCatching` 改显式失败 |
| 4 | `domain/midi/`（拆 3 个文件） | `SmfReader`（字节读取）、`MidiTrackParser`、`MidiParser`（编排）。空音符语义与 MusicXML 统一 |
| 5 | `domain/MidiToMusicXml.kt` | `convert` 拆成 `quantize` / `assignStaff` / `splitByMeasure` / `emitXml` 四步。兜底项按下方决策处理 |
| 6 | `domain/PianoLayout.kt`（从 ui 移入） | `whiteIndex: Map<Int, Int>` 预计算替代 `indexOf`。越界不再返回兜底坐标 |
| 7 | `domain/PracticeState.kt`（从 data 移入） | 三个字符串 key 换成 `HandMode` / `AudioSource` / `KeyboardRange` 枚举 |
| 8 | `domain/CountInLibrary.kt`（从 ui 移入） | `countInLibrary` 移入 domain |
| 9 | `src/test/java/.../domain/` | 每个新类配测试，覆盖率目标 domain 100%。`HandSplitter` 现有 2 个测试类保持不动 |
| 10 | 5 个 ui/data 文件 | 跟着新签名改，不改行为 |

验证：每完成一个任务跑 `./gradlew ktlintCheck detekt testDebugUnitTest`；全部完成跑 `verifyPaparazziDebug assembleDebug`。

## 为什么这么做

- **先建 AppError 再改解析器**：解析器改造会大面积动签名，先把错误类型定下来，后面每个任务都能直接用，不用返工。
- **索引放在构造期**：`ScoreTimeline` 是不可变值对象，索引建一次、读无数次。跟练页 60fps 下每帧都要查「此刻哪些音在响」，线性扫描在长曲子上是真实的卡顿源。
- **拆解析器但不改算法**：`TempoMap`、Otsu 分手、量化规则都是经过测试的逻辑，只拆职责不重写。B1 的风险应当来自结构调整，不来自算法变更。
- **归位而不是重写**：`PianoLayout` / `PracticeState` 本身写得不错，只是放错了包。移动 + 换掉魔法字符串，不动逻辑。
- **ui/data 改动只跟签名**：B1 不碰任何 UI 行为，屏幕上看到的东西必须和现在完全一样。

## 已定决策（2026-12-14）

| 决策 | 选定 | 落地方式 |
|---|---|---|
| MIDI 同谱表重叠音符 | 告知丢弃数量 | `convert` 返回值带 `droppedNotes: Int`，导入成功但 UI 必须明示 |
| 音高 / BPM / 拍号越界 | 报错拒绝 | 越界即 `AppError.Parse`，不钳制、不警告 |
| `ScoreTimeline.EMPTY` | B1 同步改 | 新增 `ScoreState`（`Loading` / `Ready` / `Failed`），5 个 ui/data 文件一起改 |
