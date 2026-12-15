# PLAN-B2 任务展开（2-5 分钟粒度）

展开日期：2026-12-15
依据：`docs/PLAN-B2-data层与Hilt.md`（425 行，已含 7 处审查修正）+ `references/02-writing-plans.md`
实测基线：HEAD `625e2d8`；data 层 17 个文件 1738 行；`AppViewModel.kt` 757 行；domain 覆盖率 99.6%

> **每条 2-5 分钟可完成。** 每条都有精确文件路径、可直接粘贴的改法、具体验证命令。
> 按 5 个提交分组，**每个提交做完立刻验证 + 提交**，不要攒着一起提。

---

## 开工前确认（已按建议值执行，除非你另说）

| 决策 | 采用值 | 理由 |
|---|---|---|
| `AudioCache` 路径非法 | 抛 `IllegalArgumentException` | 内部不变量被破坏，不是用户输入错误 |
| 旧 SharedPreferences | 保留到 B8 | DataStore 出问题还能救回设置 |
| `UserScoreStore` 索引损坏 | 抛异常 | 静默清空等于删用户的曲谱 |
| 用户导入曲谱没音频 | 置灰 + 标注 | 合成是独立选项，不该自动切 |
| `LibrarySource` 去留 | **保留为 data 内部 `internal` 抽象** | `PackReader`/`PackVerifier` 不用重写 |
| `AudioSource` 拆分 | **必须拆 `AudioTrackKind`** | B3 加 `SF2` 后 `audioUri(scoreId, SF2)` 语义不存在 |

依赖实测补充（计划原本没写清）：
- `libs.versions.toml` **只有** `hilt-android` / `hilt-compiler` 两个 library alias，**没有 Hilt gradle plugin alias** → 要在 root `build.gradle.kts` 加 `id("com.google.dagger.hilt.android") version "2.61" apply false`
- **没有 `mockwebserver` alias** → 任务 5.3 要新增
- `okhttp = "5.5.1"`（不是 4.x），注意 OkHttp 5 的 API 差异
- `build.gradle.kts` 现状：`externalNativeBuild` 已配、4 个 ABI 默认构建、`buildConfig = true` 已开

---

# 提交 1 · 接入 Hilt 与统一 HTTP 客户端

## 1.1 加 Hilt 插件声明

- 文件：`android/build.gradle.kts`（root）
- 做：在 `plugins {}` 块里加 `id("com.google.dagger.hilt.android") version "2.61" apply false`
- 验证：`./gradlew help -q` 不报 `Unknown plugin`

## 1.2 app 模块应用 Hilt 插件与依赖

- 文件：`android/app/build.gradle.kts`
- 做：
  - `plugins {}` 加 `alias(libs.plugins.ksp)` 之后加 `id("com.google.dagger.hilt.android")`
  - `dependencies {}` 加 `implementation(libs.hilt.android)` 和 `ksp(libs.hilt.compiler)`
- 验证：`./gradlew :app:dependencies --configuration debugRuntimeClasspath | grep hilt` 有输出

## 1.3 标注 Application 与 Activity

- 文件：`PianoApplication.kt`、`MainActivity.kt`
- 做：`PianoApplication` 类上加 `@HiltAndroidApp`；`MainActivity` 类上加 `@AndroidEntryPoint`
- **本条不做任何业务改动**，只让 DI 容器能启动
- 验证：`./gradlew :app:assembleDebug` 通过

## 1.4 Hilt 与 KSP/KGP 兼容性冒烟

- 文件：无（验证步骤）
- 做：确认 1.3 的 `assembleDebug` 没有 `IllegalStateException: Cannot find implementation`
- 若报该错：**先查 KSP 版本（`2.3.15`）与 KGP（`2.3.21`）是否匹配**，不要降 Hilt
- 验证：`./gradlew :app:testDebugUnitTest` 仍全绿（当前 260 用例）

## 1.5 建 HTTP 客户端骨架

- 文件：`data/remote/HttpClient.kt`（新建）
- 做：写类声明 + 4 个方法签名（方法体下一条填）

