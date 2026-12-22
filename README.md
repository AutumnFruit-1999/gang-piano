# 🎹 Gang Piano — 钢琴谱收录与跟练 App

当前版本：**2.0.0**（Android versionCode：2）。变更及升级说明见 [CHANGELOG.md](CHANGELOG.md)。

<p align="center">
  <strong>Android 平板钢琴谱库 + 视觉跟练 + 本地 Web 管理后台</strong>
</p>

---

## 📖 简介

Gang Piano 是一款面向 **Android 平板**的钢琴谱库与视觉跟练应用。用户浏览曲库，选择曲目后可以：

- **跟着练**：下落音符 + 88 键参考键盘 + 左右手分轨 + 指法/踏板提示 + 示范音频/伴奏播放
- **五线谱阅谱**：标准 OSMD 渲染，支持缩放、播放高亮、节拍器、分手显示、AB 循环

曲库由本地 Web 后台统一管理，App 通过局域网服务器在线浏览并按需下载谱面/音频，也支持手动导入曲库包。

> **设计理念**：不做游戏化判定，专注"看谱、听音频、跟提示在自己钢琴上弹"。

---

## 🏗️ 项目架构

```
gang/
├── android/          # Android 平板客户端（Kotlin + Jetpack Compose）
├── server/           # 后台服务（Python + FastAPI + SQLAlchemy + SQLite）
├── web/              # Web 管理前端（Vue 3 + Vite）
└── tools/            # 构建工具脚本
```

| 模块 | 技术栈 | 说明 |
|------|--------|------|
| **Android** | Kotlin 2.3, Jetpack Compose (M3), Room, Hilt, Oboe + FluidSynth, OSMD, Sentry | 平板客户端，支持 Android 8.0+ |
| **Server** | Python 3, FastAPI, SQLAlchemy, SQLite (WAL), ffmpeg | 曲库管理、音频转码、打包发布 |
| **Web** | Vue 3, Vite | 单页管理后台，曲目增删改查 |

---

## ✨ 功能特性

### 📚 曲库管理
- 曲目浏览：网格/列表视图、搜索、难度筛选、多种排序
- 收藏夹、导入曲目角标区分
- 下拉刷新、加载骨架 Shimmer 动画
- 自适应布局（Compact/Medium/Expanded 三级响应式）

### 🎵 跟练模式
- 下落音符区 + 88 键参考键盘
- 左右手分轨显示（双手/左手/右手）
- 3 组色弱友好配色方案可切换
- 指法数字 & 踏板动画提示
- 示范音频 / 伴奏 / 节拍器
- 速度调节（真实 BPM：原曲 BPM 的 50%–100%，达原速有标注）
- AB 循环练习（自由选择起止小节）
- 开始前固定 3 秒倒计时（3→2→1 透明大数字；音符半空预置，倒计时结束后从中央下落）
- 应用后台自动暂停
- 全屏模式

### 🎼 五线谱阅谱
- OSMD (OpenSheetMusicDisplay) 渲染
- 播放高亮（当前小节跟踪）
- 分手显示 & 单/双页视图
- 明/暗模式切换
- 点击音符发声（Web Audio API）
- 缩放控制

### ⚙️ 设置与更新
- 音频延迟校准（-300ms ~ +300ms）
- 音频按需下载模式
- 曲库手动导入（ZIP 曲库包，SHA-256 校验）
- 在线曲库按需下载与本地缓存
- 用户导入曲谱（MusicXML / MIDI）

### 🌐 Web 管理后台
- 曲目创建、编辑、发布
- 谱面上传（MusicXML / MIDI，含批量上传）
- 音频上传与转码（MP3/WAV/FLAC → M4A）
- 封面图片管理（曲目操作 →「封面管理」上传/更换，发布后 App 在线曲库自动展示）
- 曲库打包（全量包 / 增量包）
- 数据备份与恢复
- App 安装包内网分发（`GET /download/apk` 下载最新构建的测试包）

---

## 🚀 快速开始

### 前置条件

- **Android**: Android Studio, JDK 21+, NDK 28
- **Server**: Python 3.12+, ffmpeg（音频转码）
- **Web**: Node.js 22+

### 1. 构建 Web 管理后台

```bash
cd web
npm install       # 首次
npm run build     # 生成 web/dist，供 Server 托管
```

### 2. 启动服务端

```bash
cd server
python3 -m venv .venv      # 首次
source .venv/bin/activate
pip install -e .           # 首次
python3 -m uvicorn app.main:app --host 0.0.0.0 --port 9999
```

浏览器访问 `http://localhost:9999` 进入 Web 管理后台。

首次启动会自动创建管理员账号 `admin / admin123`（可用 `PIANO_ADMIN_USERNAME` / `PIANO_ADMIN_PASSWORD` 覆盖，仅首次建库生效）。登录后可在右上角「修改密码」；公网部署请启用 HTTPS 并设置 `COOKIE_SECURE=true`。

