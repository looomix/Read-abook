// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Canvas
import com.readabook.i18n.I18n
import com.readabook.i18n.Lang
import com.readabook.sync.Pairing
import androidx.compose.ui.unit.dp
import com.readabook.AppState
import java.awt.Desktop
import java.io.File

@Composable
fun SettingsScreen(state: AppState) {
    var lanHost by remember { mutableStateOf("") }
    var aboutOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
        PageHeader("PREFERENCES", I18n.t("settings.title"), I18n.t("settings.subtitle")) {
            TextButton(onClick = { aboutOpen = true }) { Text("关于与声明") }
        }
        Spacer(Modifier.height(20.dp))

        state.crashNotice?.let {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("上次运行时发生过异常，可以导出诊断包反馈。", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { state.exportDiagnostics() }) { Text("导出") }
                    TextButton(onClick = { state.clearCrashNotice() }) { Text("忽略") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { ReadingSettings(state) }
            item { TtsSettings(state) }
            item { AiSettings(state) }
            item { SyncSettings(state, lanHost, { lanHost = it }) }
            item { PairingSettings(state) }
            item { UpdateSettings(state) }
            item { DataSettings(state) }
        }
    }

    if (aboutOpen) {
        AlertDialog(
            onDismissRequest = { aboutOpen = false },
            confirmButton = { TextButton(onClick = { aboutOpen = false }) { Text("知道了") } },
            title = { Text("关于 Read a book") },
            text = {
                Column {
                    Text("版本 0.1.0 · 本地优先的纯净阅读壳", style = MaterialTheme.typography.bodyMedium)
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
        Spacer(Modifier.height(16.dp))
        content()
    }
}

@Composable
private fun Labeled(label: String, hint: String = "", control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(190.dp)) {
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
    Section("阅读", "排版直接影响长时间阅读的舒适度") {
        Labeled("字号", "${s.fontSize.toInt()} pt") {
            SettingSlider(s.fontSize, 14f..30f) { v -> state.saveSettings { it.copy(fontSize = v) } }
        }
        Labeled("行距", String.format("%.2f 倍", s.lineHeight)) {
            SettingSlider(s.lineHeight, 1.3f..2.6f) { v -> state.saveSettings { it.copy(lineHeight = v) } }
        }
        Labeled("段距", String.format("%.1f 行", s.paragraphSpacing)) {
            SettingSlider(s.paragraphSpacing, 0.2f..1.8f) { v -> state.saveSettings { it.copy(paragraphSpacing = v) } }
        }
        Labeled("字体", if (s.fontPath.isBlank()) "内置字体" else File(s.fontPath).name) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChoiceChip("宋体", s.fontFamily == "serif") { state.saveSettings { it.copy(fontFamily = "serif") } }
                Spacer(Modifier.width(8.dp))
                ChoiceChip("黑体", s.fontFamily == "sans") { state.saveSettings { it.copy(fontFamily = "sans") } }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    pickFont()?.let { f -> state.saveSettings { it.copy(fontPath = f.absolutePath) } }
                }, shape = RoundedCornerShape(9.dp)) { Text("导入字体") }
                if (s.fontPath.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = { state.saveSettings { it.copy(fontPath = "") } }) { Text("清除") }
                }
            }
        }
        Labeled("两端对齐") {
            SoftSwitch(s.textAlignJustify) { v -> state.saveSettings { it.copy(textAlignJustify = v) } }
        }
        Labeled("首行缩进") {
            SoftSwitch(s.indent) { v -> state.saveSettings { it.copy(indent = v) } }
        }
        Labeled("夜间模式") {
            SoftSwitch(state.dark) { state.dark = it }
        }
        Labeled(I18n.t("settings.language")) {
            Row {
                Lang.entries.forEach { l ->
                    ChoiceChip(l.label, I18n.of(s.language) == l) { state.saveSettings { it.copy(language = l.code) } }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Labeled("翻页", "覆盖式按页翻，滚动式连续读") {
            Row {
                ChoiceChip("覆盖", s.pageMode == "cover") { state.saveSettings { it.copy(pageMode = "cover") } }
                Spacer(Modifier.width(8.dp))
                ChoiceChip("滚动", s.pageMode == "scroll") { state.saveSettings { it.copy(pageMode = "scroll") } }
            }
        }
    }
}

@Composable
private fun TtsSettings(state: AppState) {
    val s = state.settings
    Section("听书", "Edge 音色自然，系统语音可离线兜底") {
        Labeled("引擎") {
            Row {
                listOf("edge" to "Edge", "system" to "系统", "openai" to "OpenAI").forEach { (k, label) ->
                    ChoiceChip(label, s.ttsEngine == k) { state.saveSettings { it.copy(ttsEngine = k) } }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Labeled("音色", "点选即用，也可手填") {
            Column {
                Row {
                    com.readabook.tts.Tts.edgeVoices.take(3).forEach { (id, label) ->
                        ChoiceChip(label.substringBefore(" ·"), s.ttsVoice == id) {
                            state.saveSettings { it.copy(ttsVoice = id) }
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = s.ttsVoice, onValueChange = { v -> state.saveSettings { it.copy(ttsVoice = v) } },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(9.dp)
                )
            }
        }
        Labeled("语速", String.format("%.2f 倍", s.ttsRate)) {
            SettingSlider(s.ttsRate, 0.6f..1.8f) { v -> state.saveSettings { it.copy(ttsRate = v) } }
        }
        Labeled("分角色朗读", "按引号识别旁白与对话，自动换音色") {
            SoftSwitch(s.ttsRoleSwitch) { v -> state.saveSettings { it.copy(ttsRoleSwitch = v) } }
        }
    }
}

@Composable
private fun AiSettings(state: AppState) {
    val s = state.settings
    Section("AI 伴读", "OpenAI 兼容协议；本地 Ollama 也可") {
        Labeled("接口地址") {
            Field(s.aiBaseUrl, "http://127.0.0.1:11434/v1") { v -> state.saveSettings { it.copy(aiBaseUrl = v) } }
        }
        Labeled("API Key") {
            Field(s.aiApiKey, "sk-… / ollama") { v -> state.saveSettings { it.copy(aiApiKey = v) } }
        }
        Labeled("对话模型") { Field(s.aiModel, "gpt-4o-mini / qwen2.5") { v -> state.saveSettings { it.copy(aiModel = v) } } }
        Labeled("向量模型") { Field(s.aiEmbedModel, "text-embedding-3-small") { v -> state.saveSettings { it.copy(aiEmbedModel = v) } } }
        Labeled("伴读角色", "决定回答的语气与边界") {
            OutlinedTextField(
                value = s.aiPersona,
                onValueChange = { v -> state.saveSettings { it.copy(aiPersona = v) } },
                modifier = Modifier.fillMaxWidth().height(88.dp),
                shape = RoundedCornerShape(9.dp)
            )
        }
    }
}

@Composable
private fun SyncSettings(state: AppState, lanHost: String, setHost: (String) -> Unit) {
    val s = state.settings
    Section("同步", "局域网直连用于接力，WebDAV 用于跨网络") {
        Labeled("WebDAV 地址") { Field(s.webdavUrl, "https://dav.example.com/readabook") { v -> state.saveSettings { it.copy(webdavUrl = v) } } }
        Labeled("账号") { Field(s.webdavUser, "user") { v -> state.saveSettings { it.copy(webdavUser = v) } } }
        Labeled("密码") { Field(s.webdavPass, "password") { v -> state.saveSettings { it.copy(webdavPass = v) } } }
        Labeled("备份加密口令", "留空则明文上传；填了只存密文") {
            Field(s.syncEncryptPass, "至少 8 位") { v -> state.saveSettings { it.copy(syncEncryptPass = v) } }
        }
        Labeled("手动同步") {
            Row {
                OutlinedButton(onClick = { state.syncPull() }, shape = RoundedCornerShape(9.dp)) { Text("拉取") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { state.syncPush() }, shape = RoundedCornerShape(9.dp)) { Text("上传") }
            }
        }
        Labeled("局域网对端", "填对方 IP 与其配对码") {
            var code by remember { mutableStateOf("") }
            Row {
                OutlinedTextField(value = lanHost, onValueChange = setHost, singleLine = true,
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(9.dp),
                    placeholder = { Text("192.168.1.10") })
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(value = code, onValueChange = { code = it }, singleLine = true,
                    modifier = Modifier.width(110.dp), shape = RoundedCornerShape(9.dp),
                    placeholder = { Text("配对码") })
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { state.lanPullDelta(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("增量") }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = { state.lanPull(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("全量") }
                Spacer(Modifier.width(6.dp))
                Button(onClick = { state.lanPush(lanHost, code) }, shape = RoundedCornerShape(9.dp)) { Text("推") }
            }
        }
    }
}

@Composable
private fun PairingSettings(state: AppState) {
    val info = remember(state.pairCodeState) { state.pairInfo() }
    Section(I18n.t("settings.pairing"), I18n.t("settings.pairing.cap")) {
        if (state.pairCodeState.isBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("配对服务未运行。点击启动，会在本机 8765 端口开一个只走局域网的服务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { state.startPairing() }, shape = RoundedCornerShape(9.dp)) {
                    Text("启动配对服务")
                }
            }
            return@Section
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            QrImage(info.payload, 190)
            Spacer(Modifier.width(20.dp))
            Column {
                Text("配对码 ${info.code}", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    info.hosts.firstOrNull()?.let { "地址 $it:${info.port}" } ?: "没有找到可用的局域网地址，检查网络连接",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(8.dp))
                Text("Android 端：在同一 Wi-Fi 下输入上面的地址与配对码，先「全量」再「增量」。配对码每次启动都会变。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                if (info.hosts.size > 1) {
                    Spacer(Modifier.height(4.dp))
                    Text("其他地址：${info.hosts.drop(1).joinToString("，")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun QrImage(payload: String, size: Int) {
    val matrix = remember(payload, size) { Pairing.qrMatrix(payload, size) }
    if (matrix == null) {
        Text("内容过长，无法生成二维码，请手动输入", style = MaterialTheme.typography.labelSmall)
        return
    }
    val side = kotlin.math.sqrt(matrix.size.toFloat()).toInt()
    Canvas(Modifier.size(size.dp)) {
        drawQr(matrix, side)
    }
}

/** 逐个模块画黑方块；不做抗锯齿缩放，扫码识别率更稳。 */
private fun DrawScope.drawQr(matrix: BooleanArray, side: Int) {
    val cell = this.size.width / side
    for (y in 0 until side) for (x in 0 until side) {
        if (!matrix[y * side + x]) continue
        drawRect(
            color = Color(0xFF161616),
            topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell),
            size = androidx.compose.ui.geometry.Size(cell + 0.6f, cell + 0.6f)
        )
    }
}

@Composable
private fun UpdateSettings(state: AppState) {
    val s = state.settings
    Section(I18n.t("settings.update"), I18n.t("settings.update.cap")) {
        Labeled("发布信息地址", "指向 release.json") {
            Field(s.updateFeed, "https://example.com/readabook/release.json") { v ->
                state.saveSettings { it.copy(updateFeed = v) }
            }
        }
        Labeled("版本", "当前 ${com.readabook.APP_VERSION}") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { state.checkUpdate() }, enabled = !state.updateBusy,
                    shape = RoundedCornerShape(9.dp)) {
                    Text(if (state.updateBusy) "检查中…" else "检查更新")
                }
                state.updateInfo?.let { info ->
                    Spacer(Modifier.width(12.dp))
                    Text("新版本 ${info.version}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        runCatching { Desktop.getDesktop().browse(java.net.URI(info.url)) }
                    }) { Text("打开发布页") }
                }
            }
        }
        if (state.updateInfo?.notes?.isNotBlank() == true) {
            Spacer(Modifier.height(4.dp))
            Text(state.updateInfo!!.notes, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun DataSettings(state: AppState) {
    Section("数据", "所有内容只存在本机，不上传任何服务器") {
        Labeled("本地目录") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.store.dir.absolutePath, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = {
                    runCatching { Desktop.getDesktop().open(File(state.store.dir.absolutePath)) }
                }, shape = RoundedCornerShape(9.dp)) { Text("打开") }
            }
        }
        Labeled("书源自动巡检", "启动时与每 ${state.settings.checkIntervalHours} 小时检测一次") {
            SoftSwitch(state.settings.autoCheckSource) { v -> state.saveSettings { it.copy(autoCheckSource = v) } }
        }
        Labeled("正文缓存", "章节缓存可随时重建") {
            OutlinedButton(onClick = { state.clearCache() }, shape = RoundedCornerShape(9.dp)) { Text("清空缓存") }
        }
        Labeled("诊断") {
            Row {
                OutlinedButton(onClick = { state.runSelfCheck() }, shape = RoundedCornerShape(9.dp)) { Text("自检") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { state.exportDiagnostics() }, shape = RoundedCornerShape(9.dp)) { Text("导出诊断包") }
            }
        }
        if (state.checks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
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
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = Palette.Ink,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = MaterialTheme.colorScheme.outline,
            uncheckedBorderColor = MaterialTheme.colorScheme.outline
        )
    )
}

@Composable
private fun SettingSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        modifier = Modifier.width(300.dp),
        colors = SliderDefaults.colors(
            thumbColor = Palette.Ink,
            activeTrackColor = Palette.Ink,
            inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    )
}

@Composable
private fun Field(value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp),
        placeholder = { Text(placeholder, style = MaterialTheme.typography.labelSmall) }
    )
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) Palette.Ink.copy(alpha = 0.12f) else Color.Transparent)
            .border(1.dp, if (selected) Palette.Ink.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    )
}
