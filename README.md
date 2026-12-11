<p align="center"><img src="assets/icon-256.png" alt="Read abook" width="128"></p>

# Read abook

本地优先的阅读工具：书源由使用者自行导入，书籍与阅读数据默认只落在本机。提供 Windows / Linux / macOS 桌面端与 Android 手机端，当前版本 **1.1.0-opt**。

> **本软件不内置、不提供、不托管、不分发任何书源或书籍内容。** 首次启动书源列表为空。软件只按使用者导入的规则，向使用者指定的地址发起请求并显示返回结果；目标站点内容的合法性与可用性由导入者自行判断。

## 平台与产物

| 平台 | 形态 | 状态 |
|---|---|---|
| Windows 10/11 x64 | 便携目录（`Readabook.exe` + 内置 JRE）、MSI | 支持 |
| Linux x64 | DEB / jpackage 可运行目录 | 支持 |
| macOS（Intel / Apple Silicon） | DMG（需 macOS 本机打包） | 构建配置已就绪 |
| Android 8.0+（minSdk 26 / targetSdk 34） | 调试签名 APK，可直接安装测试 | 支持 |

桌面端与 Android 端**共用规则/数据模型的设计思路，但代码各自独立实现**：桌面端为 Kotlin + Compose Desktop + SQLite(JDBC)，Android 端为 Kotlin + Jetpack Compose + SQLiteOpenHelper + 系统 TTS。Web、iOS 与鸿蒙端暂无原生构建。

本仓库提交的是**源码**。安装包与 APK 请在本地按下方命令构建，或从仓库 Releases 下载维护者发布的产物；不要运行来源不明的二进制文件。

## 功能

### 桌面端

- **多格式导入**：TXT / Markdown / EPUB / PDF / MOBI / AZW3 / FB2 / CHM 共 8 种；EPUB 保留插图与章节 HTML，PDF 提取文字层，MOBI/AZW3 内置 PalmDOC 解压，CHM 调用系统 `hh.exe` 反编译。编码自动嗅探（UTF-8 / GB18030 / Big5）。
- **书源**：兼容 Legado 风格 CSS / XPath / JSONPath / `@js:` / 正则列表规则；导入差异预览、静态校验、三关键词试跑、失败归类、按域限速与退避、书源订阅与分享导出、规则安全审计。
- **搜索与换源**：并发搜索（可配置并发数与参与源上限）、渐进式结果展示、按 completeness/健康度重排去重、一键换源按章号保留进度/书签/笔记/人物卡；全书搜索支持正则开关；后台目录巡检与新章提醒。
- **阅读**：真实行盒切页、行首行尾禁则、广告行剔除；单栏/双栏/滚动；字号、行距、段距、页边距、自定义字体、纸色、夜间与自动日夜；禅模式、打字机模式、阅读尺、粘性章标题、卷折叠、隐私模糊、自定义快捷键、自动翻页；EPUB CSS 注入、简体中文本竖排、双书并读入口（部分实现）。
- **标注与知识**：拖选四色高亮、笔记锚点到章节与字符偏移、标签、全书搜索跳转；笔记导出 Markdown / JSON / Anki TSV / Obsidian Markdown；人物卡、共现知识图谱、人物时间线；划词查词（可选本地 `dictionary.tsv`）、AI 翻译、简繁转换、乱码修复与文本清洗；阅读周报。
- **书架与统计**：继续阅读卡片、分类筛选、阅读热力图、连续天数、今日与近 7 天统计（翻页时真实累加字数与时长）。
- **听书**：旁白/对话分角色音色、音色映射与朗读过滤规则、定时停止与结束前渐弱、整章音频导出 zip；默认系统语音离线可用，OpenAI 兼容接口按需配置；Edge 引擎不内置第三方令牌，仅在设置环境变量 `READABOOK_EDGE_TOKEN` 后启用，失败回落系统语音；播放句正文高亮、跨章连续朗读、音色试听与收藏。
- **伴读**：本地字符 n-gram 嵌入（无需 Key、零外传）与 BM25 混合检索；默认只索引已读章、硬性防剧透（可显式开启全书索引）；逐句引用自动回原文校验并标记 ✓/?；跨书问答、AI 技能模板与自定义提示词、AI 供应商预设、章节摘要与人物卡抽取。
- **接力与安全**：局域网二维码配对（6 位码，除 `/info` 外全部校验）、全量/增量同步、WebDAV 自动后台同步、冲突记录与可视化处理；整书离线包、全量 zip 备份；OPDS 1.2 目录与 KOSync 风格进度接口；WebDAV 口令/API Key 使用 AES-GCM 静态加密，凭据传输另有 PBKDF2 派生加密；可选强制 TLS。
- **扩展与工程**：网页剪藏转书、OPDS 目录客户端、规则安全审计、搜索结果重排、主题导入导出（仅外观，不含密钥）、诊断包导出、自检、更新通道与差分包预留；中文 / English 双语。

