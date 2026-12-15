# PLAN-B8：全量回归 + 收尾

分支：`refactor/production-grade`（接 B7）
工作区：`/Users/user/Documents/Agent/WorkBuddy/gang-refactor`
所有命令在 `android/` 目录下执行，除非另注。

> 本批**不改任何功能**。它的唯一职责是：证明 B0～B7 这 8 个批次加起来是对的，把遗留项清干净，然后推出去。**如果回归中发现功能问题，回到对应批次修，不在 B8 里塞新改动。**

---

## 一、进来时应该是什么样

| 批次 | 结束时状态 |
|---|---|
| B0 | 工具链 AGP 9.5.3 / Gradle 9.6.0 / Compose 1.13.1；ktlint + detekt + Paparazzi + Timber + CI；7 个提交 |
| B1 | domain 层零兜底 + `Outcome` 化；覆盖率 LINE 99.6% / CLASS 100%；16 个提交 |
| B2 | 5 个 Repository + Hilt + OkHttp + DataStore；`AppViewModel` 拆成 5 个；`EmptyLibrarySource` 删除 |
| B3 | Oboe + FluidSynth + 采样点调度；时钟反转；变速 0.25–1.5x；4 处静默降级删除；CI 已在 GitHub 验证 |
| B4 | Token 拆 6 文件 + 网易云配色；14 个基础组件；274 处文案进 `strings.xml`；168 张 Paparazzi 快照 |
| B5 | Navigation Compose + 深链；侧边抽屉；收藏红心；拼音搜索；筛选持久化；Coil 3；沉浸式详情页 |
| B6 | `PlaybackController` 接入；`FallingNotes` 每帧零分配；AB 循环手柄；练习进度条；控制条拆分；竖屏适配 |
| B7 | 统一错误页；离线提示条；未配服务器引导；设置页重做；迷你播放条 + 全屏播放页；Sentry |

**已知的、进来时应该还在的遗留项**（B8 负责清）：

| # | 遗留项 | 来源 |
|---|---|---|
| 1 | 旧 `piano-settings` SharedPreferences 文件还在 | B2 迁移时故意保留 |
| 2 | detekt baseline 305 条（应已逐批下降） | B0 |
| 3 | `docs/` 被 `.gitignore` 忽略 | B0 |
| 4 | B1 遗留：`MidiParser.readMetaEvent` 拍号越界静默忽略 | B1 记录的待决策项 |
| 5 | B1 遗留：`MidiToMusicXml` 的 `else -> error(...)` 分支不可达（防御性） | B1 |
| 6 | B3 遗留：真机验证覆盖的设备型号记录 | B3 |
| 7 | 各批的"开工前需要你确认的决策"如果当时没定，会留下临时实现 | B2～B7 |
| 8 | **服务器 `difficulty` 无校验**：`server/app/main.py:1523` 的 `"difficulty": s.difficulty or "beginner"` 把空值/非法值静默降级成 `beginner` | B5 的 F16：Android 侧已经改成 `Difficulty.ofKey` 认不出就抛，但服务器先把它改合法了，客户端永远看不到非法值。**这是 Server 批次（W1）的问题，本轮只记录不动** |
| 9 | **B0 计划里的版本矩阵已过期**：`compileSdk` 写 36（实际 `37` + `compileSdkMinor = 2`）、KGP 写 2.4.21（实际 `2.3.21`）、KSP 写"匹配 2.4.21"（实际 `2.3.15`） | B0 文档 vs 实际。**B8 回归一律以 `gradle/libs.versions.toml` 的实际值为准**，不要拿 `PLAN-B0` 当基线判"版本被改了" |
| 10 | 若 B3 的 F1 选了 B（放弃 SHA-256），音色库只做 size + RIFF 头校验 | B3 决策项 |

**版本基线的唯一依据**（实测 `gradle/libs.versions.toml`）：`agp 9.5.3` / `kotlin 2.3.21` / `ksp 2.3.15` / `hilt 2.61` / `coil3 3.7.0` / `oboe 1.11.2` / `sentry 8.68.0` / `androidxNavigation 2.10.2`；`app/build.gradle.kts` 是 `compileSdk = 37` + `compileSdkMinor = 2`。

