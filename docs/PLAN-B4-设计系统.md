# PLAN-B4：设计系统 Token + 基础组件库 + Paparazzi

分支：`refactor/production-grade`（接 B3）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> **本批不改任何屏幕的布局与交互**，只做三件事：把散落的视觉常量收敛成 Token、把重复的 UI 片段抽成组件、把文案抽进 `strings.xml`。屏幕上看到的东西在 B4 结束时应该和 B3 结束时**基本一致**（配色会换成网易云红，这是有意的）。

---

## 一、有哪些问题

现状：`ui/theme/Theme.kt` **137 行一个文件**混了 5 类东西——配色、字号、间距、窗口尺寸分档、跟练页专用尺寸。274 处硬编码中文文案。零 `@Preview`、零 Compose UI 测试、Paparazzi 只有 1 个 `Text("smoke")`。

| # | 问题 | 位置 | 后果 |
|---|---|---|---|
| 1 | **Token 全挤在一个文件** | `ui/theme/Theme.kt` 137 行 | 改一个圆角要翻整个文件；没有"哪个 Token 归哪个语义"的边界 |
| 2 | **品牌色不是网易云红** | `LightScheme.primary = Color(0xFF1D6FF2)`（蓝） | 设计文档要求品牌色 `#C20C0C`、强调 `#E03A3A`。现在主色是蓝色，和左手橙/右手蓝的音符配色**语义冲突**——蓝色既是品牌色又是"右手" |
| 3 | **深色模式背景不对** | `DarkScheme.background = Color(0xFF14161A)` | 设计文档要求 `#121212` / 卡片 `#1E1E1E` |
| 4 | **没有圆角 / 阴影 Token** | 全局 | 卡片圆角 12dp、封面 8dp、迷你条 16dp 散落在各屏幕的 `RoundedCornerShape(...)` 里 |
| 5 | **配色方案是字符串 Map + `!!` 兜底** | `handColorsOf(scheme) = HandColorSchemes[scheme] ?: HandColorSchemes["blue_orange"]!!` | 设计文档点名的兜底；非法 key 静默用默认配色 |
| 6 | **274 处硬编码中文文案** | 6 个屏幕文件（`SettingsScreen` 47 / `LibraryScreen` 49 / `ScoreDetailScreen` 41 / `PracticeScreen` 35 / `AppRoot` 20 / `ScoreScreen` 18） | `strings.xml` 只有 50 条且几乎全是 B1 的错误文案；无法做多语言；改文案要动代码 |
| 7 | **零 `@Preview`** | 全部屏幕 | 改 UI 等于盲改，要跑起来才能看 |
| 8 | **组件重复实现** | `Badge` 在 `LibraryScreen` 和 `ScoreDetailScreen` 各有一份；`EmptyState` / 错误面板 / 骨架屏各写各的 | 同一个视觉元素两套代码，改一处另一处不变 |
| 9 | **Paparazzi 只有 smoke** | `SmokeScreenshotTest.kt` 渲染 `Text("smoke")` | 截图回归形同虚设，B0 建立的防线没落到真实组件上 |
| 10 | **5 处废弃 `Slider` 重载** | B0 遗留的编译警告 | Compose 1.13 已废弃，迟早要改 |
| 11 | **触控目标 / 对比度 / 无障碍没有约束** | 全部屏幕 | 设计文档要求触控目标 ≥ 48dp、文字对比度 ≥ 4.5:1、TalkBack 语义标签 |
| 12 | **Coil 2 与 Coil 3 并存** | `build.gradle.kts` 里 `io.coil-kt:coil-compose:2.7.0` 硬编码 + `libs.coil3.compose` 已声明 | B5 迁移；B4 先不动，但要在计划里挂账 |

---

## 二、目标形状

