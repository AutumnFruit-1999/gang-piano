# PLAN-B6：跟练页 + 五线谱页

分支：`refactor/production-grade`（接 B5）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> **本批是 UI 层风险最高的一批。** 跟练页是用户停留时间最长的屏幕，60fps 下每帧都在重算。B3 已经把音频引擎换掉，本批要把两个屏幕接到新引擎上，同时修掉 AB 循环和五线谱控制条的交互问题。

---

## 一、有哪些问题

现状：`PracticeScreen.kt` 835 行、`ScoreScreen.kt` 310 行、`FallingNotes.kt` 152 行、`Keyboard.kt` 143 行、`ScoreWebView.kt` 149 行。

| # | 问题 | 位置 | 后果 |
|---|---|---|---|
| 1 | **两个屏幕各自 new 播放引擎** | `PracticeScreen` 第 105 行、`ScoreScreen` 第 92 行都 `remember { PlaybackEngine(...) }` | B3 已把 `PlaybackEngine` 删掉换成 Hilt 注入的 `PlaybackController`；这里要跟着改。更深的问题：两个屏幕各持一个引擎，**从跟练页跳五线谱页再回来，播放状态全丢** |
| 2 | **每帧线性扫描全曲音符** | `FallingNotes` 第 71 行 `for (note in timeline.notes)` —— 遍历**全部**音符，只为画出当前可见的那一小段 | 长曲子（2000+ 音符）每帧扫全表，60fps 下是真实的卡顿源。B1 给 `ScoreTimeline` 建了索引，但 `FallingNotes` 没用上 |
| 3 | **每帧分配集合** | `PracticeScreen` 第 214–228 行：`sounding.filter{}.map{}.toSet()` 两次；`FallingNotes` 每帧 `new PianoLayout(...)`（含 `whiteKeys` 列表 + `whiteIndex` Map 构建） | 每帧 3–4 次堆分配 + 一次 Map 构建（88 键），GC 压力直接体现为掉帧 |
| 4 | **AB 循环要手打小节号** | `LoopRangeDialog`：两个 `OutlinedTextField` + `filter(Char::isDigit)` + `coerceIn` | 用户要心算"第几小节"再敲数字；没有可视化，敲错了只有"确定"按钮不响应这一个反馈 |
| 5 | **`coerceIn` 静默改用户的输入** | `LoopRangeDialog` 的 `(startText.toIntOrNull() ?: 1).coerceIn(1, measureCount)` | 用户输入 9999 被悄悄改成最后一个小节；输入 0 被改成 1。**违反零兜底**——应该报错而不是改值 |
| 6 | **五线谱页 12 个 Chip 横向滚动** | `ScoreScreen` 的 `Row(Modifier.horizontalScroll(rememberScrollState()))` | 主控条塞了播放/重开/速度/手/音域/指法/踏板/面板/循环/五线谱/全屏 12 个控件，窄屏要横向滚才能看到后面的 |
| 7 | **速度滑块范围写死 0.5–1.0** | `ControlBar` 的 `valueRange = 0.5f..1.0f` | B3 已把引擎的变速扩到 0.25–1.5x，UI 还停在旧范围 |
| 8 | **竖屏只是提示"建议横屏"** | `PracticeScreen` 第 233–247 行 | 手机竖屏用户看到一条提示，然后在一个挤成一团的界面里跟练 |
| 9 | **没有练习进度条** | 设计文档要求"练习进度画进度条" | 现在只有 `TopStatusBar` 的文字"第 N / M 小节"，看不到整体进度 |
| 10 | **`ScoreWebView` 用 `org.json` 做 JS 桥** | `ScoreWebView.kt` 第 12 行 `import org.json.JSONObject` | B2 把 data 层的 `org.json` 全换了，这里是漏网的；WebView 桥的 JSON 很小，但不该有两套 JSON 库 |
| 11 | **`handColorsOf` 已删（B4）** | `PracticeScreen` 第 123 行还在调 | B4 删掉了这个兜底函数，这里要改成 `HandColorScheme` 枚举 |
| 12 | **保存逻辑靠 `mutableStateOf<() -> Unit>` 兜住闭包** | `PracticeScreen` 第 137–160 行的 `saveNow` | 能工作但是绕；B2 的 `PracticeRepository` 之后应该由 ViewModel 统一管保存时机 |
| 13 | **巨石文件** | `PracticeScreen` 835 行 | 12 个 `@Composable` 挤在一个文件 |

