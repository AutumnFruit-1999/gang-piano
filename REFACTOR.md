# 琴房重构与验收记录

基于 `548715b` 和 `docs/review-2026-12-18/代码质量与功能审查.md`。
视觉基准：`ui-prototypes/app.html?theme=paper`。

## 可直接查看的结果

- 安装包：[output/gang-piano-qinfang-debug.apk](output/gang-piano-qinfang-debug.apk)，Debug 签名，四种 ABI。
- 原生界面：[output/quiet-room/index.html](output/quiet-room/index.html)，14 张 Compose 手机/平板截图与 2 张实际谱面内容截图。
- 构建、检查、测试日志：[output/verification/](output/verification/)。
- 谱面渲染报告：[output/viewer/report.json](output/viewer/report.json)。
- Paparazzi 报告：[android/app/build/reports/paparazzi/debug/index.html](android/app/build/reports/paparazzi/debug/index.html)。

`output/` 是本地交付产物，已忽略 Git，GitHub 查看者请运行相应构建任务生成；原生截图基线保存在 `android/app/src/test/snapshots/images/`。

## 审查问题对照

| 审查项 | 本次实现与证据 |
| --- | --- |
| UI | 暖纸色主题、衬线标题、山月封面；曲库/收藏/离线曲谱/详情/播放器/分组设置；手机底部导航、平板侧栏，练习和阅谱隐藏主导航；常驻分手、音源、节拍器、循环入口。Compose 截图与基线校验通过。 |
| 1 音源与试听 | 实际 ExoPlayer 录音播放器接通示范/伴奏；SYNTH/SF2/OFF 选择作用于原生输出；详情试听共享控制器并使用预览模式；SF2 未加载时明确失败。录音端口回归测试通过。 |
| 2 事件时序 | Kotlin 提交绝对目标帧，C++ 分段渲染；停止时用 generation 废弃旧事件；修复同音高重触发被旧 NoteOff 截断、恢复长音；JNI 批量缓冲区检查。四架构 CMake 编译与调度测试通过。 |
| 3 节拍器/校准 | 原生 Click 实际混音，按速度图生成节拍点，连接设备/音轨偏移。支持系统焦点中断与拔耳机暂停。实际设备延迟仍待实测。 |
| 4 练习记录 | 导航前加载 Room 状态；恢复位置/速度/音源；退出、后台、暂停保存，序列化写入；以单次会话基数累加时长；阅谱也保存完整参数。恢复与同曲重入回归通过。 |
| 5 小节映射 | 根据 OSMD 源小节和 VexFlow stave 几何定位，不再按行长猜测系统；实际逐小节检查全部高亮矩形。 |
| 6 分手/双页 | 分手转换实际渲染内容，双页使用真实页布局；手机/平板宽度验证无横向溢出。 |
| 7 按需加载 | 曲库加载跳过未缓存的在线谱面；打开曲目才下载并在 IO 解析。MockWebServer 验证 load 只有目录请求。 |
| 8 缓存 | 按服务器隔离目录；资源/元数据变化失效缓存；在线资源固定到目录版本，避免发布切换时混读；清缓存保留导入库、练习记录、音色。 |
| 9 音频下载 | 从目录解析真实音轨端点，保存到在线源缓存，清除错误的未版本化二次缓存回退；不再用未发布的实时合成端点作为示范音轨。 |
| 10 草稿与发布 | 草稿不进 catalog/包；发布前校验存在的有效乐谱；发布曲目后仍需打包才能对 App 可见。 |
| 11 元数据更新 | 元数据比较影响 changedScores、scoreVersions 与单曲包；已有回归覆盖只改作曲者。 |
| 12 回滚 | 从旧快照生成版本号递增的全量发布，目录、资源、manifest、health 同步恢复；旧的无快照记录拒绝直接回滚。 |
| 13 发布失败 | 公开 manifest 根据 DB active release 返回，DB 提交失败不会公开新版本；已注入失败验证。 |
| 14 备份恢复 | 校验、同盘 staging、数据库备份、目录整体交换；异常时恢复已交换目录和 DB；删除多余文件并迁移发布路径；不导出/恢复有效登录会话。Windows 实际运行、坏备份与交换失败回归通过。 |
| 15 乐谱语义 | Android 和后台预览支持多 part、多声部、最长小节边界、backup/forward、divisions/速度变化和跨小节延音；后台 MIDI 使用 mido 积分时长。共享 polyphonic-ties 夹具验证。反复/房子/D.C./D.S./Coda 明确拒绝并提示展开。 |
| 16 循环 | 单小节允许 A=B，曲尾先处理循环再结束；回归覆盖曲尾循环。 |
| 17 认证 | SQLite 会话供多 worker 共享；普通 API/音频相同优先级与 TTL；移除 URL token；Web 使用 HttpOnly Cookie，刷新向服务器恢复身份，401 清除登录态并跳转。 |
| 18 输入/编辑 | 非空 DB 字段显式 null 返回 422；表单可清空可空文本/标签；音频上传后重新查询单曲资料。 |

## 实际完成的检查

```powershell
# Android，JDK 21 + Android SDK/NDK/CMake + FluidSynth 官方预编译依赖
.\gradlew.bat :app:recordPaparazziDebug :app:assembleDebug
.\gradlew.bat :app:ktlintCheck :app:detektMain :app:detektTest :app:verifyPaparazziDebug :app:assembleDebug
# Python（在 server/，ffmpeg 已加入 PATH）
python -m pytest -q --tb=short
python -m ruff check app tests
# Web（在 web/）
vitest run
vue-tsc --noEmit
eslint src
vite build
# WebView 实际浏览器验证
node tools/verify-viewer.cjs
```

- Android：480 项测试，0 失败；Paparazzi 基线记录与校验通过；四架构原生构建、APK、ktlint、detektMain/Test 任务通过。
- detekt 在类型分析时仍报告 2 条 compiler error 提示，影响其分析精度；Kotlin 主代码和测试实际编译成功。这一工具链兼容性提示保留在日志中，不能据此宣称静态分析覆盖完全。
- Python：66 项测试通过；Ruff 通过。有一条 FastAPI/Starlette 测试客户端依赖弃用提示。
- Web：27 项测试通过；类型、ESLint 和生产构建通过。
- OSMD：2 首实际谱面 × 2 个宽度，逐小节高亮、分手切换、双页、缩放检查通过，无脚本错误或横向溢出。

## 仍需生产验收与后续工程

- 无连接 Android 设备。本次截图来自真实 Compose 渲染和 Chromium 内的 OSMD，不代表真机测试。耳机/蓝牙、音频实际延迟、长时间播放、系统焦点和低内存恢复仍需真机验收；APK 是 Debug 包。
- 反复展开、自由速度 rubato 与真实录音逐拍对齐不在本次支持范围；录音播放速度和起始偏移接通，但不承诺逐音采样同步。
- 本次备份实现保证可捕获异常时恢复，不等同断电/进程崩溃下的事务恢复；还需要独立备份轮换、灾难恢复演练和容量压力测试。
- 历史 SettingsStore 同步门面仍使用 runBlocking；曲库的启动读取、偏好写入已放到 IO，仍建议统一异步 Repository。上传转码/导入仍有同步耗时步骤，未实现持久任务队列、进度与取消 worker。
- 未做发布签名、灰度分发、监控告警、自动化真机端到端验收，未自动合并代码到主分支。

## 跟练专项审查

[跟练功能与用户体验审查](docs/practice-review/跟练功能与用户体验审查.md) 记录后续优化项；该报告中的建议尚未作为本次重构修复完成。
