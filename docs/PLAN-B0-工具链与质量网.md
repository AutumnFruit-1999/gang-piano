# B0 实施计划 · 工具链升级与质量网

工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`（分支 `refactor/production-grade`）
所有命令在 `android/` 目录下执行，除非另注。

## 目标版本矩阵（已查证，勿改）

| 项 | 从 | 到 |
|---|---|---|
| Gradle | 8.11.1 | **9.6.0**（AGP 9.5 的最低/默认版本） |
| AGP | 8.7.3 | **9.5.3**（当前稳定） |
| KGP | 2.0.21 | **2.4.21**（detekt 2.0.0-alpha.8 的编译基准） |
| KSP | 2.0.21-1.0.28 | 需匹配 KGP 2.4.21 |
| Compose BOM | 2024.12.01 | **2026.12.00**（Compose 1.13.1 / material3 1.5.0） |
| compileSdk / targetSdk | 35 / 35 | **36 / 36**（Android 16 稳定） |
| minSdk | 26 | 26（不变） |
| NDK | 27.2.12479018 | **28.2.13676358**（AGP 9.x 默认） |
| JDK target | 17 | 17（不变；运行时 JDK 21 已满足） |
| detekt | — | **2.0.0-alpha.8**（插件 id `dev.detekt`） |
| ktlint 插件 | — | **15.0.0**（`org.jlleitschuh.gradle.ktlint`） |
| Paparazzi | — | **2.0.0-alpha05.1**（需 Java 21+，已满足） |
| Oboe | — | **1.11.2**（1.11.0 有数据回调 SIGABRT 崩溃，勿用） |

> 辅助库（Timber / MockK / Turbine / Sentry / OkHttp / kotlinx.serialization / Room / DataStore / Navigation / Hilt / Coil3）在本批只**写进版本目录并让 Gradle 解析锁定**，B1 之前不做任何 API 接入。执行时用 `./gradlew :app:dependencies --configuration debugRuntimeClasspath` 确认每个 artifact 解析成功、版本写入 `libs.versions.toml`；若某库解析失败，记录原因并停在任务上，不要降版本绕过。

---

### 任务 1：确认 NDK 28.2 已安装
- 文件：`android/local.properties`（已从主工作区复制）
- 要做的：确认 SDK Manager 里存在 `28.2.13676358`。若无，用 `sdkmanager "ndk;28.2.13676358"` 安装。
- 验证：`ls $ANDROID_HOME/ndk/28.2.13676358` 有输出

### 任务 2：升级 Gradle Wrapper
- 文件：`android/gradle/wrapper/gradle-wrapper.properties`
- 要做的：`distributionUrl` 改为 `https\://services.gradle.org/distributions/gradle-9.6.0-bin.zip`
- 验证：`./gradlew --version` 输出 `Gradle 9.6.0`

### 任务 3：升级 AGP / KGP / KSP 版本号
- 文件：`android/build.gradle.kts`
- 要做的：三个插件版本分别改为 `com.android.application` 9.5.3、`org.jetbrains.kotlin.android` 2.4.21、`com.google.devtools.ksp` 与 KGP 2.4.21 匹配的版本
- 验证：`./gradlew help` 不报插件解析错误

### 任务 4：处理 AGP 9 的 built-in Kotlin 破坏性变更
- 文件：`android/app/build.gradle.kts`、`android/build.gradle.kts`、`android/gradle.properties`
- 要做的：AGP 9 的新 DSL 与 `org.jetbrains.kotlin.android` 插件不兼容。按 AGP 9 迁移要求改用 built-in Kotlin 或调整插件组合。**先跑一次 `./gradlew :app:assembleDebug` 看具体报错，按报错逐条修，不要凭猜测改 DSL。**
- 验证：`./gradlew :app:assembleDebug` 通过

### 任务 5：升级 SDK / NDK / Compose BOM
- 文件：`android/app/build.gradle.kts`
- 要做的：`compileSdk = 36`、`targetSdk = 36`、`ndkVersion = "28.2.13676358"`、`compose-bom:2026.12.00`
- 验证：`./gradlew :app:assembleDebug` 通过；`./gradlew :app:dependencies --configuration debugRuntimeClasspath | grep material3` 显示 `1.5.0`

