# PLAN-B5：曲库页 + 详情页

分支：`refactor/production-grade`（接 B4）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> 本批是**第一次真正改屏幕布局与交互**。B4 建好的 Token、组件、Paparazzi 快照在这一批开始产生价值：每改一个屏幕，`verifyPaparazziDebug` 立刻告诉你是哪张图变了。

---

## 一、有哪些问题

现状：`LibraryScreen.kt` 876 行、`ScoreDetailScreen.kt` 569 行、`AppRoot.kt` 292 行手写路由。

| # | 问题 | 位置 | 后果 |
|---|---|---|---|
| 1 | **手写路由，单层后退栈** | `AppRoot` 的 `sealed interface Route` + `when` + `BackHandler` | 无深链（分享一个曲目链接打不开）、无进程被杀后的状态恢复、无转场动画、后退逻辑要手工维护 |
| 2 | **收藏只能长按卡片** | `ScoreCard` 的 `combinedClickable(onLongClick = ...)`；`FavoriteMark(favorite)` 只是显示，不可点 | 长按是不可发现的手势。用户看到红心却不知道怎么取消收藏 |
| 3 | **搜索只做 `contains`** | `it.title.contains(q) \|\| it.composer.contains(q)` | 不支持拼音首字母（"小星星" 搜 `xxx` 搜不到）、不支持多关键词、无高亮、搜不到标签 |
| 4 | **筛选/排序/视图模式不持久化** | 6 个 `remember { mutableStateOf }`：`query` / `entry` / `difficulties` / `selectedTags` / `sort` / `listMode` | 每次重进页面全部重置；用户设好"只看中级"点进详情再回来，筛选没了 |
| 5 | **窄屏没有筛选入口** | `if (wide) { Sidebar(...) }` —— `wide` 是 `maxWidth > 840.dp` | 手机和小平板竖屏**根本看不到难度/标签筛选**，功能等于不存在 |
| 6 | **详情页不是沉浸式** | 顶部栏 + 左右两栏 `InfoPane` / `ActionPane` | 设计文档要求封面大图 + 底部渐变遮罩 + 模糊背景，标题/作曲家叠在图上 |
| 7 | **详情页自己 new ExoPlayer** | `ScoreDetailScreen` 第 80 行 `remember { ExoPlayer.Builder(context).build() }` + `DisposableEffect` 释放 | 和 B3 的 `PlaybackController` 是两套音频通路；预览和跟练页的播放互不感知（预览还在响，进跟练页不会停） |
| 8 | **`audioCacheTick` 计数器触发重组** | `val cacheTick = vm.audioCacheTick` | B2 已改成 `Flow`，这里要跟着删 |
| 9 | **Coil 2 与 Coil 3 并存** | `build.gradle.kts` 硬编码 `io.coil-kt:coil-compose:2.7.0`；`libs.coil3.compose` 已声明未用 | 两个图片库打进 APK；Coil 2 的 `AsyncImage` API 与 Coil 3 不兼容 |
| 10 | **巨石文件** | `LibraryScreen` 876 行 / `ScoreDetailScreen` 569 行 | 一个文件里塞了 10+ 个 `@Composable`，改一处要读全文 |
| 11 | **卡片圆角 18dp 不在 Token 里** | `ScoreCard` 的 `RoundedCornerShape(18.dp)` | B4 的 `Radius` 只有 8/12/16/pill 四档，18 是野生值 |
| 12 | **`Entry` / `Sort` 枚举带硬编码中文 label** | `private enum class Entry(val label: String)` | B4 抽文案时应该已经改成 `@StringRes Int`；这里要确认 |

---

## 二、目标形状