---

## 二、目标形状

```
ui/practice/
├── PracticeScreen.kt        编排（目标 ≤ 200 行）
├── PracticeTopBar.kt        标题 + 小节 + 进度条 + 返回
├── PracticeProgress.kt      练习进度条（新增）
├── PracticeControlBar.kt    主控条（播放/重开/速度/手/更多）
├── PracticeMorePanel.kt     更多面板（音域/指法/踏板/循环/全屏）
├── LoopRangePicker.kt       AB 循环：进度条拖拽 A/B 手柄（替换对话框）
├── CountInOverlay.kt / FinishedOverlay.kt / PedalIndicator.kt
├── FallingNotes.kt          每帧零分配
├── Keyboard.kt
└── PracticeUiState.kt       （B2 已有）

ui/score/
├── ScoreScreen.kt           编排（目标 ≤ 150 行）
├── ScoreControlBar.kt       主控条（播放/重开/进度）
├── ScoreMorePanel.kt        更多面板（手/指法/踏板/缩放/双页/明暗）
└── ScoreWebView.kt          JS 桥换 kotlinx.serialization
```

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `ui/practice/*`、`ui/score/*` | 接 B3 的 `PlaybackController`（进入时 `load()` + `setMode(PRACTICE)`）；删掉两处 `PlaybackEngine` 构造 |
| 2 | `domain/ScoreTimeline.kt`（扩展） | 加 `notesInWindow(fromMs, toMs)` 二分查询 |
| 3 | `ui/practice/FallingNotes.kt` | 用窗口查询替代全表扫描；`PianoLayout` 提到 `remember`；每帧零分配 |
| 4 | `ui/practice/PracticeScreen.kt` | `sounding` 的两次 `filter/map/toSet` 改成单次遍历 |
| 5 | `ui/practice/LoopRangePicker.kt`（新建） | AB 循环改进度条拖拽 A/B 手柄；删掉 `LoopRangeDialog` |
| 6 | `ui/practice/PracticeProgress.kt`（新建） | 练习进度条 |
| 7 | `ui/practice/PracticeControlBar.kt` + `PracticeMorePanel.kt` | 12 个控件拆成「主控条 + 更多面板」；速度范围 0.25–1.5；**音源 5 选项 + 置灰（与 B5 共用判断）** |
| 8 | `ui/score/ScoreControlBar.kt` + `ScoreMorePanel.kt` | 五线谱页同样的拆分 |
| 9 | `ui/practice/PracticeScreen.kt` | 竖屏适配（不只是提示） |
| 10 | `ui/score/ScoreWebView.kt`、`build.gradle.kts` | `org.json` → `kotlinx.serialization`；清 `runCatching`；**删掉 `libs.org.json` 依赖** |
| 11 | `src/test/` | 每帧零分配测试 + Compose UI 测试 + Paparazzi |
| 12 | — | 收尾提交（分 6 次） |

---

## 四、任务详解

### 任务 1：接 PlaybackController

- 删掉 `PracticeScreen` 第 105–114 行、`ScoreScreen` 第 92–101 行的 `remember { PlaybackEngine(...) }`。
- 改用 `hiltViewModel<PracticeViewModel>()` / `hiltViewModel<ScoreViewModel>()` 拿到 `PlaybackController`（B3 已定义为 `@Singleton` 注入）。
- **两个屏幕都要在进入时 `load()` + `setMode(PRACTICE)`**（B3 的 `PlaybackController` 是运行时装载曲目的，审查 F2）：

```kotlin
// PracticeViewModel / ScoreViewModel 的 init 或 LaunchedEffect(scoreId)
controller.load(timeline, audioResolver)
controller.setMode(PlaybackMode.PRACTICE)
```

  **同一个 `scoreId` 重复进入不要重新 `load`**——先比对 `controller.current.value?.scoreId`，相同就只切 mode。这条不写清会出现「跳五线谱页回来，播放从头开始」。