### 3. 构建 Android App

```bash
cd android
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

安装到设备：
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 4. 添加曲谱

**方式一：Web 后台上传**
1. 启动服务端
2. 浏览器打开 `http://localhost:9999`
3. 上传 MusicXML/MIDI → 确认 → 编辑 → 上传音频/封面 → 发布 → 打包
4. App 设置页填局域网地址，点"测试连接"，返回曲库刷新

**方式二：App 内直接导入**
- 曲库页右上角 `+` 按钮，选择 `.musicxml` / `.midi` 文件

**方式三：手动导入曲库包**
- 制作 ZIP 曲库包（含 `pack.json` + `catalog.json` + 谱面/音频/封面）
- 在 App 设置页 → "手动导入曲库包"

---

## 🧪 测试

```bash
# 服务端测试（48 项）
cd server && python3 -m pytest tests/ -q

# Android 单元测试（461 项）
cd android && ./gradlew testDebugUnitTest

# Android 截图回归（273 张快照）
cd android && ./gradlew verifyPaparazziDebug

# Android 质量网全套（CI 同款）
cd android && ./gradlew ktlintCheck detektMain detektTest testDebugUnitTest \
    :app:domainCoverage verifyPaparazziDebug assembleDebug
```

---

## 📂 数据格式

### 曲库包结构

```
library-pack.zip
├── pack.json              # 版本信息 + 文件清单 + SHA-256
├── catalog.json           # 曲目元数据列表
├── scores/                # MusicXML 谱面
│   └── ode-to-joy.musicxml
├── midi/                  # MIDI 文件（可选）
│   └── ode-to-joy.mid
├── audio/                 # 音频文件（可选）
│   └── ode-to-joy/
│       ├── demo.m4a       # 示范音频
│       ├── accompaniment.m4a  # 伴奏
│       └── metronome.m4a  # 节拍器
└── covers/                # 封面图片（可选）
    └── ode-to-joy.webp
```

### 播放架构

```
playhead（单一时间源）
    ├── 五线谱高亮（当前小节）
    ├── 下落音符（视觉引导）
    ├── 键盘高亮（当前发声音符）
    └── 音频同步（播放头由音频引擎真实渲染帧数驱动，不漂移）
```

状态机：`Idle → Paused → CountingIn / Playing ⇄ Paused → Finished / Failed`

---

## 📋 技术规格

| 项 | 值 |
|----|-----|
| 最低 Android 版本 | 8.0 (API 26) |
| 目标 Android 版本 | 16 (API 36) |
| 数据库 | Room (Android) / SQLite WAL (Server) |
| 音频格式 | M4A (AAC)，转码自 MP3/WAV/FLAC |
| 谱面格式 | MusicXML, MIDI |
| 更新机制 | 在线 catalog + 按需下载 + 本地缓存 |
| 安全 | SHA-256 文件校验，原子合并/回滚 |

---

## 📚 文档

设计、计划与审查文档位于本地 `docs/` 目录（本地留存，不纳入版本控制）；功能与使用说明以本 README 为准。

---

## 📄 许可证

本项目仅供个人学习使用。导入的曲谱请自行确认版权。


## 琴房重构

原生 Android 界面采用 `ui-prototypes/app.html?theme=paper` 的暖纸色、衬线标题、山月封面和响应式导航。
实现和验收记录见 [REFACTOR.md](REFACTOR.md)。

后台发布流程调整为：上传/导入 → 校验 → **发布曲目** → **打包发布版本**。
草稿、编辑中的文件不会立即对 App 可见；在线目录、谱面、封面和音频统一读取已发布快照。
回滚会以旧内容创建一个版本号递增的全量版本，在线与离线客户端均能正常更新。
升级前已有的发布记录没有资源快照时，请先发布一次完整曲库；这类旧记录不支持直接回滚。

Web 管理端仅使用 HttpOnly Cookie，旧 localStorage 凭据自动清除；刷新时通过 `/api/auth/me` 恢复身份。
会话保存在 SQLite，支持多个工作进程；备份不包含有效会话，恢复后需重新登录。
生产 HTTPS 部署设置 `COOKIE_SECURE=true`，并配置实际 `CORS_ORIGINS`。

MusicXML 支持多 part、多声部、backup/forward、divisions 和速度变化、跨小节延音线。
反复、房子和 D.C./D.S./Coda 需先在制谱软件中展开，再导入。

谱面浏览器回归检查（需要 `web/node_modules` 的 Playwright 及 Chromium）：

```powershell
node tools/verify-viewer.cjs
```

可通过 `PIANO_PREVIEW_BROWSER` 指定已有 Chromium 路径。报告和截图写入 `output/viewer/`。
