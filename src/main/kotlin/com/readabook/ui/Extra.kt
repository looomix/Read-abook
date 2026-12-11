// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.readabook.AppState
import com.readabook.model.Book
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

// ---------------- 笔记与划线 ----------------

@Composable
fun NotesScreen(state: AppState) {
    LaunchedEffect(Unit) { state.refreshAnnotations() }
    val book = state.currentBook
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
        PageHeader("ANNOTATIONS", "笔记与划线", book?.title ?: "打开一本书后显示其标注") {
            OutlinedButton(onClick = { pickSaveFile("notes", "md")?.let { state.exportNotes(true, it) } },
                shape = RoundedCornerShape(10.dp)) { Text("导出 MD") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { pickSaveFile("notes", "json")?.let { state.exportNotes(false, it) } },
                shape = RoundedCornerShape(10.dp)) { Text("导出 JSON") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { pickDirectory()?.let { state.exportAllNotes(it) } },
                shape = RoundedCornerShape(10.dp)) { Text("导出全部") }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("笔记", "划线").forEachIndexed { i, label ->
                Text(label, Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (tab == i) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { tab = i }.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        }
        Spacer(Modifier.height(14.dp))
        val list = if (tab == 0) state.notes.filter { it.kind != "highlight" } else state.highlights
        if (book == null || list.isEmpty()) {
            EmptyHint("还没有标注", "在阅读页拖动选中文字可划线；样式面板里可记笔记。")
            return
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { n ->
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(hexColor(n.color)).clip(RoundedCornerShape(4.dp)))
                        Spacer(Modifier.width(10.dp))
                        Text(n.chapterTitle.ifBlank { "第 ${n.chapterIndex + 1} 章" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { state.jumpTo(n.chapterIndex) }) { Text("跳转") }
                        if (n.kind == "highlight") {
                            IconButton(onClick = { state.removeHighlight(n.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, "删除划线", Modifier.size(16.dp))
                            }
                        }
                    }
                    if (n.text.isNotBlank()) {
                        Text(n.text, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), maxLines = 4)
                    }
                    if (n.content.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(n.content, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

// ---------------- 人物知识图谱 ----------------

@Composable
fun GraphScreen(state: AppState) {
    LaunchedEffect(Unit) { state.refreshAnnotations() }
    val nodes = state.graph.nodes.take(12)
    val edges = state.graph.edges
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)
        .verticalScroll(rememberScrollState())) {
        PageHeader("KNOWLEDGE", "人物图谱", "从已读章节的人物共现推导，不剧读后文") {
            OutlinedButton(onClick = { state.screen = com.readabook.Screen.TOOLS }, shape = RoundedCornerShape(10.dp)) {
                Text("抽取人物")
            }
        }
        Spacer(Modifier.height(18.dp))
        if (nodes.isEmpty()) {
            EmptyHint("还没有人物卡", "在伴读面板点「人物卡」，或先建立索引后提问。")
            return
        }
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(360.dp)) {
                val cx = maxWidth / 2
                val cy = maxHeight / 2
                val radius = minOf(cx, cy) - 60.dp
                val pos = nodes.mapIndexed { i, _ ->
                    val angle = 2 * Math.PI * i / nodes.size
                    cx + (radius * cos(angle).toFloat()) to cy + (radius * sin(angle).toFloat())
                }
                Canvas(Modifier.fillMaxSize()) {
                    edges.forEach { e ->
                        val a = nodes.indexOfFirst { it.id == e.from }
                        val b = nodes.indexOfFirst { it.id == e.to }
                        if (a >= 0 && b >= 0) {
                            drawLine(
                                color = Palette.Ink.copy(alpha = (0.12f + e.weight * 0.08f).coerceAtMost(0.5f)),
                                start = Offset(pos[a].first.value, pos[a].second.value),
                                end = Offset(pos[b].first.value, pos[b].second.value),
                                strokeWidth = 1.5f + e.weight
                            )
                        }
                    }
                }
                nodes.forEachIndexed { i, n ->
                    Column(
                        Modifier.offset(x = pos[i].first - 34.dp, y = pos[i].second - 22.dp)
                            .width(68.dp), horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(50))
                            .background(Palette.Brass.copy(alpha = 0.18f))
                            .border(1.dp, Palette.Brass, RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center) {
                            Text(n.label.take(1), color = Palette.Ink, style = MaterialTheme.typography.labelLarge)
                        }
                        Text(n.label, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            Text("人物时间线", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            com.readabook.studio.Studio.timeline(state.characters).forEach { (name, idx) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("第 ${idx + 1} 章", Modifier.width(72.dp), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    Text(name, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// ---------------- 文本工具 / 数据维护 ----------------

@Composable
fun ToolsScreen(state: AppState) {
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var htmlSample by remember { mutableStateOf("") }
    var selectedSource by remember { mutableStateOf(0) }
    var crossQ by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)
        .verticalScroll(rememberScrollState())) {
        PageHeader("TOOLBOX", "文本工具", "本地清洗、格式转换、源修复与数据维护") {
            OutlinedButton(onClick = { pickBookFile()?.let { state.importOffline(it) } },
                shape = RoundedCornerShape(10.dp)) { Text("导入离线包") }
        }
        Spacer(Modifier.height(18.dp))

        Panel(Modifier.fillMaxWidth()) {
            Text("文本清洗", style = MaterialTheme.typography.titleMedium)
            Text("去广告行、规范空行、替换规则、简繁转换与乱码修复", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().height(110.dp),
                placeholder = { Text("粘贴要清洗的文本") }, shape = RoundedCornerShape(10.dp))
            Spacer(Modifier.height(10.dp))
            Row {
                Button(onClick = { result = state.applyTextTools(text) }, shape = RoundedCornerShape(9.dp)) { Text("清洗") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { pickSaveFile("cleaned", "txt")?.writeText(result) }, shape = RoundedCornerShape(9.dp)) { Text("保存结果") }
            }
            if (result.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(result.take(1200), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
        }
        Spacer(Modifier.height(14.dp))

        Panel(Modifier.fillMaxWidth()) {
            Text("AI 修复书源规则", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            if (state.sources.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { expanded = true }, shape = RoundedCornerShape(9.dp)) {
                        Text(state.sources.getOrNull(selectedSource)?.name ?: "选择书源")
                    }
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        state.sources.forEachIndexed { i, s ->
                            DropdownMenuItem(text = { Text(s.name) }, onClick = { selectedSource = i; expanded = false })
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = htmlSample, onValueChange = { htmlSample = it },
                modifier = Modifier.fillMaxWidth().height(90.dp),
                placeholder = { Text("粘贴目标站点的 HTML 片段（至少 200 字效果更好）") }, shape = RoundedCornerShape(10.dp))
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                state.sources.getOrNull(selectedSource)?.let { state.repairSource(it, htmlSample) }
            }, shape = RoundedCornerShape(9.dp)) { Text("修复选中书源") }
        }
        Spacer(Modifier.height(14.dp))

        Panel(Modifier.fillMaxWidth()) {
            Text("跨书问答", style = MaterialTheme.typography.titleMedium)
            Text("在书架里的多本书之间找线索（只检索各书已读进度，不越界剧透）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = crossQ, onValueChange = { crossQ = it },
                modifier = Modifier.fillMaxWidth().height(80.dp),
                placeholder = { Text("例如：这几本书里的主角都提到过哪件信物？") },
                shape = RoundedCornerShape(10.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { state.askCrossBooks(crossQ) }, enabled = !state.aiBusy,
                    shape = RoundedCornerShape(9.dp)) { Text(if (state.aiBusy) "检索中…" else "跨书提问") }
                Spacer(Modifier.width(12.dp))
                Text("覆盖前 ${minOf(state.books.size, 6)} 本", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            }
            if (state.aiAnswer.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(state.aiAnswer.take(1500), style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(14.dp))

        Panel(Modifier.fillMaxWidth()) {
            Text("数据维护", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Row {
                OutlinedButton(onClick = { pickSaveFile("read-abook-backup", "zip")?.let { state.createBackup(it) } },
                    shape = RoundedCornerShape(9.dp)) { Text("全量备份") }
                Spacer(Modifier.width(8.dp))
                state.currentBook?.let { book ->
                    OutlinedButton(onClick = { pickSaveFile(book.title, "zip")?.let { f -> state.exportOffline(book, f) } },
                        shape = RoundedCornerShape(9.dp)) { Text("导出当前书离线包") }
                }
            }
            if (state.conflicts.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("同步冲突 ${state.conflicts.size} 条", style = MaterialTheme.typography.labelLarge)
                state.conflicts.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { state.resolveConflict(c.id, false) }) { Text("保留本地") }
                        TextButton(onClick = { state.resolveConflict(c.id, true) }) { Text("采用远端") }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        EnhancedToolsSection(state)
    }
}