```kotlin
class HttpClient @Inject constructor(
    private val baseUrlProvider: () -> String?,
    private val client: OkHttpClient,
) {
    suspend fun getText(path: String): Outcome<String> = TODO()
    suspend fun getBytes(path: String): Outcome<ByteArray> = TODO()
    suspend fun getRange(path: String, start: Long, end: Long): Outcome<ByteArray> = TODO()
    suspend fun probeContentLength(path: String): Outcome<Long?> = TODO()
}
```

- 验证：`./gradlew :app:compileDebugKotlin` 通过（detekt 的 TODO 规则在 baseline 里，临时允许）

## 1.6 实现 OkHttpClient 注入

- 文件：`di/AppModule.kt`（新建）
- 做：`@Provides @Singleton fun okHttpClient(): OkHttpClient`，超时：connect 5s / read 15s / write 15s / call 120s（SF2 大文件）
- 验证：`./gradlew :app:compileDebugKotlin` 通过

## 1.7 实现错误映射

- 文件：`data/remote/HttpClient.kt`
- 做：一对一映射，不合并

| 情况 | `AppError` |
|---|---|
| `IOException` 子类（UnknownHost / Connect / SocketTimeout） | `AppError.Network(cause)` |
| HTTP 非 2xx | `AppError.Server(code, body.take(2000))` |
| `baseUrlProvider()` 为 null | `AppError.ConfigMissing` |

- 验证：`HttpClientTest` 先写 3 个断言用例（见 5.4），跑 `testDebugUnitTest`

## 1.8 实现 `getText` / `getBytes`

- 文件：`data/remote/HttpClient.kt`
- 做：`client.newCall(Request.Builder().url(fullUrl).build()).execute().use { ... }`，body 用 `string()` / `bytes()`
- `fullUrl` 拼接：`baseUrlProvider()?.trimEnd('/') + path`（path 以 `/` 开头）
- 验证：1.7 的 3 个用例仍绿

## 1.9 实现 `getRange` / `probeContentLength`

- 文件：`data/remote/HttpClient.kt`
- 做：`getRange` 加 `Range: bytes=$start-$end` 头；206 以外当失败；`probeContentLength` 发 HEAD，取 `Content-Length`
- 验证：现有 `RangeDownloadTest` 全绿

## 1.10 替换 `OnlineLibrarySource` 的 HTTP

- 文件：`data/OnlineLibrarySource.kt`
- 做：`httpGet` / `httpGetBytes` 内部改调 `HttpClient`；构造参数注入 `HttpClient`
- 保留 `httpGet` 的调用签名直到 1.14 全部替换完
- 验证：`./gradlew :app:compileDebugKotlin` 通过

## 1.11 替换 `UpdateHttpClient` 的 HTTP

- 文件：`data/UpdateHttpClient.kt`
- 做：`get` / `getRange` / `getBytesResumable` 内部改调 `HttpClient`；**保留 `RangePlanner` 的断点续传逻辑**
- 验证：`RangeDownloadTest` 全绿

## 1.12 替换 `SoundFontSynth` 的下载

- 文件：`ui/playback/SoundFontSynth.kt`
- 做：`downloadSf2` / `fetchAvailableSoundFonts` 改调 `HttpClient`（本批只换 HTTP，不换 JSON——`org.json` 留到 2.x / B3）
- 验证：`./gradlew :app:compileDebugKotlin` 通过

## 1.13 删掉 `AppViewModel.testConnection` 的自制 HTTP

- 文件：`ui/AppViewModel.kt`
- 做：删除自制的 `HttpURLConnection` 逻辑，改调 `HttpClient`；JSON 解析暂时保留 `org.json`（2.x 再换）
- 验证：`grep -rn "HttpURLConnection" app/src/main --include=*.kt` 只可能在 1.14 后为空

## 1.14 全量核对 HTTP 替换

- 文件：无（验证步骤）
- 做：逐条确认 4 处都换完
- 验证命令：
  ```bash
  grep -rn "HttpURLConnection" app/src/main --include=*.kt   # 必须无输出
  ./gradlew :app:testDebugUnitTest --console=plain           # RangeDownloadTest 绿
  ```

