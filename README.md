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
| Android 8.0+（minSdk 24） | `read-abook-1.0.0.apk`（已签名，可直接安装） | 支持 |

桌面端与 Android 端共用同一套书源规则引擎（`model` / `rule`），网络、存储、语音按平台各自实现。Web、iOS 与鸿蒙端尚未提供原生构建。

## 功能

- **多格式导入**：TXT / Markdown / EPUB / PDF / MOBI / AZW3 / FB2 / CHM；EPUB 保留插图与章节 HTML，PDF 提取文字层，MOBI/AZW3 内置 PalmDOC 解压，CHM 调用系统 hh.exe 反编译。编码自动嗅探（UTF-8 / GB18030 / Big5）。
- **书源**：兼容 Legado 风格 CSS / XPath / JSONPath / `@js:` / 正则列表规则；导入差异预览、静态校验、三关键词试跑、失败归类、按域限速与退避；书源订阅、分享导出、AI 辅助修复规则。
- **阅读**：真实行盒切页、行首行尾禁则、广告行剔除；单栏 / 双栏 / 滚动；字号行距段距页边距可调、自定义字体、三套纸色与夜间模式；禅模式、打字机模式、阅读尺、粘性章标题、卷折叠、隐私模糊模式、自定义快捷键。
- **标注与知识**：拖选划线四色高亮、笔记锚点到章节与字符偏移、全书搜索并跳转到命中位置；笔记/高亮导出 Markdown 与 JSON（可批量导出供 Obsidian / Notion 使用）；人物卡、共现知识图谱、人物时间线；划词查词与 AI 翻译。
- **书架**：继续阅读卡片、分类筛选、阅读热力图、连续天数、今日与近 7 天统计。
- **听书**：旁白/对话分角色音色、音色映射与朗读过滤规则、定时停止、整章音频导出 zip、ffmpeg 倍速不变调；默认系统语音离线可用，OpenAI 兼容接口按需配置；Edge 引擎不内置第三方令牌，只有设置环境变量 `READABOOK_EDGE_TOKEN` 后才启用，失败自动回落系统语音；播放句正文高亮。
- **伴读**：本地字符 n-gram 嵌入（无需 Key、零外传）+ BM25 混合检索；只索引已读章节，硬性防剧透；逐句引用自动回原文校验并标记 ✓/?；跨书/系列问答；AI 技能模板与自定义提示词；简繁转换、乱码修复、文本替换与清洗。
- **接力与安全**：局域网二维码配对（6 位码，除 `/info` 外全部校验）、全量/增量同步、WebDAV 自动后台同步、冲突可视化处理；整书离线包导入导出、全量 zip 备份；OPDS 1.2 目录与 KOSync 风格进度接口；WebDAV 口令/API Key 使用 AES-GCM 静态加密，不明文落库；凭据传输另有 PBKDF2 派生加密。
- **更新**：读取 `release.json` 比对版本、下载后强制 SHA-256 与大小校验，校验通过才提供安装入口。
- **界面**：重新设计的信息架构（阅读 / 知识 / 系统三组导航）、设置页二级分类、纸墨配色、中文 / English 双语；品牌图标含展开书页与 R/a 字标及完整 "Read abook" 字样。

## 运行与构建

```bash
./gradlew run                    # 开发运行
./gradlew test                   # 单元 + 端到端测试（本地假站点跑通 搜索→详情→目录→正文）
./gradlew createDistributable    # 生成可运行目录 build/compose/binaries/main/app/Readabook
./gradlew packageMsi             # Windows MSI 安装包
./gradlew packageDeb             # Debian 安装包（需 dpkg）
build/compose/binaries/main/app/Readabook/bin/Readabook --import book.epub   # 无界面导入（支持全部格式）
python scripts/generate_icon.py  # 重新生成图标资源（需 Pillow）
```

Windows 便携包：用 JDK 21 执行 `scripts/build-windows.ps1 -JdkHome <JDK路径> -JreHome <JRE路径>`，脚本用 jpackage 生成带 `Readabook.exe` 的应用目录（内置运行时，免安装）。

Android：工程源码在 `android/`。先在 `android/local.properties` 写入 `sdk.dir`，然后：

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

> 本节构成使用条件的一部分。下载、安装、运行或以任何方式使用本软件，即视为已阅读、理解并同意下列全部条款；如不同意，请立即停止使用并删除本软件及全部副本。

