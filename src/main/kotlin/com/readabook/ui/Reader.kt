// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readabook.AppState
import java.io.File

@Composable
fun ReaderScreen(state: AppState) {
    val book = state.currentBook ?: return
    val s = state.settings
    val bg = when (s.theme) {
        "night" -> Color(0xFF15171B)
        "sepia" -> Color(0xFFF4EAD6)
        else -> Color(0xFFFAF7F0)
    }
    val fg = if (s.theme == "night") Color(0xFFCFCCC4) else Color(0xFF232323)
    val muted = if (s.theme == "night") Color(0xFF8C8A83) else Color(0xFF6E6A61)

    var chrome by remember { mutableStateOf(true) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val fontFamily = remember(s.fontPath) { readBookFont(s.fontPath) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val textStyle = remember(s.fontSize, s.lineHeight, s.fontFamily, s.fontPath, fg) {
        TextStyle(
            fontFamily = fontFamily ?: if (s.fontFamily == "serif") FontFamily.Serif else FontFamily.SansSerif,
            fontSize = s.fontSize.sp,
            lineHeight = (s.fontSize * s.lineHeight).sp,
            color = fg
        )
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(bg)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft, Key.PageUp -> { turnPage(state, -1); true }
                    Key.DirectionRight, Key.PageDown, Key.Spacebar, Key.Enter -> { turnPage(state, 1); true }
                    Key.T -> { state.toggleTts(); true }
                    Key.Escape -> { if (chrome) chrome = false else state.leaveReader(); true }
                    else -> false
                }
            }
    ) {
        val padH = s.marginH.dp
        val padV = 84.dp
        val contentWidth = minOf((maxWidth - padH * 2).coerceAtLeast(200.dp), 780.dp)
        val contentHeight = (maxHeight - padV * 2).coerceAtLeast(200.dp)
        val widthPx = with(density) { contentWidth.toPx() }.toInt()
        val heightPx = with(density) { contentHeight.toPx() }.toInt()

        val displayText = remember(state.chapterText, s.indent) {
            PageBreaker.prepare(state.chapterText, s.indent)
        }
        val pages = remember(displayText, textStyle, widthPx, heightPx, s.columns, s.pageMode, s.textAlignJustify) {
            if (s.pageMode == "scroll") listOf(Page(displayText))
            else PageBreaker.paginate(measurer, displayText, textStyle, widthPx, heightPx, s.columns, s.textAlignJustify)
        }
        val pageOffsets = remember(pages, displayText) {
            var cur = 0
            pages.map { p ->
                val at = displayText.indexOf(p.left, cur).let { if (it < 0) cur else it }
                cur = at + p.left.length + (p.right?.length ?: 0)
                at
            }
        }
        val total = pages.size.coerceAtLeast(1)
        LaunchedEffect(pages.size) { state.pageIndex = state.pageIndex.coerceIn(0, total - 1) }
        state.pageCount = total

        if (s.pageMode == "scroll") {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = padH, vertical = 56.dp)
            ) {
                Text(book.title, style = MaterialTheme.typography.titleLarge.copy(color = fg))
                Spacer(Modifier.height(4.dp))
                Text(chapterTitle(state), style = MaterialTheme.typography.labelLarge.copy(color = muted))
                Spacer(Modifier.height(22.dp))
                Text(highlighted(displayText, 0, state.ttsRange, textStyle), style = textStyle)
                Spacer(Modifier.height(48.dp))
            }
        } else {
            val page = pages[state.pageIndex.coerceIn(0, pages.lastIndex)]
            Box(Modifier.fillMaxSize().padding(vertical = padV), contentAlignment = Alignment.TopCenter) {
                Row(Modifier.width(contentWidth)) {
                    Text(
                        highlighted(page.left, pageOffsets.getOrElse(state.pageIndex.coerceIn(0, pageOffsets.lastIndex)) { 0 }, state.ttsRange, textStyle),
                        style = textStyle, modifier = Modifier.weight(1f)
                    )
                    if (page.right != null) {
                        Box(
                            Modifier.width(1.dp).fillMaxHeight().padding(top = 8.dp, bottom = 8.dp)
                                .background(muted.copy(alpha = 0.2f))
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            highlighted(
                                page.right,
                                pageOffsets.getOrElse(state.pageIndex.coerceIn(0, pageOffsets.lastIndex)) { 0 } + page.left.length,
                                state.ttsRange, textStyle
                            ),
                            style = textStyle, modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 点击区：左翻、唤出工具栏、右翻
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.2f).fillMaxHeight().clickable(interactionSource = MutableInteractionSource(), indication = null) {
                turnPage(state, -1)
            })
            Box(Modifier.weight(0.6f).fillMaxHeight().clickable(interactionSource = MutableInteractionSource(), indication = null) {
                chrome = !chrome
            })
            Box(Modifier.weight(0.2f).fillMaxHeight().clickable(interactionSource = MutableInteractionSource(), indication = null) {
                turnPage(state, 1)
            })
        }

        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(bg.copy(alpha = 0.97f))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { state.leaveReader() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = muted)
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium.copy(color = fg),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(chapterTitle(state), style = MaterialTheme.typography.labelSmall.copy(color = muted),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ReaderAction(Icons.AutoMirrored.Outlined.FormatListBulleted, "目录", muted) { state.tocOpen = true }
                ReaderAction(Icons.Outlined.TextFields, "样式", muted) { state.styleOpen = true }
                ReaderAction(Icons.Outlined.AutoAwesome, "伴读", muted) { state.aiOpen = true }
                ReaderAction(if (state.ttsPlaying) Icons.Outlined.StopCircle else Icons.Outlined.Headphones, "听书", muted) {
                    state.toggleTts()
                }
            }
        }

        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp)) {
                if (s.pageMode == "cover") {
                    LinearProgressIndicator(
                        progress = { (state.pageIndex + 1f) / total },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Palette.Brass,
                        trackColor = bg
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { state.prevChapter() }) { Text("上一章", color = muted) }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (s.pageMode == "cover")
                            "${state.pageIndex + 1} / $total · 第 ${state.chapterIndex + 1}/${state.chapters.size} 章"
                        else "第 ${state.chapterIndex + 1} / ${state.chapters.size} 章",
                        style = MaterialTheme.typography.labelSmall.copy(color = muted)
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { state.nextChapter() }) { Text("下一章", color = muted) }
                }
            }
        }

        if (state.loadingText) {
            Box(Modifier.align(Alignment.Center)) { CircularProgressIndicator(Modifier.size(22.dp)) }
        }

        if (state.ttsPlaying) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 74.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (s.theme == "night") Color(0xFF23272E) else Color(0xFFEDE6D8))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.GraphicEq, null, Modifier.size(16.dp), tint = Palette.Brass)
                Spacer(Modifier.width(8.dp))
                Text(
                    state.ttsSegText.ifBlank { "朗读 ${(state.ttsProgress * 100).toInt()}%" },
                    style = MaterialTheme.typography.labelSmall.copy(color = muted),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(if (state.ttsPaused) "继续" else "暂停", Modifier.clickable { state.pauseTts() },
                    style = MaterialTheme.typography.labelSmall.copy(color = Palette.Brass))
                Spacer(Modifier.width(12.dp))
                Text("停止", Modifier.clickable { state.stopTts() },
                    style = MaterialTheme.typography.labelSmall.copy(color = Palette.Terracotta))
            }
        }
    }

    if (state.tocOpen) {
        Drawer(onClose = { state.tocOpen = false }, width = 380) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("目录", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                Text("${state.chapters.size} 章", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = state.findQuery, onValueChange = { state.findQuery = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("全书搜索") },
                shape = RoundedCornerShape(9.dp),
                trailingIcon = { TextButton(onClick = { state.searchInBook() }) { Text(if (state.findBusy) "…" else "搜索") } }
            )
            if (state.findHits.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("${state.findHits.size} 处命中", style = MaterialTheme.typography.labelSmall)
                LazyColumn(Modifier.heightIn(max = 170.dp)) {
                    items(state.findHits) { hit ->
                        Column(
                            Modifier.fillMaxWidth().clickable { state.jumpTo(hit.chapterIndex) }.padding(vertical = 5.dp)
                        ) {
                            Text(hit.chapterTitle, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                            Text(hit.snippet, style = MaterialTheme.typography.bodySmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            if (state.bookmarks.isNotEmpty()) {
                Text("书签", style = MaterialTheme.typography.labelMedium)
                LazyColumn(Modifier.heightIn(max = 110.dp)) {
                    items(state.bookmarks, key = { it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth().clickable { state.jumpTo(b.chapterIndex) }
                                .padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${b.label} · ${b.charOffset} 字", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { state.deleteBookmark(b.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, "删除书签", Modifier.size(15.dp))
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.chapters, key = { it.index }) { ch ->
                    val active = ch.index == state.chapterIndex
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp))
                            .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
                            .clickable { state.jumpTo(ch.index) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            ch.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = if (ch.volume) 0.35f else 0.8f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (state.styleOpen) {
        Drawer(onClose = { state.styleOpen = false }, width = 340) {
            Text("样式", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text("字号 ${s.fontSize.toInt()}", style = MaterialTheme.typography.labelLarge)
            Slider(value = s.fontSize, onValueChange = { v -> state.saveSettings { it.copy(fontSize = v) } },
                valueRange = 14f..30f, colors = inkSlider())
            Text("行距 ${String.format("%.2f", s.lineHeight)}", style = MaterialTheme.typography.labelLarge)
            Slider(value = s.lineHeight, onValueChange = { v -> state.saveSettings { it.copy(lineHeight = v) } },
                valueRange = 1.3f..2.6f, colors = inkSlider())
            Text("页边距 ${s.marginH.toInt()}", style = MaterialTheme.typography.labelLarge)
            Slider(value = s.marginH, onValueChange = { v -> state.saveSettings { it.copy(marginH = v) } },
                valueRange = 24f..160f, colors = inkSlider())
            Spacer(Modifier.height(4.dp))
            Row {
                Choice("单栏", s.columns == 1) { state.saveSettings { it.copy(columns = 1, pageMode = "cover") } }
                Spacer(Modifier.width(8.dp))
                Choice("双栏", s.columns == 2) { state.saveSettings { it.copy(columns = 2, pageMode = "cover") } }
                Spacer(Modifier.width(8.dp))
                Choice("滚动", s.pageMode == "scroll") {
                    state.saveSettings { it.copy(pageMode = if (s.pageMode == "scroll") "cover" else "scroll") }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("背景", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            Row {
                listOf("paper" to "纸白", "sepia" to "米黄", "night" to "夜间").forEach { (k, label) ->
                    Choice(label, s.theme == k) { state.saveSettings { it.copy(theme = k) } }
                    Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row {
                OutlinedButton(onClick = { state.noteOpen = true }, shape = RoundedCornerShape(9.dp)) {
                    Icon(Icons.Outlined.EditNote, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("笔记")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { state.addBookmark(1) }, shape = RoundedCornerShape(9.dp)) {
                    Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("加书签")
                }
            }
        }
    }

    if (state.aiOpen) {
        Drawer(onClose = { state.aiOpen = false }, width = 400) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("伴读", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { state.buildIndex() }) { Text("建索引") }
                TextButton(onClick = { state.summarizeChapter() }) { Text("本章摘要") }
                TextButton(onClick = { state.extractCharacters() }, enabled = !state.charBusy) {
                    Text(if (state.charBusy) "抽取中…" else "人物卡")
                }
            }
            Text("只检索已读位置，不剧透后文", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            Spacer(Modifier.height(10.dp))
            Row {
                listOf(
                    "伴读" to "你是一位耐心的中文伴读：回答控制在 150 字内，先给结论，再引用原文，不剧透。",
                    "书评" to "你是一位克制的书评人：指出写法与结构上的得失，引用原文佐证，不吹捧。",
                    "角色" to "你以书中角色的口吻回答，保持人物性格，不引入未读章节的信息。"
                ).forEach { (k, prompt) ->
                    Choice(k, s.personaPreset == k) {
                        state.saveSettings { it.copy(personaPreset = k, aiPersona = prompt) }
                    }
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = state.aiQuestion, onValueChange = { state.aiQuestion = it },
                modifier = Modifier.fillMaxWidth().height(80.dp),
                placeholder = { Text("这一章的人物动机是什么？") },
                shape = RoundedCornerShape(10.dp)
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { state.askAi(state.aiQuestion) }, enabled = !state.aiBusy,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp)) {
                Text(if (state.aiBusy) "思考中…" else "提问")
            }
            Spacer(Modifier.height(12.dp))
            if (state.aiRefs.isNotEmpty()) {
                Text("引用", style = MaterialTheme.typography.labelSmall)
                Row {
                    state.aiRefs.take(3).forEach { (ch, _) ->
                        Text(
                            "第 ${ch + 1} 章",
                            Modifier.clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                                .clickable { state.jumpTo(ch) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (state.characters.isNotEmpty()) {
                Text("人物卡 · ${state.characters.size}", style = MaterialTheme.typography.labelSmall)
                LazyColumn(Modifier.heightIn(max = 150.dp)) {
                    items(state.characters, key = { it.id }) { c ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { state.jumpTo(c.chapterIndex) }
                                .padding(vertical = 4.dp)
                        ) {
                            Text("${c.name} · ${c.role}", style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(c.traits, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 2)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    state.aiAnswer.ifBlank { "回答会显示在这里。" },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (state.aiAnswer.isBlank()) 0.4f else 0.85f)
                )
            }
        }
    }

    if (state.noteOpen) {
        var content by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { state.noteOpen = false },
            title = { Text("记笔记") },
            text = {
                Column {
                    Text("锚点：${chapterTitle(state)}", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = content, onValueChange = { content = it },
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                        placeholder = { Text("写下你的想法…") }, shape = RoundedCornerShape(9.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (content.isNotBlank()) state.addNote(chapterTitle(state), content)
                    state.noteOpen = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { state.noteOpen = false }) { Text("取消") } }
        )
    }
}

private fun turnPage(state: AppState, dir: Int) {
    if (state.settings.pageMode == "cover") {
        val target = state.pageIndex + dir
        if (target in 0 until state.pageCount) state.pageIndex = target
        else if (dir > 0) state.nextChapter() else state.prevChapter()
    } else if (dir > 0) {
        state.nextChapter()
    } else {
        state.prevChapter()
    }
}

@Composable
private fun inkSlider() = SliderDefaults.colors(
    thumbColor = Palette.Ink, activeTrackColor = Palette.Ink,
    inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
)

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) Palette.Ink.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    )
}

@Composable
private fun ReaderAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) { Icon(icon, label, Modifier.size(19.dp), tint = tint) }
}

@Composable
private fun Drawer(onClose: () -> Unit, width: Int, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable { onClose() })
        AnimatedVisibility(
            visible = true,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Surface(
                Modifier.width(width.dp).fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp
            ) {
                Column(Modifier.padding(22.dp), content = content)
            }
        }
    }
}

private fun chapterTitle(state: AppState): String =
    state.chapters.getOrNull(state.chapterIndex)?.title ?: "第 ${state.chapterIndex + 1} 章"

/** 跟读高亮：只有落在当前片段交集内的字符才着色，其余原样输出。 */
private fun highlighted(base: String, offset: Int, range: IntRange?, style: TextStyle): AnnotatedString {
    val r = range ?: return AnnotatedString(base)
    val s0 = (r.first - offset).coerceIn(0, base.length)
    val e0 = (r.last + 1 - offset).coerceIn(0, base.length)
    if (e0 <= s0) return AnnotatedString(base)
    return buildAnnotatedString {
        append(base)
        addStyle(SpanStyle(background = Palette.Brass.copy(alpha = 0.32f)), s0, e0)
    }
}

/** 字体文件加载：失败就回落到内置字体，不影响阅读。 */
fun readBookFont(path: String): FontFamily? {
    if (path.isBlank()) return null
    val file = File(path)
    if (!file.exists() || file.length() <= 0) return null
    return runCatching { FontFamily(androidx.compose.ui.text.platform.Font(file)) }.getOrNull()
}