---

## 二、任务清单

| 任务 | 内容 |
|---|---|
| 1 | 功能回归：8 个批次的行为逐条核对 |
| 2 | 零兜底终检：全仓 grep 违规模式 |
| 3 | 性能回归：帧率、内存、启动时间、包体积 |
| 4 | detekt baseline 清零 |
| 5 | 覆盖率：domain / data / ui 三层 |
| 6 | 编译警告与测试警告清零 |
| 7 | 清理：旧 SharedPreferences、临时实现、废弃代码 |
| 8 | 真机回归：两台设备 × 完整用户旅程 |
| 9 | CI 全绿验证 + 推送 |
| 10 | 文档：README、架构说明、迁移记录 |
| 11 | PR / 合并策略 |

---

## 三、任务详解

### 任务 1：功能回归

**方法**：按用户旅程走一遍，每条都要有客观判据（不是"看起来正常"）。

#### 1.1 首次启动 → 未配服务器

| 步骤 | 期望 |
|---|---|
| 全新安装启动 | 显示 `ServerSetupGuide`（"还没有配置服务器地址" + 去设置），**不显示"曲库为空"** |
| 点"去设置" | 进设置页 |
| 填服务器地址 | 地址保存；1 秒防抖后重新加载 |
| 返回曲库页 | 曲库加载成功；离线提示条消失 |

#### 1.2 曲库浏览

| 步骤 | 期望 |
|---|---|
| 网格/列表切换 | 视图模式持久化（杀进程重进仍是上次的） |
| 侧边抽屉（窄屏点汉堡） | 四个入口 + 难度 + 标签都可用 |
| 勾"中级" | 列表过滤；**返回后筛选保持** |
| 排序选"最近练习" | 排序生效；返回后保持 |
| 搜索 `xxx` | 搜到"小星星"（拼音首字母）；命中片段高亮 |
| 搜索 `小星星 莫扎特` | AND 语义，无结果时显示空态 |
| 点红心 | 收藏状态翻转；侧栏"我的收藏"计数 +1；**杀进程后仍是收藏** |
| 长按导入曲 | 弹删除确认；确认后曲目 + 收藏 + 练习记录一起删 |
| 下拉刷新 | 重新拉取目录 |

#### 1.3 详情页

| 步骤 | 期望 |
|---|---|
| 点卡片 | 进详情页；沉浸式封面 + 渐变遮罩 |
| 试听示范 | 播放；**没有示范音频的曲目该选项置灰 + 标注** |
| 试听中点"开始练习" | 试听停止；进跟练页 |
| 改预设（音源/手/速度） | 保存；**不改变"最近练习时间"** |
| 深链 `gangpiano://score/<id>` | 直接进详情页 |
| 进程被杀后重进 | 回到上次页面 |

#### 1.4 跟练页

| 步骤 | 期望 |
|---|---|
| 播放 | 音画同步；节拍器准 |
| 变速 0.25x / 1.5x | 播放正常；节拍器仍准 |
| 切音源（示范 → 合成 → SF2 → 伴奏） | 位置保持；**失败时错误面板 + 重试，不静默降级** |
| AB 循环拖手柄 | 循环生效；**A ≥ B 时手柄弹回 + 提示** |
| 拖进度条 | seek 生效 |
| 指法/踏板开关 | 立即生效；跨页保持 |
| 切到五线谱页 | **播放不中断**（B6 的决策） |
| 进后台 | 自动暂停；回前台保持暂停 |
| 播完 | 完成浮层；"再练一遍"正常 |
| 竖屏 | 完整跟练一首，界面不挤 |
| 2000 音符的曲子 | 无掉帧（jank < 2%） |

#### 1.5 五线谱页