### Android 端

- 本地 TXT 导入（UTF-8 / GB18030 / Big5 嗅探，按「第 X 章」切分），在线书源搜索、详情、目录与正文。
- 渐进式并发搜索、搜索结果质量重排、一键换源（按章号保留进度与书签）。
- 本地 TTS 朗读、音色/语速设置、定时停止、跨章连续朗读、后台预取下一章。
- AI 伴读（OpenAI 兼容协议，支持 Ollama 等本地服务）、供应商预设、自动日夜、目录搜索、正则全书查找。
- 网页剪藏、OPDS 目录、规则安全审计、诊断与「继续阅读」桌面快捷方式。

> 诚实说明：双书并读、双语对照、词级高亮、离线词典（仅 TSV 格式）、后台播放前台服务、依赖大版本升级属于**部分实现或按设计降级**，不应当视为完整功能。

## 运行与构建

需要 JDK 21。Android 端另需 Android SDK platform 34 与 build-tools 34.0.0；Gradle wrapper 已随仓库提供。

```bash
# 桌面端
./gradlew run                              # 开发运行
./gradlew test --no-build-cache --rerun-tasks   # 全量单元测试
./gradlew createDistributable              # 生成 build/compose/binaries/main/app/Readabook
./gradlew packageMsi                       # Windows MSI
./gradlew packageDeb                       # Debian 包（需 dpkg）

# 无界面导入（构建后用生成的可执行文件）
build/compose/binaries/main/app/Readabook/bin/Readabook --import book.epub

# Android 端
cd android
./gradlew assembleDebug                    # 调试签名 APK
./gradlew testDebugUnitTest                # Android 单元测试
```

Android 在 `android/local.properties` 写入 `sdk.dir=.../android-sdk`（Windows 路径需转义反斜杠）。发布签名从 `android/local.properties` 或环境变量读取：`READABOOK_STORE_FILE` / `READABOOK_STORE_PASSWORD` / `READABOOK_KEY_ALIAS` / `READABOOK_KEY_PASSWORD`；未配置时 `assembleRelease` 产出未签名包。`local.properties` 与密钥库均被 `.gitignore` 排除，切勿提交。

打包注意：jpackage 运行镜像必须包含 `java.sql`、`java.net.http`、`jdk.httpserver` 三个模块，否则局域网配对服务启动会抛 `NoClassDefFoundError`（桌面 `build.gradle.kts` 已配置）。

可选：真实书源联调默认跳过，不联网也能跑全量单测。

```bash
# Windows CMD
set RAB_LIVE_SOURCES=D:\sources\my.json
set RAB_LIVE_KEYWORD=剑来
./gradlew test --tests '*LiveSourceTest*' --no-build-cache
# 单源排障：RAB_DEBUG_NAME=书源名 + --tests '*DebugSourceTest*'
```

联调报告写入 `build/live-report.txt`。

## 质量与测试

- 桌面端：8 个测试类、47 个用例（2 个需显式环境变量的联调用例默认跳过）；规则引擎另有离线固定样本覆盖 JSONPath、嵌套 CSS、属性取值、`@js:`、分支、排除与死循环保护。
- Android 端：3 个引擎单元测试。
- 两端均通过编译、测试与打包；APK 已用 debug 签名，桌面便携包内置 JRE。

