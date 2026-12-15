# PLAN-B2：data 层 Repository + Hilt + 拆 ViewModel

分支：`refactor/production-grade`（接 B1 的 16 个提交，HEAD `724fa54`）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

---

## 一、有哪些问题

B1 把 domain 层收拾干净了（零兜底、`Outcome` 化、覆盖率 99.6%），但 **data 层和 ui 层的状态管理还完全没动**。现在的形状是：`AppViewModel` 757 行一个上帝对象，自己 `new` 出 5 个 Store、2 个 DAO、1 个解析器、1 个合成器，还直接开 `HttpURLConnection` 和 `org.json`。

| # | 问题 | 位置 | 后果 |
|---|---|---|---|
| 1 | **没有 Repository / UseCase / DI** | 整个 data 层 | `AppViewModel` 自己组装所有依赖；换实现（比如 `OnlineLibrarySource` → 别的）要改 ViewModel；无法单测 ViewModel |
| 2 | **静默兜底：未配服务器 → 空曲库** | `AppViewModel.resolveBaseSource()` 返回 `EmptyLibrarySource`；`AppRoot` 显示"曲库为空" | 用户以为曲库真的空，实际是没配地址。设计文档明令禁止 |
| 3 | **静默兜底：索引损坏 → 空列表** | `UserScoreStore.load()` 的 `catch (e: Exception) { emptyList() }` | 用户导入的曲谱全没了，界面只显示"没有导入过"，没有任何提示 |
| 4 | **静默兜底：路径非法 → null / false** | `AudioCache.safeFile()` 返回 `null`，`has`/`read`/`save` 各自返回 `false`/`null` | 缓存写入失败被当成"没有缓存"，用户点下载永远转圈 |
| 5 | **静默兜底：包校验读失败 → null** | `ImportedLibrarySource.load()` 里 `catch (e: Exception) { null }` | 校验形同虚设，坏文件混进曲库 |
| 6 | **静默兜底：用户曲目没音频 → null** | `CompositeLibrarySource.audioUri()` 用户曲目返回 `null` | 播放引擎收到 `null` 后**静默切合成音色**，用户以为听到的是曲目原声 |
| 7 | **静默兜底：离线缓存写失败 → 吞掉** | `OnlineLibrarySource.load()` 的 `try { ... } catch (_: Exception) { }` | 离线能力随机失效 |
| 8 | **错误类型不统一** | `LibrarySource.scoreXml` / `fileBytes` 抛 `IllegalStateException`；`OnlineLibrarySource.load()` 抛拼好的中文长串；`AppViewModel` 用 `catch (e: Exception) { error = e.message }` | B1 定的 `AppError` 在 data 层完全没用上；错误文案散落在抛出点 |
| 9 | **四处各自实现 HTTP** | `OnlineLibrarySource.httpGet` / `httpGetBytes`、`UpdateHttpClient.get` / `getRange` / `getBytesResumable`、`SoundFontSynth.downloadSf2` / `fetchAvailableSoundFonts`、`AppViewModel.testConnection` | 超时/重试/错误码处理四套；`testConnection` 还绕过已有的 `UpdateHttpClient` |
| 10 | **JSON 解析用 `org.json`** | `UserScoreStore`、`OnlineLibrarySource`、`SoundFontSynth`、`AppViewModel.testConnection`、`LibraryPack` | 无类型安全；`optString` 静默给默认值；本地单测要额外引 `org.json:json` 补空壳 |
| 11 | **设置存 SharedPreferences + 魔法字符串** | `SettingsStore`：9 个 `KEY_*` 常量、`defaultAudio: String`、`handColorScheme: String` | B1 已经把 `HandMode`/`AudioSource`/`KeyboardRange` 枚举化了，`defaultAudio` 还在用字符串；`handColorScheme` 靠 `handColorsOf()` 的 `?: 默认值!!` 兜底 |
| 12 | **Room 只有 suspend 单次查询** | `FavoriteDao` / `PracticeStateDao` 全是 `suspend fun` | `AppViewModel` 只能把结果搬进 `mutableStateListOf` / `mutableStateMapOf` 手工同步 |
| 13 | **`timelines` / `parseErrors` 是普通 Map** | `AppViewModel` 第 150–153 行 `mutableMapOf` | Compose 读不到变更，靠别的 state 顺带触发重组——隐性 bug 温床 |
| 14 | **数据库单例手写** | `AppDatabase.get(context)` 的 `synchronized` 双重检查 | 有了 Hilt 就该由 DI 容器管 |
| 15 | **detekt baseline 2 条 LongMethod** | `PackImporter.check` 61 行 | B0 遗留，B2 重写时清掉 |
| 16 | **`org.json` 用了 9 个文件，计划原本只覆盖 4 个** | `UpdateChecker` / `PackMerger` / `ScorePackageMerger` / `SoundFontSynth` / `ScoreWebView` 也在用 | 漏改会编译失败；`UpdateInfo.fromJson` 还有 `optInt(key, 0)` 静默默认值 |
| 17 | **`PackMerger` 有 `newCatalog!!`** | `data/PackMerger.kt:109` | 强制非空，catalog 为 null 时崩在合并结果里而不是校验处 |
| 18 | **`checkDiskSpace` 异常时当成"空间够"** | `AppViewModel.kt:381` 的 `catch (_: Exception) { null }` | `StatFs` 抛异常 → 返回 null（= 空间足够）→ 导入继续写磁盘，可能写满 |
| 19 | **`AudioSource` 一个枚举兼任两个语义** | `AudioSource.key` 既是"用哪条音轨"（`demo`/`accompaniment`）又是"用哪种发声方式"（`SYNTH`/`OFF`） | B3 要加 `SF2`，`audioUri(scoreId, SF2)` 语义不存在。必须拆成 `AudioTrackKind` + `AudioSource` |