| 步骤 | 期望 |
|---|---|
| OSMD 渲染 | 谱面正常；当前小节高亮 |
| 缩放滑块 | 0.5–2.0x 生效 |
| 双页 / 明暗 | 切换生效 |
| 控制条 | 主控条 4 个控件；更多面板打开 |
| 12 个控件 | **不需要横向滚动** |

#### 1.6 设置页

| 步骤 | 期望 |
|---|---|
| 6 个分组 | 曲库 / 播放 / 显示 / 服务器 / 音色 / 缓存 / 关于 |
| 连接测试 | 成功显示延迟 + 曲目数；失败显示结构化错误 |
| 音色切换 | 下载中显示进度；**失败显示错误 + 重试，不自动回退** |
| 缓存管理 | 显示各类缓存大小；清理带确认 |
| 关于页 | 版本号来自 `BuildConfig`；**含 Salamander CC-BY 3.0 署名** |

#### 1.7 迷你播放条 / 全屏播放页

| 步骤 | 期望 |
|---|---|
| 曲库页播放中 | 底部播放条显示；播放/暂停可用 |
| 上滑 | 展开全屏播放页 |
| 进跟练页 | 播放条隐藏 |
| 退出跟练页 | 播放条恢复 |

#### 1.8 离线

| 步骤 | 期望 |
|---|---|
| 断网进曲库页 | 顶部离线提示条；已缓存曲目可打开 |
| 点未缓存曲目 | `GangErrorPane(CacheMiss)` + 重试 |
| 恢复网络点重试 | 加载成功；提示条消失 |

#### 1.9 导入

| 步骤 | 期望 |
|---|---|
| 导入 MusicXML | 成功提示；曲目出现在"我的导入" |
| 导入 MIDI | 成功；**有重叠音符时明示丢弃数量** |
| 导入越界 MIDI（音高/BPM/拍号） | 明确报错，**不导入** |
| 导入损坏文件 | 明确报错（不是"导入失败"这种笼统文案） |
| 导入非支持扩展名 | 明确报错 |

#### 1.10 错误场景

| 场景 | 期望 |
|---|---|
| 服务器返回 500 | `GangErrorPane(Server(500))` + 重试 |
| 音频被占用 | `GangErrorPane(AudioUnavailable)` + 重试，**不降级** |
| SF2 校验失败 | `GangErrorPane(SoundFontUnavailable)` + 重新下载 |
| 存储空间不足 | `GangErrorPane(StorageInsufficient)` + 清理缓存 |

---

### 任务 2：零兜底终检

全仓 grep，每条都要有明确结论（有输出就逐条说明是"违规"还是"合法例外"）：

```bash
# 1. 静默吞异常
grep -rn "catch (_:" app/src/main --include=*.kt
grep -rn "runCatching" app/src/main --include=*.kt
grep -rn "getOrNull()\|getOrDefault(\|getOrElse {" app/src/main --include=*.kt

# 2. 静默钳制
grep -rn "coerceIn\|coerceAtLeast\|coerceAtMost" app/src/main --include=*.kt

# 3. 魔法字符串状态
grep -rnE '"(loading|ok|error|success|failed)"' app/src/main --include=*.kt

# 4. 强制非空
grep -rn '!!' app/src/main --include=*.kt

# 5. 默认值兜底
grep -rn "?: *emptyList()\|?: *null\|?: *false\|?: *0\b" app/src/main --include=*.kt

# 6. 死代码
grep -rn "TODO\|FIXME\|XXX\|HACK" app/src --include=*.kt
```

**合法例外清单**（必须逐条写清为什么；审查 F8 把这张表从 5 条补到 12 条）。

实测 `coerceIn` / `coerceAtLeast` / `coerceAtMost` 现在共 **40 处**。B3 删掉 `PlaybackEngine`（10 处）/ 重写 `PianoSynth`（2 处）/ 重写 `SoundFontSynth`（2 处），B5/B6 改掉 `ScoreDetailScreen` 的速度预设和 `ScoreScreen` 的缩放按钮，**B2～B7 之后仍会存活的是下面这 12 条**。终检时 grep 出来的每一条都要在这张表里找到对应行，找不到就是违规。