```
ui/theme/
├── Color.kt        品牌色 / 语义色 / 手部配色 / 明暗两套 ColorScheme
├── Type.kt         Typography（字号层级）
├── Space.kt        间距 6 档 + 圆角 4 档 + 阴影 4 档
├── WindowSize.kt   Compact / Medium / Expanded 分档
├── Metrics.kt      跟练页专用尺寸（Keyboard / ScorePanel / PlayButton）
└── Theme.kt        GangPianoTheme 组合入口（薄）
ui/component/
├── GangCard.kt / GangButton.kt / GangChip.kt / GangTopBar.kt
├── GangCover.kt / GangBadge.kt / GangEmptyState.kt / GangErrorPane.kt
├── GangSkeleton.kt / GangSlider.kt / GangProgress.kt / GangSection.kt
└── GangTextField.kt / GangSwitchRow.kt / GangMiniPlayer.kt（占位，B7 实装）
```

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `ui/theme/*.kt`（拆 6 个） | Token 拆分；网易云配色；圆角/阴影 Token |
| 2 | `domain/PracticeOptions.kt`、`ui/theme/Color.kt` | `HandColorScheme` 枚举化，删掉 `handColorsOf` 的 `!!` 兜底 |
| 3 | `ui/component/*.kt`（新建 ~14 个） | 基础组件库 |
| 4 | `res/values/strings.xml` | 274 处文案抽出去（50 → 预计 320+ 条） |
| 5 | 6 个屏幕文件 | 改用组件 + `stringResource`，**不改布局** |
| 6 | `src/test/java/.../screenshot/` | 每个组件 × 明暗 × 3 尺寸的 Paparazzi 快照 |
| 7 | 全部屏幕 | 触控目标 ≥ 48dp、对比度 ≥ 4.5:1、TalkBack 语义 |
| 8 | 5 处 `Slider` | 换 Compose 1.13 的新重载 |
| 9 | — | 收尾提交（分 4 次） |

---

## 四、任务详解

### 任务 1：Token 拆分 + 网易云配色

**`Color.kt`**：

```kotlin
// 品牌
val BrandRed = Color(0xFFC20C0C)          // 品牌色
val BrandRedAccent = Color(0xFFE03A3A)    // 强调
val BrandRedContainer = Color(0xFFFFE5E5) // 选中态底色
val OnBrandRedContainer = Color(0xFF7A0707)

// 中性
val PaperLight = Color(0xFFF5F5F5)
val SurfaceLight = Color.White
val PaperDark = Color(0xFF121212)
val SurfaceDark = Color(0xFF1E1E1E)

// 语义
val Success / Warning / Error / Info  —— 各两档（图形档 3:1、文字档 4.5:1）

// 手部配色：独立于品牌色，只用于音符
// ⚠️ 枚举本体在 domain/PracticeOptions.kt，**只有 key**（见任务 2）。
// Color 是 androidx.compose.ui.graphics.Color，进了 domain 就破掉「domain 零 Android 依赖」。
// 这里只放颜色值的扩展属性。
data class HandColors(val right: Color, val left: Color)

val HandColorScheme.colors: HandColors
    get() = when (this) {
        HandColorScheme.BLUE_ORANGE -> HandColors(Color(0xFF1D6FF2), Color(0xFFE8642B))
        HandColorScheme.GREEN_PURPLE -> HandColors(Color(0xFF16A34A), Color(0xFF9333EA))
        HandColorScheme.RED_TEAL -> HandColors(Color(0xFFDC2626), Color(0xFF0D9488))
    }
```

**为什么枚举不能带 `Color`**（审查 F4，阻塞级）：实测 `domain/` 的全部非本包 import 只有 JVM 标准库——

```
org.xml.sax.InputSource / SAXException
org.w3c.dom.Element / Node
javax.xml.parsers.DocumentBuilder / DocumentBuilderFactory / ParserConfigurationException
java.io.IOException / InputStream / StringReader
kotlin.math.roundToInt / roundToLong
```

**零 Android、零 Compose。** 把 `Color` 放进 `HandColorScheme` 会破掉这条约束，B2 的完成判据 `grep -rn "android\." domain/` 也会红。`when` 穷举放在 ui 侧的好处是：domain 加一个枚举值而 ui 忘了配色，**编译直接报错**，不会静默用错颜色。