现状规模：data 层 19 个文件 1470 行；测试 8 个类（`AudioCacheTest` / `PackImportTest` / `PackMergeTest` / `RangeDownloadTest` / `ScorePackageTest` / `UpdateCheckerTest` / `UserLibraryTest` / `UserScoreImporterTest`）。

**波及面（重算）**：B2 要拆 `AppViewModel`（757 行），实际触及 `AppRoot` + 6 个屏幕文件（`LibraryScreen` 876 / `PracticeScreen` 835 / `ScoreDetailScreen` 569 / `SettingsScreen` 402 / `ScoreScreen` 310 / `ScoreWebView` 149）+ `PlaybackEngine` + `PracticeLabels` + 全部 19 个 data 文件。**不是 B1 那种"5 个文件跟签名"的量级。**

---

## 二、目标形状

```
ui/            5 个 ViewModel（每屏一个）+ 5 个 XxxUiState（sealed interface）
               ↓ 只依赖 domain 的 Repository 接口
domain/        新增 5 个 Repository 接口（纯 Kotlin，零 Android 依赖）
               ↓
data/          repository/  5 个实现
               remote/      OkHttp + kotlinx.serialization
               local/       Room（Flow）+ DataStore
               cache/       三级缓存
di/            Hilt Module
```

**关键约束**：`domain` 里的 Repository 接口不能出现 `android.*`、`java.io.File`、`org.json`。实现细节全在 `data`。

---

## 三、任务清单

| 任务 | 文件 | 要做的 |
|---|---|---|
| 1 | `build.gradle.kts` × 2、`PianoApplication.kt`、`MainActivity.kt` | 接入 Hilt（Gradle 插件 + KSP + `@HiltAndroidApp` + `@AndroidEntryPoint`） |
| 2 | `data/remote/HttpClient.kt`（新建） | OkHttp 统一封装，返回 `Outcome<ByteArray>`；4 处 `HttpURLConnection` 全换掉 |
| 3 | `data/remote/*Api.kt`（新建）、`data/LibraryPack.kt`、`data/UpdateChecker.kt`、`data/PackMerger.kt`、`data/ScorePackageMerger.kt` | `org.json` → `kotlinx.serialization`（**7 个 data 文件**，`SoundFontSynth` / `ScoreWebView` 留给 B3 / B6） |
| 4 | `domain/repository/*.kt`（新建 5 个接口） | `ScoreRepository` / `PracticeRepository` / `SettingsRepository` / `SoundFontRepository` / `UserScoreRepository` |
| 5 | `data/repository/*Impl.kt`（新建 5 个实现） | 接口落地 |
| 6 | `data/local/` | Room DAO 加 `Flow`；`SettingsStore` 换 DataStore；两个字符串偏好枚举化 |
| 7 | `data/cache/`（新建） | 三级缓存：内存 → 磁盘 → 网络；离线语义 |
| 8 | 删 `data/EmptyLibrarySource.kt` | 未配服务器 → `AppError.ConfigMissing`，不再有空曲库 |
| 9 | data 层 8 处静默 `catch`（不是 6 处） | 全部改成 `Outcome.Failure(AppError.X)`；`checkDiskSpace` 那处是真实数据风险 |
| 10 | `ui/*ViewModel.kt`（新建 5 个）、删 `ui/AppViewModel.kt` | 按屏幕拆；每个 `sealed interface XxxUiState`；`timelines` 换成 `StateFlow` |
| 11 | `di/*.kt`（新建） | Hilt Module 装配 |
| 12 | `src/test/java/.../data/`、`.../ui/` | Repository 用 MockK + Turbine；ViewModel 用 `MainDispatcherRule` |
| 13 | `config/detekt/baseline.xml` | 清掉 `PackImporter.check` 的 LongMethod |
| 14 | — | 收尾提交（分 5 次） |

---

## 四、任务详解

### 任务 1：接入 Hilt

