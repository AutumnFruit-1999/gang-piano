# PLAN-B7：设置页 + 迷你播放条 + 统一错误页 + Sentry

分支：`refactor/production-grade`（接 B6）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> 本批是**收口批**：把前面 B2～B6 攒下的"用户能感知的问题"一次性做完——离线提示、统一错误页、迷你播放条、未配服务器引导、崩溃上报。做完之后 B8 只需要全量回归。

---

## 一、有哪些问题

现状：`SettingsScreen.kt` 402 行、错误处理散落在 6 个屏幕、零崩溃上报。

| # | 问题 | 位置 | 后果 |
|---|---|---|---|
| 1 | **设置页还在用已删除的 `AppViewModel`** | `SettingsScreen(vm: AppViewModel)` | B2 已经把 `AppViewModel` 拆成 5 个 ViewModel；这里要接 `SettingsViewModel` |
| 2 | **连接测试结果是 emoji 字符串** | `connectionTestResult: String?`，用 `startsWith("✅")` / `startsWith("❌")` / `startsWith("⏳")` 判断状态 | 状态判断靠字符串前缀；B2 已把 `testConnection()` 改成返回 `Outcome<ConnectionReport>` |
| 3 | **"加法合成"单选框点了没反应** | `RadioButton(onClick = { /* 加法合成是默认后备 */ })` | 这个单选框是**假控件**：选中态由 `useSynth = !sf2.sf2Loaded` 推导，点击无响应。用户以为能选，实际选不了 |
| 4 | **SF2 失败时静默用合成音色** | 同一个 `useSynth = !sf2.sf2Loaded` | 设计文档明令禁止的兜底。B3 已经把音源改成显式的 `AudioSource.SF2` / `AudioSource.SYNTH`，这里要跟着改成两个并列可选项 |
| 5 | **SF2 状态是中文字符串** | `sf2.loadStatus`（B3 已换成 `SoundFontState` 状态机） | 要跟着改 |
| 6 | **`vm.onlineSource?.lastError`** | B2 已删掉 `OnlineLibrarySource.lastError` | 编译不过；要改成读 `UiState` |
| 7 | **错误展示散落在 6 个屏幕** | `AppRoot.MessagePane` / `PracticeScreen.PracticeErrorPane` / `ScoreScreen` 的内联错误块 / `ScoreLoadingGate` 的 `ScoreState.Failed` 分支 / `LibraryScreen` 的 `UserImportState.Failed` / `SettingsScreen` 的 `❌` 前缀 | 同一个 `AppError` 在不同屏幕有 5 种长相；`AppErrorMessages.toUserMessage()` 已经有 8 类错误的完整映射，但只有一部分屏幕在用 |
| 8 | **`AppErrorMessages` 需要 `Context`** | `fun AppError.toUserMessage(context: Context): String` | 在 `@Composable` 里要 `LocalContext.current`，不能直接用 `stringResource`；也拿不到"重试"之类的动作 |
| 9 | **没有离线提示** | — | 设计文档要求"断网 → 读本地缓存 + 顶部常驻'离线'提示条"。B2 的 Repository 已经能区分"离线但有缓存"和"离线且无缓存"，UI 还没接 |
| 10 | **未配服务器没有引导页** | B2 删掉了 `EmptyLibrarySource`，返回 `AppError.ConfigMissing` | 需要一个"还没有配置服务器地址 + 去设置"的引导页 |
| 11 | **没有迷你播放条 / 全屏播放页** | — | 设计文档要求底部迷你播放条，上滑展开全屏播放页。现在切到曲库页音乐就断了 |
| 12 | **没有崩溃上报** | `PianoApplication` 只在 debug 种 `Timber.DebugTree()` | release 构建用户遇到崩溃，开发者完全不知道 |
| 13 | **"关于"页信息不全** | 硬编码 `"0.1.0（切片 8）"` | B3 引入了 Salamander Grand Piano（CC-BY 3.0），**必须署名**；版本号应该读 `BuildConfig.VERSION_NAME` |
| 14 | **没有缓存管理入口** | B2 的 `ScoreRepository` 有 `cacheSizeBytes()` / `clearCache()` | 用户无法清理下载的谱面和音轨，存储空间只涨不降 |
| 15 | **设置项没有分组说明和搜索** | 6 个 `Section` 平铺 | 设置项会继续增长（缓存管理、音色、离线），需要更好的组织 |