**1. 软件性质。** 本软件是一款通用的本地阅读界面与规则解析工具，仅提供排版、播放、检索、同步等客户端能力。本软件不内置、不提供、不托管、不索引、不搜索、不下载、不分发任何书籍、书源或影音内容，不提供破解、绕过付费墙、绕过数字版权管理（DRM）或规避地域限制的功能，亦不运营任何内容服务或内容市场。

**2. 内容与书源的法律责任由使用者承担。** 使用者导入的书源地址、规则、账号及其取得的全部内容，其合法性、真实性、准确性、完整性与安全性均由使用者及相关内容提供方负责。使用者应确保对所访问、复制、存储的内容拥有合法权利或已获权利人授权，并遵守内容提供方的服务条款。使用者不得利用本软件侵犯著作权、商标权、商业秘密或其他权利，不得传播违法信息，不得规避技术保护措施。因使用者的导入、访问、复制、存储或传播行为引发的任何主张、投诉、行政处罚或刑事追责，由使用者自行承担，与作者及贡献者无关。

**3. 第三方内容与服务。** 本软件可能连接使用者自行配置的第三方接口（包括书源站点、WebDAV 服务、语音合成服务、AI 模型服务）。上述服务独立于本软件，其可用性、内容、计费、隐私政策与合法性由相应提供方负责。本软件不对第三方服务的持续性、准确性或合法性作出保证，亦不承担因第三方服务变更、中断、收费、封禁或数据泄露所致的损失。

**4. 数据与隐私。** 阅读记录、书源配置、笔记书签默认仅存储于使用者本机，本软件不上传、不汇集、不分析上述数据。局域网同步与应用内发起的 WebDAV 同步均为使用者主动触发的点对点传输，传输内容与目标由使用者自行选定。启用 AI 伴读或在线语音时，相关章节片段与提问会经由使用者配置的接口发送至相应服务方；是否启用、向谁发送、发送何种内容由使用者自行判断，并自行承担由此产生的合规义务（含个人信息保护与数据跨境的合规义务）。

**5. 无担保。** 本软件按「现状」提供，不作任何明示或默示的担保，包括但不限于适销性、特定用途适用性、不侵权、无病毒、无中断、无错误及数据不丢失的担保。使用者应自行备份重要数据并自行评估使用风险。Apache License 2.0 第 7 条（免责条款）适用于本软件，本节不构成对该条的限缩。

**6. 责任限制。** 在适用法律允许的最大范围内，作者及贡献者不对任何直接、间接、附带、特殊、惩罚性或后果性损害承担责任，包括但不限于利润损失、数据丢失或损坏、设备损坏、业务中断、名誉损害及第三方索赔。若适用法律不允许完全排除责任，作者及贡献者的累计责任总额不超过使用者为本软件实际支付的金额（本软件免费提供，故为零）。本软件为免费开源项目，不提供任何服务等级、技术支持或可用性承诺。

**7. 合规使用。** 使用者应自行确保使用行为符合所在地及内容提供地的法律法规、监管要求与公序良俗，不得将本软件用于法律禁止的用途，不得在未取得必要资质的情形下用于经营性内容分发。未成年人应在监护人指导下使用，监护人对其使用行为负责。

**8. 知识产权与商标。** 本软件代码依 Apache License 2.0 授权，该许可不授予商标或标识许可；名称、图标与标识的使用规则见 `TRADEMARK.md`。软件中出现的第三方名称、商标与作品名称归各自权利人所有，本软件与其不存在隶属、赞助或背书关系。

**9. 权利主张与下架。** 权利人如认为本项目文档、示例或代码侵犯其权利，可通过仓库 Issue 提出具体主张并附权属证明，维护者核实后将删除或修改相关内容。就使用者自行导入的书源与内容提出的主张，应向相应提供方或使用者主张，本项目无能力亦无义务处理。

**10. 条款变更与可分割性。** 维护者保留更新本节条款的权利，更新自仓库提交之日起对新的使用行为生效。任一条款被认定无效或不可执行，不影响其余条款的效力。本节不构成法律意见，亦不因提供本软件而在使用者与作者之间建立律师—客户关系或其他受托关系。

**11. 适用法律与争议解决。** 本节条款的解释与适用，以及因本软件产生的争议，适用维护者所在地法律（不含冲突法规则）；争议应首先通过友好协商解决，协商不成时提交维护者所在地有管辖权的法院处理。