## 1.15 Hilt Module 骨架

- 文件：`di/DatabaseModule.kt`、`di/RepositoryModule.kt`、`di/DispatcherModule.kt`（新建）
- 做：先建空 Module 文件，分别后续填；`DispatcherModule` 提供 `@IoDispatcher` / `@DefaultDispatcher` / `@MainDispatcher` 三个限定符
- detekt 的 `InjectDispatcher` 会检查这个，本批必须先建好
- 验证：`./gradlew :app:detektMain` 无新增 `InjectDispatcher` 违规

## 1.16 提交 1

- 命令：`git add -A && git commit -m "build: 接入 Hilt 与 OkHttp，统一 HTTP 客户端"`
- 验证：`git status --short` 干净

---

# 提交 2 · JSON 换 serialization、设置换 DataStore

## 2.1 加 serialization 插件与依赖

- 文件：`android/app/build.gradle.kts`
- 做：`plugins {}` 加 `kotlinx-serialization`（alias 若 catalog 没有就直接写 `id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21"`）；`dependencies` 已有 `libs.kotlinx.serialization.json`
- 验证：`./gradlew help -q`

## 2.2 `LibraryPack` 加 `@Serializable`

- 文件：`data/LibraryPack.kt`（215 行）
- 做：`PackManifest` / `Catalog` / `ScoreMeta` / `PackFile` 加 `@Serializable`；删手写 `fromJson` / `toJsonObject`
- 计算属性 `audioPath` / `pitchLow` / `pitchHigh` / `difficultyLabel` 标 `@Transient` 或移到非序列化类
- 验证：`./gradlew :app:compileDebugKotlin`（序列化插件会报计算属性问题）

## 2.3 建统一 Json 实例

- 文件：`di/AppModule.kt`
- 做：`@Provides @Singleton fun json(): Json = Json { ignoreUnknownKeys = true; explicitNulls = false }`
- 验证：编译通过

## 2.4 替换 `UserScoreStore` 的 JSON

- 文件：`data/UserScoreStore.kt`（70 行）
- 做：索引文件改成 `Json.encodeToString(List<ScoreMeta>)` + `decodeFromString`
- 验证：`UserLibraryTest` 全绿

## 2.5 替换 `UpdateChecker`

- 文件：`data/UpdateChecker.kt`（156 行）
- 做：`UpdateInfo` 加 `@Serializable`，删 `fromJson`；**`optInt(key, 0)` 静默默认值必须去掉**——字段缺失报错
- 验证：`UpdateCheckerTest` 全绿

## 2.6 替换 `PackMerger` 并清 `newCatalog!!`

- 文件：`data/PackMerger.kt`（112 行）
- 做：JSON 换掉；第 109 行 `newCatalog!!.scores.size` 改成合并前 `requireNotNull(newCatalog) { "..." }` 并转 `Outcome.Failure`
- 验证：`PackMergeTest` 全绿；`grep -n '!!' data/PackMerger.kt` 无输出

## 2.7 替换 `ScorePackageMerger`

- 文件：`data/ScorePackageMerger.kt`（56 行）
- 做：JSON 换掉
- 验证：`ScorePackageTest` 全绿

## 2.8 替换 `PackReader` / `PackVerifier`

- 文件：`data/PackReader.kt`（71 行）、`data/PackVerifier.kt`（65 行）
- 做：JSON 换掉；顺手查 detekt 有没有新增 LongMethod
- 验证：`./gradlew :app:detektMain` 无新增违规

## 2.9 建 domain `Settings`

- 文件：`domain/Settings.kt`（新建）
- 做：从 `data/SettingsSnapshot` 搬 9 个字段；`defaultAudio: String` → `AudioSource`；`handColorScheme: String` → `HandColorScheme`（**只带 key，不带 Color**）
- **补上 B2 原计划漏的 `audioOffsetMs: Int`**——它在 `SettingsStore.kt:10`，设置页有滑块（`SettingsScreen.kt:147`）
- 字段按用途分组（曲库 / 播放 / 显示 / 服务器 / 音色），为 B5/B7 扩展留余量
- 验证：`./gradlew :app:compileDebugKotlin`