真实书源联调仅供参考：在公开 Legado 书源样本中，多数站点已关停、触发 Cloudflare 挑战页，或依赖完整 Legado JS 桥（`java.connect`、`source.getVariable`、WebView 等），本项目按设计不实现这些能力。详见 [`QA.md`](QA.md)。

## 目录

```
core/src/main/kotlin/com/readabook/
  model/      数据模型
  rule/       规则求值（CSS / XPath / JSONPath / Rhino、正则列表、替换链）
  net/        HTTP 客户端、限速、编码嗅探
  source/     导入、校验、搜索、目录、正文、试跑、巡检
  store/      SQLite：源 / 书 / 章 / 进度 / 笔记 / 书签 / 缓存 / 统计 / 变更日志 / 人物卡
  library/    TXT 分章与章节取文
  format/     多格式导入与资源提取
  studio/     本地嵌入、引用校验、知识图谱、文本工具、AI 技能
  notes/      划线、笔记导出、词典、阅读统计
  security/   凭据 AES-GCM 静态加密
  tts/        分句、合成、播放、定时停止、音频导出
  ai/         检索索引与伴读
  sync/       局域网配对、增量合并、WebDAV、备份、OPDS、KOSync
  update/     发布信息比对、下载与 SHA-256 校验
  core/       自检与诊断
  extras/     纯逻辑增强（规则审计、OPDS 解析、剪藏、质量排序、导出文本）
src/main/kotlin/com/readabook/
  AppState.kt 应用状态机
  ui/         Compose 界面（书架 / 找书 / 书源 / 笔记 / 图谱 / 工具 / 设置 / 阅读器）
  i18n/       中英文案
  Main.kt     入口与命令行参数
android/      Android 端（OkHttp + SQLiteOpenHelper + 系统 TTS，独立实现）
assets/       品牌图标（SVG 源文件 + 多尺寸 PNG + ICO）
```

数据目录：Windows `%USERPROFILE%\.readabook`，Linux/macOS `~/.readabook`，内含 `readabook.db`、`.vault` 密钥文件、缓存目录与 `app.log`。删除该目录即清除全部本地数据（同时失去已加密凭据的解密能力）。

## 许可

Apache License 2.0（见 [`LICENSE`](LICENSE)）。第三方依赖与许可清单见 [`NOTICE`](NOTICE)。名称与图标不在代码许可范围内，使用规则见 [`TRADEMARK.md`](TRADEMARK.md)。

## 免责声明与使用条款

> 完整条款：**[`TERMS.md`](TERMS.md)（中文，为准）** ｜ [`TERMS.en.md`](TERMS.en.md)（English）。本节仅为摘要，冲突时以完整条款为准。

- **本软件是工具，不是内容服务。** 不内置、不提供、不托管、不索引、不分发任何书源、书籍或影音内容；首次启动书源列表为空。
- **内容与书源的责任在导入者。** 使用者须确保对所访问、复制、存储的内容拥有合法权利，并遵守目标站点的服务条款；不得用于破解付费墙、规避 DRM、侵权传播或其他违法用途。
- **第三方服务独立于本项目。** 书源站点、WebDAV、AI 与语音接口、更新发布源均由使用者自行配置，其可用性、合法性、计费与隐私政策由相应提供方负责；AI 输出不保证准确，不构成专业意见。
- **数据默认只在本机。** 无账号、无遥测、无广告；凭据以 AES-GCM 加密，但密钥与密文同目录，不能抵御对本机数据目录有完整读取权限的攻击者；局域网同步与 OPDS 为明文 HTTP，应仅在可信网络开启。
- **按现状提供，无担保。** 依 Apache License 2.0 第 7 条免责；在法律允许的最大范围内不承担间接损失，累计责任以实际支付金额为限（本软件免费）。依法不得排除的责任（人身损害、故意或重大过失）不受该条限制。
- **合规由使用者自负。** 适用中华人民共和国法律；权利主张请通过仓库 Issue（标题标注「权利主张 / Takedown」）或 GitHub 的 DMCA 流程提出。

**下载、安装或使用即视为同意上述条款。本文不构成法律意见。**