---

## 二、目标形状

```
ui/settings/
├── SettingsScreen.kt        编排（目标 ≤ 150 行）
├── SettingsSections.kt      6 个分组：曲库 / 播放 / 显示 / 服务器 / 音色 / 关于
├── ServerSection.kt         服务器地址 + 连接测试（结构化结果）
├── SoundFontSection.kt      音色列表（SF2 / 合成 并列可选）
├── CacheSection.kt          缓存管理（新增）
└── AboutSection.kt          版本 + 许可署名（新增）

ui/error/                    ← 只有两个新文件，**不建 ErrorPane.kt**
├── OfflineBanner.kt         顶部常驻离线提示条
└── ServerSetupGuide.kt      未配服务器引导页

ui/component/GangErrorPane.kt   ← B4 建的骨架，本批**原地扩写**（图标 / 分类动作 / 小尺寸版）

ui/player/
├── MiniPlayer.kt            底部迷你播放条
├── FullScreenPlayer.kt      上滑展开的全屏播放页
└── PlayerViewModel.kt       播放条状态（包 PlaybackController）

di/SentryModule.kt           Sentry 初始化 + Timber 上报树
```

**为什么不新建 `ErrorPane.kt`**（审查 F11）：B4 已经建了 `ui/component/GangErrorPane.kt` 骨架，B7 原计划却在 `ui/error/` 再建一个「完整版」——那是两份重复的错误组件，迟早分叉。**全工程只留一个错误面板**：B7 原地扩写 `GangErrorPane`，`ui/error/` 目录只放 `OfflineBanner` 和 `ServerSetupGuide` 这两个真正新增的东西。

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `ui/component/GangErrorPane.kt`（**原地扩写，不新建**） | 加图标、按类别区分动作、小尺寸版；`when` 穷举 8 类 |
| 2 | `ui/AppErrorMessages.kt` | 加 `@Composable` 变体；删掉 `Context` 版本 |
| 3 | 6 个屏幕 | 全部改用 `GangErrorPane`，删掉各自的错误块 |
| 4 | `ui/error/OfflineBanner.kt` | 顶部常驻离线提示条 |
| 5 | `ui/error/ServerSetupGuide.kt` | 未配服务器引导页 |
| 6 | `ui/settings/*` | 设置页重做：接 `SettingsViewModel`、结构化连接测试、音色并列可选、缓存管理、关于页署名 |
| 7 | `ui/player/*` | 迷你播放条 + 全屏播放页 |
| 8 | `di/SentryModule.kt`、`PianoApplication.kt` | Sentry 接入 + Timber 上报树 |
| 9 | `src/test/` | 错误映射穷举测试 + Compose UI 测试 + Paparazzi |
| 10 | — | 收尾提交（分 5 次） |

---

## 四、任务详解

### 任务 1：扩写 `GangErrorPane`（不新建文件）

**原地扩写 B4 建的 `ui/component/GangErrorPane.kt`**，签名保持向后兼容（B4 改过的 6 个屏幕不用回头改）：

```kotlin
@Composable
fun GangErrorPane(
    error: AppError,
    onRetry: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    // ↓ 本批新增，全部带默认值
    icon: ErrorIcon = ErrorIcon.ForError(error),   // 按类别自动选
    compact: Boolean = false,                      // 列表上方 / 迷你播放条里的小尺寸版
)
```

**每种 `AppError` 的动作表**（`when` 穷举，无 `else`）：