- 文件：`android/build.gradle.kts`（加 `com.google.dagger.hilt.android` 插件声明）、`android/app/build.gradle.kts`（apply 插件 + `implementation(libs.hilt.android)` + `ksp(libs.hilt.compiler)`）、`PianoApplication.kt`、`MainActivity.kt`
- 版本：`libs.versions.toml` 里 `hilt = "2.61"` 已声明。**先确认 2.61 与 KSP `2.3.15` / KGP `2.3.21` 兼容**；若报 `IllegalStateException: Cannot find implementation`，先看 KSP 版本而不是降 Hilt。
- `PianoApplication` 加 `@HiltAndroidApp`；`MainActivity` 加 `@AndroidEntryPoint`。
- **本任务不做任何业务改动**，只让 DI 容器能启动。
- 验证：`./gradlew :app:assembleDebug` 通过；`./gradlew :app:testDebugUnitTest` 仍全绿（260 个用例）。

### 任务 2：OkHttp 统一 HTTP

- 新建 `data/remote/HttpClient.kt`：

```kotlin
class HttpClient @Inject constructor(
    private val baseUrlProvider: () -> String?,   // 未配置时为 null
    private val client: OkHttpClient,
) {
    suspend fun getText(path: String): Outcome<String>
    suspend fun getBytes(path: String): Outcome<ByteArray>
    suspend fun getRange(path: String, start: Long, end: Long): Outcome<ByteArray>
    suspend fun probeContentLength(path: String): Outcome<Long?>
}
```

- 错误映射（**一对一，不合并**）：

| 情况 | `AppError` |
|---|---|
| `UnknownHostException` / `ConnectException` / `SocketTimeoutException` / `IOException` | `AppError.Network(cause)` |
| HTTP 非 2xx | `AppError.Server(code, body.take(2000))` |
| `baseUrlProvider()` 返回 null | `AppError.ConfigMissing` |

- 超时：连接 5s、读 15s、写 15s；`callTimeout` 120s（SF2 大文件）。
- 保留 `UpdateHttpClient` 的**断点续传**能力（`RangePlanner` + `getRange`），但内部换成 OkHttp。
- 要替换的 4 处：
  1. `OnlineLibrarySource.httpGet` / `httpGetBytes`
  2. `UpdateHttpClient.get` / `getRange` / `getBytesResumable`
  3. `SoundFontSynth.downloadSf2` / `fetchAvailableSoundFonts`
  4. `AppViewModel.testConnection`（**这一处最该删**：它绕过已有客户端，还自己解析 JSON）
- 验证：`grep -rn "HttpURLConnection" app/src/main` 无输出；`RangeDownloadTest` 仍绿。

### 任务 3：JSON 换 kotlinx.serialization

**本任务要改 7 个 data 文件**（实测 `org.json` 在 main 源码共 9 个文件，`SoundFontSynth` 归 B3、`ScoreWebView` 归 B6）：

| 文件 | 改法 | 附带要清的兜底 |
|---|---|---|
| `data/LibraryPack.kt`（215 行，`PackManifest` / `Catalog` / `ScoreMeta` / `PackFile`） | 加 `@Serializable`，删掉手写 `fromJson` / `toJsonObject` | `optString` 静默默认值 |
| `data/UserScoreStore.kt` | 索引文件改成 `Json.encodeToString(List<ScoreMeta>)` | — |
| `data/UpdateChecker.kt` | `UpdateInfo.fromJson` 换成 `@Serializable` | **`optInt(key, 0)` 静默默认值**——字段缺失必须报错，不能当 0 |
| `data/PackMerger.kt` | 合并逻辑的 JSON 读写换掉 | **`newCatalog!!`（第 109 行）**——catalog 为 null 时崩在合并结果里，应在合并前校验并转 `Outcome.Failure` |
| `data/ScorePackageMerger.kt` | 同上 | — |
| `data/PackReader.kt`（71 行） | 包读取的 JSON 换掉 | — |
| `data/PackVerifier.kt`（65 行） | 校验报告的 JSON 换掉 | — |

- `SoundFontInfo` 列表、`testConnection` 的 `scores` 数组同样处理（前者 B3，后者本任务随 `AppViewModel` 一起删）。
- **`ignoreUnknownKeys = true`**（服务器加字段不炸）；**`explicitNulls = false`**。
- 关键点：`ScoreMeta.audioPath(kind)` / `pitchLow` / `pitchHigh` 这类**计算属性**要标 `@Transient` 或移出 `@Serializable` 类，否则序列化会报错。
- 验证：`grep -rn "org\.json" app/src/main --include=*.kt` 只剩 `SoundFontSynth.kt` 与 `ScoreWebView.kt` 两处（B3 / B6 清）；`testDebugUnitTest` 全绿。
- **`libs.org.json` 的删除从 B2 挪到 B6**（最后一个用户是 `ScoreWebView`）。B2 只做「data 层零 `org.json`」，否则本批的完成判据自相矛盾。