**关键决定：手部配色不进 `ColorScheme`。** 右手蓝 / 左手橙是色弱友好的固定对比色对，和品牌红没有语义关系。品牌红换了之后，"蓝色 = 右手"和"红色 = 品牌"必须能同时成立，所以两套色板要物理隔离。

**`Space.kt`**：

```kotlin
object Space { val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 24.dp; val xxl = 32.dp }
object Radius { val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val pill = 999.dp }
object Elevation { val none = 0.dp; val sm = 2.dp; val md = 4.dp; val lg = 8.dp }
object Stroke { val hairline = 1.dp; val thick = 2.dp }
```

**`Type.kt`**：沿用现有 `AppTypography` 的 9 档（`displaySmall` 34sp 到 `labelSmall` 11sp），只补 `letterSpacing` 和中文行高修正。**不动字号**——谱架距离看，字号整体放大一档是现有设计，B4 不改。

**`WindowSize.kt`**：`CompactMax = 600.dp` / `MediumMax = 840.dp` 保持不变。

**`Theme.kt`** 缩到 30 行以内，只做组合：

```kotlin
@Composable
fun GangPianoTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, typography = AppTypography, shapes = AppShapes, content = content)
}
```

**深色模式**：`background = #121212`、`surface = #1E1E1E`、`surfaceVariant = #2A2A2A`。对比度用 `ColorContrastChecker`（任务 7）逐条验证。

### 任务 2：手部配色枚举化

- `HandColorScheme` 定义在 **`domain/PracticeOptions.kt`**（和 `HandMode` / `AudioSource` / `KeyboardRange` 放一起），**只带 `key`**：

```kotlin
enum class HandColorScheme(val key: String) {
    BLUE_ORANGE("blue_orange"),
    GREEN_PURPLE("green_purple"),
    RED_TEAL("red_teal"),
    ;
    companion object {
        fun ofKey(key: String): HandColorScheme =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知手部配色：$key")
    }
}
```

- 颜色值放 `ui/theme/Color.kt`（任务 1 的 `val HandColorScheme.colors: HandColors` 扩展）。
- 删掉 `ui/theme/Theme.kt` 的 `HandColors` data class（原处）、`HandColorSchemes` Map、`handColorsOf()` 的 `?: ...!!`。
- `SettingsRepository` 的 `handColorScheme` 已经在 B2 枚举化，这里只是把 UI 侧接上。
- 验证：`grep -rn "handColorsOf\|HandColorSchemes" app/src` 无输出；`PracticeOptionsTest` 的 key 测试仍然绿；**`grep -rn "androidx\.\|android\." app/src/main/java/com/gang/piano/domain --include=*.kt` 无输出**（domain 零 Android 依赖不能因为这批破掉）。

### 任务 3：基础组件库

每个组件的硬性要求：**有 `@Preview` × 2（明/暗）、触控目标 ≥ 48dp、语义标签齐全、不含业务逻辑**。

