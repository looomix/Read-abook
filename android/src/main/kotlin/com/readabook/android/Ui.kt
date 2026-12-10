// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.BookSource
import com.readabook.model.SearchResult

private val Paper = Color(0xFFFAF7F0)
private val Night = Color(0xFF15171B)
private val Brass = Color(0xFF8A6A2F)

@Composable
fun AppRoot(ui: AppUi, onPickTxt: () -> Unit) {
    val s = ui.settings
    val dark = s.theme == "night"
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(primary = Brass, background = Night, surface = Color(0xFF1C1F24))
        else lightColorScheme(primary = Brass, background = Paper, surface = Color(0xFFFFFFFF))
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (ui.readerOpen) Reader(ui)
            else Scaffold(
                bottomBar = { BottomBar(ui) },
                containerColor = MaterialTheme.colorScheme.background
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (ui.tab) {
                        Tab.SHELF -> Shelf(ui, onPickTxt)
                        Tab.SEARCH -> Discover(ui)
                        Tab.SOURCES -> Sources(ui)
                        Tab.SETTINGS -> Preferences(ui)
                    }
                }
            }
            ui.message?.let { msg ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Surface(
                        Modifier.padding(bottom = 84.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.inverseSurface
                    ) {
                        Text(msg, Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(ui: AppUi) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        listOf(
            Triple(Tab.SHELF, Icons.AutoMirrored.Outlined.LibraryBooks, "书架"),
            Triple(Tab.SEARCH, Icons.Outlined.Search, "找书"),
            Triple(Tab.SOURCES, Icons.Outlined.Dns, "书源"),
            Triple(Tab.SETTINGS, Icons.Outlined.Tune, "设置")
        ).forEach { (t, icon, label) ->
            NavigationBarItem(
                selected = ui.tab == t,
                onClick = { ui.tab = t },
                icon = { Icon(icon, label) },
                label = { Text(label, fontSize = 12.sp) }
            )
        }
    }
}

// ---------------- 书架 ----------------

@Composable
private fun Shelf(ui: AppUi, onPickTxt: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("书架", fontSize = 22.sp, fontFamily = FontFamily.Serif)
                Text("共 ${ui.books.size} 本 · 无内置书源", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
            OutlinedButton(onClick = onPickTxt, shape = RoundedCornerShape(9.dp)) {
                Icon(Icons.Outlined.FileOpen, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("导入 TXT", fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (ui.books.isEmpty()) {
            Empty("书架还是空的", "去「书源」导入一份书源，然后在「找书」里搜索；也可以直接导入本地 TXT。")
            return
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ui.books, key = { it.id }) { b ->
                Card(
                    Modifier.fillMaxWidth().clickable { ui.openBook(b) },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp, 60.dp).background(Brass.copy(alpha = 0.12f), RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) { Text(b.title.take(2), fontSize = 14.sp, color = Brass) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (b.author.ifBlank { if (b.kind == BookKind.LOCAL) "本地" else "佚名" }) +
                                    " · 第 ${(ui.store.progress(b.id)?.chapterIndex ?: 0) + 1} 章",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                        IconButton(onClick = { ui.store.deleteBook(b.id); ui.reload() }) {
                            Icon(Icons.Outlined.DeleteOutline, "移除", Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 找书 ----------------

@Composable
private fun Discover(ui: AppUi) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text("找书", fontSize = 22.sp, fontFamily = FontFamily.Serif)
        Text("在 ${ui.sources.count { it.enabled }} 个书源里并发搜索", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = ui.query, onValueChange = { ui.query = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("书名 / 作者") },
            shape = RoundedCornerShape(10.dp),
            trailingIcon = {
                TextButton(onClick = { ui.search() }) { Text("搜索") }
            }
        )
        Spacer(Modifier.height(12.dp))
        when {
            ui.searching -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text("正在并发检索…", fontSize = 13.sp)
            }
            ui.results.isEmpty() -> Empty("还没有结果", "输入关键词回车。若一直为空，多半是书源失效。")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.results, key = { it.sourceId + it.bookUrl }) { r ->
                    ResultRow(ui, r)
                }
            }
        }
    }
}

@Composable
private fun ResultRow(ui: AppUi, r: SearchResult) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(r.author.ifBlank { null }, r.sourceName, r.lastChapter.ifBlank { null })
                        .joinToString(" · "),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = { ui.addToShelf(r) { b -> ui.openBook(b) } }) { Text("阅读") }
        }
    }
}

// ---------------- 书源 ----------------

@Composable
private fun Sources(ui: AppUi) {
    var showImport by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("书源", fontSize = 22.sp, fontFamily = FontFamily.Serif)
                Text("壳不自带、不托管任何书源", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
            Button(onClick = { showImport = true }, shape = RoundedCornerShape(9.dp)) { Text("导入") }
        }
        Spacer(Modifier.height(12.dp))
        if (ui.sources.isEmpty()) {
            Empty("没有书源", "粘贴一份书源 JSON 即可开始。软件只提供规则解析能力。")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.sources, key = { it.localId }) { s ->
                    SourceRow(ui, s)
                }
            }
        }
    }
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("导入书源") },
            text = {
                OutlinedTextField(
                    value = paste, onValueChange = { paste = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = { Text("粘贴书源 JSON（数组或单个对象）") },
                    shape = RoundedCornerShape(9.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ui.importSources(paste); paste = ""; showImport = false
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SourceRow(ui: AppUi, s: BookSource) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(11.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.origin + if (s.enabled) "" else " · 已停用", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            }
            Switch(checked = s.enabled, onCheckedChange = { ui.toggleSource(s) })
            IconButton(onClick = { ui.deleteSource(s) }) {
                Icon(Icons.Outlined.DeleteOutline, "删除", Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            }
        }
    }
}

// ---------------- 设置 ----------------

@Composable
private fun Preferences(ui: AppUi) {
    var about by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)
        .verticalScroll(rememberScrollState())) {
        Text("设置", fontSize = 22.sp, fontFamily = FontFamily.Serif)
        Text("阅读、朗读与外观", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        Spacer(Modifier.height(16.dp))

        SectionCard("阅读") {
            Text("字号 ${ui.settings.fontSize.toInt()}", fontSize = 13.sp)
            Slider(value = ui.settings.fontSize, onValueChange = { v -> ui.saveSettings { it.copy(fontSize = v) } },
                valueRange = 14f..28f)
            Text("行距 ${String.format(java.util.Locale.US, "%.2f", ui.settings.lineHeight)}", fontSize = 13.sp)
            Slider(value = ui.settings.lineHeight, onValueChange = { v -> ui.saveSettings { it.copy(lineHeight = v) } },
                valueRange = 1.3f..2.4f)
            Text("外观", fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row {
                listOf("paper" to "纸白", "sepia" to "米黄", "night" to "夜间").forEach { (k, label) ->
                    FilterChip(selected = ui.settings.theme == k, onClick = { ui.saveSettings { it.copy(theme = k) } },
                        label = { Text(label, fontSize = 12.sp) })
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard("朗读") {
            Text("语速 ${String.format(java.util.Locale.US, "%.2f", ui.settings.ttsRate)}", fontSize = 13.sp)
            Slider(value = ui.settings.ttsRate, onValueChange = { v -> ui.saveSettings { it.copy(ttsRate = v) } },
                valueRange = 0.6f..1.6f)
            Text("使用系统 TTS，可离线；朗读时正文按段落高亮。", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
        }
        Spacer(Modifier.height(12.dp))
        SectionCard("关于") {
            Text("版本 1.0.0 · Read abook 本地优先阅读器", fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "本软件不提供、不内置、不托管任何书源与书籍内容。所有书源均由使用者自行导入，" +
                    "其来源与合法性由使用者自行负责。软件仅提供规则解析、文本渲染与本地管理能力，" +
                    "对第三方站点的内容不享有权利、不承担义务。",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { about = true }) { Text("完整声明") }
        }
    }
    if (about) {
        AlertDialog(
            onDismissRequest = { about = false },
            title = { Text("免责声明") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(DISCLAIMER, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { about = false }) { Text("知道了") } }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

// ---------------- 阅读 ----------------

@Composable
private fun Reader(ui: AppUi) {
    val s = ui.settings
    val bg = when (s.theme) {
        "night" -> Night
        "sepia" -> Color(0xFFF4EAD6)
        else -> Paper
    }
    val fg = if (s.theme == "night") Color(0xFFCFCCC4) else Color(0xFF232323)
    val parts = remember(ui.text) { ui.text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotBlank() } }

    Column(Modifier.fillMaxSize().background(bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.closeReader() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = fg.copy(alpha = 0.6f))
            }
            Column(Modifier.weight(1f)) {
                Text(ui.current?.title ?: "", fontSize = 14.sp, color = fg, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(ui.chapters.getOrNull(ui.chapterIndex)?.title ?: "", fontSize = 11.sp,
                    color = fg.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { ui.tocOpen = true }) { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, "目录", tint = fg.copy(alpha = 0.6f)) }
            IconButton(onClick = { ui.toggleTts() }) {
                Icon(if (ui.ttsPlaying) Icons.Outlined.StopCircle else Icons.Outlined.Headphones, "朗读",
                    tint = if (ui.ttsPlaying) Brass else fg.copy(alpha = 0.6f))
            }
        }
        if (ui.loadingText) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        }
        if (parts.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (ui.loadingText) "正在取正文…" else "这里是空的，换一章或检查书源。", color = fg.copy(alpha = 0.6f))
            }
        } else {
            LazyColumn(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                itemsIndexed(parts) { i, p ->
                    Text(
                        p,
                        fontSize = s.fontSize.sp, lineHeight = (s.fontSize * s.lineHeight).sp, color = fg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (i == ui.ttsParagraph) Brass.copy(alpha = 0.22f) else Color.Transparent)
                            .padding(vertical = 5.dp)
                    )
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { ui.prev() }) { Text("上一章", fontSize = 12.sp, color = fg.copy(alpha = 0.6f)) }
            Spacer(Modifier.weight(1f))
            Text("第 ${ui.chapterIndex + 1} / ${ui.chapters.size} 章", fontSize = 11.sp, color = fg.copy(alpha = 0.5f))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { ui.next() }) { Text("下一章", fontSize = 12.sp, color = fg.copy(alpha = 0.6f)) }
        }
    }

    if (ui.tocOpen) {
        AlertDialog(
            onDismissRequest = { ui.tocOpen = false },
            title = { Text("目录 · ${ui.chapters.size} 章") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(ui.chapters, key = { it.index }) { ch ->
                        Text(
                            ch.title,
                            Modifier.fillMaxWidth().clickable { ui.tocOpen = false; ui.goChapter(ch.index) }
                                .padding(vertical = 8.dp),
                            fontSize = 14.sp,
                            color = if (ch.index == ui.chapterIndex) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ui.tocOpen = false }) { Text("关闭") } }
        )
    }
}

@Composable
private fun Empty(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(top = 60.dp)) {
        Text(title, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(body, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
    }
}

const val DISCLAIMER = "一、本软件仅为本地阅读工具，不提供、不内置、不托管、不索引任何书源、书目或正文内容，亦不运营任何内容服务。\n\n" +
    "二、软件中的书源均由使用者自行获取、自行导入，其来源、授权与合法性由使用者自行审查并承担全部责任。使用者应确保其对相关内容享有合法访问与阅读权利。\n\n" +
    "三、软件仅提供规则解析、文本渲染、本地存储与朗读等技术能力，不对第三方站点的内容享有任何权利，亦不承担任何与内容有关的义务或责任。\n\n" +
    "四、使用者应遵守其所在地法律法规及第三方站点的服务条款。因使用者导入、访问、复制或传播内容而产生的任何争议、投诉、行政处罚或法律责任，均由使用者自行承担，本软件作者不承担任何责任。\n\n" +
    "五、软件按「现状」提供，不对可用性、准确性或特定用途适用性作出任何明示或默示担保。因使用或无法使用本软件导致的任何直接或间接损失，作者不承担责任。\n\n" +
    "六、如权利人认为相关使用侵犯其合法权益，应直接向实际提供内容的一方主张权利；本软件不存储内容，不具备删除第三方内容的地位与能力。"