```
ui/navigation/
├── GangNavHost.kt      NavHost + 5 个 composable 路由 + 深链
└── Routes.kt           路由常量与参数编码

ui/library/
├── LibraryScreen.kt        编排（目标 ≤ 200 行）
├── LibraryTopBar.kt        搜索框 + 排序 + 视图切换 + 导入 + 设置
├── LibraryDrawer.kt        侧边抽屉（窄屏用 ModalNavigationDrawer，宽屏常驻）
├── LibraryFilter.kt        难度/标签筛选面板
├── ScoreCard.kt            卡片（网格/列表两态）
├── LibraryEmptyState.kt
└── LibraryUiState.kt       （B2 已有，这里补筛选状态）

ui/detail/
├── ScoreDetailScreen.kt    编排（目标 ≤ 200 行）
├── DetailHero.kt           沉浸式封面 + 渐变遮罩 + 模糊背景
├── DetailInfo.kt           元信息（作曲家/BPM/时长/音域/标签/版权）
├── DetailActions.kt        预设选择 + 入口卡片
└── DetailPreview.kt        试听（走 PlaybackController）
```

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `ui/navigation/*.kt` | Navigation Compose 接入；`AppRoot` 的手写 `Route` 删除；深链 + 状态恢复 + 转场 |
| 2 | `ui/library/LibraryDrawer.kt` | 侧边抽屉：窄屏 `ModalNavigationDrawer`，宽屏常驻 |
| 3 | `ui/library/ScoreCard.kt` | 收藏改卡片上可点红心；长按只留给"删除导入曲" |
| 4 | `domain/search/PinyinIndex.kt`（新建） | 拼音首字母索引，纯 Kotlin 可单测 |
| 5 | `ui/library/LibraryTopBar.kt` | 多关键词搜索 + 高亮 |
| 6 | `data/repository/SettingsRepositoryImpl.kt`、`domain/ScoreMeta.kt` | 筛选/排序/视图模式持久化；**`difficulty` 枚举化（`Difficulty.ofKey`，认不出就抛）** |
| 7 | `build.gradle.kts`、各 `Cover` | Coil 2 → Coil 3 |
| 8 | `ui/detail/*` | 沉浸式详情页重做 |
| 9 | `ui/detail/DetailPreview.kt` | 试听改走 `PlaybackController` |
| 10 | `src/test/` | 拼音索引单测 + Compose UI 测试 + Paparazzi 快照 |
| 11 | — | 收尾提交（分 6 次） |

---

## 四、任务详解

### 任务 1：Navigation Compose

- 依赖：`libs.versions.toml` 已声明 `androidxNavigation = "2.10.2"`。
- 路由表：

| 路由 | 参数 | 深链 |
|---|---|---|
| `library` | — | `gangpiano://library` |
| `detail/{scoreId}` | `scoreId`（URL 编码） | `gangpiano://score/{scoreId}` |
| `score/{scoreId}` | 同上 | `gangpiano://score/{scoreId}/sheet` |
| `practice/{scoreId}` | 同上 | `gangpiano://score/{scoreId}/practice` |
| `settings` | — | `gangpiano://settings` |

- `AndroidManifest.xml` 加 `<intent-filter>` 支持 `gangpiano://` scheme。
- **状态恢复**：用 `rememberNavController()` + `SaveableStateHolder`；`NavHost` 的 `saveState`/`restoreState` 打开。
- **转场**：`enterTransition` / `exitTransition` 统一用 300ms 横向滑入（详情/跟练从右侧进）。
- **删除** `AppRoot` 的 `sealed interface Route`、`BackHandler`、`when (val r = route)`。
- `ScoreLoadingGate` 跟着改成每个 `composable(...)` 内部的一个 `LaunchedEffect` + `GangErrorPane`。
- 验证：`./gradlew :app:assembleDebug`；`adb shell am start -a android.intent.action.VIEW -d "gangpiano://score/xxx"` 能直接进详情页。

### 任务 2：侧边抽屉

**这是本批最重要的可发现性修复。** 现在窄屏完全没有筛选入口。

```kotlin
@Composable
fun LibraryDrawer(
    state: LibraryFilterState,
    onStateChange: (LibraryFilterState) -> Unit,
    counts: DrawerCounts,     // favoriteCount / practicedCount / userCount
    wide: Boolean,
    content: @Composable () -> Unit,
) {
    if (wide) {
        Row { DrawerContent(...); content() }     // 常驻 248dp
    } else {
        ModalNavigationDrawer(drawerContent = { DrawerContent(...) }) { content() }
    }
}
```

- 窄屏用 `ModalNavigationDrawer` + `GangTopBar` 的汉堡按钮触发。
- 抽屉内容：练习统计（已练 N 首 / 累计 M 分钟）、四个入口（全部/收藏/最近/导入）、难度多选、标签多选。
- **计数口径不变**：继续用 `domain/countInLibrary`（只数"当前曲库里真能打开的那几首"），这条 B1 已经写好并有测试。

### 任务 3：收藏改可点红心

- `ScoreCard` 的 `FavoriteMark` 从纯展示改成 `IconButton`（**触控目标 ≥ 48dp**，B4 的无障碍要求）：

