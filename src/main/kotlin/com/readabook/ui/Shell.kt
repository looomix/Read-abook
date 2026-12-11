// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readabook.AppState
import com.readabook.Screen
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.BookSource
import com.readabook.model.SearchResult
import com.readabook.i18n.I18n
import kotlinx.coroutines.launch
import javax.swing.JFileChooser
import java.io.File

@Composable
fun AppRoot(state: AppState) {
    AppTheme(dark = state.dark) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (state.screen == Screen.READER) {
                ReaderScreen(state)
            } else {
                Row(Modifier.fillMaxSize()) {
                    NavRail(state)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (state.screen) {
                            Screen.SHELF -> ShelfScreen(state)
                            Screen.SEARCH -> SearchScreen(state)
                            Screen.SOURCES -> SourcesScreen(state)
                            Screen.NOTES -> NotesScreen(state)
                            Screen.GRAPH -> GraphScreen(state)
                            Screen.TOOLS -> ToolsScreen(state)
                            Screen.SETTINGS -> SettingsScreen(state)
                            Screen.READER -> Unit
                        }
                    }
                }
            }
            ImportDialog(state)
            DebugDialog(state)
            OnboardingDialog(state)
            state.message?.let { msg ->
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.inverseSurface
                ) {
                    Text(
                        msg,
                        Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun NavRail(state: AppState) {
    Column(
        Modifier.width(236.dp).fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
            BrandGlyph(Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Read abook", fontFamily = FontFamily.Serif, fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(I18n.t("brand.tagline"), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            }
        }
        Spacer(Modifier.height(28.dp))

        NavGroup("阅读", listOf(
            Triple(Screen.SHELF, Icons.AutoMirrored.Outlined.LibraryBooks, I18n.t("nav.shelf")),
            Triple(Screen.SEARCH, Icons.Outlined.Search, I18n.t("nav.search"))
        ), state)
        Spacer(Modifier.height(18.dp))
        NavGroup("知识", listOf(
            Triple(Screen.SOURCES, Icons.Outlined.Dns, I18n.t("nav.sources")),
            Triple(Screen.NOTES, Icons.Outlined.EditNote, "笔记划线"),
            Triple(Screen.GRAPH, Icons.Outlined.AccountTree, "人物图谱")
        ), state)
        Spacer(Modifier.height(18.dp))
        NavGroup("系统", listOf(
            Triple(Screen.TOOLS, Icons.Outlined.Build, "文本工具"),
            Triple(Screen.SETTINGS, Icons.Outlined.Tune, I18n.t("nav.settings"))
        ), state)

        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)))
        Spacer(Modifier.height(12.dp))
        Text(I18n.t("brand.count", state.books.size, state.sources.count { it.enabled }),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
            modifier = Modifier.padding(horizontal = 6.dp))
        Text("v${com.readabook.APP_VERSION}", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun NavGroup(title: String, items: List<Triple<Screen, androidx.compose.ui.graphics.vector.ImageVector, String>>, state: AppState) {
    Column {
        Text(title, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        items.forEach { (target, icon, label) ->
            val selected = state.screen == target
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.11f) else Color.Transparent)
                    .clickable { state.screen = target }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, label, modifier = Modifier.size(18.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** 与 App Icon 同源的书页标记：一册展开的书 + 上升的书签。 */
@Composable
fun BrandGlyph(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val ink = Palette.Ink
        val brass = Palette.Brass
        val w = size.width
        drawRoundRect(
            color = ink,
            size = androidx.compose.ui.geometry.Size(w, w),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.28f)
        )
        drawLine(brass, androidx.compose.ui.geometry.Offset(w * 0.22f, w * 0.68f),
            androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f), strokeWidth = w * 0.07f)
        drawLine(brass, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f),
            androidx.compose.ui.geometry.Offset(w * 0.78f, w * 0.68f), strokeWidth = w * 0.07f)
        drawLine(androidx.compose.ui.graphics.Color.White, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.24f),
            androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.74f), strokeWidth = w * 0.045f)
    }
}