| `AppError` | 标题 | 说明来源 | 主动作 | 次动作 |
|---|---|---|---|---|
| `Network(cause)` | 连不上服务器 | `error_network` | 重试 | 去设置 |
| `Server(code, body)` | 服务器返回错误 | `error_server`（含 HTTP code） | 重试 | — |
| `Parse(reason)` | 文件无法解析 | `ParseReason` 的完整映射 | 重新导入 | — |
| `CacheMiss` | 当前离线 | `error_cache_miss` | 重试 | — |
| `AudioUnavailable(cause)` | 音频输出不可用 | `error_audio_unavailable` | 重试 | — |
| `SoundFontUnavailable` | 音色库不可用 | `error_soundfont_unavailable` | 重新下载 | 去设置 |
| `ConfigMissing` | 还没有配置服务器 | `error_config_missing` | 去设置 | — |
| `StorageInsufficient` | 存储空间不足 | `error_storage_insufficient` | 清理缓存 | — |

- **`cause` / `body` 永远不展示给用户**（内部实现细节），只进 Timber 日志。
- 图标按错误类别区分（网络/文件/音频/配置），用 B4 的语义色。
- **编译器保证穷举**：新增 `AppError` 子类时这里会编译失败，不会悄悄漏掉。
- 验证：`ls app/src/main/java/com/gang/piano/ui/error/` 只有 `OfflineBanner.kt` 和 `ServerSetupGuide.kt`；`grep -rn "fun ErrorPane" app/src/main` 无输出。

### 任务 2：AppErrorMessages 改 Composable

```kotlin
@Composable
fun AppError.userMessage(): String = when (this) {
    is AppError.Network -> stringResource(R.string.error_network)
    // ... 8 类
}
```

- 删掉 `fun AppError.toUserMessage(context: Context)`。
- `ParseReason` 的三层 `when` 同样改 `@Composable`。
- `formatBytes` 保留（非 Composable 也可能用）。
- **验证**：`ErrorMessageTest` 断言 8 类 `AppError` × 全部 `ParseReason` 子类都能渲染出非空文案（用 `createComposeRule` + `onNodeWithText`）。

### 任务 3：6 个屏幕改用 GangErrorPane

逐个替换，**每个屏幕单独提交**：

| 屏幕 | 现在 | 改成 |
|---|---|---|
| `AppRoot` | `MessagePane` × 4 | `GangErrorPane(error)` |
| `PracticeScreen` | `PracticeErrorPane`（自定义） | `GangErrorPane` |
| `ScoreScreen` | 内联 `Text("谱面无法渲染")` | `GangErrorPane` |
| `ScoreLoadingGate`（B5 已改成 NavHost 内） | B1 的 `ScoreState.Failed(message: String)` | `ScoreState.Failed` 携带 `AppError`（不再只带字符串）+ `GangErrorPane`；**不要另建 `ScoreGateState`** |
| `LibraryScreen` | `UserImportState.Failed` 的 `Text("导入失败：${reason}")` | `GangErrorPane(compact = true)`（内嵌在列表上方的小尺寸版） |
| `SettingsScreen` | `❌` 前缀的 `Text` | 结构化 `ConnectionReport` / `SoundFontState.Failed` |

**删除**：`AppRoot.MessagePane`、`PracticeScreen.PracticeErrorPane`、`ScoreScreen` 的内联错误块。

### 任务 4：离线提示条

```kotlin
@Composable
fun OfflineBanner(visible: Boolean, onRetry: () -> Unit)
```

- 位置：`GangNavHost` 的 `Scaffold` 顶部，**所有页面常驻**。
- 文案："当前离线，正在使用本地缓存" + "重试"按钮。
- 触发条件：`ScoreRepository` 暴露一个 `isOffline: StateFlow<Boolean>`（B2 的决策表里"离线但有缓存"这一行）。
- **离线不是错误**：不弹错误页，只显示提示条。只有"离线且无缓存"（`AppError.CacheMiss`）才走 `GangErrorPane`。
- 验证：断网进曲库页 → 提示条出现 + 已缓存曲目可打开；点未缓存曲目 → `GangErrorPane(CacheMiss)`。

