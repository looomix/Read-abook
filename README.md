<p align="center"><img src="assets/icon-256.png" alt="Read abook" width="128"></p>

# Read abook

本地优先的纯净阅读客户端：书源由使用者自行导入，书籍与阅读数据只落在本机。支持 9 种格式、划线标注、知识图谱、本地嵌入检索、听书与多端进度接力。版本 1.0.0。

> 本软件**不内置、不提供、不托管、不分发任何书源或书籍内容**。首次启动书源列表为空，需使用者自行导入其有权使用的来源。软件本身不提供内容搜索服务，仅按使用者导入的规则在本地发起请求并显示返回结果。

## 下载

1.0.0 各平台安装包见 [Releases](https://github.com/looomix/Read-abook/releases/latest)：

| 平台 | 文件 | 说明 |
|---|---|---|
| Windows x64 | `Readabook-1.0.0.msi` | 安装包，内置 Java 运行时，双击安装 |
| Windows x64 | `Read-abook-1.0.0-portable.zip` | 免安装便携包，解压后运行 `Readabook.exe` |
| Android 8.0+ | `read-abook-1.0.0.apk` | 已签名正式包，可直接安装 |

SHA-256：

```
ab44d9706170241af505bc525f57c3ed4f7e2ebb8e94dd6ca1e6b0180ed2dc2a  Readabook-1.0.0.msi
0f9c1612c11292b10b453d6dca450cc989da0757bb8842fd3b22c1209cb5588d  Read-abook-1.0.0-portable.zip
87caa922135539450469e2ea73cc1ebb22dddfde5f058d539f950e0f54f0dbe5  read-abook-1.0.0.apk
```

## 平台与产物

| 平台 | 形态 | 状态 |
|---|---|---|
| Windows 10/11 x64 | MSI 安装包 + 便携包（`Readabook.exe` + 内置运行时） | 支持 |
| macOS（Intel / Apple Silicon） | DMG（需 macOS 本机打包） | 构建配置已就绪 |
| Linux x64 | DEB / jpackage 可运行目录 | 支持 |
| Android 8.0+（minSdk 26） | `read-abook-1.0.0.apk`（已签名，可直接安装） | 支持 |

桌面端与 Android 端共用同一套书源规则引擎（`model` / `rule`），网络、存储、语音按平台各自实现。Web、iOS 与鸿蒙端尚未提供原生构建。

## 功能

- **多格式导入**：TXT / Markdown / EPUB / PDF / MOBI / AZW3 / FB2 / CHM；EPUB 保留插图与章节 HTML，PDF 提取文字层，MOBI/AZW3 内置 PalmDOC 解压，CHM 调用系统 hh.exe 反编译。编码自动嗅探（UTF-8 / GB18030 / Big5）。
- **书源**：兼容 Legado 风格 CSS / XPath / JSONPath / `@js:` / 正则列表规则；导入差异预览、静态校验、三关键词试跑、失败归类、按域限速与退避；书源订阅、分享导出、AI 辅助修复规则。
- **阅读**：真实行盒切页、行首行尾禁则、广告行剔除；单栏 / 双栏 / 滚动；字号行距段距页边距可调、自定义字体、三套纸色与夜间模式；禅模式、打字机模式、阅读尺、粘性章标题、卷折叠、隐私模糊模式、自定义快捷键。
- **标注与知识**：拖选划线四色高亮、笔记锚点到章节与字符偏移、全书搜索并跳转到命中位置；笔记/高亮导出 Markdown 与 JSON（可批量导出供 Obsidian / Notion 使用）；人物卡、共现知识图谱、人物时间线；划词查词与 AI 翻译。
- **书架**：继续阅读卡片、分类筛选、阅读热力图、连续天数、今日与近 7 天统计。
- **听书**：旁白/对话分角色音色、音色映射与朗读过滤规则、定时停止、整章音频导出 zip；默认系统语音离线可用，OpenAI 兼容接口按需配置；Edge 引擎不内置第三方令牌，只有设置环境变量 `READABOOK_EDGE_TOKEN` 后才启用，失败自动回落系统语音；播放句正文高亮。
- **伴读**：本地字符 n-gram 嵌入（无需 Key、零外传）+ BM25 混合检索；只索引已读章节，硬性防剧透；逐句引用自动回原文校验并标记 ✓/?；跨书/系列问答；AI 技能模板与自定义提示词；简繁转换、乱码修复、文本替换与清洗。
- **接力与安全**：局域网二维码配对（6 位码，除 `/info` 外全部校验）、全量/增量同步、WebDAV 自动后台同步、冲突可视化处理；整书离线包导入导出、全量 zip 备份；OPDS 1.2 目录与 KOSync 风格进度接口；WebDAV 口令/API Key 使用 AES-GCM 静态加密，不明文落库；凭据传输另有 PBKDF2 派生加密。
- **更新**：读取 `release.json` 比对版本、下载后强制 SHA-256 与大小校验，校验通过才提供安装入口。
- **界面**：重新设计的信息架构（阅读 / 知识 / 系统三组导航）、设置页二级分类、纸墨配色、中文 / English 双语；品牌图标含展开书页与 R/a 字标及完整 "Read abook" 字样。

## 运行与构建

```bash
./gradlew run                    # 开发运行
./gradlew test                   # 单元 + 端到端测试（本地假站点跑通 搜索→详情→目录→正文）
./gradlew test --tests '*LiveSourceTest*'   # 可选：真实书源联调，见下
./gradlew createDistributable    # 生成可运行目录 build/compose/binaries/main/app/Readabook
./gradlew packageMsi             # Windows MSI 安装包
./gradlew packageDeb             # Debian 安装包（需 dpkg）
build/compose/binaries/main/app/Readabook/bin/Readabook --import book.epub   # 无界面导入（支持全部格式）
python scripts/generate_icon.py  # 重新生成图标资源（需 Pillow）
```

真实书源联调（默认跳过，不联网也能跑全量单测）：

```bash
# 先准备自己有权使用的书源 JSON（或从 GitHub 上的公开合集里挑选）
set RAB_LIVE_SOURCES=D:\sources\my.json      # PowerShell: $env:RAB_LIVE_SOURCES='...'
set RAB_LIVE_KEYWORD=剑来
set RAB_LIVE_LIMIT=20
./gradlew test --tests '*LiveSourceTest*' --no-build-cache
# 单源排障：追加 RAB_DEBUG_NAME=书源名，配合 --tests '*DebugSourceTest*'
```

联调报告写到 `build/live-report.txt`，逐源列出"搜索条数 / 详情书名 / 目录章数 / 正文字数 / 耗时"。

Windows 便携包：用 JDK 21 执行 `scripts/build-windows.ps1 -JdkHome <JDK路径> -JreHome <JRE路径>`，脚本用 jpackage 生成带 `Readabook.exe` 的应用目录（内置运行时，免安装）。

Android：工程源码在 `android/`（Gradle wrapper 已随仓库提供，无需本机另装 Gradle）。先在 `android/local.properties` 写入 `sdk.dir`，需要 `platforms;android-34` 与 `build-tools;34.0.0`，然后：

```bash
cd android
./gradlew assembleDebug          # 调试包（自带 debug 签名，可直接安装）
./gradlew assembleRelease        # 发布包（需签名配置，见下）
```

发布包签名从 `android/local.properties` 或环境变量读取，四项均可覆盖：
`readabook.storeFile`、`readabook.storePassword`、`readabook.keyAlias`、`readabook.keyPassword`
（对应环境变量 `READABOOK_STORE_FILE` / `READABOOK_STORE_PASSWORD` / `READABOOK_KEY_ALIAS` / `READABOOK_KEY_PASSWORD`）。
未配置密钥库时 `assembleRelease` 仍会产出未签名包，不影响调试构建。密钥库与 `local.properties` 均已被 `.gitignore` 排除，不要提交到仓库。

打包注意：jpackage 运行镜像必须包含 `java.sql`、`java.net.http`、`jdk.httpserver` 三个模块，否则局域网配对服务启动会抛 `NoClassDefFoundError`（桌面 `build.gradle.kts` 已配置）。

## 质量与测试

最近一次完整回归（2026-12，Windows 11 + JDK 21）：
`./gradlew test --no-build-cache --rerun-tasks` → **7 个测试类、42 个用例、0 失败**（其中真实书源联调与单源排障两个用例默认跳过，需显式设置环境变量）。规则引擎另有 8 个离线固定样本用例，覆盖 JSONPath、嵌套 CSS、属性取值、`@js:`、`||` 分支、`<css>` 标签、`!0` 排除与死循环保护。

真实书源联调抽取了 65 个公开 Legado 书源样本，只有 1 个（阅友小说）能完成搜索 → 详情 → 目录 → 正文全链路；其余为站点关停、Cloudflare 挑战页或依赖完整 Legado JS 桥（`source.loginUrl`、`{{eval()}}`、`java.connect`、`source.getVariable`、webView 等），本项目的轻量规则引擎按设计不实现。详细记录见 [`QA.md`](QA.md)。

本轮同时在本机重新构建了三个产物：Windows MSI 与便携包由同一应用目录产出，该目录已通过启动与命令行导入冒烟；Android 端用 SDK 34 构建出 `com.readabook.readabook` 1.0.0（minSdk 24，debug 签名，可直接安装测试），Android 引擎单测 3 例通过。

## 目录

```
core/src/main/kotlin/com/readabook/
  model/       数据模型
  rule/        规则求值（CSS / XPath / JSONPath / Rhino、正则列表、替换链）
  net/         HTTP 客户端、限速、编码嗅探
  source/      导入、校验、搜索、目录、正文、试跑、巡检
  store/       SQLite：源 / 书 / 章 / 进度 / 笔记 / 书签 / 缓存 / 统计 / 变更日志 / 人物卡
  library/     TXT 分章与章节取文
  format/      多格式导入（EPUB/PDF/MOBI/FB2/CHM…）与资源提取
  studio/      本地嵌入、引用校验、知识图谱、文本工具、AI 技能
  notes/       划线、笔记导出、词典、阅读统计
  security/    凭据 AES-GCM 静态加密
  tts/         分句、合成、播放、定时停止、音频导出
  ai/          检索索引与伴读
  sync/        局域网配对、增量合并、WebDAV、备份、OPDS
  update/      发布信息比对、下载与 SHA-256 校验
  core/        自检与诊断
src/main/kotlin/com/readabook/
  AppState.kt  应用状态机
  ui/          Compose 界面（书架 / 找书 / 书源 / 笔记 / 图谱 / 工具 / 设置 / 阅读器）
  i18n/        中英文案
  Main.kt      入口与命令行参数
assets/        品牌图标（SVG 源文件 + 多尺寸 PNG + ICO）
android/       Android 端（OkHttp + SQLiteOpenHelper + 系统 TTS）
```

数据目录：Windows `%USERPROFILE%\.readabook`，Linux `~/.readabook`，内含 `readabook.db`、`.vault` 密钥文件、缓存目录与 `app.log`。删除该目录即清除全部本地数据（同时失去已加密凭据的解密能力）。

## 许可

Apache License 2.0（见 `LICENSE`）。该许可明示授予专利许可、允许商用，并与 MIT / BSD 系许可兼容；第三方依赖与许可清单见 `NOTICE`。名称与图标不在代码许可范围内，使用规则见 `TRADEMARK.md`。

## 免责声明与使用条款

> 完整条款：**[`TERMS.md`](TERMS.md)（中文，为准）** ｜ [`TERMS.en.md`](TERMS.en.md)（English）。本节仅为摘要，与完整条款不一致时以完整条款为准。

- **本软件是工具，不是内容服务。** 不内置、不提供、不托管、不索引、不分发任何书源、书籍或影音内容；首次启动书源列表为空，全部来源由使用者自行导入。
- **内容与书源的责任在导入者。** 使用者须确保对所访问、复制、存储的内容拥有合法权利，并遵守目标站点的服务条款；不得用于破解付费墙、规避 DRM、侵权传播或其他违法用途。
- **第三方服务独立于本项目。** 书源站点、WebDAV、AI 与语音接口、更新发布源均由使用者自行配置，其可用性、合法性、计费与隐私政策由相应提供方负责；AI 输出不保证准确，不构成专业意见。
- **数据默认只在本机。** 无账号、无遥测、无广告；凭据以 AES-GCM 加密，但密钥与密文同目录，不能抵御对本机数据目录有完整读取权限的攻击者；局域网同步与 OPDS 为明文 HTTP，应仅在可信网络开启。
- **按现状提供，无担保。** 依 Apache License 2.0 第 7 条免责；在法律允许的最大范围内不承担间接损失，累计责任以实际支付金额为限（本软件免费）。依法不得排除的责任（人身损害、故意或重大过失）不受该条限制。
- **合规由使用者自负。** 适用中华人民共和国法律；权利主张请通过仓库 Issue（标题标注「权利主张 / Takedown」）或 GitHub 的 DMCA 流程提出。

**下载、安装或使用即视为同意上述条款。本文不构成法律意见。**