## 2.10 建 DataStore `SettingsRepositoryImpl`

- 文件：`data/repository/SettingsRepositoryImpl.kt`（新建）
- 做：`DataStore<Preferences>` 读写 9 个 key；`ofKey()` 认不出来就抛
- 验证：编译通过

## 2.11 写 SharedPreferences → DataStore 一次性迁移

- 文件：`data/repository/SettingsRepositoryImpl.kt`
- 做：首次构造读一次 `piano-settings`，非默认值写进 DataStore；**保留旧文件不删**；代码注释写清为什么
- 验证：`SettingsRepositoryImplTest` 两条用例（2.12）

## 2.12 写迁移测试

- 文件：`src/test/java/com/gang/piano/data/SettingsRepositoryImplTest.kt`（新建）
- 做：两条用例「旧值存在」→ DataStore 拿到旧值；「旧值不存在」→ 用默认值
- 验证：`./gradlew :app:testDebugUnitTest --tests '*SettingsRepositoryImplTest*'`

## 2.13 Room DAO 加 Flow

- 文件：`data/local/FavoriteDao.kt`、`data/local/PracticeStateDao.kt`
- 做：`all()` 返回 `Flow<List<...>>`；`find()` 返回 `Flow<...?>`；加 `isFavorite(scoreId): Flow<Boolean>`
- **Room 版本不变（1），表结构不动**
- 验证：`./gradlew :app:compileDebugKotlin`

## 2.14 Hilt 提供 AppDatabase

- 文件：`di/DatabaseModule.kt`
- 做：删 `AppDatabase.get()` 手写单例；改 `@Provides @Singleton fun database(@ApplicationContext context: Context)`
- 验证：`grep -rn "AppDatabase.get" app/src` 无输出

## 2.15 提交 2

- 命令：`git add -A && git commit -m "refactor(data): JSON 换 kotlinx.serialization，设置换 DataStore"`
- 验证：
  ```bash
  grep -rn "org\.json" app/src/main --include=*.kt   # 只剩 SoundFontSynth + ScoreWebView
  git status --short                                 # 干净
  ```

---

# 提交 3 · Repository 接口与实现，清掉全部静默兜底

## 3.1 domain `AudioTrackKind`

- 文件：`domain/AudioTrackKind.kt`（新建）
- 做：`enum class AudioTrackKind(val key: String) { DEMO("demo"), ACCOMPANIMENT("accompaniment") }` + `ofKey()` 抛异常
- 验证：`./gradlew :app:compileDebugKotlin`

## 3.2 `ScoreMeta.audioPath` 改参数类型

- 文件：`data/LibraryPack.kt`
- 做：`audioPath(kind: String)` → `audioPath(kind: AudioTrackKind)`
- 验证：编译通过（会暴露所有调用点）

## 3.3 建 5 个 Repository 接口

- 文件：`domain/repository/`（新建目录，5 个文件）
- 做：按 `PLAN-B2` 任务 4 的签名写；`ScoreRepository.audioUri(scoreId, kind: AudioTrackKind)`
- 全部 `suspend` + `Outcome<T>` / `Flow<T>`，零 Android 类型
- 验证：
  ```bash
  grep -rn "android\.\|java\.io\.File\|org\.json" app/src/main/java/com/gang/piano/domain --include=*.kt   # 无输出
  ```

## 3.4 `ScoreRepositoryImpl` 三级缓存

- 文件：`data/repository/ScoreRepositoryImpl.kt`（新建）
- 做：内存 `MutableStateFlow<Map<String, ScoreTimeline>>` → 磁盘 → 网络；命中网络回填两级
- 离线且未缓存 → `AppError.CacheMiss`
- 验证：5.2 的 6 行决策表测试

## 3.5 `LibrarySource` 降为 internal