### 任务 4：domain 层 Repository 接口

新建 `domain/repository/`，5 个接口。**签名要求**：全部 `suspend`、全部返回 `Outcome<T>` 或 `Flow<T>`、零 Android 类型。

```kotlin
interface ScoreRepository {
    /** 曲库目录。未配置服务器时返回 Failure(ConfigMissing)。 */
    suspend fun catalog(): Outcome<Catalog>
    /** 单曲谱面，三级缓存：内存 → 磁盘 → 网络。 */
    suspend fun timeline(scoreId: String): Outcome<ScoreTimeline>
    fun timelineFlow(scoreId: String): Flow<Outcome<ScoreTimeline>>
    suspend fun audioUri(scoreId: String, kind: AudioTrackKind): Outcome<String>
    suspend fun coverUri(scoreId: String): Outcome<String?>
    suspend fun isCached(scoreId: String): Boolean
    suspend fun cacheSizeBytes(): Long
    suspend fun clearCache(scoreId: String?)
}

interface PracticeRepository {
    fun favorites(): Flow<Set<String>>
    suspend fun toggleFavorite(scoreId: String): Outcome<Unit>
    fun practiceState(scoreId: String): Flow<PracticeState>
    suspend fun savePracticeState(scoreId: String, state: PracticeState): Outcome<Unit>
    fun recentScoreIds(): Flow<List<String>>
    suspend fun removeAllFor(scoreId: String): Outcome<Unit>
}

interface SettingsRepository {
    val settings: Flow<Settings>          // Settings 是 domain 的不可变数据类
    suspend fun update(transform: (Settings) -> Settings): Outcome<Unit>
    suspend fun testConnection(): Outcome<ConnectionReport>
}

interface SoundFontRepository {
    val state: Flow<SoundFontState>       // Unloaded / Downloading(progress) / Ready(file) / Failed(AppError)
    suspend fun available(): Outcome<List<SoundFontInfo>>
    suspend fun select(filename: String): Outcome<Unit>
}

interface UserScoreRepository {
    fun scores(): Flow<List<ScoreMeta>>
    suspend fun import(uri: ImportSource): Outcome<ImportReport>   // ImportSource 抽象 SAF
    suspend fun remove(scoreId: String): Outcome<Unit>
}
```

- **必须先拆 `AudioTrackKind` 与 `AudioSource`**（审查 F3）。现在 `AudioSource.key` 兼任两个语义：「用哪条音轨」（`demo` / `accompaniment`）和「用哪种发声方式」（`SYNTH` / `OFF`）。B3 要给 `AudioSource` 加 `SF2`，而 `audioUri(scoreId, SF2)` 这个语义根本不存在——SF2 不是一条音轨。所以 Repository 侧要一个新枚举：

```kotlin
/** 曲目配套的音轨类型。决定去服务器 / 本地拿哪个文件。 */
enum class AudioTrackKind(val key: String) {
    DEMO("demo"),
    ACCOMPANIMENT("accompaniment"),
    ;
    companion object {
        fun ofKey(key: String): AudioTrackKind =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知音轨类型：$key")
    }
}
```

  `AudioSource` 保持 B1 的 4 个值不变（B3 加 `SF2`），映射关系写在 `PlaybackController` 里：`DEMO` / `ACCOMPANIMENT` → 取对应音轨；`SYNTH` / `SF2` → 本地合成；`OFF` → 只有节拍器。`ScoreMeta.audioPath(kind)` 的参数类型同步改成 `AudioTrackKind`。
- `Settings` 从 `data/SettingsSnapshot` 移到 `domain/Settings.kt`，两个字符串字段换成枚举：

```kotlin
enum class HandColorScheme(val key: String) { BLUE_ORANGE("blue_orange"), GREEN_PURPLE("green_purple"), RED_TEAL("red_teal"); companion object { fun ofKey(...) } }
```

  `defaultAudio: String` → `defaultAudio: AudioSource`（B1 已有 `AudioSource.ofKey`，认不出来就抛）。
  **`HandColorScheme` 只带 `key`，不带颜色值**——`androidx.compose.ui.graphics.Color` 是 Android 类型，进 domain 会破掉「domain 零 Android 依赖」（实测 domain 现在的全部非本包 import 只有 JVM 标准库）。颜色值在 ui 侧，B4 用 `val HandColorScheme.colors: HandColors` 扩展提供。
- **`Settings` 预期会被 B5 / B7 扩展**（B5 加 `libraryPrefs: LibraryPrefs`，B7 加缓存管理 / 音色选择字段）。所以字段要**按用途分组**留余量，不要写成一坨平铺字段，也不要把它设计成 final 不可演进；每次加字段都要同步 `SettingsRepositoryImpl` 的 DataStore 迁移（新增 key 用 `Preferences.Key` 默认值，**不改已有 key 的类型**——改类型等于丢用户设置）。
- `ImportSource` 是 domain 里的**抽象**：`data class ImportSource(val displayName: String, val openStream: suspend () -> Outcome<ByteArray>)`——SAF 的 `ContentResolver` 留在 ui/data，domain 不碰 `Uri`。
- 验证：`./gradlew :app:compileDebugKotlin` 通过；`grep -rn "android\.\|java\.io\.File\|org\.json" app/src/main/java/com/gang/piano/domain` 无输出。