- **关键行为变化**：跟练页 ↔ 五线谱页切换时**播放不中断**（同一个 controller）。这比现在"两个引擎各播各的"更符合用户预期，但要在计划里明确写出来——**如果用户期望切页就停，需要你确认**（见第九节）。
- `engine.release()` / `DisposableEffect(engine)` 删掉——生命周期由 `PlaybackController` 的 `@Singleton` + `ViewModel.onCleared()` 管。**注意**：离开跟练页/五线谱页去曲库页时要不要 `release()`，由 B7 的迷你播放条决定（B7 依赖"当前曲目继续播"），B6 只负责不主动释放。
- 后台自动暂停（`Lifecycle.Event.ON_STOP`）保留，移到 ViewModel。
- `saveNow` 闭包兜底删掉，保存时机由 `PracticeViewModel` 统一处理（进后台 / 暂停 / `onCleared` 三处）。

### 任务 2：ScoreTimeline 加窗口查询

B1 已经给 `ScoreTimeline` 建了 `notesByMeasure` 和按 `startMs` 排序的索引，但**没有"按时间窗口查"**。加一个：

```kotlin
/**
 * 落在 [fromMs, toMs) 区间内会发声的音符（含提前起音、尾部还在响的）。
 * 二分定位起点 + 向后扫到 dur 允许的最远处。
 */
fun notesInWindow(fromMs: Long, toMs: Long): List<NoteEvent>
```

- 内部复用已有的 `longestNoteMs`（B1 加的）作为回扫边界。
- **纯 Kotlin，在 domain**，100% 单测。
- 验证：`ScoreTimelineTest` 加对拍测试——窗口查询结果必须和"全表 filter"逐个相等（随机生成 1000 个窗口）。

### 任务 3：FallingNotes 每帧零分配

**这是本批的性能核心。**

- 窗口查询替换全表扫描：

```kotlin
// 现状：for (note in timeline.notes) { if (note.midi < keyboardLow || ...) continue; ... }
// 改成：
val visible = timeline.notesInWindow(playheadMs - tailMs, playheadMs + lookAheadMs)
```

- `PianoLayout` 从每帧 `new` 提到 `remember(keyboardLow, keyboardHigh, widthPx)`：

```kotlin
val layout = remember(keyboardLow, keyboardHigh) {
    // widthPx 由 BoxWithConstraints 提供；变化时重建
    PianoLayout(keyboardLow, keyboardHigh, widthPx, PracticeMetrics.KeyMaxWidth.toPx())
}
```

  **`PianoLayout` 的构造要建 `whiteKeys` 列表 + `whiteIndex` Map（88 键）**，每帧建一次是纯浪费。B1 已经把它改成预计算索引，就是为了让查询 O(1)；这里要配对地把它从热路径移出去。

- `textPaint` 从每帧 `new` 提到 `remember`（现在已经是每次重组 new，不对——它在 `@Composable` 体里，`remember` 一下）。
- 画笔/颜色对象全部 `remember`。
- **零分配验证**：写一个 `FallingNotesAllocationTest`，用 `Debug.startAllocCounting()` / `Debug.getThreadAllocCount()`（或 AndroidX 的 `AllocationTracker`）断言一帧渲染的分配数 ≤ 常数。**如果 JVM 单测测不了 Canvas 分配，就把这个检查放到 instrumented test 里，并明确写进完成判据。**

### 任务 4：PracticeScreen 的 sounding 计算

现状两次遍历 + 两次 `toSet`：

```kotlin
val activeLeft = if (handMode == HandMode.RIGHT) emptySet() else sounding.filter { it.hand == Hand.LEFT }.map { it.midi }.toSet()
val activeRight = if (handMode == HandMode.LEFT) emptySet() else sounding.filter { it.hand == Hand.RIGHT }.map { it.midi }.toSet()
```

改成单次遍历写进两个预分配的 `MutableSet<Int>`（`remember` 复用，绘制前 `clear()`）。

- 键盘高亮只需要"哪些 midi 亮"，用 `IntArray` 或复用的 `MutableSet` 都可以。
- 验证：行为不变（同一帧的 `activeLeft` / `activeRight` 内容与旧实现一致），写对拍测试。

### 任务 5：AB 循环改拖拽手柄

**删掉 `LoopRangeDialog`**（`OutlinedTextField` + `filter(Char::isDigit)` + `coerceIn`）。

新交互：

```
[进度条 ──────●A══════════════●B──────────]   ← 拖 A/B 手柄
     小节 12              小节 24      小节 48
```

