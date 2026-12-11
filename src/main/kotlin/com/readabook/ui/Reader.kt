// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readabook.AppState
import com.readabook.model.Chapter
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

    var chrome by remember { mutableStateOf(!s.zenMode) }
    var collapsedVolumes by remember { mutableStateOf(setOf<Int>()) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val fontFamily = remember(s.fontPath) { readBookFont(s.fontPath) }
    // 自定义快捷键：设置里存 JSON，如 {"next":"RIGHT","tts":"T"}，缺省项用内置键位
    val keyMap = remember(s.keyBindings) { parseKeyBindings(s.keyBindings) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(book.id) { state.refreshAnnotations() }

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
                val keys = keyMap
                when (e.key) {
                    keys["prev"] -> { turnPage(state, -1); true }
                    keys["next"] -> { turnPage(state, 1); true }
                    keys["tts"] -> { state.toggleTts(); true }
                    keys["bookmark"] -> { state.addBookmark(state.pageIndex + 1); true }
                    keys["toc"] -> { state.tocOpen = !state.tocOpen; true }
                    keys["style"] -> { state.styleOpen = !state.styleOpen; true }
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

        val displayText = remember(state.chapterText, s.indent, s.replaceRules, s.convertTraditional) {
            PageBreaker.prepare(state.applyTextTools(state.chapterText), s.indent)
        }
        val spans = remember(displayText, state.highlights) {
            com.readabook.notes.Notebook.spans(displayText, state.highlights)
        }
        fun relativeSpans(start: Int, end: Int) = spans.mapNotNull { (range, color) ->
            if (range.first in start until end && range.last < end)
                (range.first - start until range.last - start) to color
            else null
        }
        fun relativeRange(range: IntRange?, start: Int, end: Int) =
            range?.takeIf { it.first >= start && it.last < end }?.let { (it.first - start) until (it.last - start) }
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
        LaunchedEffect(total) {
            // 在组合过程中写 state 会触发额外的重组合，放到 effect 里更稳
            state.pageCount = total
            if (state.pageIndex !in 0 until total) state.pageIndex = 0
            state.pageOffset = pageOffsets.getOrElse(state.pageIndex) { 0 }
        }
        LaunchedEffect(state.pageIndex, total) {
            state.pageOffset = pageOffsets.getOrElse(state.pageIndex.coerceIn(0, pageOffsets.lastIndex)) { 0 }
            val at = state.pageIndex.coerceIn(0, pageOffsets.lastIndex)
            val start = pageOffsets.getOrElse(at) { 0 }
            val end = pageOffsets.getOrElse(at + 1) { displayText.length }
            state.noteReading((end - start).coerceAtLeast(0))
        }
        // 打开书/书内搜索跳转时，等分页完成再把光标定位到目标页
        LaunchedEffect(total, displayText) {
            val seek = state.pendingSeek ?: return@LaunchedEffect
            val ratio = seek.toFloat() / displayText.length.coerceAtLeast(1)
            state.pageIndex = (ratio * total).toInt().coerceIn(0, total - 1)
            state.pageOffset = pageOffsets.getOrElse(state.pageIndex) { 0 }
            state.pendingSeek = null
        }

        if (s.pageMode == "scroll") {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = padH, vertical = 56.dp)
                ) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge.copy(color = fg))
                    Spacer(Modifier.height(4.dp))
                    Text(chapterTitle(state), style = MaterialTheme.typography.labelLarge.copy(color = muted))
                    Spacer(Modifier.height(22.dp))
                    // EPUB 的原版式插图：滚动模式下按章节顺序展示（翻页模式保持纯文本分栏）
                    if (book.rich) ChapterFigures(state.chapters.getOrNull(state.chapterIndex)?.htmlPath.orEmpty())
                    SelectableText(displayText, textStyle, spans, state.ttsRange,
                        Modifier.blur(if (s.privacyMode) 8.dp else 0.dp)) { range ->
                        state.selection = range
                        state.selectedText = displayText.substring(range)
                    }
                    Spacer(Modifier.height(if (s.typewriterMode) 320.dp else 48.dp))
                }
                if (s.stickyTitle && s.readingRuler) {
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.18f).height(1.dp).background(Palette.Brass.copy(alpha = 0.35f)))
                }
                if (s.stickyTitle) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(bg.copy(alpha = 0.94f))
                        .padding(horizontal = padH, vertical = 6.dp)) {
                        Text(chapterTitle(state), style = MaterialTheme.typography.labelSmall.copy(color = muted),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            val page = pages[state.pageIndex.coerceIn(0, pages.lastIndex)]
            val leftOff = pageOffsets.getOrElse(state.pageIndex.coerceIn(0, pageOffsets.lastIndex)) { 0 }
            val rightOff = leftOff + page.left.length
            val blurMod = Modifier.blur(if (s.privacyMode) 8.dp else 0.dp)
            Box(Modifier.fillMaxSize().padding(vertical = padV), contentAlignment = Alignment.TopCenter) {
                Row(Modifier.width(contentWidth)) {
                    SelectableText(page.left, textStyle, relativeSpans(leftOff, rightOff),
                        relativeRange(state.ttsRange, leftOff, rightOff), blurMod.weight(1f)) { range ->
                        state.selection = range
                        state.selectedText = page.left.substring(range)
                    }
                    if (page.right != null) {
                        Box(
                            Modifier.width(1.dp).fillMaxHeight().padding(top = 8.dp, bottom = 8.dp)
                                .background(muted.copy(alpha = 0.2f))
                        )
                        Spacer(Modifier.width(16.dp))
                        val rightEnd = rightOff + page.right.length
                        SelectableText(page.right, textStyle, relativeSpans(rightOff, rightEnd),
                            relativeRange(state.ttsRange, rightOff, rightEnd), blurMod.weight(1f)) { range ->
                            state.selection = range
                            state.selectedText = page.right.substring(range)
                        }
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

        AnimatedVisibility(chrome && !s.zenMode, enter = fadeIn(), exit = fadeOut()) {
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
                ReaderAction(Icons.Outlined.SwapHoriz, "换源", muted) { state.searchAlternatives() }
                ReaderAction(if (state.ttsPlaying) Icons.Outlined.StopCircle else Icons.Outlined.Headphones, "听书", muted) {
                    state.toggleTts()
                }
            }
        }

        AnimatedVisibility(chrome && !s.zenMode, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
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

        // 划词操作条：划线 / 查词 / 记笔记
        if (state.selection != null && state.selectedText.isNotBlank()) {
            Surface(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 108.dp),
                shape = RoundedCornerShape(22.dp),
                color = if (s.theme == "night") Color(0xFF23272E) else Color(0xFFFBF7EC),
                shadowElevation = 8.dp
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("#C8A24A", "#7FA89B", "#B86B5B", "#7A86B8").forEach { color ->
                        Box(Modifier.size(22.dp).clip(RoundedCornerShape(50)).background(hexColor(color))
                            .clickable { state.addHighlight(state.selectedText, color) })
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("查词", Modifier.clickable { state.lookupSelection() },
                        style = MaterialTheme.typography.labelMedium.copy(color = Palette.Brass))
                    Spacer(Modifier.width(12.dp))
                    Text("翻译", Modifier.clickable { state.translateSelection() },
                        style = MaterialTheme.typography.labelMedium.copy(color = Palette.Brass))
                    Spacer(Modifier.width(12.dp))
                    Text("记笔记", Modifier.clickable { state.noteOpen = true },
                        style = MaterialTheme.typography.labelMedium.copy(color = Palette.Brass))
                    Spacer(Modifier.width(12.dp))
                    Text("取消", Modifier.clickable { state.selection = null; state.selectedText = "" },
                        style = MaterialTheme.typography.labelMedium.copy(color = muted))
                }
            }
        }
        state.dictEntry?.let { entry ->
            Surface(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 148.dp),
                shape = RoundedCornerShape(14.dp),
                color = if (s.theme == "night") Color(0xFF23272E) else Color(0xFFFBF7EC),
                shadowElevation = 8.dp
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("${entry.word} ${entry.phonetic}", style = MaterialTheme.typography.titleMedium.copy(color = fg))
                    Text(entry.meaning, style = MaterialTheme.typography.bodySmall.copy(color = muted))
                    Text("来源：${entry.source}", style = MaterialTheme.typography.labelSmall.copy(color = muted))
                }
            }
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
                            Modifier.fillMaxWidth().clickable { state.jumpToHit(hit.chapterIndex, hit.offset) }.padding(vertical = 5.dp)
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
            val tocItems = remember(state.chapters, s.volumeFold, collapsedVolumes) {
                val out = mutableListOf<Chapter>()
                var fold = false
                state.chapters.forEach { ch ->
                    if (ch.volume && s.volumeFold) {
                        fold = ch.index in collapsedVolumes
                        out += ch
                    } else if (!fold) out += ch
                }
                out
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(tocItems, key = { it.index }) { ch ->
                    if (ch.volume && s.volumeFold) {
                        Row(Modifier.fillMaxWidth().clickable {
                            collapsedVolumes = if (ch.index in collapsedVolumes) collapsedVolumes - ch.index else collapsedVolumes + ch.index
                        }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (ch.index in collapsedVolumes) "▸" else "▾", color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(ch.title, style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                        }
                        return@items
                    }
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
            Spacer(Modifier.height(8.dp))
            var skillMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { skillMenu = true }, shape = RoundedCornerShape(8.dp)) {
                    Text("技能：${state.skills.firstOrNull { it.id == s.activeSkill }?.name ?: "默认"}")
                }
                DropdownMenu(skillMenu, onDismissRequest = { skillMenu = false }) {
                    DropdownMenuItem(text = { Text("默认伴读") }, onClick = {
                        state.saveSettings { it.copy(activeSkill = "") }; skillMenu = false
                    })
                    state.skills.forEach { skill ->
                        DropdownMenuItem(text = { Text(skill.name) }, onClick = {
                            state.saveSettings { it.copy(activeSkill = skill.id) }; skillMenu = false
                        })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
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
            if (state.refs.isNotEmpty()) {
                Text("逐句引用校验", style = MaterialTheme.typography.labelSmall)
                state.refs.take(5).forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Text(if (r.verified) "✓" else "?", color = if (r.verified) Palette.Ink else Palette.Terracotta,
                            style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.width(6.dp))
                        Text(r.snippet.take(80), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), maxLines = 2,
                            modifier = Modifier.clickable { if (r.chapterIndex >= 0) state.jumpTo(r.chapterIndex) })
                    }
                }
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

    // 一键换源（阶段二）：按书名在其他启用书源查找候选，切换后按章号保留进度
    if (state.switchOpen) {
        Drawer(onClose = { state.closeSwitch() }, width = 440) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("一键换源", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { state.searchAlternatives() }, enabled = !state.switchBusy) {
                    Text(if (state.switchBusy) "查找中…" else "重新查找")
                }
            }
            Text("在其他启用书源查找同一本书，切换后按章号保留阅读进度、书签与笔记。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            Spacer(Modifier.height(10.dp))
            when {
                state.switchBusy && state.switchCandidates.isEmpty() ->
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp))
                    }
                state.switchCandidates.isEmpty() ->
                    Text("没有找到匹配的其他书源。可先在「书源」页导入更多书源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(state.switchCandidates, key = { it.sourceId + it.bookUrl }) { c ->
                        Surface(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable(enabled = !state.switchBusy) { state.switchTo(c) }
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(c.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(c.author, c.sourceName, c.lastChapter).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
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
                    if (content.isNotBlank()) {
                        val quote = if (state.selectedText.isNotBlank()) "「${state.selectedText.take(200)}」\n" else ""
                        state.addNote(chapterTitle(state), quote + content)
                    }
                    state.selection = null
                    state.selectedText = ""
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

/**
 * 可选中的正文：拖动选取字符区间，松手后由外层弹出划线/查词操作条。
 * 已有高亮、跟读高亮与临时选区共存于同一 AnnotatedString，避免多层 Text 叠加导致排版漂移。
 */
@Composable
private fun SelectableText(
    text: String,
    style: TextStyle,
    spans: List<Pair<IntRange, String>>,
    ttsRange: IntRange?,
    modifier: Modifier = Modifier,
    onSelect: (IntRange) -> Unit
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var dragStart by remember { mutableStateOf(-1) }
    var dragEnd by remember { mutableStateOf(-1) }

    val annotated = remember(text, spans, ttsRange, dragStart, dragEnd) {
        buildAnnotatedString {
            append(text)
            spans.forEach { (range, color) ->
                runCatching {
                    addStyle(SpanStyle(background = hexColor(color).copy(alpha = 0.26f)), range.first, range.last)
                }
            }
            ttsRange?.let { r ->
                val a = r.first.coerceIn(0, text.length)
                val b = r.last.coerceIn(0, text.length)
                if (b > a) addStyle(SpanStyle(background = Palette.Brass.copy(alpha = 0.32f)), a, b)
            }
            if (dragStart >= 0 && dragEnd > dragStart) {
                addStyle(SpanStyle(background = Palette.Ink.copy(alpha = 0.20f)), dragStart, dragEnd)
            }
        }
    }

    Text(
        annotated,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier
            .pointerInput(text) {
                fun indexAt(p: Offset) = layout?.getOffsetForPosition(p)?.coerceIn(0, text.length) ?: 0
                detectDragGestures(
                    onDragStart = { p -> dragStart = indexAt(p); dragEnd = dragStart },
                    onDrag = { change, _ -> dragEnd = indexAt(change.position) },
                    onDragEnd = {
                        if (dragStart >= 0 && dragEnd > dragStart) onSelect(dragStart..dragEnd)
                        dragStart = -1; dragEnd = -1
                    },
                    onDragCancel = { dragStart = -1; dragEnd = -1 }
                )
            }
    )
}

/** 字体文件加载：失败就回落到内置字体，不影响阅读。 */
fun readBookFont(path: String): FontFamily? {
    if (path.isBlank()) return null
    val file = File(path)
    if (!file.exists() || file.length() <= 0) return null
    return runCatching { FontFamily(androidx.compose.ui.text.platform.Font(file)) }.getOrNull()
}

/** 默认键位 + 设置里 JSON 覆盖：{"prev":"LEFT","next":"RIGHT","tts":"T","bookmark":"B","toc":"O","style":"S"}。 */
private val defaultKeys: Map<String, Key> = mapOf(
    "prev" to Key.DirectionLeft,
    "next" to Key.DirectionRight,
    "tts" to Key.T,
    "bookmark" to Key.B,
    "toc" to Key.O,
    "style" to Key.S
)

private fun parseKeyBindings(raw: String): Map<String, Key> {
    if (raw.isBlank()) return defaultKeys
    val parsed = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
    }.getOrNull() ?: return defaultKeys
    var out = defaultKeys
    parsed.forEach { (action, el) ->
        if (action !in defaultKeys) return@forEach
        val name = runCatching {
            (el as kotlinx.serialization.json.JsonPrimitive).content
        }.getOrNull() ?: return@forEach
        keyOf(name)?.let { k -> out = out + (action to k) }
    }
    return out
}

private fun keyOf(name: String): Key? = when (name.trim().uppercase()) {
    "LEFT", "←" -> Key.DirectionLeft
    "RIGHT", "→" -> Key.DirectionRight
    "UP", "↑" -> Key.DirectionUp
    "DOWN", "↓" -> Key.DirectionDown
    "SPACE", "空格" -> Key.Spacebar
    "ENTER", "回车" -> Key.Enter
    "ESC", "ESC键" -> Key.Escape
    "PGUP" -> Key.PageUp
    "PGDN" -> Key.PageDown
    else -> {
        val c = name.trim().uppercase().singleOrNull() ?: return null
        if (c in 'A'..'Z') Key(65L + (c - 'A')) else null
    }
}

/**
 * EPUB 章节里的插图。导入时图片被抽取到 <dataDir>/books/<id>/images/，
 * 章节 HTML 里的 img src 已改写为 file:// 绝对路径，这里按顺序渲染前几张。
 */
@Composable
private fun ChapterFigures(htmlPath: String) {
    val figures = remember(htmlPath) { epubImages(htmlPath) }
    if (figures.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        figures.forEach { path ->
            val bitmap = remember(path) {
                runCatching {
                    org.jetbrains.skia.Image.makeFromEncoded(File(path).readBytes()).toComposeImageBitmap()
                }.getOrNull()
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

private fun epubImages(htmlPath: String): List<String> {
    if (htmlPath.isBlank()) return emptyList()
    val file = File(htmlPath)
    if (!file.exists() || file.length() > 8L * 1024 * 1024) return emptyList()
    return runCatching {
        val doc = org.jsoup.Jsoup.parse(file, "UTF-8", "")
        doc.select("img[src]").mapNotNull { el ->
            val src = el.attr("src").removePrefix("file://")
            src.takeIf { it.isNotBlank() && File(it).isFile }
        }.take(6)
    }.getOrDefault(emptyList())
}
