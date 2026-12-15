# B3 音频引擎重写 — 完成状态

**日期**: 2026-12-15  
**分支**: `refactor/production-grade`  
**CI**: [全绿 ✓](https://github.com/AutumnFruit-1999/gang-piano/actions/runs/49472335155) (11m43s)

## 提交记录

| 序号 | Commit | 内容 |
|---|---|---|
| 1 | `991c80d` | ci: CI 加 NDK/CMake 安装步骤 |
| 2 | `1c79e0f` | feat(audio): SoundFontRepositoryImpl SHA-256 下载验证 + 状态机重写 |
| 3 | `84f829a` | feat(audio): FluidSynth v2.6.4 替换 TinySoundFont，事件走无锁队列 |
| 4 | `3beda4a` | feat(audio): C++ ModalSynth 物理模型钢琴合成 |
| 5 | `98233c7` | B3-task9: 音频专项测试 + AudioEnginePort 接口抽取 |
| 6 | `1d67554` | B3-task10: 真机验证脚本 (verify-device.sh) |

## 完成判据状态

| # | 判据 | 状态 | 备注 |
|---|---|---|---|
| 1 | assembleDebug + 4 ABI .so | ✅ | |
| 2 | testDebugUnitTest 全绿 (≥B2) | ✅ | 345 测试 (B2 结束时 325) |
| 3 | ktlint / detekt 通过 | ✅ | |
| 4 | verifyPaparazziDebug 通过 | ✅ | |
| 5 | GitHub Actions 真实环境全绿 | ✅ | Run #49472335155 |
| 6 | 无 ToneGenerator/AudioTrack/tsf.h | ⏳ | 旧文件已 @Deprecated，删除属 B5/B6 UI 迁移后 |
| 7 | 无 runCatching (playback 目录) | ⏳ | 同上，PlaybackEngine.kt 属 B5/B6 范围 |
| 8 | org.json 只剩 ScoreWebView | ✅ | SoundFontSynth 已迁移 kotlinx.serialization |
| 9 | PlaybackController @Singleton + load/release/setMode | ✅ | |
| 10 | 调度器测试 0.25x/1.0x/1.5x | ✅ | SampleAccurateSchedulerTest |
| 11 | 真机 8 项验证 | ⏳ | **遗留项**，需连接物理设备 |
| 12 | 10 分钟内存稳定 | ⏳ | **遗留项**，需连接物理设备 |

## 遗留项

### 🔴 需真机验证 (Task 10)

验证脚本已创建: `android/scripts/verify-device.sh`

**自动化检查项** (脚本会执行):
- [ ] APK 安装成功
- [ ] native 库加载正常
- [ ] Oboe 音频流创建
- [ ] 无 crash 日志
- [ ] 渲染线程零日志输出

**人工检查项** (需手动操作):
1. [ ] 合成模式播放 30 秒，音画偏差肉眼不可见
2. [ ] 变速 0.25x 慢放，节拍器仍然准
3. [ ] AB 循环跳回 20 次，无爆音、无悬挂音符
4. [ ] 切音源（示范 → 合成 → 伴奏）位置保持
5. [ ] 播放中切后台再回来，状态正确恢复
6. [ ] 拔耳机 → Failed(AudioUnavailable) + 错误面板
7. [ ] 来电打断 → Failed(AudioUnavailable) + 错误面板
8. [ ] 连续播放 10 分钟无内存增长 (< 5MB)

### 🟡 属 B5/B6 范围

- 删除 `PianoSynth.kt` (已 @Deprecated)
- 删除 `PlaybackEngine.kt` (已 @Deprecated)
- 删除 `SoundFontSynth.kt` (已 @Deprecated)
- 以上删除需要先完成 UI 层迁移到 PlaybackController

## 测试新增

| 测试文件 | 测试数 | 覆盖内容 |
|---|---|---|
| ModalSynthPhysicsTest | 8 | 物理模型公式验证 |
| PlaybackControllerTest | 16 | 状态机/变速/seek/countIn |
| NoAllocationTest | 4 | 零堆分配设计验证 |
| **新增合计** | **28** | |

## 技术亮点

- **FluidSynth v2.6.4**: 官方预编译包，SHA-256 校验，自动下载脚本
- **ModalSynth C++**: 32 声部物理模型合成，非谐性+独立衰减+锤击噪声+声板共振
- **AudioEnginePort 接口**: 解耦 PlaybackController，FakeNativeAudioEngine 实现 JVM 可测
- **双模式引擎**: synthMode=0 (FluidSynth/SF2) / synthMode=1 (ModalSynth/SYNTH)
- **Oboe liboboe.so 冲突解决**: 排除 FluidSynth 自带 oboe，运行时用 prefab 版本