### 任务 5：Repository 实现

`data/repository/` 下 5 个实现。要点：

- `ScoreRepositoryImpl`：内部持有 `OkHttpClient` + 内存 `MutableStateFlow<Map<String, ScoreTimeline>>` + 磁盘缓存目录。`timeline()` 的三级顺序是 **内存 → 磁盘 → 网络**，命中网络后回填两级。**离线且未缓存 → `AppError.CacheMiss`**，不返回空。
- **`LibrarySource` 接口保留为 data 层内部抽象**（审查 F6，决策见第九节）：`ScoreRepositoryImpl` 内部仍用 `CompositeLibrarySource` 组装「在线源 + 用户导入源」，`LibrarySource` 接口本身**降级为 `internal`**（domain 的 Repository 接口才是 ui 唯一能看到的契约）。改动面最小，`PackReader` / `PackVerifier` 的校验逻辑不用重写。
  - 删掉 `EmptyLibrarySource`（任务 8）。
  - `LibrarySource` 的抛异常签名（`IllegalStateException` / 中文长串）改成返回 `Outcome<T>`——否则 Repository 外面还得再包一层 `try/catch`，等于把兜底换个地方。
- `PracticeRepositoryImpl`：直接包 Room DAO，`favorites()` / `practiceState()` 用 `Flow`。
- `SettingsRepositoryImpl`：DataStore Preferences，9 个 key 迁移时**读旧 SharedPreferences 一次再写进 DataStore**（见任务 6）。
- `SoundFontRepositoryImpl`：SF2 下载 + SHA-256 校验（详见 B3；B2 先把接口和状态机搭好，校验逻辑可以先放一个 `AppError.SoundFontUnavailable` 占位，B3 补真实校验）。
- `UserScoreRepositoryImpl`：包 `UserScoreImporter` + `UserScoreStore`。

### 任务 6：local 层升级

**Room**：
- `FavoriteDao.all()` → `fun all(): Flow<List<String>>`；加 `fun isFavorite(scoreId: String): Flow<Boolean>`。
- `PracticeStateDao.all()` → `Flow<List<PracticeStateEntity>>`；`find()` → `Flow<PracticeStateEntity?>`。
- 删掉 `AppDatabase.get()` 的手写单例，改 `@Provides @Singleton`（任务 11）。
- **Room 版本不变（1）**，`exportSchema` 保持 `false`；本批不改表结构。

**DataStore**：
- `SettingsStore` 从 `SharedPreferences` 换 `DataStore<Preferences>`。
- **迁移**：`SettingsRepositoryImpl` 首次构造时读一次 `piano-settings` SharedPreferences，非默认值就写进 DataStore，然后**保留旧文件不删**（B8 回归确认没问题后再删）。这一步必须写在代码注释里，否则半年后没人知道那个 SharedPreferences 为什么还在。
- `handColorScheme` / `defaultAudio` 存 `key` 字符串，读的时候 `ofKey()`，认不出来就抛——和 B1 的 `Mappers.kt` 一致。

### 任务 7：三级缓存与离线语义

- 目录结构（`context.filesDir` 下）：
  - `scores/<scoreId>.musicxml`（谱面）
  - `audio/<scoreId>-<kind>.m4a`（音轨）
  - `catalog-cache.json`（目录快照）
  - `soundfont/<file>.sf2`（音色，B3 用）
- `ScoreRepositoryImpl.timeline()` 的完整决策表：

| 内存 | 磁盘 | 网络 | 结果 |
|---|---|---|---|
| 有 | — | — | `Success` |
| 无 | 有 | — | `Success`（回填内存） |
| 无 | 无 | 通 | `Success`（下载 + 写两级） |
| 无 | 无 | 断 | `Failure(AppError.CacheMiss)` |
| 无 | 无 | 通但 4xx/5xx | `Failure(AppError.Server(code, body))` |
| 无 | 无 | 通但解析失败 | `Failure(AppError.Parse(reason))` |

- **离线不是兜底，是正常功能**：`catalog()` 断网时读 `catalog-cache.json` 成功就返回 `Success`，同时 UI 层展示顶部"离线"提示条（B7 做）。`catalog-cache.json` 也没有 → `AppError.CacheMiss`。
- 现有 `AudioCache` 的路径校验失败返回 `null`/`false` 改成抛 `IllegalArgumentException`（**这是内部不变量被破坏，不是用户输入错误**），调用方在 Repository 层转成 `AppError.StorageInsufficient` 或直接崩。

