# 零兜底原则 (Zero-Fallback Policy)

## 核心语义

> 任何失败都**中断功能 + 报错**，不降级、不静默。

用户看到的是明确的错误提示 + 操作（重试/返回/去设置），而不是"好像哪里不太对但还能用"。

---

## 违规模式 grep 命令

```bash
# 1. 静默吞异常
grep -rn "catch (_:" app/src/main --include=*.kt
grep -rn "runCatching" app/src/main --include=*.kt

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

---

## 合法例外清单

### catch 例外

| # | 位置 | 写法 | 理由 |
|---|---|---|---|
| 1 | `PianoSynth.kt:380` | `catch (_: Exception)` | AudioTrack 释放可能在已释放状态下抛异常，系统 API 防御 |
| 2 | `SoundFontSynth.kt:148` | `catch (_: Exception)` | 尝试从 assets 加载 SF2，失败后 fallback 到下载（有日志） |
| 3 | `SoundFontSynth.kt:489` | `catch (_: Exception)` | 同 #1，AudioTrack 释放 |

### coerce 例外

| # | 位置 | 写法 | 理由 |
|---|---|---|---|
| 1 | `SmfReader.kt:73` | `position = target.coerceIn(0, data.size)` | 轨道收尾定位，`seekTo(size)` = 读到末尾 |
| 2 | `HandSplitter.kt:74-76` | 三处 `coerceAtLeast(1)` | 除零保护，`dur`/`span`/`sounding` 是分母 |
| 3 | `HandSplitter.kt:83` | `counts[p.coerceIn(0, 127)]` | 128 长数组下标保护 |
| 4 | `PianoLayout.kt:38` | `originX.coerceAtLeast(0f)` | 版式居中偏移 |
| 5 | `UserScoreImporter.kt:118` | `bpm.roundToInt().coerceAtLeast(1)` | BPM 下限 1，0 BPM 无意义 |
| 6 | `UpdateHttpClient.kt:95,147` | 进度 `coerceIn(0, 100)` | Content-Length 不准时防超 100 |
| 7 | `Format.kt:11` | `(ms / 100).coerceAtLeast(0)` | 负时间格式化保护 |
| 8 | `MidiToMusicXml.kt:149` | `dur.coerceAtLeast(1)` | 量化精度保护（`durationTick > 0` 但量化后可能 = 0） |
| 9 | UI 层 (progress, seek, zoom) | 多处 `coerceIn(0f, 1f)` | 进度条/缩放值范围约束，不是兜底 |
| 10 | `SampleAccurateScheduler.kt:196` | `frame.coerceIn(0, totalFrames-1)` | 帧索引边界保护 |

### !! 例外

| # | 位置 | 理由 |
|---|---|---|
| 1 | `PianoSynth.kt:123` | `audioManager!!` — 在 `start()` 中，前置有赋值 |
| 2 | `PianoSynth.kt:227-228` | `renderThread!!` — 在创建线程之后 |
| 3 | `SoundFontSynth.kt:350,412-413,514` | 同上模式 |

---

## MidiToMusicXml 量化校验 (B8-D7)

B8 在 `firstViolation` 中新增了 `startTick < 0` 和 `durationTick <= 0` 校验，
越界直接报错拒绝。`coerceAtLeast(0)` 已删除，`coerceAtLeast(1)` 保留为量化精度保护。

## MidiParser 拍号校验 (B8-D5)

B8 将拍号越界从静默忽略改为 `MidiReadException(OutOfRange(...))` 报错拒绝。