### 任务 6：验证 JNI / CMake 在 NDK 28.2 下仍能构建
- 文件：`android/app/src/main/cpp/CMakeLists.txt`、`android/app/src/main/cpp/soundfont_synth_jni.c`
- 要做的：**不改代码**，只验证 NDK 27.2 → 28.2 后 `tsf.h` + JNI 仍能编译链接四个 ABI（`armeabi-v7a` / `arm64-v8a` / `x86` / `x86_64`）。
- 验证：`./gradlew :app:assembleDebug` 通过，且 `app/build/intermediates/merged_native_libs/**/libpiano_synth.so` 四个 ABI 都生成（CMake target 产物实际叫 `libpiano_synth.so`，不是 `libsoundfont_synth.so`）

### 任务 7：跑通现有单元测试，确认升级没弄坏什么
- 文件：无改动
- 要做的：升级后跑全量单测。
- 验证：`./gradlew :app:testDebugUnitTest` 全绿。若有失败，逐条修到全绿——**不允许用 `@Ignore` 或删测试来"变绿"**。

### 任务 8：建立版本目录 `gradle/libs.versions.toml`
- 文件：`android/gradle/libs.versions.toml`（新建）、`android/build.gradle.kts`、`android/app/build.gradle.kts`
- 要做的：把所有插件版本和依赖版本迁进目录，`app/build.gradle.kts` 改用 `libs.*` 引用。新增（仅声明，本批不接入 API）：Timber、MockK、Turbine、Sentry、OkHttp、kotlinx.serialization、Room、DataStore、Navigation Compose、Hilt、Coil3、Oboe 1.11.2。
- 验证：`./gradlew :app:assembleDebug` 仍通过；`./gradlew :app:dependencies --configuration debugRuntimeClasspath` 中上述 artifact 全部解析成功

### 任务 9：接入 detekt
- 文件：`android/build.gradle.kts`、`android/app/build.gradle.kts`、`android/config/detekt/detekt.yml`（新建）
- 要做的：应用 `dev.detekt` 2.0.0-alpha.8；生成默认配置 `./gradlew detektGenerateConfig` 后按项目裁剪。
- 验证：`./gradlew :app:detekt` 能跑。**首次必然有大量存量违规**——处理方式是生成 baseline（`./gradlew detektBaselineMain`）并在 `detekt.yml` 记录 baseline 路径，不是关规则。

### 任务 10：接入 ktlint
- 文件：`android/build.gradle.kts`、`android/.editorconfig`（新建）
- 要做的：应用 `org.jlleitschuh.gradle.ktlint` 15.0.0；`.editorconfig` 写 `ktlint_official` 风格。
- 验证：`./gradlew ktlintCheck` 能跑；对存量格式问题用 `./gradlew ktlintFormat` 一次性格式化后单独提交（提交信息 `chore: ktlint 首次格式化`）

### 任务 11：接入 Paparazzi 并跑通一张 smoke 截图
- 文件：`android/app/build.gradle.kts`、`android/app/src/test/java/com/gang/piano/screenshot/SmokeScreenshotTest.kt`（新建）
- 要做的：应用 `app.cash.paparazzi` 2.0.0-alpha05.1。若遇 Gradle 9 的 HTML 报告问题，加 `tasks.withType<Test>().configureEach { reports.html.required = false }`。smoke 测试只渲染一个 `Text("smoke")`，目的是证明 layoutlib + Compose 1.13.1 渲染链路通。
- 验证：`./gradlew :app:recordPaparazziDebug` 生成快照，`./gradlew :app:verifyPaparazziDebug` 通过

### 任务 12：接入 Timber 并替换裸 Log
- 文件：`android/app/src/main/java/com/gang/piano/**`（85 处 `android.util.Log`）、`PianoApplication.kt`（新建）
- 要做的：`Application` 初始化 `Timber.plant(DebugTree())`；85 处 `android.util.Log.i/d/e` 全部换成 `Timber.i/d/e`。**只换日志调用，不动任何业务逻辑。**（原估 12 处，实际 73 处短形式 + 12 处全限定写法）
- 验证：`grep -r "android.util.Log" app/src/main --include=*.kt` 无输出；`./gradlew :app:assembleDebug` 通过

