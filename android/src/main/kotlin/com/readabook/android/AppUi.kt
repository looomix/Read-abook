// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.readabook.engine.Engine
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.BookSource
import com.readabook.model.Chapter
import com.readabook.model.Progress
import com.readabook.model.SearchResult
import com.readabook.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.UUID

enum class Tab { SHELF, SEARCH, SOURCES, SETTINGS }

/** 全部界面状态集中在这里，Compose 只读它、只调它的方法。 */
class AppUi(private val context: Context) {

    val store = Store(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var tab by mutableStateOf(Tab.SHELF)
    var settings by mutableStateOf(store.settings())
    var sources by mutableStateOf(store.allSources())
    var books by mutableStateOf(store.allBooks())
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var results by mutableStateOf<List<SearchResult>>(emptyList())

    var current by mutableStateOf<Book?>(null)
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
    var chapterIndex by mutableStateOf(0)
    var text by mutableStateOf("")
    var loadingText by mutableStateOf(false)
    var tocOpen by mutableStateOf(false)
    var readerOpen by mutableStateOf(false)

    // 朗读
    var ttsPlaying by mutableStateOf(false)
    var ttsParagraph by mutableStateOf(-1)
    var paragraphs by mutableStateOf<List<String>>(emptyList())
    private var speaker: Speaker? = null
    private var plainText = ""

    private fun toast(msg: String) {
        message = msg
        scope.launch {
            delay(2500)
            if (message == msg) message = null
        }
    }

    fun saveSettings(block: (Settings) -> Settings) {
        settings = block(settings)
        store.saveSettings(settings)
    }

    fun reload() {
        sources = store.allSources()
        books = store.allBooks()
    }

    // ---------------- 书源 ----------------

    fun importSources(raw: String) {
        val list = Engine.parseSources(raw)
        if (list.isEmpty()) { toast("没有识别到合法书源"); return }
        val existing = store.allSources().associateBy { it.url }
        var added = 0
        list.forEach { s ->
            val old = existing[s.url]
            store.saveSource(if (old != null) s.copy(localId = old.localId) else s)
            added++
        }
        reload()
        toast("已导入 $added 个书源")
    }

    fun deleteSource(s: BookSource) {
        store.deleteSource(s.localId)
        reload()
        toast("已移除 ${s.name}")
    }

    fun toggleSource(s: BookSource) {
        store.saveSource(s.copy(enabled = !s.enabled))
        reload()
    }

    // ---------------- 找书 ----------------

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) { toast("先输入书名或作者"); return }
        val enabled = sources.filter { it.enabled }
        if (enabled.isEmpty()) { toast("先导入并启用书源"); return }
        searching = true
        scope.launch {
            val gate = Semaphore(6)
            val all = coroutineScope {
                enabled.take(40).map { s ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            runCatching { Engine.search(s, q) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }
            results = all.flatten().distinctBy { it.bookUrl }
            searching = false
            if (results.isEmpty()) toast("没有结果，书源可能已失效")
        }
    }

    fun addToShelf(r: SearchResult, onDone: (Book) -> Unit = {}) {
        val src = sources.firstOrNull { it.localId == r.sourceId } ?: return
        busy = true
        scope.launch {
            val detail = runCatching { Engine.detail(src, r.bookUrl) }.getOrNull()
            val book = detail ?: Book(
                id = UUID.nameUUIDFromBytes((src.localId + r.bookUrl).toByteArray()).toString(),
                title = r.name, author = r.author, cover = r.cover, intro = r.intro,
                sourceId = src.localId, originUrl = r.bookUrl, lastChapter = r.lastChapter,
                addedAt = System.currentTimeMillis()
            )
            store.saveBook(book)
            reload()
            busy = false
            toast("已加入书架：${book.title}")
            onDone(book)
        }
    }

    /** 本地 TXT：按常见的「第X章」切分，切不出来就整本一章，至少不丢内容。 */
    fun importTxt(uri: Uri) {
        busy = true
        scope.launch {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
                }.orEmpty()
            }.getOrDefault("")
            if (raw.isBlank()) { busy = false; toast("文件读不出来，可能不是 UTF-8 编码"); return@launch }
            val title = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (i >= 0) c.getString(i) else null
                    } else null
                }
            }.getOrNull()?.substringBeforeLast('.') ?: "本地书"
            val id = UUID.randomUUID().toString()
            val book = Book(id = id, title = title, author = "本地", kind = BookKind.LOCAL,
                localPath = uri.toString(), addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis())
            val chapters = splitTxt(raw)
            store.saveBook(book)
            store.saveChapters(id, chapters.mapIndexed { i, (name, body) ->
                Chapter(bookId = id, index = i, title = name, url = "local:$i").also { store.putCache(id, i, body) }
            })
            reload()
            busy = false
            toast("已导入《$title》，${chapters.size} 章")
        }
    }

    private fun splitTxt(raw: String): List<Pair<String, String>> {
        val clean = raw.replace("\r\n", "\n").replace('\r', '\n')
        val regex = Regex("^\\s*(第[0-9一二三四五六七八九十百千零两]{1,10}[章节回卷][^\\n]{0,30})\\s*$", RegexOption.MULTILINE)
        val marks = regex.findAll(clean).toList()
        if (marks.size < 2) return listOf("全文" to clean.trim())
        val out = mutableListOf<Pair<String, String>>()
        val head = clean.substring(0, marks.first().range.first).trim()
        if (head.length > 40) out += "前言" to head
        marks.forEachIndexed { i, m ->
            val start = m.range.last + 1
            val end = if (i + 1 < marks.size) marks[i + 1].range.first else clean.length
            out += m.groupValues[1].trim() to clean.substring(start, end).trim()
        }
        return out
    }

    // ---------------- 阅读 ----------------

    fun openBook(book: Book) {
        current = book
        readerOpen = true
        loadingText = true
        scope.launch {
            var chs = store.chapters(book.id)
            val src = sources.firstOrNull { it.localId == book.sourceId }
            if (chs.isEmpty() && src != null) {
                chs = runCatching { Engine.chapters(src, book) }.getOrDefault(emptyList())
                if (chs.isNotEmpty()) store.saveChapters(book.id, chs)
            }
            chapters = chs
            val p = store.progress(book.id)
            val idx = (p?.chapterIndex ?: 0).coerceIn(0, (chs.size - 1).coerceAtLeast(0))
            chapterIndex = idx
            text = withContext(Dispatchers.IO) { loadText(idx) }
            loadingText = false
            store.saveBook(book.copy(lastReadAt = System.currentTimeMillis()))
            store.saveProgress(Progress(book.id, idx, percent = pct(idx), deviceId = "android", updatedAt = System.currentTimeMillis()))
        }
    }

    private fun pct(idx: Int): Float =
        if (chapters.isEmpty()) 0f else (idx + 1).toFloat() / chapters.size

    private suspend fun loadText(idx: Int): String {
        val book = current ?: return ""
        val ch = chapters.getOrNull(idx) ?: return ""
        store.cache(book.id, idx)?.let { return it }
        if (book.kind == BookKind.LOCAL) return ""
        val src = sources.firstOrNull { it.localId == book.sourceId } ?: return ""
        val body = runCatching { Engine.content(src, ch) }.getOrDefault("")
        if (body.isNotBlank()) store.putCache(book.id, idx, body)
        return body.ifBlank { "（本章为空，书源可能失效或需要登录）" }
    }

    fun goChapter(idx: Int) {
        if (idx !in chapters.indices) return
        stopTts()
        chapterIndex = idx
        loadingText = true
        scope.launch {
            val t = loadText(idx)
            text = t
            loadingText = false
            current?.let {
                store.saveProgress(Progress(it.id, idx, percent = pct(idx), deviceId = "android",
                    updatedAt = System.currentTimeMillis()))
            }
        }
    }

    fun next() = goChapter(chapterIndex + 1)
    fun prev() = goChapter(chapterIndex - 1)

    fun closeReader() {
        stopTts()
        current?.let {
            store.saveProgress(Progress(it.id, chapterIndex, percent = pct(chapterIndex), deviceId = "android",
                updatedAt = System.currentTimeMillis()))
        }
        readerOpen = false
        reload()
    }

    // ---------------- 朗读 ----------------

    fun toggleTts() {
        if (ttsPlaying) { stopTts(); return }
        val body = text
        if (body.isBlank()) { toast("本章没有可朗读内容"); return }
        plainText = body
        paragraphs = body.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotBlank() }
        if (speaker == null) {
            speaker = Speaker(
                context,
                onIndex = { ttsParagraph = it },
                onFinished = { ttsPlaying = false; ttsParagraph = -1 },
                onError = { msg -> toast(msg); ttsPlaying = false }
            )
        }
        ttsPlaying = true
        speaker?.speak(paragraphs, 0, settings.ttsRate)
    }

    fun stopTts() {
        ttsPlaying = false
        ttsParagraph = -1
        speaker?.stop()
    }

    fun shutdown() {
        speaker?.shutdown()
        speaker = null
        scope.launch { delay(0) }
    }
}