- 进度条上方叠一层 `LoopRangePicker`：两个可拖拽手柄（A / B），中间区域高亮（品牌红 20% 透明度）。
- 拖拽时实时显示"循环第 12–24 小节"，手柄吸附到小节边界（不是任意毫秒）。
- **手柄拖到 A ≥ B 时不静默纠正**：松手后手柄弹回原位 + 提示"A 必须早于 B"。这是零兜底——用户的操作被拒绝并得到反馈，而不是被悄悄改成一个"合理"的值。
- 保留一个"清除循环"按钮。
- 持久化：`loopStart` / `loopEnd` 存小节索引（现在就是），B2 的 `PracticeState` 不用改。
- 验证：Compose UI 测试——拖 A 手柄到第 5 小节 → `onLoopChange(4, ...)`；拖 B 到 A 之前 → 弹回 + 提示。

### 任务 6：练习进度条

- `PracticeProgress`：一条 `LinearProgressIndicator`（或自绘），显示 `playheadMs / durationMs`。
- 叠加小节刻度（每 4 小节一个 tick），长曲子不画满。
- 点击/拖拽进度条 → `seekTo`。
- **和 AB 循环手柄共用同一条轨道**（任务 5 的设计），避免两条进度条各占一行。
- 已练过的区间用浅色标出（来自 `PracticeState.lastMeasure`）。

### 任务 7：跟练页控制条拆分

设计文档要求「主控条 + 更多面板」。

**主控条**（常驻，4 个控件，窄屏也放得下）：
1. 播放/暂停（56dp 主按钮）
2. 重开
3. 速度（**0.25–1.5x**，滑块 + 数值）
4. 更多（`⋯` 按钮）

**更多面板**（`ModalBottomSheet`）：
- **音源：示范 / 伴奏 / 合成 / SF2 / 仅节拍器**（5 个，B3 加 `SF2` 之后）
- 手：双手 / 左手 / 右手
- 音域：全 88 键 / 曲目音域 / 自定义（自定义时出两个滑块）
- 指法开关
- 踏板开关
- AB 循环（点开进 `LoopRangePicker`）
- 谱面面板展开
- 全屏
- 跳转五线谱页

**音源置灰规则必须和 B5 详情页一致**（审查 F14）。设计文档的零兜底语义是「没有示范音频的曲目 → `示范` 选项置灰 + 明确标注，不自动切合成」。原计划只在 B5 详情页和 B7 设置页写了这条，**跟练页的音源切换漏了**——用户最常切音源的地方恰恰是这里。

- 判据统一：`ScoreRepository.audioUri(scoreId, kind: AudioTrackKind)` 返回 `Failure` → 该选项置灰 + 标注原因（"这首曲子没有示范音频" / "用户导入的曲谱没有配套音频"）。
- **不要在跟练页另写一套判断**——把 B5 详情页的置灰逻辑抽成一个共用函数（B5 建，本批复用），两处调用同一个。
- `SYNTH` / `SF2` 永远可选（它们不依赖曲目音频）；`SF2` 在音色库未就绪时置灰 + 标注"音色库未下载"（点它引导去设置页下载，而不是静默切合成）。
- `OFF`（仅节拍器）永远可选。
- 验证：Compose UI 测试——用户导入曲谱进跟练页 → `示范` / `伴奏` 两个选项 `assertIsNotEnabled()`，且有标注文案；`合成` / `SF2` / `仅节拍器` 可点。

- 速度滑块：`valueRange = 0.25f..1.5f`，`steps` 按 0.05 一档（25 档）。**越界直接抛**，不 `coerceIn`（B3 已定）。
- 验证：窄屏（360dp 宽）下主控条 4 个控件不溢出。

### 任务 8：五线谱页控制条拆分

同样的拆分：

**主控条**：返回 / 播放 / 重开 / 小节进度 / 更多
**更多面板**：手 / 指法 / 踏板 / 缩放 / 双页 / 明暗 / 跳转跟练页

- 删掉 `Row(Modifier.horizontalScroll(...))`。
- 缩放从"两个按钮"改成一个滑块（0.5–2.0x）+ 数值显示。

### 任务 9：竖屏适配

现状：竖屏只显示一条"建议横屏使用"的提示，界面照旧。