- 文件：`data/LibrarySource.kt` + 4 个实现
- 做：`interface LibrarySource` → `internal interface LibrarySource`；实现类的 `Outcome` 签名改造
- **不删这个抽象**（审查 F6 决策）
- 验证：`./gradlew :app:compileDebugKotlin`

## 3.6 `PracticeRepositoryImpl`

- 文件：`data/repository/PracticeRepositoryImpl.kt`（新建）
- 做：直接包 Room DAO，`favorites()` / `practiceState()` 用 Flow
- 验证：编译通过

## 3.7 `UserScoreRepositoryImpl`

- 文件：`data/repository/UserScoreRepositoryImpl.kt`（新建）
- 做：包 `UserScoreImporter` + `UserScoreStore`；`ImportSource` 抽象 SAF
- 验证：编译通过

## 3.8 `SoundFontRepositoryImpl` 骨架

- 文件：`data/repository/SoundFontRepositoryImpl.kt`（新建）
- 做：接口 + `SoundFontState` 状态机；SF2 校验逻辑先放 `AppError.SoundFontUnavailable` 占位（B3 补真实校验）
- 验证：编译通过

## 3.9 Hilt 绑定 5 个 Repository

- 文件：`di/RepositoryModule.kt`
- 做：5 个 `@Binds`
- 验证：`./gradlew :app:assembleDebug`

## 3.10 三级缓存目录结构

- 文件：`data/repository/ScoreRepositoryImpl.kt`
- 做：`context.filesDir` 下 `scores/<id>.musicxml` / `audio/<id>-<kind>.m4a` / `catalog-cache.json` / `soundfont/`
- 验证：5.2 决策表测试

## 3.11 `AudioCache.safeFile` 去兜底

- 文件：`data/AudioCache.kt`（67 行）
- 做：`safeFile()` 返回 `null` → 抛 `IllegalArgumentException`；`has` / `read` / `save` / `cachedFile` 的 `?: false/null` 跟着删
- 验证：`AudioCacheTest` 全绿

## 3.12 删 `EmptyLibrarySource`

- 文件：`data/EmptyLibrarySource.kt`（删）、`data/...` 引用处
- 做：未配服务器 → `AppError.ConfigMissing`
- 验证：`grep -rn "EmptyLibrarySource" app/src` 无输出

## 3.13 静默 catch #1：`UserScoreStore.load`

- 文件：`data/UserScoreStore.kt`
- 做：`catch { emptyList() }` → 抛 `IllegalStateException("用户曲谱索引损坏：<path>")`
- 验证：编译 + `UserLibraryTest`

## 3.14 静默 catch #2：`ImportedLibrarySource.load`

- 文件：`data/ImportedLibrarySource.kt`
- 做：`catch { null }` → 记入 `failures`，不参与 `verified` 计数
- 验证：编译

## 3.15 静默 catch #3：`OnlineLibrarySource.load` 写缓存

- 文件：`data/OnlineLibrarySource.kt`
- 做：唯一允许「继续」的一处：`Timber.w` + 继续，但必须留日志
- 验证：`grep -n "catch (_:" data/OnlineLibrarySource.kt` 数量

## 3.16 静默 catch #4：`OnlineLibrarySource.httpGet` 读 errorStream

- 文件：`data/OnlineLibrarySource.kt:232`
- 做：读失败时 `AppError.Server(code, "<响应体读取失败>")`——**状态码必须保留**
- 验证：编译

## 3.17 静默 catch #5：`CompositeLibrarySource.audioUri`

- 文件：`data/CompositeLibrarySource.kt`
- 做：用户曲目返回 `Outcome.Failure(AppError.AudioUnavailable(...))`，不再返回 `null`
- 验证：编译

## 3.18 静默 catch #6：`checkDiskSpace`（最严重）

- 文件：`ui/AppViewModel.kt:381`
- 做：签名 `Long?` → `Outcome<Long>`；`catch (_: Exception) { null }` → `Outcome.Failure(AppError.StorageInsufficient)`；导入流程中止
- 验证：`CheckDiskSpaceTest` 断言 `StatFs` 抛异常时拿到 `Failure(StorageInsufficient)`