```kotlin
IconButton(
    onClick = { onToggleFavorite(score.id) },
    modifier = Modifier.defaultMinSize(48.dp, 48.dp),
) {
    Icon(
        imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
        contentDescription = stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
        tint = if (favorite) BrandRedAccent else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
```

- **`onLongClick` 保留但只用于"删除导入曲"**（带确认弹窗）。非导入曲长按不响应。
- 卡片本体点击 = 进详情。红心和卡片点击**不能互相误触**（红心按钮单独命中区）。
- 圆角从 `18.dp` 改成 B4 的 `Radius.md`（12dp）——设计文档要求卡片圆角 12dp。

### 任务 4：拼音首字母索引

`domain/search/PinyinIndex.kt`，**纯 Kotlin，零 Android 依赖**。

```kotlin
/**
 * 汉字 → 拼音首字母。用于"小星星"能被 "xxx" 搜到。
 * 只需要首字母，不需要完整拼音，所以不引 pinyin4j 那种大库。
 */
object PinyinIndex {
    /** 常用汉字按拼音首字母分组的区间表（Unicode 码点区间 → 字母）。 */
    private val RANGES: List<Triple<Int, Int, Char>> = listOf(...)  // GB2312 一级汉字 3755 个

    fun initials(text: String): String
}
```

**数据来源写死，不留"查证"这种开放项**（审查 F15）。原计划只写「数据来源必须查证」，执行时会卡在"从哪抄"。具体做法：

1. **来源**：GB2312 一级汉字（3755 字）按拼音排序的码点区间表。这是公开数据，但**不要手抄**——用脚本本地生成一次：

   ```bash
   # 在 tools/ 下执行；GB2312 一级汉字区码 0xB0A1–0xD7F9，按拼音排序
   python3 tools/gen_pinyin_index.py > android/app/src/main/java/com/gang/piano/domain/search/PinyinIndexRanges.kt
   ```

2. `tools/gen_pinyin_index.py` 用 Python 内置 `codecs` 把 GB2312 一级字区逐个解码成 Unicode，**按解码顺序（即拼音序）连续分组**，输出成 Kotlin 的 `Triple<Int, Int, Char>` 列表。脚本本身提交进仓库，`PinyinIndexRanges.kt` 顶部注释写「由 tools/gen_pinyin_index.py 生成，勿手改」。
3. **验证脚本输出正确性的办法**：`gen_pinyin_index.py` 额外输出一份 `tools/pinyin_first_char.txt`（3755 行，`字<TAB>首字母`），测试直接读这份文件逐行断言——这样测试不依赖"我记得啊是 a"，而依赖脚本从 GB2312 编码表推出的结果。
4. **不引第三方拼音库**（pinyin4j / TinyPinyin）：体积大且这里只用到首字母；生僻字（二级汉字）不在表里 → 返回 `?`，搜索时按原字符匹配。

- 索引在 `LibraryViewModel` 里对整个 catalog 建一次并缓存（`@Composable` 里 `remember(all)` 现在就在做类似的事）。
- 验证：`PinyinIndexTest` 读 `tools/pinyin_first_char.txt` 覆盖全部 3755 个一级汉字 + 边界字（区间两端的字）+ 空串 + 混合中英文 + 二级汉字返回 `?`。

### 任务 5：多关键词搜索 + 高亮

- 匹配规则（**纯函数，放 domain**）：

```kotlin
/** 空格分隔的多个关键词，全部命中才算匹配（AND）。 */
fun matchesQuery(score: ScoreMeta, keywords: List<String>, pinyin: String): Boolean
```

每个关键词在以下任一字段命中即算：`title`、`composer`、`tags`、标题的拼音首字母。
- 大小写不敏感。
- 高亮：`AnnotatedString` 把命中片段染色（`BrandRedAccent`）。
- 搜索框：加清除按钮、显示"找到 N 首 / 无结果"两种空态。
- 验证：`SearchTest` 覆盖单关键词、多关键词 AND、拼音首字母、标签、无结果、大小写、空格处理。

### 任务 6：筛选/排序/视图模式持久化

- `Settings`（domain）加一个 `libraryPrefs: LibraryPrefs`：

```kotlin
data class LibraryPrefs(
    val entry: LibraryEntry = LibraryEntry.ALL,
    val difficulties: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val sort: LibrarySort = LibrarySort.DEFAULT,
    val listMode: Boolean = false,
)
```