| # | 位置 | 写法 | 为什么不是兜底 | 负责批次 |
|---|---|---|---|---|
| 1 | `domain/midi/MidiToMusicXml.kt:144` | `start` 量化 `.coerceAtLeast(0)` | ⚠️ **不是合法例外，是待修项**——见下面 F10 | B8 定方案 |
| 2 | `domain/midi/MidiToMusicXml.kt:149` | `dur` 量化 `.coerceAtLeast(1)` | ⚠️ **不是合法例外，是待修项**——1 tick 的音在 480 ppq 下量化成 0，被抬成 1，**这是真实的数值改写** | B8 定方案 |
| 3 | `domain/midi/SmfReader.kt:73` | `position = target.coerceIn(0, data.size)` | 轨道收尾的定位语义：`seekTo(size)` 表示"读到末尾"，不是越界 | B1 已有 |
| 4 | `domain/HandSplitter.kt:74` | `it.dur.coerceAtLeast(1)` | 除零保护——后面要拿 `dur` 当分母 | B1 已有 |
| 5 | `domain/HandSplitter.kt:75` | `span.coerceAtLeast(1)` | 同上，`span` 是分母 | B1 已有 |
| 6 | `domain/HandSplitter.kt:76` | `sounding` 累加的 `coerceAtLeast(1)` | 同上 | B1 已有 |
| 7 | `domain/HandSplitter.kt:83` | `counts[p.coerceIn(0, 127)]` | 128 长数组的下标保护；`pitches` 来自已校验的 `NoteEvent` | B1 已有 |
| 8 | `domain/PianoLayout.kt:38` | `originX.coerceAtLeast(0f)` | 键宽封顶时的居中偏移，版式定义 | B1 已有 |
| 9 | `data/UserScoreImporter.kt:117` | `bpm.roundToInt().coerceAtLeast(1)` | BPM 下限 1；`roundToInt()` 可能把 0.4 舍成 0，0 BPM 无意义 | B2 复核 |
| 10 | `data/UpdateHttpClient.kt:93` | 进度 `(done*100/total).coerceIn(0, 100)` | 整数除法 + 服务端 `Content-Length` 不准时可能超过 100 | B2 复核（换 OkHttp 后） |
| 11 | `data/UpdateHttpClient.kt:143` | 同上 | 同上 | B2 复核 |
| 12 | `ui/Format.kt:11` | `(ms / 100).coerceAtLeast(0)` | 负时间（seek 到 0 之前的校准偏移）格式化时不显示 `-0:01` | B6 复核 |

**其他模式的例外**（这几类数量少，逐条核对即可）：

| 模式 | 允许的位置 | 理由 |
|---|---|---|
| `PianoLayout.blackLeft` 的 `?: return -blackWidth` | 起始音本身是黑键 | 有意的版式决定，有专门回归测试（B1 已注释） |
| `catch (e: Exception)` | 只允许出现在 `SentryTree`（B7）和最外层 `MainActivity` | 崩溃上报和兜底 UI 的最后一道 |
| `!!` | 只允许出现在有 `require`/`check` 前置断言的位置 | 断言之后非空是已知事实 |

**任何不在上表里的匹配都是违规**，要么修，要么写进遗留项并说明。

#### F10：`MidiToMusicXml` 的两条钳制是待修项，不是例外

原计划把第 1 条写成「量化后可能为负，取 0 是算法定义不是兜底」——**这个理由是错的**（审查 F10）。实测：

```kotlin
// MidiToMusicXml.kt:141-144
start = (note.startTick.toDouble() * DIVISIONS / song.ppq).roundToInt().coerceAtLeast(0),
```

- `firstViolation` 已经拒绝 `ppq <= 0`，所以除法不会翻符号；
- `startTick` 来自 `MidiParser` 的 VLQ 累加，**恒 ≥ 0**；
- 所以量化结果**不可能为负**。这个 `coerceAtLeast(0)` 实际挡的是「手工构造的 `MidiSong` 传了负 `startTick`」——而 `validate` **并不检查 `startTick`**。