| 组件 | 职责 | 现有重复来源 |
|---|---|---|
| `GangCard` | 12dp 圆角卡片 + 可选点击 | `ScoreCard` / `EntryCard` |
| `GangButton` / `GangOutlinedButton` / `GangTextButton` | 统一按钮，品牌红主色 | 各屏幕直接用 M3 `Button` |
| `GangChip` | 筛选/标签 chip，选中态走 `BrandRedContainer` | M3 `FilterChip` 直接用 |
| `GangTopBar` | 标题 + 返回 + 右侧动作 | `LibraryTopBar` |
| `GangCover` | 封面图（8dp 圆角）+ 占位 + 加载失败态 | `LibraryScreen.Cover` |
| `GangBadge` | 小标签（难度/来源/已导入/云端） | `LibraryScreen.Badge` + `ScoreDetailScreen.Badge`（两份） |
| `GangEmptyState` | 图标 + 标题 + 说明 + 可选动作 | `LibraryScreen.EmptyState` + `AppRoot.MessagePane` |
| `GangErrorPane` | `AppError` → 标题/说明/重试/次要动作 | `AppRoot.MessagePane` + `PracticeScreen.PracticeErrorPane` |
| `GangSkeleton` | 骨架屏（动画） | `LibraryScreen.SkeletonGrid` |
| `GangSlider` | 带标签的滑块（新 API） | 4 处废弃 `Slider` |
| `GangProgress` | 线性/环形进度 | `LinearProgressIndicator` / `CircularProgressIndicator` 散用 |
| `GangSection` | 设置页分组标题 + 容器 | `SettingsScreen.Section` |
| `GangSwitchRow` | 图标 + 标题 + 说明 + 开关 | `SettingsScreen.SwitchRow` |
| `GangTextField` | 带标签/错误态的输入框 | 3 处 `OutlinedTextField` |
| `GangMiniPlayer` | **占位**（B7 实装） | — |

**`GangErrorPane` 是 B4 最重要的组件**：它把 B1 的 `AppError` → `AppErrorMessages` → 页面这条链固化下来，`when` 穷举 8 个 `AppError` 子类，编译器保证每种错误都有明确出口。

**B4 只建骨架，B7 原地扩写——不要建第二个错误组件**（审查 F11）。原计划里 B7 还要在 `ui/error/` 新建一个 `ErrorPane` 自称「`GangErrorPane` 的完整版」，那是两份重复代码。分工：

| 批次 | 做什么 | 不做什么 |
|---|---|---|
| **B4** | `ui/component/GangErrorPane.kt` **骨架**：`@Composable fun GangErrorPane(error: AppError, onRetry: (() -> Unit)?, onSecondary: (() -> Unit)?)`，`when` 穷举 8 类出标题/说明，按钮最多两个 | 不做图标、不做按类别区分动作、不做小尺寸内嵌版 |
| **B7** | **原地扩写同一个文件**：加图标、按 `AppError` 类别区分动作（`ConfigMissing` → 「去设置」、`Network` → 「重试」、`StorageInsufficient` → 「清理缓存」）、加 `compact: Boolean` 参数出小尺寸版（迷你播放条 / 列表上方用）、接 Sentry 上报 | **不新建 `ui/error/ErrorPane.kt`**，不新建目录 |

B7 扩写时 `GangErrorPane` 的公开签名保持不变（只加带默认值的可选参数），这样 B4 改过的 6 个屏幕不用回头改。

### 任务 4：文案抽进 strings.xml

- 274 处硬编码 → `strings.xml`。命名规范：`<屏幕>_<元素>_<语义>`，如 `library_empty_title`、`settings_sf2_download_failed`。
- **带格式参数的一律用 `%1$s` / `%1$d`**，不用字符串拼接。
- 现有 50 条 B1 错误文案**不动**（已经规范）。
- `ui/playback/PracticeLabels.kt` 的 `label` 扩展属性（`"示范"` / `"伴奏"` / `"合成"` / `"节拍器"` / `"双手"` / `"左手"` / `"右手"` / `"全 88 键"` / `"曲目音域"` / `"自定义"`）改成 `@Composable` + `stringResource`，或者改成返回 `@StringRes Int` 的属性。**推荐后者**——`@StringRes Int` 在非 Composable 上下文（ViewModel、日志）也能用。
- 验证：`grep -rnE '"[^"]*[一-龥][^"]*"' app/src/main/java/com/gang/piano/ui --include=*.kt | grep -v "^.*://" | wc -l` 降到 **20 以内**（剩下的应该是日志文案和测试断言）。

### 任务 5：屏幕改用组件

6 个屏幕文件按顺序改，**每个文件单独一个提交**，改完立刻跑 Paparazzi：