- `LibraryViewModel` 从 `SettingsRepository.settings` 的 `Flow` 初始化；`onStateChange` 写回。
- **搜索词 `query` 不持久化**（每次进来是空的是对的，用户不会期望上次搜的词还在）。
- 验证：进详情再返回，筛选/排序/视图模式保持。

#### 6b：`difficulty` 枚举化（审查 F16）

**现状两处静默降级**：

| 位置 | 现状 | 后果 |
|---|---|---|
| `data/LibraryPack.kt:179` | `difficulty = s.optString("difficulty", "beginner")` | JSON 缺字段 → 静默当"入门"，用户看到错误难度 |
| `server/app/main.py:1523` | `"difficulty": s.difficulty or "beginner"` | 空值/非法值 → 静默当"入门"，**Android 侧无法察觉** |
| `LibraryScreen.kt:173` | `DIFFICULTIES.indexOfFirst { d -> d.first == it.difficulty }` | 未知值（含用户导入的 `custom`）返回 `-1` → **排在最前面**，排序结果错 |

`difficultyLabel` 认 5 个值（`beginner` / `elementary` / `intermediate` / `advanced` / `custom`），而 `DIFFICULTIES` 只有 4 个——`custom` 的排序位置从来没对过。

**改法**：

```kotlin
// domain/Difficulty.kt —— 顺序即难度递增顺序，排序用 ordinal
enum class Difficulty(val key: String) {
    BEGINNER("beginner"),
    ELEMENTARY("elementary"),
    INTERMEDIATE("intermediate"),
    ADVANCED("advanced"),
    CUSTOM("custom"),          // 用户导入，不参与"难度递增"排序，排最后
    ;
    companion object {
        fun ofKey(key: String): Difficulty =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知难度：$key")
    }
}
```

- `ScoreMeta.difficulty: String` → `difficulty: Difficulty`；`difficultyLabel` 改成 `@StringRes Int`（B4 的文案抽取）。
- 排序用 `sortedBy { it.difficulty.ordinal }`——**不用 `indexOfFirst`**，枚举值不会漏。
- JSON 解析改成 `Difficulty.ofKey(obj["difficulty"])`：**字段缺失或非法值直接抛**，和 B1 的「越界报错拒绝」一致；`ScoreRepositoryImpl` 把这个抛转成 `AppError.Parse(ParseReason.Import(...))`，UI 显示"这首曲子的难度字段无法识别"而不是把它当入门曲。
- **用户导入的曲谱**（`UserScoreImporter.kt:114` 写死 `"custom"`）改成 `Difficulty.CUSTOM`。
- **服务器侧的 `or "beginner"` 本轮不动**（Server 不动是设计文档的约束），但记进 B8 的遗留项：这条会让 Android 侧永远看不到"非法难度"——因为服务器已经把它改合法了。等 Server 批次（W1）一起修。
- 验证：`grep -rn "indexOfFirst\|optString(\"difficulty\"" app/src/main` 无输出；`DifficultyTest` 覆盖 5 个值 + 未知 key 抛异常 + `ordinal` 顺序。

### 任务 7：Coil 2 → Coil 3

- `build.gradle.kts`：删掉硬编码的 `io.coil-kt:coil-compose:2.7.0`，启用 `libs.coil3.compose`。
- API 差异（**按 Coil 3 官方迁移文档改，不要凭印象**）：
  - `coil.compose.AsyncImage` → `coil3.compose.AsyncImage`
  - `ImageRequest.Builder(context)` → `ImageRequest.Builder(context)`（包名变 `coil3.request`）
  - 占位/错误图 API 变化
- 所有 `Cover` 组件统一走 B4 的 `GangCover`（B4 已封装），改一处即可。
- 验证：`./gradlew :app:dependencies --configuration debugRuntimeClasspath | grep coil` 只有 coil3；`verifyPaparazziDebug` 封面占位态快照不变。

### 任务 8：沉浸式详情页

设计文档要求：封面大图 + 底部渐变遮罩 + 模糊背景，标题/作曲家叠在图上。