### 任务 8：删掉 EmptyLibrarySource

- 删 `data/EmptyLibrarySource.kt`。
- `AppViewModel.resolveBaseSource()` 的"未配置 → `EmptyLibrarySource`"改成：Repository 在 `baseUrl == null` 时直接 `Outcome.Failure(AppError.ConfigMissing)`。
- `AppRoot` 的"曲库为空 / 安装包里没有找到曲库包"分支改成 **引导页**（B7 正式做，B2 先接一个最小版：标题"还没有配置服务器地址"、按钮"去设置"）。
- `OnlineLibrarySource` 的 `lastError: String?` 删掉——错误已经由 `AppError` 承载，不需要再留一个字符串字段。

### 任务 9：清掉 data 层 8 处静默 catch

逐条对应（**实测是 8 处，不是 6 处**——后两处原本漏在表外）：

| 位置 | 现在 | 改成 |
|---|---|---|
| `UserScoreStore.load()` 的 `catch { emptyList() }` | 静默空列表 | 索引文件损坏 → 抛 `IllegalStateException("用户曲谱索引损坏：<path>")`，UI 显示"导入记录损坏，请重新导入" |
| `ImportedLibrarySource.load()` 的 `catch { null }` | 校验读失败当"文件不存在" | 读失败 → 记入 `failures`，不参与 `verified` 计数 |
| `AudioCache.safeFile()` 返回 `null` | 静默 | 抛 `IllegalArgumentException` |
| `OnlineLibrarySource.load()` 的 `catch (_: Exception) { }`（写缓存失败） | 静默 | `Timber.w` + 继续（**这一条是唯一允许"继续"的**：缓存写失败不影响本次加载，但必须留日志） |
| `CompositeLibrarySource.audioUri()` 用户曲目返回 `null` | 播放引擎静默降级 | 返回 `Outcome.Failure(AppError.AudioUnavailable(...))`，UI 把"示范/伴奏"选项**置灰 + 标注"用户导入的曲谱没有配套音频"** |
| `AppViewModel.reload()` 的 `catch (e: Exception) { error = e.message }` | 拿异常 message 当文案 | `Outcome.Failure` → `AppErrorMessages.toUserMessage()` |
| **`OnlineLibrarySource.kt:232`** `httpGet` 读 `errorStream` 的 `catch (_: Exception) { null }` | 服务端 4xx/5xx 的响应体读失败 → `null` → 错误详情丢失，只剩一个状态码 | 读失败时 `AppError.Server(code, "<响应体读取失败>")`——**状态码必须保留**，不能让错误详情整个消失 |
| **`AppViewModel.kt:381`** `checkDiskSpace` 的 `catch (_: Exception) { null }` | **`StatFs` 抛异常 → 返回 `null`（= 空间足够）→ 导入继续写磁盘，可能把磁盘写满** | `Outcome.Failure(AppError.StorageInsufficient)`，导入流程中止。**这是本批最严重的一处兜底**，改完必须专门写测试 |

- `checkDiskSpace` 现在的签名 `suspend fun checkDiskSpace(...): Long?`（返回可用字节数，`null` = 未知）要整体改成 `Outcome<Long>`；调用方（导入流程）`when` 穷举，编译器会挡住漏改。
- 验证：`grep -rn "catch (_:" app/src/main --include=*.kt` 只剩 B3 负责的 3 处（`PianoSynth.kt:381` / `SoundFontSynth.kt:147` / `SoundFontSynth.kt:455`）；新增 `CheckDiskSpaceTest` 断言 `StatFs` 抛异常时得到 `Failure(StorageInsufficient)`。

### 任务 10：拆 AppViewModel

按屏幕拆成 5 个，删掉 `ui/AppViewModel.kt`（757 行）：

| ViewModel | 职责 | UiState |
|---|---|---|
| `LibraryViewModel` | 目录、筛选、排序、搜索、收藏、导入状态 | `LibraryUiState`：`Loading` / `Ready(catalog, filters, favorites)` / `Failed(AppError)` / `NeedsConfig` |
| `ScoreDetailViewModel` | 单曲元信息、预设、谱面按需下载 | `DetailUiState`：`Loading` / `Ready(score, preset, timelineState)` / `Failed(AppError)` |
| `PracticeViewModel` | 练习状态、AB 循环、保存进度 | `PracticeUiState` |
| `ScoreViewModel` | 五线谱页开关（指法/踏板） | `ScoreUiState` |
| `SettingsViewModel` | 设置读写、音色管理、连接测试、缓存管理 | `SettingsUiState` |

