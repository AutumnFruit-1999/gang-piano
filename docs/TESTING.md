# 🧪 Testing Guide

## 快速命令

```bash
cd android

# 全部单元测试
./gradlew testDebugUnitTest

# 质量网全套 (CI 同款)
./gradlew ktlintCheck detektMain detektTest testDebugUnitTest :app:domainCoverage verifyPaparazziDebug assembleDebug

# 只跑某个测试类
./gradlew testDebugUnitTest --tests "com.gang.piano.domain.HandSplitterTest"

# 截图测试 — 录制新基线
./gradlew recordPaparazziDebug

# 截图测试 — 对比验证
./gradlew verifyPaparazziDebug

# domain 层覆盖率
./gradlew :app:domainCoverage
# 报告: app/build/reports/jacoco/domainCoverage/html/index.html
```

## 测试分布

| 分类 | 文件数 | 位置 |
|------|--------|------|
| Domain 逻辑 | ~20 | `test/.../domain/` |
| Audio / 播放 | ~10 | `test/.../audio/` |
| Data / Repository | ~8 | `test/.../data/` |
| UI / ViewModel | ~3 | `test/.../ui/` |
| 截图 (Paparazzi) | 4 | `test/.../screenshot/` |
| 工具 / TestRule | 2 | `test/.../testing/` |
| **合计** | **52** | |

### 截图测试文件

| 文件 | 覆盖内容 |
|------|----------|
| `SmokeScreenshotTest` | GangTheme 冒烟 (明/暗) |
| `ComponentScreenshotTest` | 组件库 (Shimmer, MiniPlayer, TopBar, 卡片) |
| `PracticeScreenshotTest` | 跟练页 (键盘, 下落音符, 分手模式) |
| `B7ScreenshotTest` | B7 新组件 (ErrorPane×8, OfflineBanner, ServerSetupGuide, MiniPlayer) |

### 快照基线

- 位置：`app/src/test/snapshots/images/`
- 总计：**273 张** PNG
- 命名：`<TestClass>_<method>[_dark].png`

## 测试框架

| 工具 | 用途 |
|------|------|
| JUnit 4 | 测试运行器 |
| MockK | Kotlin mock 框架 |
| Turbine | Flow 测试 |
| Paparazzi | Compose 截图 (无需设备) |
| JaCoCo | 代码覆盖率 |

## 编写测试

### Domain 层测试 (纯 Kotlin)

```kotlin
class HandSplitterTest {
    @Test
    fun `two-hand passage splits at middle C`() {
        val notes = listOf(
            NoteEvent(pitch = 48, ...),  // 左手
            NoteEvent(pitch = 72, ...),  // 右手
        )
        val result = HandSplitter().split(notes)
        assertEquals(Hand.LEFT, result[0].hand)
        assertEquals(Hand.RIGHT, result[1].hand)
    }
}
```

### ViewModel 测试 (MockK + Turbine)

```kotlin
@get:Rule val rule = MainDispatcherRule()

@Test
fun `load scores emits list`() = runTest {
    val repo = mockk<ScoreRepository> {
        coEvery { getAll() } returns listOf(score1, score2)
    }
    val vm = LibraryViewModel(repo, ...)
    vm.scores.test {
        assertEquals(listOf(score1, score2), awaitItem())
    }
}
```

### 截图测试 (Paparazzi)

```kotlin
class MyScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = PIXEL_C.copy(softButtons = false),
    )

    @Test fun myComponent_light() {
        paparazzi.snapshot {
            GangTheme(darkTheme = false) {
                MyComponent(...)
            }
        }
    }

    @Test fun myComponent_dark() {
        paparazzi.snapshot {
            GangTheme(darkTheme = true) {
                MyComponent(...)
            }
        }
    }
}
```

## CI 质量网

CI 在每次 push 和 PR 时自动运行：

1. **ktlint** → 格式不符则失败
2. **detekt** (detektMain + detektTest) → 类型解析模式，baseline 豁免历史违规
3. **testDebugUnitTest** → 任何测试失败则失败
4. **domainCoverage** → 只报告不卡门禁
5. **verifyPaparazziDebug** → 截图不匹配则失败
6. **assembleDebug** → 构建失败则失败

失败时自动上传 `android-reports` artifact (detekt HTML / 测试 XML / 覆盖率报告)。

## detekt baseline

- `config/detekt/baseline.xml` — 149 条历史违规 (main + release)
- `config/detekt/baseline-debugUnitTest.xml` — 8 条历史违规 (测试代码)
- 新代码要求 **0 违规**
- 刷新命令：`./gradlew detektBaselineMain` / `./gradlew detektBaselineDebugUnitTest`