- 竖屏布局：顶部状态栏（标题 + 小节 + 进度条）→ 下落区（占剩余高度）→ 键盘（高度压缩到 96dp）→ 主控条。
- **删掉"建议横屏使用"提示**——要么真的支持竖屏，要么明确不支持。现在是"提示了但没解决"。
- 竖屏下落区高度不足时，`FallingNotes` 的 `lookAheadMs` 会自动缩短（现有逻辑已有 `coerceIn(0.8f, 2.2f)`），确认视觉可读性。
- 验证：Paparazzi 手机竖屏快照；真机竖屏跟练一整首。

### 任务 10：ScoreWebView 的 JSON 桥

- `org.json.JSONObject` → `kotlinx.serialization` 的 `Json.encodeToString` / `decodeFromString`。
- 桥的消息类型定义成 `@Serializable data class`，两边（Kotlin / JS）约定同一个字段名。
- **JS 侧的 `JSON.parse` 不动**——只换 Kotlin 侧。
- **`ScoreWebView.kt:82` 的 `onDispose { runCatching { webView.destroy() } }` 归本任务清掉**（审查 F9，这是全工程最后一处没人负责的 `runCatching`）：

  ```kotlin
  // 现状：销毁失败被吞掉
  onDispose { runCatching { webView.destroy() } }
  // 改成：先摘监听再销毁，失败就记日志——WebView 销毁失败不是可忽略的事
  onDispose {
      webView.setWebViewClient(null)
      webView.destroy()
  }
  ```

  如果 `destroy()` 确实会在某些 ROM 上抛（先查证再决定）：**不要 `runCatching` 吞掉**，用 `try / catch (e: IllegalStateException) { Timber.e(e, "WebView 销毁失败") }` 显式记日志，并在注释里写清为什么这一处允许捕获。
- **本任务完成后删掉 `libs.org.json` 依赖**（B2 特意留到 B6：`SoundFontSynth` 已在 B3 清掉，这是最后一个 `org.json` 用户）。
- 验证：`grep -rn "org.json" app/src` 无输出；`grep -rn "runCatching" app/src/main` 无输出；删依赖后 `testDebugUnitTest` 全绿。

### 任务 11：测试

**domain**：`notesInWindow` 对拍测试（1000 个随机窗口 vs 全表 filter）。

**性能**（本批的核心判据）：
- `FallingNotesAllocationTest`：一帧渲染的堆分配数 ≤ 常数（instrumented test）
- `PracticeFrameBenchmark`：2000 音符的曲子，模拟 600 帧，断言每帧耗时 P99 < 4ms（16.6ms 预算的 1/4）

**Compose UI 测试**：
- 播放/暂停/重开
- 速度滑块拖到 0.25x / 1.5x
- 更多面板开合，每个开关生效
- AB 循环手柄拖拽 + A≥B 弹回
- 进度条点击 seek
- 竖屏布局不溢出

**Paparazzi**：`PracticeScreen` × 3 尺寸 × 明暗 × 4 态（正常/预备拍/完成/错误）；`ScoreScreen` × 3 尺寸 × 明暗 × 2 态。

### 任务 12：收尾提交（分 6 次）

```
1. refactor(practice): 接入 PlaybackController，删除两处 PlaybackEngine
2. perf(practice): FallingNotes 用窗口查询与复用对象，PracticeScreen 单次遍历
3. feat(practice): AB 循环改进度条手柄，新增练习进度条
4. feat(practice): 控制条拆成主控条与更多面板，速度扩到 0.25–1.5x
5. feat(score): 五线谱控制条同样拆分，WebView 桥换 kotlinx.serialization
6. feat(practice): 竖屏适配，删除"建议横屏"提示
```

---

## 五、为什么这么做

**为什么 `notesInWindow` 放 domain**：`FallingNotes` 每帧要查"此刻前后 3 秒有哪些音符"，这是纯时间轴查询，不该由 UI 自己实现。放 domain 才能单测对拍。

**为什么 `PianoLayout` 必须 `remember`**：B1 把它改成"构造期建一次索引、查询 O(1)"，就是为了快。但 `FallingNotes` 每帧 `new` 一次，等于每帧重建 88 键的 Map——优化白做了。这是本批最容易发现也最容易修的性能问题。

**为什么 AB 循环拒绝而不是纠正**：现在的 `coerceIn` 会把用户输入的 9999 悄悄改成最后一个小节。用户以为自己设了"第 9999 小节"，实际是"最后一个小节"。零兜底原则要求：拒绝 + 反馈，不改值。