**这是对未校验输入的静默钳制，属于兜底。** B8 必须二选一（见第七节决策表）：

- **A（推荐）**：在 `firstViolation` 加 `startTick < 0` / `durationTick < 0` 的校验，越界报错拒绝——和 B1 已定的「音高 / BPM / 拍号越界报错拒绝」一致。改完 `coerceAtLeast(0)` 就成了死代码，删掉。
- **B**：删掉 `coerceAtLeast(0)`，让负值原样传下去。**但那样会产生负的 `<duration>` / 负的起始位置，MusicXML 解析器会写出畸形文件**——所以 B 实际上不可行，除非同时加校验。

第 2 条（`dur` 的 `coerceAtLeast(1)`）**同样是数值改写**：1 tick 的音在 480 ppq 下量化成 0，被抬成 1。选 A 的话一并处理——`durationTick <= 0` 在 `firstViolation` 里报错拒绝，`coerceAtLeast(1)` 也能删。

---

### 任务 3：性能回归

| 指标 | 判据 | 怎么测 |
|---|---|---|
| 冷启动 | ≤ B0 基线的 110% | `adb shell am start -W` 10 次取中位数 |
| 曲库页滚动 | jank < 2% | `adb shell dumpsys gfxinfo <pkg> framestats` |
| 跟练页帧率 | jank < 2%，P99 帧耗时 < 8ms | 同上 |
| 内存 | 连续跟练 10 分钟无增长 | `adb shell dumpsys meminfo <pkg>` 前后对比 |
| APK 体积 | ≤ B0 基线的 150% | `ls -la app/build/outputs/apk/debug/` |
| `FallingNotes` 每帧分配 | ≤ 常数 | B6 的 instrumented test |
| 音频回调分配 | 0 | B3 的零分配测试 |

**B0 基线没测过的指标**（冷启动、jank、内存、APK 体积）：B8 第一次测，测完记进文档作为**后续的基线**。没有历史对比时，判据改成绝对值（冷启动 < 1.5s、APK < 30MB）。

---

### 任务 4：detekt baseline 清零

**目标：baseline 条数归零，删掉 baseline 文件。**

```bash
# 看当前还剩什么
./gradlew :app:detektMain :app:detektTest --console=plain 2>&1 | grep "^e:"
```

- 逐条修，**不许把新违规塞进 baseline**。
- 常见残留（按 B0 记录的 23 条 LongMethod）：
  - `PackImporter.check`（B2 应已清）
  - `MidiToMusicXml.writeStaff`（B1 已重写）
  - B4/B5/B6 拆出来的 Composable 如果还有超长的，继续拆
- 清零后：`app/build.gradle.kts` 删掉 `baseline = file(...)`，`config/detekt/baseline.xml` 删除。
- **这一步可能比预期久**。如果清零成本过高（某条违规需要大改结构），允许留 ≤ 10 条并逐条写进文档说明为什么留着——但不能留新增的。

---

### 任务 5：覆盖率

| 层 | 目标 | 怎么测 |
|---|---|---|
| domain | LINE ≥ 99%，CLASS 100% | `:app:domainCoverage`（B1 已建） |
| data | LINE ≥ 85% | 新建 `dataCoverage` 任务（照 `domainCoverage` 抄，改 include 路径） |
| ui | 关键路径 100% 覆盖 | Compose UI 测试 + Paparazzi；不强求行覆盖 |

- **`domainCoverage` 的 4 行不可达**（`Outcome.onSuccess` / `onFailure` 的 inline 产物）是已知局限，不追。
- **`MidiParser.readMetaEvent` 的 2 行**（拍号越界静默忽略）是 B1 记录的待决策项。如果 B8 时还没改，**在报告里明确写出这 2 行是故意留白的**，不要写测试把现状冻结住。
- data / ui 层的覆盖率任务要加进 CI（**只出报告，不卡门禁**，理由同 domain）。

---

### 任务 6：警告清零