### 任务 13：建立测试基础设施
- 文件：`android/app/src/test/java/com/gang/piano/testing/MainDispatcherRule.kt`（新建）
- 要做的：写 `MainDispatcherRule`（JUnit `TestWatcher`，`Dispatchers.setMain` / `resetMain`），供后续 ViewModel 测试使用。
- 验证：`./gradlew :app:testDebugUnitTest` 全绿

### 任务 14：建立 GitHub Actions CI
- 文件：`.github/workflows/android-ci.yml`（新建，注意在仓库根目录不是 `android/` 下）
- 要做的：job 依次执行 `ktlintCheck` → `detekt` → `testDebugUnitTest` → `verifyPaparazziDebug` → `assembleDebug`；`setup-java` 用 JDK 21，`setup-gradle` 缓存。
- 验证：`git push` 后 Actions 全部步骤绿

### 任务 15：收尾提交
- 文件：无
- 要做的：分三次提交——`chore: 工具链升级到 AGP 9.5.3 / Compose 1.13.1`、`chore: 接入 detekt + ktlint + Paparazzi + Timber`、`ci: 建立 GitHub Actions`。**不要把三个混成一个提交**——工具链升级和 lint 接入要能独立回滚。
- 验证：`git log --oneline -3` 显示三条独立提交；`git status` 干净

---

## 完成判据（B0 全部通过才算完）

1. `./gradlew :app:assembleDebug` 通过
2. `./gradlew :app:testDebugUnitTest` 全绿（且测试数量不少于升级前的 14 个测试类 / 85 个用例）
3. `./gradlew :app:detekt` 通过（可带 baseline）
4. `./gradlew ktlintCheck` 通过
5. `./gradlew :app:verifyPaparazziDebug` 通过
6. GitHub Actions 全绿
7. JNI 四个 ABI 的 `.so` 都生成

## 明确不做（YAGNI）

- 不接 Hilt / Navigation / Coil3 / Sentry 的实际代码——B2 / B5 / B7 各自接入
- 不改任何业务逻辑、不动 UI
- 不动 Server / Web

---

## 收尾状态（2026-12-14）

7 个提交在 `refactor/production-grade`，**未推送**（用户决定 CI 验证推迟到 B3 开工）。
72 个文件，+4502 −2177。

### 完成判据核对

| # | 判据 | 结果 |
|---|---|---|
| 1 | assembleDebug | 通过 |
| 2 | 单测全绿且不少于升级前 | 16 类 87 用例（升级前 14 类 85） |
| 3 | detekt | 通过，baseline 305 条 |
| 4 | ktlintCheck | 通过 |
| 5 | verifyPaparazziDebug | 通过 |
| 6 | GitHub Actions 全绿 | **未验证**，本地按相同顺序演练通过 |
| 7 | JNI 四 ABI | `libpiano_synth.so` 四个 ABI 齐全 |

### 遗留项（B1+ 处理）

- **CI 未在 GitHub 真实环境跑过。** runner 是空机器，NDK 28.2 / CMake 3.22.1 /
  Paparazzi layoutlib 都要它自己下载，这块没验证过。B3 开工时先推一次。
- 6 条编译警告：5 处 `Slider` 旧重载在 Compose 1.13 已废弃，
  1 处 `LibraryScreen.kt` 的 `when` 穷举后 `else` 冗余。留到 B4/B5 改 UI 时清。
- 1 条测试警告：`UserScoreImporterTest.kt` 冗余类型转换。
- detekt baseline 里 2 条 `LongMethod`（`PackImporter.check` 61 行、
  `MidiToMusicXml.writeStaff` 65 行）是 ktlint 折行撑过阈值所致，
  分别在 B2 / B1 重写这两个文件时清掉。
- `docs/` 被 `.gitignore` 忽略（`内部文档（不提交到远程仓库）`），
  设计文档与本计划都不在版本控制里。
