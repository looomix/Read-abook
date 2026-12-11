// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.readabook.AppState
import com.readabook.i18n.I18n
import com.readabook.i18n.Lang
import com.readabook.sync.Pairing
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File

private enum class Category { READING, AUDIO, AI, SYNC, DATA }

@Composable
fun SettingsScreen(state: AppState) {
    var category by remember { mutableStateOf(Category.READING) }
    var aboutOpen by remember { mutableStateOf(false) }
    var lanHost by remember { mutableStateOf("") }

    Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 28.dp)) {
        Column(Modifier.width(150.dp).padding(end = 16.dp)) {
            Text("偏好设置", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(18.dp))
            listOf(
                Category.READING to "阅读", Category.AUDIO to "听书", Category.AI to "AI 伴读",
                Category.SYNC to "同步与书源", Category.DATA to "数据与更新"
            ).forEach { (c, label) ->
                val selected = category == c
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.11f) else Color.Transparent)
                        .clickable { category = c }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
                Spacer(Modifier.height(3.dp))
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { aboutOpen = true }) { Text("关于与声明") }
        }

        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when (category) {
                    Category.READING -> "阅读与排版"
                    Category.AUDIO -> "听书与朗读"
                    Category.AI -> "AI 伴读与技能"
                    Category.SYNC -> "同步、书源与配对"
                    Category.DATA -> "备份、诊断与更新"
                }, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.weight(1f))
                Text("Read abook v${com.readabook.APP_VERSION}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            }
            Spacer(Modifier.height(18.dp))

            state.crashNotice?.let {
                Surface(shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("上次运行发生过异常，可导出诊断包反馈。", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { state.exportDiagnostics() }) { Text("导出") }
                        TextButton(onClick = { state.clearCrashNotice() }) { Text("忽略") }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    when (category) {
                        Category.READING -> ReadingSettings(state)
                        Category.AUDIO -> AudioSettings(state)
                        Category.AI -> AiSettings(state)
                        Category.SYNC -> SyncSettings(state, lanHost) { lanHost = it }
                        Category.DATA -> DataSettings(state)
                    }
                }
            }
        }
    }

    if (aboutOpen) {
        AlertDialog(
            onDismissRequest = { aboutOpen = false },
            confirmButton = { TextButton(onClick = { aboutOpen = false }) { Text("知道了") } },
            title = { Text("关于 Read abook") },
            text = {
                Column {
                    Text("版本 ${com.readabook.APP_VERSION} · 本地优先的纯净阅读器", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "本软件不提供、不内置、不托管任何书源与书籍内容。所有书源均由使用者自行导入，" +
                            "其来源与合法性由使用者自行负责。软件仅提供规则解析、文本渲染与本地管理能力，" +
                            "对第三方站点的内容不享有权利、不承担义务。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
            }
        )
    }
}

@Composable
private fun Section(title: String, caption: String, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(2.dp))
        Text(caption, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun Labeled(label: String, hint: String = "", control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(180.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
        }
        Box(Modifier.weight(1f)) { control() }
    }
}

@Composable
private fun ReadingSettings(state: AppState) {
    val s = state.settings
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("基础排版", "字号、行距、字体与主题") {
            Labeled("字号", "${s.fontSize.toInt()} pt") { SettingSlider(s.fontSize, 14f..30f) { v -> state.saveSettings { it.copy(fontSize = v) } } }
            Labeled("行距", String.format("%.2f 倍", s.lineHeight)) { SettingSlider(s.lineHeight, 1.3f..2.6f) { v -> state.saveSettings { it.copy(lineHeight = v) } } }
            Labeled("段距", String.format("%.1f 行", s.paragraphSpacing)) { SettingSlider(s.paragraphSpacing, 0.2f..1.8f) { v -> state.saveSettings { it.copy(paragraphSpacing = v) } } }
            Labeled("字体", if (s.fontPath.isBlank()) "内置字体" else File(s.fontPath).name) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChoiceChip("宋体", s.fontFamily == "serif") { state.saveSettings { it.copy(fontFamily = "serif") } }
                    Spacer(Modifier.width(8.dp))
                    ChoiceChip("黑体", s.fontFamily == "sans") { state.saveSettings { it.copy(fontFamily = "sans") } }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { pickFont()?.let { f -> state.saveSettings { it.copy(fontPath = f.absolutePath) } } },
                        shape = RoundedCornerShape(9.dp)) { Text("导入字体") }
                    if (s.fontPath.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = { state.saveSettings { it.copy(fontPath = "") } }) { Text("清除") }
                    }
                }
            }
            Labeled("主题") {
                Row {
                    listOf("paper" to "纸白", "sepia" to "米黄", "night" to "夜间").forEach { (k, label) ->
                        ChoiceChip(label, s.theme == k) { state.saveSettings { it.copy(theme = k) } }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
            Labeled("翻页") {
                Row {
                    ChoiceChip("覆盖", s.pageMode == "cover") { state.saveSettings { it.copy(pageMode = "cover") } }
                    Spacer(Modifier.width(8.dp))
                    ChoiceChip("滚动", s.pageMode == "scroll") { state.saveSettings { it.copy(pageMode = "scroll") } }
                }
            }
            Labeled("两端对齐") { SoftSwitch(s.textAlignJustify) { enabled -> state.saveSettings { it.copy(textAlignJustify = enabled) } } }
            Labeled("首行缩进") { SoftSwitch(s.indent) { enabled -> state.saveSettings { it.copy(indent = enabled) } } }
            Labeled("界面深色") { SoftSwitch(state.dark) { state.dark = it } }
            Labeled(I18n.t("settings.language")) {
                Row { Lang.entries.forEach { l ->
                    ChoiceChip(l.label, I18n.of(s.language) == l) { state.saveSettings { it.copy(language = l.code) } }
                    Spacer(Modifier.width(8.dp))
                } }
            }
        }
        Section("阅读模式", "为长时间阅读提供更干净的界面") {
            Labeled("禅模式", "隐藏工具栏与进度条") { SoftSwitch(s.zenMode) { enabled -> state.saveSettings { it.copy(zenMode = enabled) } } }
            Labeled("打字机模式", "当前行保持在视线焦点") { SoftSwitch(s.typewriterMode) { enabled -> state.saveSettings { it.copy(typewriterMode = enabled) } } }
            Labeled("阅读尺", "淡化当前行以上文本") { SoftSwitch(s.readingRuler) { enabled -> state.saveSettings { it.copy(readingRuler = enabled) } } }
            Labeled("粘性章标题", "滚动时保留章节名") { SoftSwitch(s.stickyTitle) { enabled -> state.saveSettings { it.copy(stickyTitle = enabled) } } }
            Labeled("卷分组折叠", "目录中按卷折叠") { SoftSwitch(s.volumeFold) { enabled -> state.saveSettings { it.copy(volumeFold = enabled) } } }
            Labeled("隐私模式", "模糊正文，防旁人窥视") { SoftSwitch(s.privacyMode) { enabled -> state.saveSettings { it.copy(privacyMode = enabled) } } }
            Labeled("自动日夜", "18:00–06:00 自动切夜间") { SoftSwitch(s.autoTheme) { state.toggleAutoTheme(it) } }
            Labeled("中文竖排", "右起竖排，适合古典文学（对 EPUB 富文本生效）") { SoftSwitch(s.verticalLayout) { enabled -> state.saveSettings { it.copy(verticalLayout = enabled) } } }
            Labeled("自动翻页", "按速度滚动，章末自动续下一章") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SoftSwitch(s.autoScrollSpeed > 0f) { on -> state.saveSettings { it.copy(autoScrollSpeed = if (on) 3f else 0f) } }
                    Spacer(Modifier.width(10.dp))
                    Text("${s.autoScrollSpeed.toInt()} 字/秒", style = MaterialTheme.typography.labelSmall)
                }
            }
            Labeled("快捷键", "JSON 覆盖默认键位") {
                OutlinedTextField(value = s.keyBindings, onValueChange = { v -> state.saveSettings { it.copy(keyBindings = v) } },
                    modifier = Modifier.fillMaxWidth().height(70.dp), shape = RoundedCornerShape(9.dp))
            }
        }
        Section("文本工具", "导入时自动清洗，也可在工具箱手动处理") {
            Labeled("繁体输出") { SoftSwitch(s.convertTraditional) { enabled -> state.saveSettings { it.copy(convertTraditional = enabled) } } }
            Labeled("替换规则", "每行：正则 => 新文本") {
                OutlinedTextField(value = s.replaceRules, onValueChange = { v -> state.saveSettings { it.copy(replaceRules = v) } },
                    modifier = Modifier.fillMaxWidth().height(80.dp), shape = RoundedCornerShape(9.dp))
            }
            Labeled("全书搜索正则", "开启后书内搜索按正则解释") { SoftSwitch(s.findRegex) { enabled -> state.setFindRegex(enabled) } }
        }
        Section("EPUB 样式", "#13 自定义 CSS 覆盖字体/行距/段首（对富文本章节生效）") {
            Labeled("自定义 CSS") {
                OutlinedTextField(value = s.customCss, onValueChange = { v -> state.saveSettings { it.copy(customCss = v) } },
                    modifier = Modifier.fillMaxWidth().height(100.dp), shape = RoundedCornerShape(9.dp),
                    placeholder = { Text("body{font-size:1.1em;} p{text-indent:2em;}") })
            }
        }
        Section("主题导入导出", "#17 把外观打包分享") {
            Row {
                OutlinedButton(onClick = { pickSaveFile("readabook-theme", "json")?.let { state.exportTheme(it) } },
                    shape = RoundedCornerShape(9.dp)) { Text("导出主题") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { pickFile()?.let { state.importTheme(it) } },
                    shape = RoundedCornerShape(9.dp)) { Text("导入主题") }
            }
        }
    }
}