### 任务 5：未配服务器引导页

```kotlin
@Composable
fun ServerSetupGuide(onGoSettings: () -> Unit)
```

- 触发：`LibraryUiState.NeedsConfig`（B2 已定义）。
- 内容：图标 + "还没有配置服务器地址" + 说明（"钢琴谱需要从服务器获取曲库"）+ 主按钮"去设置"。
- **不再显示"曲库为空"**——那是 B2 删掉的 `EmptyLibrarySource` 留下的误导文案。

### 任务 6：设置页重做

**接 `SettingsViewModel`**（B2 已建），删掉 `vm: AppViewModel` 参数。

**服务器分组**：

```kotlin
sealed interface ConnectionReport {
    data class Ok(val scoreCount: Int, val latencyMs: Long, val httpCode: Int) : ConnectionReport
    data class Failed(val error: AppError) : ConnectionReport
}
```

- 删掉 `connectionTestResult: String?` 和 emoji 判断。
- 展示：`Ok` → "连接成功 · 128ms · 服务器返回 42 首曲目"；`Failed` → `GangErrorPane(compact = true)`。

**音色分组**（**本批最重要的语义修正**）：

现在：`useSynth = !sf2.sf2Loaded` —— SF2 没加载就自动是合成音色，单选框点不动。

改成两个**并列可选**的音源：

| 选项 | 选中条件 | 不可用时 |
|---|---|---|
| 合成音色（内置） | `settings.audioSource == SYNTH` | 始终可用 |
| SF2 音色 `<label>` | `settings.audioSource == SF2 && currentFile == filename` | 未下载 → 显示"需下载 45.2MB"；下载中 → 进度条；失败 → `SoundFontState.Failed(AppError)` + 重试 |

- **删除** `RadioButton(onClick = { /* 加法合成是默认后备 */ })` 这个假控件。
- 切换失败：**不自动回退**（B3 已定零兜底），显示错误 + 重试按钮。
- 状态来自 B3 的 `SoundFontState`（`Unloaded` / `Downloading(bytes, total)` / `Verifying` / `Ready` / `Failed`），不是中文字符串。
- **「默认播放类型」是 5 个选项**（B3 给 `AudioSource` 加了 `SF2`）：示范 / 伴奏 / 合成 / SF2 / 仅节拍器。原来的 3 个选项（示范 / 伴奏 / 合成）会漏掉 SF2 和 OFF。
- **音色列表的字段必须和服务器实际返回对齐**（实测 `GET /app/soundfonts`）：

  | 服务器字段 | 客户端 `SoundFontInfo` | 用途 |
  |---|---|---|
  | `filename` | `filename: String` | 本地缓存文件名、选中态判据 |
  | `size` | `size: Long` | "需下载 45.2MB"、下载进度分母 |
  | `label` | `label: String` | 列表显示名 |
  | `description` | `description: String` | 副标题 |
  | `downloadUrl` | `downloadUrl: String` | 下载地址（**可能不是相对路径**，拼 baseUrl 前先判断是否绝对 URL） |
  | `sha256` | `sha256: String?` | **只有 B3 的 F1 选 A 时才存在**；选 B 就没有这个字段，客户端不能假设它非空 |

  **不要臆造服务器没有的字段**（比如 `version` / `license`）——许可信息按 B3 的 Salamander 署名文案硬编码在关于页，不从接口读。

**缓存分组**（新增）：

- 显示：谱面缓存 N 首 / X MB、音轨缓存 M 个 / Y MB、音色库 Z MB、合计。
- 操作：清理全部缓存（带确认弹窗）、清理单首（跳到详情页操作）。
- 触发 `ScoreRepository.clearCache(null)`（B2 已有）。