@Composable
fun PageHeader(overline: String, title: String, subtitle: String, actions: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        Text(overline.uppercase(), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.width(16.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            actions()
        }
    }
}

// ---------------- 书架 ----------------

@Composable
private fun ShelfScreen(state: AppState) {
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
        PageHeader(I18n.t("shelf.overline"), I18n.t("shelf.title"), I18n.t("shelf.subtitle", state.books.size, state.books.count { it.kind == BookKind.LOCAL })) {
            OutlinedButton(onClick = {
                pickBookFile()?.let { state.importBook(it) }
            }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.FileOpen, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("导入书籍")
            }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(onClick = { state.checkNewChapters() }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("检查更新")
            }
            Spacer(Modifier.width(10.dp))
            Button(onClick = { state.screen = Screen.SEARCH }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.Search, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(I18n.t("shelf.find"))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (state.newChapterNotices.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("有 ${state.newChapterNotices.size} 本书更新了：", style = MaterialTheme.typography.labelLarge)
                    state.newChapterNotices.take(5).forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text("支持 ${com.readabook.format.Importer.describe()} · 本地导入，内容不上传",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        Spacer(Modifier.height(18.dp))

        val recent = state.books.maxByOrNull { it.lastReadAt }
        if (recent != null) {
            ContinueCard(state, recent)
            Spacer(Modifier.height(16.dp))
            StatsPanel(state)
            Spacer(Modifier.height(20.dp))
        }

        if (state.books.isEmpty()) {
            EmptyHint(I18n.t("shelf.empty.title"), I18n.t("shelf.empty.body"))
            return
        }

        var filter by remember { mutableStateOf("全部") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("全部", "在线", "本地", "最近").forEach { f ->
                val selected = filter == f
                Text(f, Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .border(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .clickable { filter = f }.padding(horizontal = 14.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        }
        Spacer(Modifier.height(16.dp))

        val shown = when (filter) {
            "在线" -> state.books.filter { it.kind == BookKind.ONLINE }
            "本地" -> state.books.filter { it.kind == BookKind.LOCAL }
            "最近" -> state.books.sortedByDescending { it.lastReadAt }.take(12)
            else -> state.books
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(148.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            items(shown, key = { it.id }) { book ->
                BookCard(state, book)
            }
        }
    }
}

@Composable
private fun ContinueCard(state: AppState, book: Book) {
    val p = remember(book.id) { state.store.progress(book.id) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(66.dp).height(92.dp).clip(RoundedCornerShape(8.dp))) {
                CoverFallback(book.title, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(I18n.t("shelf.continue"), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.height(4.dp))
                Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    "${book.author.ifBlank { "佚名" }} · 第 ${(p?.chapterIndex ?: 0) + 1} 章",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (p?.percent ?: 0f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(0.6f).height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                )
            }
            Spacer(Modifier.width(20.dp))
            Button(onClick = { state.openBook(book) }, shape = RoundedCornerShape(10.dp)) {
                Text(I18n.t("shelf.read"))
            }
        }
    }
}

@Composable
private fun BookCard(state: AppState, book: Book) {
    val p = remember(book.id) { state.store.progress(book.id) }
    Column(Modifier.clickable { state.openBook(book) }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(10.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
        ) {
            CoverFallback(book.title, Modifier.fillMaxSize())
            var confirm by remember { mutableStateOf(false) }
            IconButton(
                onClick = { confirm = true },
                modifier = Modifier.align(Alignment.TopEnd).size(30.dp)
                    .background(Color(0x33000000), RoundedCornerShape(8.dp))
            ) {
                Icon(Icons.Outlined.Close, "移除", Modifier.size(13.dp),
                    tint = Color.White.copy(alpha = 0.75f))
            }
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("移除《${book.title}》？") },
                    text = { Text("会同时删除该书的章节缓存与阅读进度，书源不受影响。") },
                    confirmButton = {
                        TextButton(onClick = { confirm = false; state.removeBook(book) }) { Text("移除") }
                    },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
            minLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(book.author.ifBlank { if (book.kind == BookKind.LOCAL) "本地" else "佚名" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        if (p != null && p.chapterIndex > 0) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { p.percent.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
            )
        }
    }
}

// ---------------- 找书 ----------------

@Composable
private fun SearchScreen(state: AppState) {
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
        PageHeader(I18n.t("search.overline"), I18n.t("search.title"), I18n.t("search.subtitle", state.sources.count { it.enabled })) {
            TextButton(onClick = { state.screen = Screen.SOURCES }) { Text("管理书源") }
        }
        Spacer(Modifier.height(22.dp))

        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(I18n.t("search.placeholder")) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { state.search() }),
            trailingIcon = {
                Button(onClick = { state.search() }, shape = RoundedCornerShape(8.dp)) { Text(I18n.t("search.action")) }
            }
        )
        Spacer(Modifier.height(20.dp))

        when {
            // 渐进式搜索：检索中若有结果就先展示，顶部显示"已从 N/M 个书源收集到 M 条"
            state.searching && state.results.isNotEmpty() -> {
                val pct = if (state.searchSourcesTotal > 0)
                    state.searchSourcesDone.toFloat() / state.searchSourcesTotal else 0f
                LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth().height(3.dp))
                Spacer(Modifier.height(6.dp))
                Text(
                    "已从 ${state.searchSourcesDone}/${state.searchSourcesTotal} 个书源收集到 ${state.results.size} 条，仍在检索…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.results, key = { it.sourceId + it.bookUrl }) { r -> ResultRow(state, r) }
                }
            }
            state.searching -> {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                Spacer(Modifier.height(24.dp))
                Text("正在并发检索 ${state.searchSourcesTotal} 个书源…", style = MaterialTheme.typography.bodyMedium)
            }
            state.results.isEmpty() -> EmptyHint(I18n.t("search.empty.title"), I18n.t("search.empty.body"))
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.results, key = { it.sourceId + it.bookUrl }) { r ->
                    ResultRow(state, r)
                }
            }
        }
    }
}

@Composable
private fun ResultRow(state: AppState, r: SearchResult) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(44.dp).height(60.dp).clip(RoundedCornerShape(6.dp))) {
                CoverFallback(r.name, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    listOfNotNull(r.author.ifBlank { null }, r.sourceName, r.lastChapter.ifBlank { null })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            OutlinedButton(
                onClick = { state.addToShelf(r) { book -> state.openBook(book) } },
                shape = RoundedCornerShape(9.dp)
            ) { Text(I18n.t("search.add")) }
        }
    }
}

