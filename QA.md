# 质量回归记录（2026-12）

本文件记录一次完整的代码审查、规则引擎回归与真实书源联调结果，便于复查与复现。所有命令均在仓库根目录执行。

## 环境

| 项 | 值 |
|---|---|
| 系统 | Windows 11 x64 |
| JDK | Temurin 21.0.13 |
| Gradle | 8.10.2（wrapper） |
| Kotlin / Compose | 2.0.21 / 1.7.3 |

> 注意：构建目录不要放在含中文的路径下，Gradle 测试 worker 用 `@argfile` 且按 GBK 解析，中文路径会导致 `ClassNotFoundException` 的假失败。

## 自动化测试

```bash
./gradlew test --no-build-cache --rerun-tasks
```

结果：**7 个测试类，42 个用例，0 失败，2 跳过**。

| 测试类 | 用例 | 覆盖 |
|---|---|---|
| CoreTest | 9 | 模型、规则、存储、加密、格式导入 |
| FeaturesTest | 8 | 笔记、统计、AI 检索、同步、备份 |
| PipelineTest | 3 | 假站点端到端：搜索 → 详情 → 目录 → 正文 |
| RoadmapTest | 12 | 各功能开关与回归约束 |
| RuleEngineTest | 8 | 规则引擎离线回归（见下） |
| LiveSourceTest | 1 | 真实书源联调，未设环境变量时跳过 |
| DebugSourceTest | 1 | 单源排障，未设环境变量时跳过 |

`RuleEngineTest` 固定样本覆盖：JSONPath 列表与字段、嵌套 CSS 与任意属性（`@onclick`）、属性起始的列表规则、`@js:` 字符串方法、`||` 备选分支、`<css>` 标签规则、`{{java.encodeURI()}}` 模板、`!0` 排除首项、死循环 JS 的指令上限。

## 真实书源联调

样本来自两份公开书源合集（GitHub 上公开分发的 Legado 兼容 JSON），共抽取 65 个书源：

```bash
$env:RAB_LIVE_SOURCES='D:\sources\yolo.json;D:\sources\xiu2.json'
$env:RAB_LIVE_KEYWORD='剑来'
$env:RAB_LIVE_LIMIT='28'
./gradlew test --tests '*LiveSourceTest*' --no-build-cache
```

结果写入 `build/live-report.txt`。结论：

- **全链路通过（搜索 → 详情 → 目录 → 正文）：1 个**（阅友小说 `http://m.suixkan.com`，搜索 5 条、目录 57 章、正文 478 字、约 1.2s）。
- 其余样本失败原因分三类，均与业务代码无关：
  1. **站点已失效**：DNS 无法解析、连接被拒、接口提示"请输入搜索关键字"；
  2. **反爬挑战**：Cloudflare "Attention Required"、`Redirecting...`、验证码页，静态 HTTP 客户端无法通过；
  3. **依赖完整 Legado JS 桥**：`source.loginUrl`、`{{eval(...)}}`、`java.connect`、`source.getVariable`、webView 等，本项目的轻量规则引擎按设计不实现（README 只承诺 CSS / XPath / JSONPath / `@js:` / 正则）。

因此引擎能力用离线固定样本回归保证，真实源可用性取决于站点与书源本身，属于预期行为。

## 运行冒烟

```powershell
# 隔离数据目录，避免污染 %USERPROFILE%\.readabook
$env:_JAVA_OPTIONS="-Duser.home=D:\tmp\testhome"
.\build\compose\binaries\main\app\Readabook\Readabook.exe
```

- 进程启动 18s 后仍存活，`app.log` 只有一条启动记录，`readabook.db` 正常建立，无异常栈。
- 命令行导入：`Readabook.exe --import sample2.txt` → 输出"已导入：sample2（TXT），40 章"，分章正确。

## 本轮修复要点（摘要）

稳定性：目录越界取章导致 IOOBE、`loadingText` 无 finally 永久转圈、TTS 播放与进程等待无超时、设置每敲一个字就写库、批注在 UI 线程全库读、章节表缺列导致 EPUB 插图/备份恢复失效。

数据正确性：章节表在线迁移（`volume/words/html_path`）、删除书源级联清理、备份前 `wal_checkpoint`、订阅刷新按 URL 复用书源、冲突合并顺序、缓存批量写入。

性能：规则求值文档缓存、搜索并发改信号量、全源巡检 4 路并发 + 单源超时、书源探测合并为单请求。

安全：局域网 OPDS / 书籍下载 / KOSync 进度统一鉴权（`X-Pair-Code` 或 `?code=`）、WebDAV/局域网/更新下载统一超时与重定向策略。

功能补齐：EPUB 插图渲染、划词翻译、跨书问答入口、自定义快捷键解析、TTS 过滤规则与角色音色真正生效。

规则引擎（本轮新增）：`<css>` 标签按规则链求值、整条模板函数直接取值、列表项相对节点求值（`tag.td@text` 不再被 Jsoup 表格重排破坏）、`!0` 排除首项、单引号请求配置回退解析、受限请求头过滤。

清理：删除 6 处无调用代码（`Secrets.mask`、`Backup.restorePreview`、`Audio.tempo`、`Tts.isPlaying`、`AppState.tickSleep`、`Theme.SectionLabel`），并同步去掉 README 中对应的不实描述。

## 产物构建与验证

| 产物 | 结果 | 备注 |
|---|---|---|
| Windows MSI `Readabook-1.0.0.msi` | `./gradlew packageMsi` 成功（jpackage + WiX 3.14） | 115 MB，jpackage 标准安装包 |
| Windows 便携包 `Read-abook-1.0.0-portable-win-x64.zip` | `createDistributable` 产物打包 | 114.6 MB，SHA-256 `EA1B667E…0BDC00` |
| Android `Read-abook-1.0.0-debug.apk` | `assembleDebug` 成功 | 16.1 MB，包名 `com.readabook.readabook`，minSdk 26 / targetSdk 34，debug 签名，`apksigner verify` 通过 |

Android 端除构建外还跑了引擎单测：`./gradlew testDebugUnitTest` → 3 例通过（书源解析兼容数组与包装对象、搜索解析、详情 → 目录 → 正文链路）。

`./gradlew lintDebug` → **0 errors / 25 warnings**（警告均为依赖版本可升级、启动图标的图形提示等非阻塞项）。初版 lint 暴露过一个真问题：`minSdk` 原为 24，但规则引擎用到 `java.util.Base64` 与 `java.time`（API 26 才有），装到 Android 7.x 会 `NoClassDefFoundError`，已把 minSdk 对齐到 26（与 README 的 8.0+ 一致）。

构建环境补充：Android SDK 安装在 `C:\Android\sdk`（cmdline-tools + platform-tools + `platforms;android-34` + `build-tools;34.0.0`），`android/local.properties` 只写 `sdk.dir`，不入库。Android 工程原先缺少 `gradle-wrapper.jar`（被 `.gitignore` 的 `*.jar` 规则吃掉），已补回并加例外规则，否则他人克隆后 `gradlew` 直接报 `ClassNotFoundException`。

## 已知限制

- MSI 仅做构建与目录启动冒烟，未在干净机器上走完整安装/卸载流程。
- Android 为 debug 签名，适合自测与侧载；正式分发需配置 keystore 后 `assembleRelease`。
- 局域网同步与 OPDS 为明文 HTTP，仅应在可信网络开启；凭据虽以 AES-GCM 加密，但密钥与密文同目录，不能抵御对本机数据目录有完全读取权限的攻击者。