- `DetailHero`：
  - 封面 `AsyncImage` 铺满上半屏（宽屏时占左栏）
  - 底部 `Brush.verticalGradient` 从透明到 `surface` 色
  - 背景模糊：`Modifier.blur(24.dp)` + 封面缩放 1.2 倍（**先确认 `Modifier.blur` 在 minSdk 26 可用**；不可用就用 `RenderEffect` 或降级成纯渐变——**降级要写注释说明是 API 限制，不是兜底**）
  - 标题（`displaySmall`）+ 作曲家叠在遮罩上
- 返回按钮 + 收藏按钮浮在图上（`TopAppBar` 透明 + `windowInsets`）
- 元信息区：BPM / 时长 / 音域 / 难度 / 标签 / 版权（**版权信息必须保留**，第三方谱面有授权要求）
- 练习进度条：上次练到第几小节 / 累计多久（数据来自 `PracticeRepository`）
- 入口卡片：`开始练习`（主按钮，品牌红）/ `五线谱`（次按钮）
- 预设选择：音源（示范 / 伴奏 / 合成 / SF2 / 仅节拍器——**B3 加 `SF2` 之后是 5 个选项，不是 3 个**）、手（双手/左手/右手）、速度
  - **没有示范音频的曲目 → `示范` 选项置灰 + 标注"这首曲子没有示范音频"**（零兜底，不是自动切合成）
  - 用户导入的曲谱 → 全部曲目音轨置灰 + 标注（合成 / SF2 仍可选，它们不依赖曲目音频）
  - 置灰判断统一走 `ScoreRepository.audioUri(scoreId, kind: AudioTrackKind)` 返回 `Failure` 与否，**B6 跟练页的音源切换共用同一个判断**（审查 F14）

### 任务 9：试听改走 PlaybackController

- **删掉** `ScoreDetailScreen` 自己 new 的 `ExoPlayer`、`DisposableEffect`、`Player.Listener`、`playPreview`。
- 改用 B3 的 `PlaybackController`。**B5 不新增任何"previewMode"概念**——B3 的 `PlaybackController` 已经有 `enum class PlaybackMode { PRACTICE, PREVIEW }` 和运行时 `load()`（审查 F2 / F13）：

```kotlin
// 进详情页
controller.load(timeline, audioResolver)
controller.setMode(PlaybackMode.PREVIEW)      // 只播音频，不启动下落区 / 键盘 / 节拍器

// 点「开始练习」跳跟练页（B6 负责）
controller.load(timeline, audioResolver)      // 换曲 / 重新装载
controller.setMode(PlaybackMode.PRACTICE)
```

- **不要在详情页持有 `PlaybackController` 的曲目状态**：`PlaybackController` 是 `@Singleton`，曲目归属看 `controller.current`。详情页只 collect `state` / `playheadMs`，这样"试听中进跟练页"天然由 B6 的 `load()` 接管，不会有两套音频通路。
- **生命周期联动**：进跟练页时详情页的试听必须停；退出跟练页时试听状态正确恢复。
- 验证：详情页试听中点"开始练习" → 试听停止；跟练页返回详情页 → 不自动续播；`grep -rn "ExoPlayer.Builder" app/src/main/java/com/gang/piano/ui/detail` 无输出。

### 任务 10：测试

**domain**：`PinyinIndexTest`（3755 字 + 边界）、`SearchTest`（匹配规则）。

**Compose UI 测试**（关键交互路径）：
- 点红心 → 收藏状态翻转 + Repository 收到调用
- 点卡片 → 导航到详情
- 搜索框输入 → 列表过滤
- 窄屏点汉堡 → 抽屉打开
- 抽屉里勾难度 → 列表过滤

**Paparazzi**：`LibraryScreen` × 3 尺寸 × 明暗 × 4 种状态（正常/空/加载/无结果）；`ScoreDetailScreen` × 3 尺寸 × 明暗 × 2 种状态（有封面/无封面）。

### 任务 11：收尾提交（分 6 次）

```
1. feat(nav): 接入 Navigation Compose，支持深链与状态恢复
2. feat(library): 侧边抽屉，窄屏也能筛选
3. feat(library): 收藏改卡片红心，搜索支持拼音与多关键词
4. feat(library): 筛选排序视图模式持久化
5. build: Coil 2 迁移到 Coil 3
6. feat(detail): 沉浸式详情页，试听走统一播放控制器
```

---

## 五、为什么这么做

**为什么 Navigation 必须先做**：后面 B6/B7 都要动路由（迷你播放条、全屏播放页、错误页）。手写 `when` 路由在加到 8 个目的地之后会失控，而且深链是分享功能的前提。