```bash
./gradlew :app:assembleDebug --console=plain 2>&1 | grep "^w:"
./gradlew :app:testDebugUnitTest --console=plain 2>&1 | grep "^w:"
```

- 编译警告 **0 条**（B0 遗留的 5 处废弃 `Slider` + 1 处冗余 `else` 应已在 B4 清掉）。
- 测试警告 **0 条**（B0 遗留的 `UserScoreImporterTest.kt` 冗余转换）。
- 剩余警告逐条判断：能修就修，不能修写进文档。

---

### 任务 7：清理

| 项 | 做什么 |
|---|---|
| 旧 `piano-settings` SharedPreferences | **删除**（B2 迁移已验证一个版本）。同时删掉迁移代码里的读取分支——只留 DataStore |
| `data/` 下的死代码 | `./gradlew :app:detektMain` 的 `UnusedPrivate*` 规则 + 手工 grep |
| 临时实现 | 各批"开工前需要你确认的决策"如果当时用了临时方案，这里换成正式方案 |
| `docs/` 的 `.gitignore` | **决策**：设计文档和计划要不要进版本控制。建议**进**——团队协作需要；`.gitignore` 里的 `内部文档（不提交到远程仓库）` 是 B0 的临时决定 |
| `README.md` | 重写（见任务 10） |
| `local.properties` | 确认在 `.gitignore` 里；Sentry DSN 的注入方式写进 README |

---

### 任务 8：真机回归

**两台不同厂商的设备**（音频行为跟 ROM 强相关，一台不够）。

**设备 A**（主力，Android 12+）：跑完整的 1.1～1.10 全部旅程。
**设备 B**（不同厂商，Android 8～10，验证 minSdk 26）：跑 1.1 / 1.2 / 1.4 / 1.6 / 1.10。

**每台设备记录**：
- 型号 / 系统版本 / 采样率 / 缓冲区大小
- 音频延迟实测（`adb shell dumpsys media.audio_flinger`）
- 发现的问题（逐条进遗留项或回到对应批次修）

**特别验证**（B3 的高风险项）：
- 连续播放 30 分钟无爆音、无内存增长
- 拔耳机 / 来电 / 切后台打断后的恢复
- Oboe 在两台设备上都能打开流

---

### 任务 9：CI 验证 + 推送

```bash
git push origin refactor/production-grade
```

- GitHub Actions 全绿（`ktlintCheck` → `detektMain` → `detektTest` → `testDebugUnitTest` → `domainCoverage` → `dataCoverage` → `verifyPaparazziDebug` → `assembleDebug`）。
- **Paparazzi 快照数量核对**：确认 CI 用的快照和本地一致（快照文件要进 git）。
- 如果 CI 挂了：按报错修，**不要用 `continue-on-error` 绕过**。

---

### 任务 10：文档

| 文档 | 内容 |
|---|---|
| `README.md` | 项目简介、构建步骤、依赖版本、目录结构、如何跑测试/覆盖率/截图、DSN 配置方式 |
| `docs/ARCHITECTURE.md` | 四层架构图、每层职责、依赖方向、为什么这么分 |
| `docs/ZERO-FALLBACK.md` | 零兜底原则的具体语义、合法例外清单、终检 grep 命令 |
| `docs/MIGRATION-B0-B8.md` | 8 个批次各自改了什么、为什么、已知遗留 |
| `docs/TESTING.md` | 三层测试策略、覆盖率目标、音频专项测试怎么跑 |
| `docs/RELEASE.md` | 签名、混淆、Sentry、发布检查清单 |

**`docs/ZERO-FALLBACK.md` 最重要**：它是这个重构的核心约束，写清楚之后后来者才知道哪些"看起来像 bug 的报错"是有意的。

---

### 任务 11：PR / 合并策略

- **B0～B8 一共约 60+ 个提交**，在一个 PR 里会难以 review。
- 建议按批次开 **8 个 PR**（B0 → B8 依次合并），每个 PR 的描述包含：
  - 这个批次解决什么问题
  - 关键决策与理由
  - 验证方式与结果
  - 遗留项