// ---------------- 书源 ----------------

@Composable
private fun SourcesScreen(state: AppState) {
    var paste by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 32.dp)) {
        PageHeader(I18n.t("sources.overline"), I18n.t("sources.title"), I18n.t("sources.subtitle")) {
            OutlinedButton(onClick = { state.checkAll(onlyFail = true) }, shape = RoundedCornerShape(10.dp),
                enabled = !state.busy && state.sources.any { it.health == "fail" }) {
                Text(I18n.t("sources.checkFail"))
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { state.checkAll() }, shape = RoundedCornerShape(10.dp),
                enabled = !state.busy) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (state.busy) I18n.t("sources.checking") else I18n.t("sources.checkAll"))
            }
        }
        Spacer(Modifier.height(22.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Metric(I18n.t("sources.enabled"), "${state.sources.count { it.enabled }}", "个")
            Metric(I18n.t("sources.ok"), "${state.sources.count { it.health == "ok" }}", "个")
            Metric(I18n.t("sources.fail"), "${state.sources.count { it.health == "fail" }}", "个")
            Metric(I18n.t("sources.unknown"), "${state.sources.count { it.health == "unknown" }}", "个")
        }
        Spacer(Modifier.height(22.dp))

        Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t("sources.import"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(12.dp))
                listOf(I18n.t("sources.paste"), I18n.t("sources.fromUrl")).forEachIndexed { i, label ->
                    Text(
                        label,
                        Modifier.clip(RoundedCornerShape(7.dp))
                            .background(if (tab == i) Palette.Ink.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { tab = i }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { pickFile()?.let { f -> state.importSources(f.readText()) } }) {
                    Text(I18n.t("sources.file"))
                }
            }
            Spacer(Modifier.height(12.dp))
            if (tab == 0) {
                OutlinedTextField(
                    value = paste,
                    onValueChange = { paste = it },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    placeholder = { Text("粘贴书源 JSON（数组或单个对象）") },
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.height(10.dp))
                Row {
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        state.importSources(paste)
                        paste = ""
                    }, shape = RoundedCornerShape(9.dp)) { Text(I18n.t("sources.doImport")) }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = url, onValueChange = { url = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("https://…/bookSource.json") },
                        singleLine = true, shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    var fetching by remember { mutableStateOf(false) }
                    Button(onClick = {
                        if (fetching) return@Button
                        fetching = true
                        state.scope.launch {
                            val body = runCatching { com.readabook.net.Net.get(url.trim()).body }.getOrNull()
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                // 之前借用全局 busy，会把"检测全部书源"按钮一起锁住，且拉取失败时状态卡住
                                fetching = false
                                if (body.isNullOrBlank()) state.toast("拉取失败，检查链接或网络")
                                else state.importSources(body)
                            }
                        }
                    }, enabled = !fetching, shape = RoundedCornerShape(9.dp)) {
                        Text(if (fetching) "拉取中…" else I18n.t("sources.pull"))
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        if (state.sources.isEmpty()) {
            EmptyHint(I18n.t("sources.none.title"), I18n.t("sources.none.body"))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.sources, key = { it.localId }) { s ->
                    SourceRow(state, s)
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, unit: String) {
    Column(
        Modifier.width(132.dp).clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(3.dp))
            Text(unit, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
    }
}

@Composable
private fun SourceRow(state: AppState, s: BookSource) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(10.dp))
                    HealthPill(s.health)
                    if (!s.enabled) {
                        Spacer(Modifier.width(8.dp))
                        Text("已停用", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    (s.group ?: "默认") + " · " + s.origin + if (s.note.isNotBlank() && s.health != "ok") " · ${s.note}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { state.openDebug(s) }) {
                Icon(Icons.Outlined.PlayCircleOutline, "试跑", Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
            }
            Switch(
                checked = s.enabled,
                onCheckedChange = { state.toggleSource(s) },
                colors = androidx.compose.material3.SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Palette.Ink,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = MaterialTheme.colorScheme.outline
                )
            )
            IconButton(onClick = { state.deleteSource(s) }) {
                Icon(Icons.Outlined.DeleteOutline, "删除", Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            }
        }
    }
}