**为什么删掉"建议横屏"提示**：它承认了竖屏不可用，却没有解决。要么做竖屏适配（任务 9），要么在窄屏直接引导旋转。留一条提示是最糟的选项。

**为什么两个屏幕共用一个 PlaybackController**：现在跟练页和五线谱页各持一个引擎，跳页就丢状态。共用之后"看谱时音乐不停"是自然行为。但这改变了现有交互，**需要你确认**（见第九节）。

**为什么每帧零分配要写成测试**：靠人肉 review 抓不住"这里多了一次 `toSet()`"。写成 instrumented test 之后，任何人加一行分配代码都会红。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过，编译警告 0 条
2. `./gradlew :app:testDebugUnitTest` 全绿
3. `./gradlew ktlintCheck` / `:app:detektMain` / `:app:detektTest` 通过
4. `./gradlew :app:verifyPaparazziDebug` 通过
5. `grep -rn "PlaybackEngine\|LoopRangeDialog\|handColorsOf\|org.json\|runCatching" app/src/main` 无输出；`libs.org.json` 依赖已从 `build.gradle.kts` / `libs.versions.toml` 删除
6. `grep -rn "for (note in timeline.notes)" app/src/main` 无输出
7. `FallingNotes` 一帧堆分配数 ≤ 常数（instrumented test 通过）
8. 2000 音符曲子每帧耗时 P99 < 4ms
9. `notesInWindow` 与全表 filter 对拍 1000 个窗口全部相等
10. 窄屏（360dp）主控条不溢出；竖屏可完整跟练一首
11. `PracticeScreen.kt` ≤ 200 行、`ScoreScreen.kt` ≤ 150 行
12. 真机：跟练 10 分钟无掉帧（`adb shell dumpsys gfxinfo` 的 jank 率 < 2%）
13. 跟练页音源选项 5 个，置灰判断与 B5 详情页共用同一函数；用户导入曲谱时 `示范` / `伴奏` 置灰且有标注

---

## 七、明确不做

- 不改音频引擎本身（B3 已完成）
- 不做迷你播放条和全屏播放页（B7）
- 不做统一错误页和离线提示条（B7）
- 不接 Sentry（B7）
- 不改曲库页和详情页（B5 已完成）
- 不改 `assets/osmd/` 的 JS 侧代码
- 不动 Server / Web

---

## 八、风险与回滚

| 风险 | 概率 | 缓解 |
|---|---|---|
| `notesInWindow` 的回扫边界算错，漏画音符 | **高** | 1000 个随机窗口对拍测试；真机对比新旧渲染 |
| 每帧零分配在 instrumented test 里测不稳 | 中 | 断言"分配数 ≤ 常数"而不是"== 0"；用多次采样取中位数 |
| AB 循环手柄在窄屏拖不准 | 中 | 手柄触控目标 ≥ 48dp；吸附到小节边界减少精度要求 |
| 共用 `PlaybackController` 改变了切页行为 | 中 | 任务 1 单独提交；需要你确认（第九节） |
| 竖屏适配后下落区太矮看不清 | 中 | Paparazzi 快照 + 真机验证；必要时竖屏强制全屏模式 |
| 拆控制条漏掉某个控件 | 中 | 逐个控件对照清单；Paparazzi 快照会显示缺失 |

**回滚粒度**：6 个提交。性能优化（提交 2）可以独立回滚，功能改动不受影响。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| 跟练页 ↔ 五线谱页切换时播放 | 继续播（共用 controller）/ 切页即停 | **继续播**——看谱时音乐不停更自然；但这改变了现有行为，需要你点头 |
| AB 循环 A ≥ B 时 | 弹回 + 提示 / 静默纠正 | **弹回 + 提示**（零兜底） |
| 竖屏 | 做适配 / 强制横屏 | **做适配**——手机用户不会为了跟练去转屏 |
| 速度越界 | 抛异常 / 滑块本身限制范围 | **滑块限制范围 + `setSpeed` 内部抛异常**（UI 不可能越界，API 越界就崩） |
| 每帧零分配测试 | instrumented test / 只做 benchmark | **两个都做**——instrumented 抓分配，benchmark 抓耗时 |