- **如果 B3（音频）验证不充分，单独延后合并**，不阻塞 B4～B7。

---

## 四、完成判据

### 必须全部满足

1. `./gradlew :app:assembleDebug` 通过，**编译警告 0 条**
2. `./gradlew :app:testDebugUnitTest` 全绿，**测试警告 0 条**
3. `./gradlew ktlintCheck` 通过
4. `./gradlew :app:detektMain :app:detektTest` 通过，**baseline 条数 = 0**（或 ≤ 10 且逐条说明）
5. `./gradlew :app:verifyPaparazziDebug` 通过
6. `:app:domainCoverage` LINE ≥ 99% / CLASS 100%
7. **GitHub Actions 全绿**
8. 零兜底终检的 6 条 grep 全部有明确结论；**12 条 `coerce` 例外逐条核对**（第 1、2 条按 F10 决策处理）
9. 功能回归 1.1～1.10 全部通过
10. 性能回归全部达标（或记录为新基线）
11. 两台真机回归通过
12. 旧 SharedPreferences 已删除，迁移代码已清理
13. 6 份文档写完

### 可以带遗留项合并（但必须写进文档）

| 遗留 | 条件 |
|---|---|
| `MidiParser` 拍号越界静默忽略 | 你决定不改 |
| domain 的 4 行 inline 不可达 | 已知局限 |
| detekt baseline ≤ 10 条 | 逐条说明 |
| `docs/` 是否进版本控制 | 你决定 |
| 冷启动/内存/APK 体积无历史基线 | B8 首次测量，记为新基线 |

---

## 五、明确不做

- **不改任何功能**——回归中发现的问题回到对应批次修
- 不做多语言
- 不做播放队列 / 智能推荐
- 不动 Server / Web（那是下一阶段）
- 不做性能优化的大改（只修回归）
- 不升级依赖版本（除非有安全问题）

---

## 六、风险与回滚

| 风险 | 缓解 |
|---|---|
| 回归发现 B3 的音频问题 | 单独回滚 B3 的提交（6 个可独立回滚），B4～B7 的 UI 改动不受影响 |
| detekt baseline 清零成本超预期 | 允许留 ≤ 10 条并逐条说明 |
| 真机回归发现 ROM 兼容问题 | 记录设备型号；必要时在 B3 加 ROM 特定处理 |
| CI 在真实环境挂了 | 按报错修，不绕过 |
| 60+ 提交的 PR 难以 review | 按批次开 8 个 PR |

**回滚粒度**：整个 `refactor/production-grade` 分支可以整体回滚到 `5e8003e`（B0 之前的 main）。每个批次的提交也可以独立回滚。

---

## 七、开工前需要你确认的决策

| 决策 | 选项 | 建议 |
|---|---|---|
| PR 策略 | 一个大 PR / 按批次 8 个 PR | **按批次 8 个** |
| `docs/` 是否进版本控制 | 进 / 继续忽略 | **进**——团队协作需要，`.gitignore` 那条是 B0 的临时决定 |
| detekt baseline | 强制清零 / 允许留 ≤ 10 条 | **允许留 ≤ 10 条**，逐条说明；不为清零而大改结构 |
| 旧 SharedPreferences | 删 / 保留 | **删**——B2 迁移已验证一个版本 |
| `MidiParser` 拍号越界 | 改成报错拒绝 / 保持现状并写进遗留 | **你定**——这是 B1 以来一直挂着的决策 |
| 冷启动/内存/体积的基线 | B8 首次测量记为基线 / 补测 B0 版本对比 | **补测 B0 版本**——checkout `5e8003e` 测一次，才有对比意义 |
| **`MidiToMusicXml` 的 `start`/`dur` 量化钳制**（审查 F10） | A 在 `firstViolation` 加 `startTick`/`durationTick` 校验，越界报错 / B 删掉 `coerceAtLeast(0)` | **A**——和 B1 已定的「越界报错拒绝」一致；B 会让负值传下去写出畸形 MusicXML，实际不可行 |