**关于分组**：

- 版本号读 `BuildConfig.VERSION_NAME` + `VERSION_CODE`，删掉硬编码的 `"0.1.0（切片 8）"`。
- **Salamander Grand Piano 署名**（CC-BY 3.0，B3 引入）：
  > 钢琴音色：Salamander Grand Piano by Alexander Holm，CC-BY 3.0
- 曲谱版权声明保留（现有文案）。
- 第三方库清单（Compose / OkHttp / Oboe / FluidSynth / Coil / Sentry 的许可）——从 `libs.versions.toml` 生成或手写。

**分组组织**：6 个分组改成可折叠的 `GangSection`（B4 的组件），默认全部展开；设置项超过 20 个之后再考虑搜索。

### 任务 7：迷你播放条 + 全屏播放页

设计文档要求"底部迷你播放条（上滑展开全屏播放页）"。

**`MiniPlayer`**：
- 位置：`Scaffold` 的 `bottomBar`，**除跟练页/五线谱页外常驻**（那两个页面本身有主控条）。
- 内容：封面缩略图（48dp）+ 曲名/作曲家 + 播放/暂停 + 进度细条。
- 上滑手势 → 展开 `FullScreenPlayer`。
- 无播放内容时隐藏。

**`FullScreenPlayer`**：
- 封面大图 + 模糊背景（复用 B5 的 `DetailHero` 风格）
- 曲名 / 作曲家
- 进度条（可拖拽 seek）+ 时间
- 播放/暂停 / 上一首 / 下一首（**上一首/下一首需要播放队列，见第九节**）
- 音源切换 / 速度
- 收起手势（下拉）

**`PlayerViewModel`**：包 B3 的 `PlaybackController`，暴露 `playerUiState: StateFlow<PlayerUiState>`。

**关键约束**：
- 播放条和跟练页共用同一个 `PlaybackController`（B3 已定 `@Singleton`）——在曲库页时音乐不停，进跟练页时同一个播放继续。
- **播放条自己不持有曲目**：曲目归属看 `controller.current: StateFlow<LoadedScore?>`（B3 已定义），封面/曲名/作曲家从 `current` 读，播放态从 `state` 读，进度从 `playheadMs` 读。`current == null` → 播放条隐藏。
- **这要求 B6 不主动 `release()`**：`PlaybackController` 的生命周期是进程级的，跟练页离开只停不释放；只有用户显式"停止播放"或 `PlayerViewModel.onCleared()`（进程结束）才 `release()`。B6 计划已按这个约定写。
- **跟练页/五线谱页隐藏播放条**（避免两套控制条）。

### 任务 8：Sentry

- `libs.versions.toml` 已声明 `sentry = "8.68.0"`。
- `PianoApplication.onCreate()`：

```kotlin
if (BuildConfig.DEBUG) {
    Timber.plant(Timber.DebugTree())
} else {
    SentryAndroid.init(this) { options ->
        options.dsn = BuildConfig.SENTRY_DSN          // 从 local.properties / CI secret 注入
        options.tracesSampleRate = 0.2
        options.isEnableAutoSessionTracking = true
    }
    Timber.plant(SentryTree())                        // Timber.e → Sentry.captureException
}
```

- **DSN 从 `BuildConfig` 读，`local.properties` 里配，`.gitignore` 掉**。**不要把 DSN 硬编码进代码**。具体配置（审查 F18，原计划只写了"从 local.properties / CI secret 注入"，没说怎么配）：

  ```kotlin
  // android/app/build.gradle.kts
  android {
      buildFeatures { buildConfig = true }
      defaultConfig {
          // findProperty 读的是 -P 参数或 local.properties 里的 sentryDsn
          val sentryDsn = (project.findProperty("sentryDsn") as String?).orEmpty()
          buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")
      }
  }
  ```

  ```properties
  # android/local.properties（已在 .gitignore 里）
  sentryDsn=https://xxx@o0.ingest.sentry.io/0
  ```

  ```yaml
  # .github/workflows/android-ci.yml
  - run: ./gradlew :app:assembleRelease -PsentryDsn=${{ secrets.SENTRY_DSN }}
  ```

  **DSN 为空时的行为要明确**：`SentryAndroid.init` 传空 DSN 会静默禁用上报——这是**有意的**，不是兜底。本地开发 / fork 仓库没有 DSN 就不上报；代码里写清「DSN 为空 = 不上报」，不要写成「DSN 为空 → 用默认 DSN」。