**为什么窄屏抽屉是最重要的修复**：现在的筛选功能在 `maxWidth ≤ 840dp` 的设备上**完全不可用**。这不是"体验不好"，是功能缺失。

**为什么收藏要改成红心按钮**：长按是不可发现的手势。`FavoriteMark` 已经画在卡片右上角了，用户看到红心会本能去点，点了没反应——这是明确的交互 bug。

**为什么拼音索引放 domain**：它是纯函数（字符串 → 首字母），零 Android 依赖，放 domain 才能 100% 单测。放 ui 就只能靠 UI 测试间接验证 3755 个字，不现实。

**为什么搜索词不持久化**：用户搜完点进详情再回来，搜索框还留着上次的词会让人困惑"为什么列表变少了"。筛选/排序是"我的偏好"，搜索词是"一次性的动作"。

**为什么详情页试听要走 PlaybackController**：现在详情页和跟练页是两套独立的 ExoPlayer，预览还在响就能进跟练页。统一之后生命周期有单一归属。

**为什么"示范音频缺失"要置灰而不是自动切合成**：这是设计文档的零兜底要求。自动切合成会让用户以为听到的是曲目原声。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过，编译警告 0 条
2. `./gradlew :app:testDebugUnitTest` 全绿
3. `./gradlew ktlintCheck` / `:app:detektMain` / `:app:detektTest` 通过
4. `./gradlew :app:verifyPaparazziDebug` 通过，快照数 ≥ B4 的 168
5. `grep -rn "sealed interface Route\|BackHandler" app/src/main` 无输出
6. `grep -rn "coil.compose.AsyncImage\|io.coil-kt:coil-compose:2" app/` 无输出
7. `PinyinIndexTest` 覆盖 3755 个一级汉字
8. `adb shell am start -a android.intent.action.VIEW -d "gangpiano://score/xxx"` 能进详情页
9. 窄屏（`maxWidth ≤ 840dp`）能打开筛选抽屉
10. 进详情再返回，筛选/排序/视图模式保持
11. `LibraryScreen.kt` ≤ 200 行、`ScoreDetailScreen.kt` ≤ 200 行
12. `grep -rn "indexOfFirst\|optString(\"difficulty\"" app/src/main` 无输出；`ScoreMeta.difficulty` 是 `Difficulty` 枚举
13. 详情页音源选项是 5 个，且置灰判断与 B6 跟练页共用同一个 `audioUri` 结果

---

## 七、明确不做

- 不改跟练页和五线谱页（B6）
- 不做迷你播放条和全屏播放页（B7）
- 不做统一错误页和离线提示条（B7）
- 不接 Sentry（B7）
- 不改设置页（B7）
- 不动 Server / Web

---

## 八、风险与回滚

| 风险 | 缓解 |
|---|---|
| `Modifier.blur` 在 minSdk 26 不可用 | 先查 API 级别；不可用就写清是 API 限制，用渐变代替 |
| 拼音区间表抄错 | 用 3755 个字逐个验证的测试兜住；测试红就说明表错了 |
| Navigation 状态恢复导致进错页面 | 任务 1 单独提交；`saveState`/`restoreState` 逐个路由验证 |
| Coil 3 API 迁移漏改 | `GangCover` 已封装，改一处；Paparazzi 快照会暴露占位态变化 |
| 沉浸式详情页在宽屏/窄屏表现不一致 | Paparazzi × 3 尺寸 × 2 状态覆盖 |
| 试听走 `PlaybackController` 引入生命周期 bug | 任务 9 单独提交；验证清单包含"试听中进跟练页" |

**回滚粒度**：6 个提交。最坏情况全部 revert，B4 的设计系统不受影响。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| 深链 scheme | `gangpiano://` / `https://` | **`gangpiano://`**——https 需要域名，服务器本轮不动 |
| 卡片圆角 | 12dp（Token）/ 保留 18dp | **12dp**——设计文档要求，且 18 是野生值 |
| 拼音索引数据 | GB2312 一级 3755 字 / 引第三方库 | **手写区间表 + 3755 字测试**——不引大库，生僻字按原字符匹配 |
| 搜索词是否持久化 | 持久化 / 不持久化 | **不持久化** |
| 详情页封面模糊 | `Modifier.blur` / 纯渐变 | **先查 API 级别**，可用就用，不可用写清原因用渐变 |