1. `SettingsScreen.kt`（402 行，47 处文案）——最独立，先改
2. `AppRoot.kt`（292 行，20 处）——`MessagePane` → `GangErrorPane`
3. `LibraryScreen.kt`（876 行，49 处）——最大，改完再拆
4. `ScoreDetailScreen.kt`（569 行，41 处）
5. `ScoreScreen.kt`（310 行，18 处）
6. `PracticeScreen.kt`（835 行，35 处）——B6 会重做，这里只换组件和文案

**铁律：只换组件和文案，不动布局参数、不动交互逻辑。** 任何"顺手改一下间距"都要留到 B5/B6。

### 任务 6：Paparazzi 快照

```kotlin
class ComponentScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    @Test fun `GangCard 明暗三尺寸`() {
        listOf(Light, Dark).forEach { theme ->
            listOf(Phone, Tablet, TabletLandscape).forEach { device ->
                paparazzi.snapshot(name = "GangCard-${theme}-${device}") { ... }
            }
        }
    }
}
```

- 每个组件至少 1 个默认态 + 1 个边界态（空/加载/错误/禁用）。
- 尺寸：**手机竖屏 / 平板竖屏 / 平板横屏** 三档。
- 明暗两套。
- 预计快照数：14 组件 × 2 态 × 3 尺寸 × 2 明暗 = **168 张**。`recordPaparazziDebug` 生成，提交进 git。
- **如果 layoutlib 在某个组件上渲染失败**（比如自定义 Canvas）：先用 `paparazzi.snapshot` 只渲染该组件的最小版本定位，不要跳过整个组件。

### 任务 7：无障碍

- **触控目标**：`Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)` 加到所有可点击组件。逐个用 `onNodeWithTag(...).assertHeightIsAtLeast(48.dp)` 验证（Compose UI 测试）。
- **对比度**：写一个 `ColorContrastTest`，对 `Color.kt` 里所有"文字色 + 底色"组合断言 WCAG 对比度 ≥ 4.5:1；"图形色 + 底色" ≥ 3:1。**这个测试会让设计文档的配色要求变成可执行约束。**
- **TalkBack**：图标按钮加 `contentDescription`（从 `strings.xml` 取）；装饰性图标 `contentDescription = null`；分组用 `Modifier.semantics(mergeDescendants = true)`。

### 任务 8：清掉废弃 `Slider`

- 5 处旧重载换成 Compose 1.13 的新 API（`Slider(value, onValueChange, ...)` 的新签名 / `SliderState`）。
- 换完跑 `assembleDebug`，确认编译警告从 6 条降到 0。

### 任务 9：收尾提交（分 4 次）

```
1. refactor(theme): Token 拆成 6 个文件并换成网易云配色
2. feat(component): 建立基础组件库与 Paparazzi 快照
3. refactor(ui): 274 处文案抽进 strings.xml，6 个屏幕改用组件
4. fix(a11y): 触控目标、对比度与 TalkBack 语义，清掉废弃 Slider
```

---

## 五、为什么这么做

**为什么品牌红和手部配色物理隔离**：设计文档要求品牌 `#C20C0C`，同时要求"保留现有右手蓝 / 左手橙色弱友好配色，只用于音符，不与品牌红混用"。如果手部配色进 `ColorScheme`，`primary` 变红之后 `secondary` 的橙就失去了"左手"的专属语义。物理隔离后两套色板互不干扰。

**为什么 Token 拆 6 个文件而不是 1 个**：`Theme.kt` 现在混了配色、字号、间距、窗口分档、跟练页尺寸。改圆角要翻到文件中间找 `RoundedCornerShape`，改字号要跳到 90 行之后。拆开之后每个文件 30–60 行，改什么开什么。

**为什么 B4 不改布局**：设计系统的价值在于"后续改 UI 有据可依"。如果 B4 同时改布局，那 B5/B6 出了视觉问题分不清是 Token 的锅还是布局的锅。B4 的判据是"Paparazzi 快照里除了配色，别的都一样"。

