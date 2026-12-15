# 🚀 Release Checklist

## 发版前检查

### 1. CI 全绿

```bash
# 本地全量验证 (与 CI 完全一致)
cd android
./gradlew ktlintCheck detektMain detektTest testDebugUnitTest \
    :app:domainCoverage verifyPaparazziDebug assembleDebug --console=plain
```

### 2. 版本号更新

编辑 `android/app/build.gradle.kts`：

```kotlin
defaultConfig {
    versionCode = <递增>
    versionName = "<语义化版本>"
}
```

### 3. Sentry DSN

确认 `local.properties` 中配置了生产 DSN：

```properties
sentry.dsn=https://xxx@sentry.io/xxx
```

> 本地开发可留空，Sentry 不会初始化。

### 4. 签名配置

确认 `signingConfigs` 中 release keystore 配置正确。

### 5. 真机回归

| 检查项 | 设备 1 (高端) | 设备 2 (低端/旧版) |
|--------|:---:|:---:|
| App 冷启动 ≤ 2s | ☐ | ☐ |
| 曲库页加载流畅 | ☐ | ☐ |
| 下落音符 60fps | ☐ | ☐ |
| 音频播放正常 | ☐ | ☐ |
| 五线谱渲染正常 | ☐ | ☐ |
| 设置页所有功能 | ☐ | ☐ |
| 明暗主题切换 | ☐ | ☐ |
| 横竖屏旋转 | ☐ | ☐ |
| 后台切换不崩溃 | ☐ | ☐ |

### 6. 性能基线

| 指标 | 阈值 |
|------|------|
| 冷启动 | ≤ 2000ms |
| 曲库页首帧 | ≤ 500ms |
| 跟练页帧率 | ≥ 55fps (P95) |
| 音频延迟 | ≤ 30ms (Oboe) |

## 构建 Release APK

```bash
cd android
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

## PR 策略 (重构合并)

按批次拆分为 8 个 PR，依次合入 main：

| PR | 分支 | 内容 |
|----|------|------|
| #1 | `refactor/b0-toolchain` | 工具链与质量网 |
| #2 | `refactor/b1-domain` | 领域层重写 |
| #3 | `refactor/b2-data-hilt` | Data 层与 Hilt |
| #4 | `refactor/b3-audio` | 音频引擎重写 |
| #5 | `refactor/b4-design` | 设计系统 |
| #6 | `refactor/b5-library` | 曲库页与详情页 |
| #7 | `refactor/b6-practice` | 跟练页与五线谱页 |
| #8 | `refactor/b7-b8-final` | 设置 + 播放 + 错误 + 收尾 |

每个 PR：
1. 从上一个已合并 PR 的 commit 创建分支
2. Cherry-pick 对应批次的 commits
3. CI 通过后 squash merge
4. 下一个 PR 基于新的 main

## 发版后

- [ ] 在 GitHub Releases 创建 tag (`v0.x.0`)
- [ ] 上传 APK 到 Release assets
- [ ] 确认 Sentry 收到 release 事件
- [ ] 通知测试/使用人员