## 3.19 静默 catch #7：`AppViewModel.reload`

- 文件：`ui/AppViewModel.kt`
- 做：`catch (e: Exception) { error = e.message }` → `AppErrorMessages.toUserMessage()`
- 验证：编译

## 3.20 静默 catch #8：`PackMerger` 的 `!!`

- 文件：`data/PackMerger.kt:109`
- 做：已在 2.6 处理，本条只核对
- 验证：`grep -n '!!' data/PackMerger.kt` 无输出

## 3.21 静默 catch 清单核对

- 文件：无（验证步骤）
- 验证：
  ```bash
  grep -rn "catch (_:" app/src/main --include=*.kt   # 只剩 B3 负责的 3 处 PianoSynth/SoundFontSynth
  ```

## 3.22 提交 3

- 命令：`git add -A && git commit -m "refactor(data): 引入 Repository 并清掉全部静默兜底"`
- 验证：`git status --short` 干净

---

# 提交 4 · AppViewModel 拆成 5 个 ViewModel

## 4.1 建 `LibraryViewModel` + `LibraryUiState`

- 文件：`ui/library/LibraryViewModel.kt`、`LibraryUiState.kt`（新建）
- 做：目录 / 筛选 / 排序 / 搜索 / 收藏 / 导入状态；`sealed interface LibraryUiState { Loading, Ready(...), Failed(AppError), NeedsConfig }`
- 验证：编译

## 4.2 建 `ScoreDetailViewModel` + `DetailUiState`

- 文件：`ui/detail/ScoreDetailViewModel.kt`（新建）
- 做：单曲元信息、预设、谱面按需下载
- 验证：编译

## 4.3 建 `PracticeViewModel` + `PracticeUiState`

- 文件：`ui/practice/PracticeViewModel.kt`（新建）
- 做：练习状态、AB 循环、保存进度（原 `saveNow` 闭包兜底改由 ViewModel 管时机）
- 验证：编译

## 4.4 建 `ScoreViewModel` + `ScoreUiState`

- 文件：`ui/score/ScoreViewModel.kt`（新建）
- 做：五线谱页开关（指法/踏板）
- 验证：编译

## 4.5 建 `SettingsViewModel` + `SettingsUiState`

- 文件：`ui/settings/SettingsViewModel.kt`（新建）
- 做：设置读写、音色管理、连接测试、缓存管理
- 验证：编译

## 4.6 `timelines` / `parseErrors` 换 `StateFlow`

- 文件：5 个新 ViewModel
- 做：内存 map 包进 `MutableStateFlow<Map<String, ScoreTimeline>>`；Compose 用 `collectAsStateWithLifecycle()`
- 验证：编译

## 4.7 `ScoreState` 复用（不是另建 `ScoreGateState`）

- 文件：`ui/AppRoot.kt`（B1 刚加的 `ui/ScoreState.kt`）
- 做：保留 `ScoreState`，只把局部 `remember` 接到 `ViewModel` 的 flow
- 验证：`grep -rn "ScoreGateState" app/src` 无输出

## 4.8 删 `audioCacheTick` 计数器

- 文件：5 个屏幕 + ViewModel
- 做：`audioCacheTick: Int` 改成 `Flow`
- 验证：编译

## 4.9 `LibraryScreen` 接 `LibraryViewModel`

- 文件：`ui/library/LibraryScreen.kt`（876 行）
- 做：`vm: AppViewModel` → `vm: LibraryViewModel = hiltViewModel()`；调用点换
- **本批不改任何 UI 行为**
- 验证：`./gradlew :app:assembleDebug`

## 4.10 `ScoreDetailScreen` 接 ViewModel

- 文件：`ui/detail/ScoreDetailScreen.kt`（569 行）
- 验证：编译

## 4.11 `PracticeScreen` 接 ViewModel

- 文件：`ui/practice/PracticeScreen.kt`（835 行）
- 验证：编译

## 4.12 `ScoreScreen` 接 ViewModel