@Composable
private fun StatsPanel(state: AppState) {
    val today = state.stats.lastOrNull()
    // stats 现在是近 28 天，周统计只取最后 7 条，否则"近 7 天"会变成"近四周"
    val weekChars = state.stats.takeLast(7).sumOf { it.second }
    val streak = com.readabook.notes.Notebook.streak(state.stats)
    val cells = com.readabook.notes.Notebook.heatmap(state.stats, 21)
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatCell("今日", "${today?.second ?: 0} 字", "${((today?.third ?: 0L) / 60000)} 分钟")
            Spacer(Modifier.width(10.dp))
            StatCell("近 7 天", "$weekChars 字", "连续 $streak 天")
            Spacer(Modifier.weight(1f))
            Text("近三周阅读热力", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            cells.forEach { cell ->
                val color = when (cell.level) {
                    0 -> MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                    1 -> Palette.Ink.copy(alpha = 0.2f)
                    2 -> Palette.Ink.copy(alpha = 0.4f)
                    3 -> Palette.Ink.copy(alpha = 0.65f)
                    else -> Palette.Ink
                }
                Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(color))
            }
        }
    }
}

@Composable
private fun StatCell(title: String, value: String, sub: String) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(sub, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
    }
}

@Composable
fun ImportDialog(state: AppState) {
    val p = state.pendingImport ?: return
    AlertDialog(
        onDismissRequest = { state.cancelImport() },
        title = { Text("导入预览") },
        text = {
            Column {
                Text("新增 ${p.added.size} · 更新 ${p.updated.size} · 指纹冲突 ${p.conflict.size} · 未变 ${p.skipped}")
                Spacer(Modifier.height(8.dp))
                Text(
                    "「更新」会覆盖同名地址源的规则；「指纹冲突」是同规则不同地址，默认一并加入。" +
                        "建议只勾选需要的源，烂源会拖慢整体检测。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                if (p.updated.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(p.updated.take(3).joinToString("、") { it.name }, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { state.confirmImport(includeUpdates = true) }) { Text("全部导入") }
        },
        dismissButton = {
            Row {
                if (p.updated.isNotEmpty()) {
                    TextButton(onClick = { state.confirmImport(includeUpdates = false) }) { Text("跳过更新") }
                }
                TextButton(onClick = { state.cancelImport() }) { Text("取消") }
            }
        }
    )
}

@Composable
fun DebugDialog(state: AppState) {
    val s = state.debugSource ?: return
    AlertDialog(
        onDismissRequest = { state.closeDebug() },
        title = { Text("试跑：${s.name}") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (state.debugRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.debugLog.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { state.runDebug(s, state.query.ifBlank { "剑来" }) }) { Text("再跑一次") }
        },
        dismissButton = { TextButton(onClick = { state.closeDebug() }) { Text("关闭") } }
    )
}

/** 首次启动引导：本软件不内置书源/书籍，先教用户导入，避免开箱一片空白。 */
@Composable
fun OnboardingDialog(state: AppState) {
    if (!state.onboardingOpen) return
    AlertDialog(
        onDismissRequest = { state.finishOnboarding() },
        title = { Text("欢迎使用 Read abook") },
        text = {
            Column {
                Text("这是一款本地优先、无广告的纯净阅读器，首次使用时书源和书架都是空的。",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Text("1. 导入书源：左侧「书源」页 → 导入 Legado/阅读 书源 JSON，即可全网搜书。",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("2. 本地书籍：书架页支持导入 TXT / EPUB / PDF / MOBI 等格式，无需书源。",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("3. 阅读体验：支持听书、AI 伴读（需配置模型）、一键换源续读。所有数据只存本机。",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Text("提示：书源质量决定搜索效果，建议导入后先在「书源」页试跑排查。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
        },
        confirmButton = { TextButton(onClick = { state.finishOnboarding() }) { Text("开始使用") } }
    )
}

internal fun pickFile(): File? {
    val chooser = JFileChooser()
    chooser.fileSelectionMode = JFileChooser.FILES_ONLY
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** 多格式导入选择器：一次看到所有支持的书籍格式。 */
/** 解析 #RRGGBB / #AARRGGBB 颜色字符串，供标注色板复用。 */
internal fun hexColor(raw: String, fallback: Color = Color(0xFFC8A24A)): Color = runCatching {
    val hex = raw.trim().removePrefix("#")
    when (hex.length) {
        6 -> Color(("FF$hex").toLong(16).toInt())
        8 -> Color(hex.toLong(16).toInt())
        else -> fallback
    }
}.getOrDefault(fallback)

fun pickBookFile(): File? {
    val chooser = JFileChooser()
    chooser.fileSelectionMode = JFileChooser.FILES_ONLY
    val exts = com.readabook.format.Importer.supportedExtensions
    chooser.fileFilter = object : javax.swing.filechooser.FileFilter() {
        override fun accept(f: File) = f.isDirectory || f.extension.lowercase() in exts
        override fun getDescription() = "书籍文件 (" + exts.sorted().joinToString(", ") { "*.$it" } + ")"
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** 保存对话框：统一 ext，避免用户手输后缀。 */
fun pickSaveFile(suggested: String, ext: String): File? {
    val chooser = JFileChooser()
    chooser.selectedFile = File(suggested)
    return if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
        val f = chooser.selectedFile
        if (f.extension.equals(ext, ignoreCase = true)) f else File(f.absolutePath + ".$ext")
    } else null
}

/** 目录选择：笔记批量导出用。 */
fun pickDirectory(): File? {
    val chooser = JFileChooser()
    chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}