@Composable
private fun AudioSettings(state: AppState) {
    val s = state.settings
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("朗读引擎", "系统语音离线可用；Edge 需提供自有凭据；OpenAI 兼容接口需配置地址与密钥") {
            Labeled("引擎") {
                Row {
                    listOf("edge" to "Edge", "system" to "系统", "openai" to "OpenAI").forEach { (k, label) ->
                        ChoiceChip(label, s.ttsEngine == k) { state.saveSettings { it.copy(ttsEngine = k) } }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
            Labeled("音色") {
                OutlinedTextField(value = s.ttsVoice, onValueChange = { v -> state.saveSettings { it.copy(ttsVoice = v) } },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(9.dp))
            }
            Labeled("常用音色", "#42 试听并收藏") {
                Column {
                    com.readabook.tts.Tts.edgeVoices.take(5).forEach { (id, label) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { state.saveSettings { it.copy(ttsVoice = id) } }) { Text("选用") }
                            TextButton(onClick = { state.previewVoice(id) }) { Text("试听") }
                        }
                    }
                }
            }
            Labeled("语速", String.format("%.2f 倍", s.ttsRate)) { SettingSlider(s.ttsRate, 0.6f..1.8f) { v -> state.saveSettings { it.copy(ttsRate = v) } } }
            Labeled("分角色朗读") { SoftSwitch(s.ttsRoleSwitch) { enabled -> state.saveSettings { it.copy(ttsRoleSwitch = enabled) } } }
            Labeled("角色音色", "每行：角色=音色ID") {
                OutlinedTextField(value = s.roleVoices, onValueChange = { v -> state.saveSettings { it.copy(roleVoices = v) } },
                    modifier = Modifier.fillMaxWidth().height(80.dp), shape = RoundedCornerShape(9.dp))
            }
            Labeled("朗读过滤", "每行一条正则，命中即跳过") {
                OutlinedTextField(value = s.ttsFilters, onValueChange = { v -> state.saveSettings { it.copy(ttsFilters = v) } },
                    modifier = Modifier.fillMaxWidth().height(80.dp), shape = RoundedCornerShape(9.dp))
            }
        }
        Section("定时停止", "当前 ${state.sleepRemain} 分钟") {
            Row {
                listOf(15, 30, 45, 60).forEach { m ->
                    OutlinedButton(onClick = { state.startSleep(m) }, shape = RoundedCornerShape(9.dp)) { Text("$m 分钟") }
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(onClick = { state.cancelSleep() }) { Text("取消") }
            }
            Spacer(Modifier.height(6.dp))
            Labeled("结束前渐弱", "#43 定时到点前 8 秒音量渐降") { SoftSwitch(s.sleepFadeOut) { on -> state.saveSettings { it.copy(sleepFadeOut = on) } } }
            Labeled("跨章连续朗读", "#41 读完自动续下一章") { SoftSwitch(s.ttsContinueChapters) { on -> state.saveSettings { it.copy(ttsContinueChapters = on) } } }
        }
        Section("导出音频", "逐段合成后打包为 zip") {
            state.currentBook?.let { book ->
                OutlinedButton(onClick = {
                    pickSaveFile("${book.title}-audio", "zip")?.let { f ->
                        state.scope.launch {
                            val r = com.readabook.tts.Audio.exportChapter(state.store, book.id, state.chapterIndex, state.settings, target = f)
                            state.toast(r.second)
                        }
                    }
                }, shape = RoundedCornerShape(9.dp)) { Text("导出当前章音频") }
            } ?: Text("先打开一本书", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AiSettings(state: AppState) {
    val s = state.settings
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("模型接口", "OpenAI 兼容；本地 Ollama 也可留空 Key") {
            var pMenu by remember { mutableStateOf(false) }
            Labeled("供应商预设", "一键填好地址与模型，再填密钥") {
                Box {
                    OutlinedButton(onClick = { pMenu = true }, shape = RoundedCornerShape(9.dp)) {
                        Text(com.readabook.extras.Extras.provider(s.aiProviderPreset).label)
                    }
                    DropdownMenu(pMenu, onDismissRequest = { pMenu = false }) {
                        com.readabook.extras.Extras.PROVIDERS.forEach { p ->
                            DropdownMenuItem(text = { Text(p.label) }, onClick = {
                                state.applyProvider(p.key); pMenu = false
                            })
                        }
                    }
                }
            }
            Labeled("接口地址") { Field(s.aiBaseUrl, "http://127.0.0.1:11434/v1") { v -> state.saveSettings { it.copy(aiBaseUrl = v) } } }
            Labeled("API Key", "静态加密保存，不明文落库") {
                SecretField(s.aiApiKey, "sk-… / ollama") { v -> state.saveSettings { it.copy(aiApiKey = v) } }
            }
            Labeled("对话模型") { Field(s.aiModel, "gpt-4o-mini / qwen2.5") { v -> state.saveSettings { it.copy(aiModel = v) } } }
            Labeled("向量模型", "留空用默认 embedding 模型") { Field(s.aiEmbedModel, "text-embedding-3-small") { v -> state.saveSettings { it.copy(aiEmbedModel = v) } } }
            Labeled("嵌入端点", "#26 独立 embedding 服务；留空回落生成端点或本地 n-gram") {
                Field(s.embedBaseUrl, "http://127.0.0.1:11434/v1") { v -> state.saveSettings { it.copy(embedBaseUrl = v) } }
            }
            Labeled("嵌入密钥", "独立端点需要时填写") {
                SecretField(s.embedApiKey, "sk-…") { v -> state.saveSettings { it.copy(embedApiKey = v) } }
            }
            Labeled("本地嵌入", "无 Key 也能检索，零外传") { SoftSwitch(s.localEmbedding) { enabled -> state.saveSettings { it.copy(localEmbedding = enabled) } } }
            Labeled("防剧透：仅索引已读", "关闭则全书可检索（可能剧透）") {
                SoftSwitch(!s.indexFullBook) { on -> state.saveSettings { it.copy(indexFullBook = !on) } }
            }
        }
        Section("伴读提示词", "防剧透约束始终生效") {
            OutlinedTextField(value = s.aiPersona, onValueChange = { v -> state.saveSettings { it.copy(aiPersona = v) } },
                modifier = Modifier.fillMaxWidth().height(100.dp), shape = RoundedCornerShape(9.dp))
            Labeled("引用严格校验") { SoftSwitch(s.citationStrict) { enabled -> state.saveSettings { it.copy(citationStrict = enabled) } } }
            Labeled("笔记标签", "#34 逗号分隔；导出 Anki/Obsidian 时作为标签") {
                Field(s.noteTags, "阅读,写作") { v -> state.saveSettings { it.copy(noteTags = v) } }
            }
        }
        Section("技能模板", "自定义提示词，一键切换") {
            state.skills.forEach { skill ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = s.activeSkill == skill.id, onClick = { state.saveSettings { it.copy(activeSkill = skill.id) } })
                    Column(Modifier.weight(1f)) {
                        Text(skill.name, style = MaterialTheme.typography.bodyMedium)
                        Text(skill.prompt.take(60), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    }
                    if (!skill.builtin) IconButton(onClick = { state.removeSkill(skill.id) }) { Text("×") }
                }
            }
            var name by remember { mutableStateOf("") }
            var prompt by remember { mutableStateOf("") }
            OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, placeholder = { Text("技能名称") }, shape = RoundedCornerShape(9.dp))
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth().height(70.dp),
                placeholder = { Text("提示词内容") }, shape = RoundedCornerShape(9.dp))
            Spacer(Modifier.height(6.dp))
            Button(onClick = { state.addSkill(name, prompt); name = ""; prompt = "" }, shape = RoundedCornerShape(9.dp)) { Text("添加技能") }
        }
    }
}

@Composable
private fun SyncSettings(state: AppState, lanHost: String, setHost: (String) -> Unit) {
    val s = state.settings
    var code by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }
    var subName by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("搜索与一键换源", "渐进展示：书源逐个返回即刷新，不必等最慢的源") {
            Labeled("渐进式展示", "关闭则等全部书源返回后一次性显示") {
                SoftSwitch(s.progressiveSearch) { enabled -> state.saveSettings { it.copy(progressiveSearch = enabled) } }
            }
            Labeled("搜索并发数", "${s.searchConcurrency} 个书源同时请求") {
                Slider(
                    value = s.searchConcurrency.toFloat(),
                    onValueChange = { v -> state.saveSettings { it.copy(searchConcurrency = v.toInt().coerceIn(1, 32)) } },
                    valueRange = 1f..32f
                )
            }
            Labeled("单次搜索书源上限", "${s.maxSourcesPerSearch} 个") {
                Slider(
                    value = s.maxSourcesPerSearch.toFloat(),
                    onValueChange = { v -> state.saveSettings { it.copy(maxSourcesPerSearch = v.toInt().coerceIn(1, 200)) } },
                    valueRange = 5f..200f
                )
            }
            Text("一键换源：阅读页顶部「换源」按钮，按书名在其他书源查找并保留阅读进度。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        }
        Section("WebDAV", "跨网络接力；备份内容可选择加密") {
            Labeled("地址") { Field(s.webdavUrl, "https://dav.example.com") { v -> state.saveSettings { it.copy(webdavUrl = v) } } }
            Labeled("账号") { Field(s.webdavUser, "user") { v -> state.saveSettings { it.copy(webdavUser = v) } } }
            Labeled("密码") { SecretField(s.webdavPass, "password") { v -> state.saveSettings { it.copy(webdavPass = v) } } }
            Labeled("备份加密口令", "至少 8 位；留空则明文上传") {
                SecretField(s.syncEncryptPass, "至少 8 位") { v -> state.saveSettings { it.copy(syncEncryptPass = v) } }
            }
            Labeled("强制 TLS", "#45 开启后拒绝 http 明文同步，保护凭据") { SoftSwitch(s.tlsRequired) { on -> state.saveSettings { it.copy(tlsRequired = on) } } }
            Labeled("自动同步", "每 ${s.autoSyncMinutes} 分钟") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SoftSwitch(s.autoSync) { enabled -> state.saveSettings { it.copy(autoSync = enabled) } }
                    Spacer(Modifier.width(12.dp))
                    Text("${s.autoSyncMinutes} 分钟", style = MaterialTheme.typography.labelSmall)
                }
            }
            Labeled("手动") {
                Row {
                    OutlinedButton(onClick = { state.syncPull() }, shape = RoundedCornerShape(9.dp)) { Text("拉取") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { state.syncPush() }, shape = RoundedCornerShape(9.dp)) { Text("上传") }
                }
            }
        }
        Section("KOSync 兼容", "#48 对接第三方 KOReader 同步服务器（墨水屏用户）") {
            Labeled("服务器地址") { Field(s.kosyncUrl, "https://kosync.example.com") { v -> state.saveSettings { it.copy(kosyncUrl = v) } } }
            Labeled("账号") { Field(s.kosyncUser, "user") { v -> state.saveSettings { it.copy(kosyncUser = v) } } }
            Labeled("密钥") { SecretField(s.kosyncPass, "password") { v -> state.saveSettings { it.copy(kosyncPass = v) } } }
        }
        Section("局域网接力", "同一 Wi-Fi 下输入对方地址与配对码") {
            Labeled("对端") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = lanHost, onValueChange = setHost, singleLine = true,
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(9.dp), placeholder = { Text("192.168.1.10") })
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(value = code, onValueChange = { code = it }, singleLine = true,
                        modifier = Modifier.width(100.dp), shape = RoundedCornerShape(9.dp), placeholder = { Text("配对码") })
                }
            }
            Labeled("操作") {
                Row {
                    OutlinedButton(onClick = { state.lanPullDelta(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("增量") }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = { state.lanPull(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("全量") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { state.lanPush(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("推送") }
                }
            }
            PairingSettings(state)
        }
        Section("书源订阅", "订阅地址返回 Legado 兼容 JSON") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = subUrl, onValueChange = { subUrl = it }, modifier = Modifier.weight(1f),
                    singleLine = true, placeholder = { Text("https://…/sources.json") }, shape = RoundedCornerShape(9.dp))
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(value = subName, onValueChange = { subName = it }, modifier = Modifier.width(110.dp),
                    singleLine = true, placeholder = { Text("名称") }, shape = RoundedCornerShape(9.dp))
                Spacer(Modifier.width(6.dp))
                Button(onClick = { state.addSubscription(subUrl, subName); subUrl = ""; subName = "" }, shape = RoundedCornerShape(9.dp)) { Text("添加") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { state.refreshSubscriptions() }, shape = RoundedCornerShape(9.dp)) { Text("刷新全部订阅") }
            state.subscriptions.forEach { sub ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sub.name} · ${sub.count} 个源", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { state.removeSubscription(sub.url) }) { Text("移除") }
                }
            }
        }
    }
}