- **`timelines` / `parseErrors` 换成 `StateFlow`**：内存 map 包在 `MutableStateFlow<Map<String, ScoreTimeline>>` 里，Compose 用 `collectAsStateWithLifecycle()` 读。
- `AppRoot` 的 `ScoreLoadingGate` 已在 B1 收尾时改用 `ui/ScoreState.kt` 的 `sealed interface ScoreState`（Loading / Ready / Failed）。**B2 不要另建 `ScoreGateState`**，直接复用这个类型；本任务只把 `remember` 的局部状态接到 ViewModel 的 `StateFlow`。
- `audioCacheTick: Int` 这种"靠计数器触发重组"的做法删掉，改成 `Flow`。
- **5 个 ViewModel 之间的共享状态**（比如 `favorites`）由 `PracticeRepository` 的 `Flow` 提供，谁需要谁 collect，不互相持有。

### 任务 11：Hilt Module

`di/` 下：
- `AppModule.kt`：`@Provides @Singleton OkHttpClient`（含超时、拦截器）、`Json`
- `DatabaseModule.kt`：`@Provides @Singleton AppDatabase`、两个 DAO
- `RepositoryModule.kt`：5 个 `@Binds`
- `DispatcherModule.kt`：`@IoDispatcher` / `@DefaultDispatcher` / `@MainDispatcher` 三个限定符（detekt 的 `InjectDispatcher` 规则会检查这个）

### 任务 12：测试

**data 层**（MockK + Turbine）：
- `ScoreRepositoryImplTest`：三级缓存决策表的 6 行各一个用例；`CacheMiss` / `Server` / `Parse` 三种失败
- `PracticeRepositoryImplTest`：Room 用内存库（`Room.inMemoryDatabaseBuilder`）+ Turbine 断言 `Flow` 发射序列
- `SettingsRepositoryImplTest`：SharedPreferences → DataStore 迁移（含"旧值存在"和"旧值不存在"两条）
- `UserScoreRepositoryImplTest`：索引损坏时抛异常（**不是**返回空列表）
- `HttpClientTest`：用 `MockWebServer`（新增依赖 `com.squareup.okhttp3:mockwebserver`）断言 4xx → `Server(code, body)`、断网 → `Network`

**ui 层**（`MainDispatcherRule` + Turbine）：
- 每个 ViewModel 一个测试类，断言 `UiState` 的状态迁移
- `LibraryViewModelTest`：加载中 → 就绪；失败 → `Failed(AppError)`；未配置 → `NeedsConfig`
- 至少覆盖"每个 `AppError` 子类都有对应的 `UiState`"——用 `when` 穷举，编译器会帮忙

### 任务 13：清 baseline

- `PackImporter.check`（61 行）拆成 `checkStructure` / `checkManifest` / `checkCatalog` 三个函数。
- 任务 3 改过的 `PackReader`（71 行）/ `PackVerifier`（65 行）也顺手过一遍 detekt——它们原来没进问题表，但会随 JSON 改造一起动，别留新的 LongMethod。
- 重新生成 baseline：`./gradlew detektBaselineMain detektBaselineTest`，确认条数从 305 下降，**只减不增**。

### 任务 14：收尾提交（分 5 次，不要合并）

```
1. build: 接入 Hilt 与 OkHttp，统一 HTTP 客户端
2. refactor(data): JSON 换 kotlinx.serialization，设置换 DataStore
3. refactor(data): 引入 Repository 并清掉全部静默兜底
4. refactor(ui): AppViewModel 按屏幕拆成 5 个 ViewModel
5. test: 补 data 层与 ViewModel 测试
```

理由：Hilt 接入和 Repository 引入要能独立回滚；拆 ViewModel 是 ui 层大改，单独一个提交方便 review。

---

## 五、为什么这么做

**为什么先接 Hilt 再写 Repository**：Repository 实现需要注入 OkHttp / Room / DataStore，先把容器搭好，后面每个实现直接 `@Inject constructor`，不用再手写单例。

**为什么 Repository 接口放 domain 而不是 data**：接口是 ui 层唯一能看到的契约。放 domain，ui 的编译依赖就断在 domain，`data` 换实现（在线源 → 本地包 → 未来的 CDN）ui 一行不用改。

**为什么 `AppError.ConfigMissing` 而不是空曲库**：这是设计文档明令的零兜底语义。用户看到"曲库为空"会以为应用坏了，看到"还没有配置服务器地址 + 去设置"才知道该做什么。

**为什么缓存路径非法要抛而不是返回 null**：`safeFile` 挡的是路径穿越，是内部不变量。返回 `null` 会让"写入失败"和"路径非法"混成同一种情况，调用方无从区分。

**为什么保留 SharedPreferences 旧文件**：迁移代码写完就删旧文件，一旦 DataStore 出问题（比如 `Preferences` key 拼错）用户设置就永久丢了。留到 B8 回归确认后再删。

**为什么拆 5 个 ViewModel 而不是 3 个**：`PracticeScreen` 和 `ScoreScreen` 共享练习状态但 UI 完全不同；`SettingsScreen` 的生命周期独立。5 个正好对应 5 个屏幕，每个 `UiState` 的字段都不会互相污染。