**为什么 `GangErrorPane` 最重要**：B1 建了 `AppError` + `AppErrorMessages` + 50 条 `strings.xml`，但 UI 层还散落着 `MessagePane` / `PracticeErrorPane` / 各种 `Text("下载失败")`。`GangErrorPane` 把这条链固化成一个组件，`when` 穷举由编译器检查。**全工程只留这一个错误组件**——B7 扩写它而不是另建一个，否则两套错误 UI 迟早分叉。

**为什么对比度写成测试**：设计文档写"文字对比度 ≥ 4.5:1"，靠人眼判断一定会有漏的。写成测试之后，改配色时 CI 会直接告诉你是哪个组合不达标。

**为什么文案要抽干净**：`strings.xml` 现在 50 条全是错误文案，界面文案 274 条全在代码里。不抽出来就没法做多语言，也没法让非开发改文案。这是"生产级"的硬指标，不是可选优化。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过，**编译警告 0 条**
2. `./gradlew :app:testDebugUnitTest` 全绿
3. `./gradlew ktlintCheck` / `:app:detektMain` / `:app:detektTest` 通过
4. `./gradlew :app:verifyPaparazziDebug` 通过，**快照数 ≥ 168**
5. `ui/theme/Theme.kt` ≤ 40 行
6. `grep -rn "handColorsOf\|HandColorSchemes" app/src` 无输出；`grep -rn "androidx\.\|android\." app/src/main/java/com/gang/piano/domain --include=*.kt` 无输出
7. 界面硬编码中文串 ≤ 20 处
8. `ColorContrastTest` 全绿（文字 ≥ 4.5:1、图形 ≥ 3:1）
9. 所有可点击组件触控目标 ≥ 48dp（Compose UI 测试断言）
10. 每个组件都有 `@Preview` × 2
11. **全工程只有一个错误面板组件**：`ls app/src/main/java/com/gang/piano/ui/error 2>/dev/null` 不存在；`grep -rln "GangErrorPane" app/src/main` 至少 3 个文件

---

## 七、明确不做

- 不改任何屏幕的**布局参数**和**交互逻辑**（B5/B6）
- 不拆 `LibraryScreen` / `PracticeScreen` 的巨石结构（B5/B6）
- 不接 Navigation Compose（B5）
- 不迁移 Coil 2 → Coil 3（B5）
- 不做迷你播放条实装（B7，`GangMiniPlayer` 只留占位）
- 不改字号层级（现有 9 档保持）
- 不动 Server / Web

---

## 八、风险与回滚

| 风险 | 缓解 |
|---|---|
| 换品牌色后 6 个屏幕视觉突变，看起来像"改坏了" | 任务 1 单独提交；`recordPaparazziDebug` 前后对比截图存档 |
| 抽文案时漏改导致运行时 `Resources.NotFoundException` | 逐文件提交 + 每步跑 `testDebugUnitTest` + Paparazzi 快照会显示文案 |
| `stringResource` 在非 Composable 上下文不可用 | 用 `@StringRes Int` 替代 `String`（`PracticeLabels.kt`） |
| 168 张快照让 CI 变慢 | Paparazzi 快照比对是纯 CPU，单张 < 1s；总计约 2–3 分钟，可接受 |
| 对比度测试误报（半透明叠加） | 测试只断言 `Color.kt` 里的**静态色对**，不测运行时叠加 |

**回滚粒度**：4 个提交。最坏情况全部 revert，B3 的音频成果不受影响。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| `PracticeLabels` 的 `label` | `String` → `@StringRes Int` / 保留 `String` | **改 `@StringRes Int`**——非 Composable 上下文也能用 |
| 品牌红是否覆盖所有主色 | 全换 / 只换曲库页 | **全换**——设计系统必须统一，否则 Token 没有意义 |
| 字号层级 | 保持 9 档 / 按网易云重排 | **保持**——谱架距离看的放大一档是现有设计，B4 不动 |
| Paparazzi 快照数 | 168 张全做 / 只做组件默认态 | **全做**——这是 B5/B6 改 UI 时唯一的回归防线 |