- `SentryTree`：`Timber.e(throwable, ...)` → `Sentry.captureException`；`Timber.e(msg)` → `Sentry.captureMessage`。
- **隐私**：不要上报用户导入的曲谱内容、服务器地址、文件路径。用 `SentryOptions.beforeSend` 过滤。
- 验证：release 构建故意抛一个异常，确认 Sentry 后台收到；debug 构建**不**上报；`grep -rn "ingest.sentry.io" app/src` 无输出（DSN 不在源码里）。

### 任务 9：测试

**错误映射**：`ErrorMessageTest` —— 8 类 `AppError` + 全部 `ParseReason` 子类都能渲染出非空文案；`GangErrorPane` 的 `when` 穷举由编译器保证。

**Compose UI 测试**：
- 设置页每个开关/选项生效并写回 `SettingsRepository`
- 连接测试成功/失败两种结果展示
- 音色切换：下载中 → 进度条；失败 → 错误 + 重试（**不自动回退**）
- 缓存清理确认弹窗
- 迷你播放条：播放/暂停、点击展开、跟练页隐藏
- 离线提示条出现/消失

**Paparazzi**：`SettingsScreen` × 3 尺寸 × 明暗 × 4 态（正常/连接失败/音色下载中/音色失败）；`GangErrorPane` × 8 类 `AppError` × 2 尺寸（全屏 / compact）；`MiniPlayer` × 2 态；`FullScreenPlayer` × 2 态；`OfflineBanner`；`ServerSetupGuide`。

### 任务 10：收尾提交（分 5 次）

```
1. feat(error): 统一错误页与 Composable 错误映射，6 个屏幕接入
2. feat(error): 离线提示条与未配服务器引导页
3. refactor(settings): 接入 SettingsViewModel，音色并列可选，新增缓存管理与署名
4. feat(player): 迷你播放条与全屏播放页
5. feat(obs): Sentry 崩溃上报与 Timber 上报树
```

---

## 五、为什么这么做

**为什么统一错误页**：B1 建了 `AppError` + 50 条 `strings.xml`，但 UI 层散落着 5 种错误长相。统一之后"新增一种错误"只需改一个 `when`，而不是 6 个屏幕各改一遍。

**为什么 `AppErrorMessages` 要改 `@Composable`**：`toUserMessage(context: Context)` 在 Composable 里要 `LocalContext.current`，绕了一圈。`stringResource` 是 Compose 的原生方式，还能自动跟随配置变更（语言切换）。

**为什么"加法合成"单选框必须删**：它现在是假控件——选中态由 SF2 是否加载推导，点击无响应。这比"没有这个选项"更糟：用户点了没反应，会以为是 bug。

**为什么音色要并列可选**：设计文档明令"SF2 加载失败 → SF2 选项置灰 + 报错 + 重试，不自动切加法合成"。B3 已经把音源枚举加了 `SF2`，设置页只是把 UI 语义跟上。

**为什么必须署名 Salamander**：CC-BY 3.0 要求署名。这不是可选项，是许可条件。

**为什么 Sentry 只在 release 上报**：debug 构建上报会污染数据，而且开发者本地看 logcat 就够了。

**为什么离线提示条是"提示"而不是"错误"**：设计文档写得很清楚——"离线可用是正常功能，不是兜底"。把离线做成错误页会让用户以为应用坏了。