**为什么不在这批做 Navigation**：Navigation 引入会动 `AppRoot` 的路由骨架，和拆 ViewModel 耦合。B5 单独做，那时报错边界更清楚。

---

## 六、完成判据

1. `./gradlew :app:assembleDebug` 通过
2. `./gradlew :app:testDebugUnitTest` 全绿，**用例数不少于 260**
3. `./gradlew ktlintCheck` 通过
4. `./gradlew :app:detektMain :app:detektTest` 通过，baseline 条数 **≤ 305**
5. `./gradlew :app:verifyPaparazziDebug` 通过
6. `./gradlew :app:domainCoverage` 仍 ≥ 99% LINE（domain 层不能因为这批退化）
7. `grep -rn "HttpURLConnection\|SharedPreferences" app/src/main --include=*.kt` 无输出（`SharedPreferences` 只允许出现在迁移代码里）；`grep -rn "org\.json" app/src/main --include=*.kt` **只剩 `SoundFontSynth.kt` 与 `ScoreWebView.kt` 两处**（B3 / B6 清，`libs.org.json` 依赖在 B6 删）
8. `grep -rn "EmptyLibrarySource" app/src` 无输出
9. `ui/AppViewModel.kt` 已删除
10. `data/` 下没有任何 `catch` 块以 `emptyList()` / `null` / `false` / `Unit` 收尾

---

## 七、明确不做（YAGNI）

- 不接 Navigation Compose（B5）
- 不接 Coil 3（B5）
- 不改任何屏幕的视觉设计（B4/B5/B6）
- 不动音频引擎（B3）——`SoundFontRepository` 只搭接口和状态机
- 不接 Sentry（B7）
- 不删旧 `piano-settings` SharedPreferences 文件（B8）
- **不删 `libs.org.json` 依赖**（B6）——`ScoreWebView` 还在用，B2 删了编译不过
- 不改 Server / Web

---

## 八、风险与回滚

| 风险 | 缓解 |
|---|---|
| Hilt 2.61 与 KSP 2.3.15 不兼容 | 任务 1 单独提交，失败直接 `git revert` |
| DataStore 迁移丢设置 | 保留旧 SharedPreferences；`SettingsRepositoryImplTest` 专门测迁移 |
| `kotlinx.serialization` 对 `ScoreMeta` 的计算属性报错 | 任务 3 先跑 `testDebugUnitTest`，`PackImportTest` / `ScorePackageTest` 会立刻暴露 |
| 拆 ViewModel 漏状态 | 5 个 `UiState` 的 `when` 穷举由编译器检查；漏一个字段就是编译错误 |
| Room `Flow` 改动影响现有 8 个 data 测试 | 任务 6 单独提交，测试红了立刻回滚 |
| 离线语义改动导致"断网打不开已缓存曲目" | 任务 7 的决策表逐行写测试；`ScoreRepositoryImplTest` 6 个用例一一对应 |

**回滚粒度**：5 个提交各自独立可回滚。最坏情况是全部 revert，B1 的成果不受影响（domain 层一个文件都没改）。

---

## 九、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| `AudioCache` 路径非法 | 抛异常 / 返回 `AppError` | **抛异常**——内部不变量，不是用户输入错误 |
| 旧 SharedPreferences | 保留到 B8 / 立即删 | **保留到 B8** |
| `UserScoreStore` 索引损坏 | 抛异常让 UI 报错 / 清空索引让用户重新导入 | **抛异常**——用户导入的曲谱是数据，静默清空等于删库 |
| 用户导入曲谱没有音频 | 音源选项置灰 / 允许合成音色 | **置灰 + 标注**——合成音色是独立选项（B3 的 `AudioSource.SYNTH`），用户可以自己选，但不该自动切 |
| **`LibrarySource` 接口去留**（审查 F6） | 保留为 data 内部抽象（降 `internal`）/ 删掉，Repository 直接读文件 + HTTP | **保留**——`PackReader` / `PackVerifier` 的校验逻辑不用重写，改动面最小；删掉等于把 4 个实现重写一遍 |
| **`AudioSource` 语义拆分**（审查 F3） | 拆成 `AudioTrackKind` + `AudioSource` / 沿用混用 | **必须拆**，不是可选——B3 加 `SF2` 之后 `audioUri(scoreId, SF2)` 语义不存在，沿用会在 B3 返工 |

### 跨批次连带

- **B3** 的 `PlaybackController.setAudioSource(source: AudioSource)` 收 `AudioSource`；`ScoreRepository.audioUri` 收 `AudioTrackKind`。两者不要混用。
- **B5** 的 `Settings` 会加 `libraryPrefs: LibraryPrefs`，**B7** 会加缓存管理 / 音色字段——`domain/Settings.kt` 的字段要分组留余量。
- **B7** 设置页的「默认播放类型」从 3 个选项变 5 个（B3 加 `SF2`）。