- 文件：`ui/score/ScoreScreen.kt`（310 行）
- 验证：编译

## 4.13 `SettingsScreen` 接 ViewModel

- 文件：`ui/settings/SettingsScreen.kt`（402 行）
- 验证：编译

## 4.14 `ScoreWebView` / `PlaybackEngine` / `PracticeLabels` 跟签名

- 文件：`ui/score/ScoreWebView.kt`（149 行）、`ui/playback/PlaybackEngine.kt`、`ui/playback/PracticeLabels.kt`
- 验证：编译

## 4.15 删 `AppViewModel`

- 文件：`ui/AppViewModel.kt`（757 行，删）
- 验证：
  ```bash
  test ! -f app/src/main/java/com/gang/piano/ui/AppViewModel.kt && echo OK
  grep -rn "AppViewModel" app/src/main --include=*.kt   # 无输出
  ```

## 4.16 提交 4

- 命令：`git add -A && git commit -m "refactor(ui): AppViewModel 按屏幕拆成 5 个 ViewModel"`

---

# 提交 5 · 测试与收尾回归

## 5.1 `ScoreRepositoryImplTest` 三级缓存 6 行决策表

- 文件：`src/test/java/com/gang/piano/data/ScoreRepositoryImplTest.kt`（新建）
- 做：6 行各一个用例 + `CacheMiss` / `Server` / `Parse` 三种失败
- 验证：`./gradlew :app:testDebugUnitTest --tests '*ScoreRepositoryImplTest*'`

## 5.2 `PracticeRepositoryImplTest`

- 文件：新建
- 做：Room 用 `Room.inMemoryDatabaseBuilder` + Turbine 断言 Flow 发射序列
- 验证：单测绿

## 5.3 `HttpClientTest` + mockwebserver

- 文件：`build.gradle.kts` 加 `testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")`；测试类新建
- 做：断言 4xx → `Server(code, body)`、断网 → `Network`
- 验证：单测绿

## 5.4 5 个 ViewModel 测试

- 文件：`src/test/java/com/gang/piano/ui/*ViewModelTest.kt`（新建）
- 做：`MainDispatcherRule` + Turbine；至少 `LibraryViewModelTest` 三态（加载中→就绪 / 失败→Failed / 未配置→NeedsConfig）
- 验证：单测绿

## 5.5 每个 `AppError` 子类都有对应 UiState

- 文件：ViewModel 测试
- 做：用 `when` 穷举 8 类，编译器帮忙
- 验证：单测绿

## 5.6 清 `PackImporter.check` LongMethod

- 文件：`data/PackImporter.kt`（113 行）
- 做：61 行的 `check` 拆成 `checkStructure` / `checkManifest` / `checkCatalog`
- 验证：`./gradlew :app:detektMain | grep LongMethod` 条数下降

## 5.7 重新生成 detekt baseline

- 命令：`./gradlew detektBaselineMain detektBaselineTest`
- 验证：条数从 305 **只减不增**

## 5.8 全量质量网

- 命令：
  ```bash
  ./gradlew ktlintCheck :app:detektMain :app:detektTest :app:testDebugUnitTest \
    :app:verifyPaparazziDebug :app:assembleDebug :app:domainCoverage --console=plain
  ```
- 验证：`BUILD SUCCESSFUL`；用例数 ≥ 260；domainCoverage LINE ≥ 99%

## 5.9 完成判据 10 条逐条核对

- 文件：无（验证步骤）
- 做：按 `PLAN-B2` 第六节逐条打勾；尤其
  - `grep -rn "HttpURLConnection\|SharedPreferences" app/src/main --include=*.kt` 无输出
  - `grep -rn "org\.json" app/src/main --include=*.kt` 只剩 `SoundFontSynth` + `ScoreWebView`
  - `grep -rn "EmptyLibrarySource" app/src` 无输出
  - `data/` 下没有 `catch` 以 `emptyList()` / `null` / `false` / `Unit` 收尾

## 5.10 提交 5

- 命令：`git add -A && git commit -m "test: 补 data 层与 ViewModel 测试"`