@Composable
private fun PairingSettings(state: AppState) {
    val info = remember(state.pairCodeState) { state.pairInfo() }
    if (state.pairCodeState.isBlank()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("配对服务未运行。启动后仅在本机 8765 端口开放局域网访问。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { state.startPairing() }, shape = RoundedCornerShape(9.dp)) { Text("启动") }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        QrImage(info.payload, 150)
        Spacer(Modifier.width(18.dp))
        Column {
            Text("配对码 ${info.code}", style = MaterialTheme.typography.titleMedium)
            Text(info.hosts.firstOrNull()?.let { "$it:${info.port}" } ?: "没有可用局域网地址",
                style = MaterialTheme.typography.bodySmall)
            Text("同一 Wi-Fi 下用 Android 端扫描或手动输入。", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun DataSettings(state: AppState) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("备份与离线包", "所有内容默认只存本机") {
            Labeled("全量备份") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickSaveFile("read-abook-backup", "zip")?.let { state.createBackup(it) } },
                        shape = RoundedCornerShape(9.dp)) { Text("备份到 zip") }
                    Spacer(Modifier.width(8.dp))
                    SoftSwitch(state.settings.backupIncludeLocalBooks) { v -> state.saveSettings { it.copy(backupIncludeLocalBooks = v) } }
                    Text("含本地书资源", style = MaterialTheme.typography.labelSmall)
                }
            }
            Labeled("离线包") {
                OutlinedButton(onClick = { pickBookFile()?.let { state.importOffline(it) } },
                    shape = RoundedCornerShape(9.dp)) { Text("从 zip 恢复整书") }
            }
            Labeled("本地目录") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.store.dir.absolutePath, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = { runCatching { Desktop.getDesktop().open(File(state.store.dir.absolutePath)) } },
                        shape = RoundedCornerShape(9.dp)) { Text("打开") }
                }
            }
        }
        Section("维护", "缓存可随时重建") {
            Labeled("正文缓存") { OutlinedButton(onClick = { state.clearCache() }, shape = RoundedCornerShape(9.dp)) { Text("清空") } }
            Labeled("诊断") {
                Row {
                    OutlinedButton(onClick = { state.runSelfCheck() }, shape = RoundedCornerShape(9.dp)) { Text("自检") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { state.exportDiagnostics() }, shape = RoundedCornerShape(9.dp)) { Text("导出诊断包") }
                }
            }
            state.checks.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(if (c.ok) "●" else "○", color = if (c.ok) Palette.Ink else Palette.Terracotta,
                        style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(8.dp))
                    Text(c.name, Modifier.width(110.dp), style = MaterialTheme.typography.labelMedium)
                    Text(c.detail, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                }
            }
        }
        Section("更新", "下载后强制 SHA-256 校验") {
            Labeled("发布信息") { Field(state.settings.updateFeed, "https://…/release.json") { v -> state.saveSettings { it.copy(updateFeed = v) } } }
            Labeled("检查") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { state.checkUpdate() }, enabled = !state.updateBusy,
                        shape = RoundedCornerShape(9.dp)) { Text(if (state.updateBusy) "检查中…" else "检查更新") }
                    state.updateInfo?.let { info ->
                        Spacer(Modifier.width(10.dp))
                        Text("新版本 ${info.version}", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { state.downloadUpdate() }, shape = RoundedCornerShape(9.dp)) { Text("下载并校验") }
                        state.updateFile?.let {
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { state.installUpdate() }, shape = RoundedCornerShape(9.dp)) { Text("安装") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrImage(payload: String, size: Int) {
    val matrix = remember(payload, size) { Pairing.qrMatrix(payload, size) }
    if (matrix == null) {
        Text("内容过长，请手动输入地址与配对码", style = MaterialTheme.typography.labelSmall)
        return
    }
    val side = kotlin.math.sqrt(matrix.size.toFloat()).toInt()
    Canvas(Modifier.size(size.dp)) { drawQr(matrix, side) }
}

private fun DrawScope.drawQr(matrix: BooleanArray, side: Int) {
    val cell = size.width / side
    for (y in 0 until side) for (x in 0 until side) {
        if (!matrix[y * side + x]) continue
        drawRect(color = Color(0xFF161616),
            topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell),
            size = androidx.compose.ui.geometry.Size(cell + 0.6f, cell + 0.6f))
    }
}

private fun pickFont(): File? {
    val chooser = javax.swing.JFileChooser()
    chooser.fileFilter = object : javax.swing.filechooser.FileFilter() {
        override fun accept(f: File) = f.isDirectory || f.extension.lowercase() in setOf("ttf", "otf")
        override fun getDescription() = "字体文件 (*.ttf, *.otf)"
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

@Composable
private fun SoftSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = Palette.Ink,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = MaterialTheme.colorScheme.outline,
            uncheckedBorderColor = MaterialTheme.colorScheme.outline))
}

@Composable
private fun SettingSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.width(280.dp),
        colors = SliderDefaults.colors(thumbColor = Palette.Ink, activeTrackColor = Palette.Ink,
            inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)))
}

@Composable
private fun Field(value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, singleLine = true,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp),
        placeholder = { Text(placeholder, style = MaterialTheme.typography.labelSmall) })
}

@Composable
private fun SecretField(value: String, placeholder: String, onChange: (String) -> Unit) {
    var draft by remember(value) { mutableStateOf(value) }
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = draft, onValueChange = { draft = it; onChange(it) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp),
        visualTransformation = if (reveal) androidx.compose.ui.text.input.VisualTransformation.None
        else PasswordVisualTransformation(),
        placeholder = { Text(placeholder, style = MaterialTheme.typography.labelSmall) },
        trailingIcon = { TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "隐藏" else "显示") } }
    )
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(label, modifier = Modifier.clip(RoundedCornerShape(8.dp))
        .background(if (selected) Palette.Ink.copy(alpha = 0.12f) else Color.Transparent)
        .border(1.dp, if (selected) Palette.Ink.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            RoundedCornerShape(8.dp))
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
}