**为什么播放条在跟练页/五线谱页隐藏**：那两个页面本身有主控条，再叠一条播放条会出现两套互相矛盾的控制。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过，编译警告 0 条
2. `./gradlew :app:testDebugUnitTest` 全绿
3. `./gradlew ktlintCheck` / `:app:detektMain` / `:app:detektTest` 通过
4. `./gradlew :app:verifyPaparazziDebug` 通过
5. `grep -rn "MessagePane\|PracticeErrorPane\|connectionTestResult\|startsWith(\"✅\")" app/src/main` 无输出
6. `grep -rn "AppViewModel" app/src/main` 无输出
7. `ErrorMessageTest` 覆盖 8 类 `AppError` + 全部 `ParseReason` 子类
8. 关于页包含 Salamander Grand Piano 的 CC-BY 3.0 署名；版本号来自 `BuildConfig`
9. release 构建崩溃能上报到 Sentry；debug 构建不上报；DSN 不在源码里
10. 断网进曲库页：提示条出现 + 已缓存曲目可打开；未缓存曲目 → `GangErrorPane(CacheMiss)`
11. 未配服务器：显示引导页，**不显示"曲库为空"**
12. 音色切换失败：显示错误 + 重试，**不自动回退到合成音色**
13. `SettingsScreen.kt` ≤ 150 行
14. **全工程只有一个错误面板**：`ls app/src/main/java/com/gang/piano/ui/error/` 只有 `OfflineBanner.kt` + `ServerSetupGuide.kt`；`grep -rn "fun ErrorPane" app/src/main` 无输出
15. 设置页「默认播放类型」是 5 个选项；音色列表字段与 `/app/soundfonts` 实际返回对齐

---

## 七、明确不做

- 不改音频引擎（B3 已完成）
- 不改曲库页/详情页/跟练页/五线谱页的正常流程（B5/B6 已完成）
- 不做播放队列的智能推荐（见第九节）
- 不动 Server / Web
- 不做多语言（`strings.xml` 抽干净了，但只提供中文）

---

## 八、风险与回滚

| 风险 | 概率 | 缓解 |
|---|---|---|
| 统一错误页改坏某个屏幕的错误展示 | 中 | 逐屏幕单独提交；Paparazzi 快照覆盖每个错误态 |
| Sentry 上报泄露用户数据（曲谱内容/服务器地址） | **高** | `beforeSend` 过滤 + 只上报异常类型和堆栈；review 时重点看 |
| 迷你播放条和跟练页主控条状态冲突 | 中 | 跟练页隐藏播放条；共用同一个 `PlaybackController` |
| 全屏播放页的上一首/下一首没有队列支撑 | 中 | 见第九节决策；不做就只放播放/暂停 |
| 缓存清理误删正在播放的音轨 | 中 | 清理前先暂停；确认弹窗写清影响 |
| Sentry SDK 增大 APK 体积 | 低 | 约 +1.5MB；可接受 |

**回滚粒度**：5 个提交。Sentry（提交 5）可以独立回滚，不影响任何功能。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| 全屏播放页的上一首/下一首 | 做播放队列 / 只放播放暂停 | **先只放播放/暂停**——播放队列要改曲库页的"点卡片就播"语义，是独立需求 |
| 迷你播放条在跟练页 | 隐藏 / 显示 | **隐藏**——跟练页有自己的主控条 |
| Sentry DSN | 你提供 / 先留空 | **你提供**——没有 DSN 的话提交 5 只能写代码不能验证 |
| 音色切换失败 | 报错 + 重试 / 报错 + 自动回退原音色 | **报错 + 重试**——B3 已定零兜底；"恢复原音色"是另一个语义（不是兜底，是撤销），要不要做你定 |
| 关于页第三方许可清单 | 手写 / 从 `libs.versions.toml` 生成 | **手写**——生成的清单不准确，许可信息要人工确认 |
