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
import java.nio.charset.Charset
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
            // 详情要发 HTTP 请求，必须离开主线程，否则 Android 会直接抛 NetworkOnMainThreadException
            val detail = withContext(Dispatchers.IO) {
                runCatching { Engine.detail(src, r.bookUrl) }.getOrNull()
            }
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
            try {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes == null || bytes.isEmpty()) { toast("文件读不出来"); return@launch }
                val raw = decodeText(bytes)
                if (raw.isBlank()) { toast("文件是空的"); return@launch }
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
                withContext(Dispatchers.IO) {
                    store.saveBook(book)
                    store.saveChapters(id, chapters.mapIndexed { i, (name, body) ->
                        Chapter(bookId = id, index = i, title = name, url = "local:$i").also { store.putCache(id, i, body) }
                    })
                }
                reload()
                toast("已导入《$title》，${chapters.size} 章")
            } catch (e: Exception) {
                toast("导入失败：${e.message ?: "未知错误"}")
            } finally {
                busy = false
            }
        }
    }

    /** 中文 TXT 常见 UTF-8/GBK 混用：按替换字符比例挑一个解码结果。 */
    private fun decodeText(bytes: ByteArray): String {
        for (cs in listOf(Charsets.UTF_8, Charset.forName("GB18030"), Charset.forName("Big5"))) {
            val decoded = runCatching { String(bytes, cs) }.getOrNull() ?: continue
            if (decoded.count { it == '\uFFFD' } * 20 < decoded.length.coerceAtLeast(1)) return decoded
        }
        return String(bytes, Charsets.UTF_8)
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
            try {
                var chs = withContext(Dispatchers.IO) { store.chapters(book.id) }
                val src = sources.firstOrNull { it.localId == book.sourceId }
                if (chs.isEmpty() && src != null) {
                    chs = withContext(Dispatchers.IO) {
                        runCatching { Engine.chapters(src, book) }.getOrDefault(emptyList())
                    }
                    if (chs.isNotEmpty()) withContext(Dispatchers.IO) { store.saveChapters(book.id, chs) }
                }
                chapters = chs
                if (chs.isEmpty()) {
                    text = "（没有目录：书源可能已失效，或这本书需要重新添加）"
                    toast("目录为空")
                } else {
                    val p = withContext(Dispatchers.IO) { store.progress(book.id) }
                    val idx = (p?.chapterIndex ?: 0).coerceIn(0, chs.size - 1)
                    chapterIndex = idx
                    text = withContext(Dispatchers.IO) { loadText(idx) }
                    withContext(Dispatchers.IO) {
                        store.saveBook(book.copy(lastReadAt = System.currentTimeMillis()))
                        store.saveProgress(Progress(book.id, idx, percent = pct(idx), deviceId = "android", updatedAt = System.currentTimeMillis()))
                    }
                }
            } catch (e: Exception) {
                text = ""
                toast("打开失败：${e.message ?: "未知错误"}")
            } finally {
                // 之前没有 finally：中途抛异常会让"正在加载"永远转圈，看着像卡死
                loadingText = false
            }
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
            try {
                // 取正文是网络请求，之前直接在 Main 上跑，切章会触发 NetworkOnMainThreadException
                text = withContext(Dispatchers.IO) { loadText(idx) }
                current?.let {
                    withContext(Dispatchers.IO) {
                        store.saveProgress(Progress(it.id, idx, percent = pct(idx), deviceId = "android",
                            updatedAt = System.currentTimeMillis()))
                    }
                }
            } catch (e: Exception) {
                text = "（本章加载失败：${e.message ?: "未知错误"}）"
            } finally {
                loadingText = false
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
