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

    init {
        // #18 自动日夜：按当前小时决定初始主题
        if (settings.autoTheme) {
            settings = settings.copy(theme = if (com.readabook.extras.Extras.shouldNight(java.time.LocalDateTime.now().hour)) "night" else "paper")
        }
    }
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

    // 阶段二：AI 伴读
    var aiOpen by mutableStateOf(false)
    var aiQuestion by mutableStateOf("")
    var aiAnswer by mutableStateOf("")
    var aiBusy by mutableStateOf(false)
    private val aiHistory = mutableListOf<Pair<String, String>>()

    // 阶段二：换源
    var switchOpen by mutableStateOf(false)
    var switchCandidates by mutableStateOf<List<SearchResult>>(emptyList())

    // 阶段二：TTS 定时剩余秒
    var ttsSleepRemain by mutableStateOf(0)
    private var sleepJob: kotlinx.coroutines.Job? = null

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

    fun finishOnboarding() {
        settings = settings.copy(onboardingDone = true)
        store.saveSettings(settings)
    }

    // ---------------- 书源 ----------------

    fun importSources(raw: String) {
        val list = Engine.parseSources(raw)
        if (list.isEmpty()) { toast("没有识别到合法书源"); return }
        val existing = store.allSources().associateBy { it.url }
        var added = 0
        var highRisk = 0
        list.forEach { s ->
            val old = existing[s.url]
            // #12：导入时静态审计，高风险计数并提示
            val audit = com.readabook.extras.Extras.auditSource(s)
            if (settings.sourceAuditOnImport && audit.risk == "high") highRisk++
            store.saveSource(if (old != null) s.copy(localId = old.localId) else s)
            added++
        }
        reload()
        toast(if (highRisk > 0) "已导入 $added 个书源，其中 $highRisk 个含高风险规则（书源页可审计）" else "已导入 $added 个书源")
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
        results = emptyList()
        scope.launch {
            val gate = Semaphore(settings.searchConcurrency.coerceIn(2, 16))
            val limit = settings.maxSourcesPerSearch.coerceIn(1, 80)
            // 阶段一（#02）：渐进式展示——每个书源返回即合并刷新，不必等最慢的源
            val collected = java.util.Collections.synchronizedList(mutableListOf<SearchResult>())
            val seen = java.util.Collections.synchronizedSet(HashSet<String>())
            coroutineScope {
                enabled.take(limit).map { s ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            val hits = runCatching { Engine.search(s, q) }.getOrDefault(emptyList())
                            val fresh = hits.filter { seen.add(it.bookUrl) }
                            if (fresh.isNotEmpty()) {
                                collected.addAll(fresh)
                                // 按权重/名称排序后回主线程刷新
                                val snapshot = collected.toList().sortedByDescending { it.sourceName }
                                withContext(Dispatchers.Main) { results = snapshot }
                            }
                        }
                    }
                }.awaitAll()
            }
            results = collected.toList().distinctBy { it.bookUrl }.sortedByDescending { it.sourceName }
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
        updateResumeShortcut() // #50 更新"继续阅读"快捷方式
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
                        store.saveProgress(Progress(book.id, idx, charOffset = p?.charOffset ?: 0,
                            percent = pct(idx), deviceId = "android", updatedAt = System.currentTimeMillis()))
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
            // 阶段一（#53）：后台预取下一章，切章时秒开
            if (settings.prefetchNextChapter && idx + 1 < chapters.size) {
                val book = current
                val nextIdx = idx + 1
                scope.launch(Dispatchers.IO) {
                    if (book != null && store.cache(book.id, nextIdx) == null) {
                        val ch = chapters.getOrNull(nextIdx) ?: return@launch
                        val src = sources.firstOrNull { it.localId == book.sourceId } ?: return@launch
                        val body = runCatching { Engine.content(src, ch) }.getOrDefault("")
                        if (body.isNotBlank()) store.putCache(book.id, nextIdx, body)
                    }
                }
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
                onFinished = {
                    // #41 跨章连续朗读：自然读完且开启续读时，进入下一章继续
                    if (ttsPlaying && settings.ttsContinueChapters && chapterIndex + 1 < chapters.size) {
                        goChapter(chapterIndex + 1)
                        scope.launch {
                            var tries = 0
                            while (loadingText && tries++ < 40) delay(100)
                            if (text.isNotBlank() && ttsPlaying) {
                                paragraphs = text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotBlank() }
                                speaker?.speak(paragraphs, 0, settings.ttsRate)
                            } else ttsPlaying = false
                        }
                    } else { ttsPlaying = false; ttsParagraph = -1 }
                },
                onError = { msg -> toast(msg); ttsPlaying = false }
            )
        }
        ttsPlaying = true
        speaker?.speak(paragraphs, 0, settings.ttsRate)
        // 阶段二：朗读定时停止
        startSleepTimer(settings.ttsSleepMinutes)
    }

    private fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        ttsSleepRemain = 0
        if (!ttsPlaying || minutes <= 0) return
        ttsSleepRemain = minutes * 60
        sleepJob = scope.launch {
            while (ttsSleepRemain > 0 && ttsPlaying) {
                delay(1000)
                ttsSleepRemain--
            }
            if (ttsSleepRemain <= 0 && ttsPlaying) {
                stopTts()
                toast("已到定时时间，朗读停止")
            }
        }
    }

    fun adjustSleep(minutes: Int) {
        saveSettings { it.copy(ttsSleepMinutes = minutes) }
        if (ttsPlaying) startSleepTimer(minutes)
        else toast("朗读定时已设为 ${minutes} 分钟")
    }

    fun stopTts() {
        ttsPlaying = false
        ttsParagraph = -1
        ttsSleepRemain = 0
        sleepJob?.cancel()
        speaker?.stop()
    }

    // ---------------- 阶段二：AI 伴读 ----------------

    fun askAi() {
        val question = aiQuestion.trim()
        if (question.isEmpty()) { toast("先写下你的问题"); return }
        val cfg = com.readabook.ai.Ai.Cfg(
            baseUrl = settings.aiBaseUrl, apiKey = settings.aiApiKey,
            model = settings.aiModel, persona = settings.aiPersona
        )
        aiBusy = true
        aiAnswer = ""
        val context = text
        val history = aiHistory.toList()
        scope.launch {
            val answer = com.readabook.ai.Ai.ask(cfg, context, question, history)
            aiBusy = false
            if (answer.ok) {
                aiAnswer = answer.text
                aiHistory += "user" to question
                aiHistory += "assistant" to answer.text
            } else {
                toast(answer.text)
                aiAnswer = answer.text
            }
        }
    }

    // ---------------- 阶段二：一键换源 ----------------

    /** 按书名在其他启用书源搜索候选，供换源面板选择 */
    fun searchAlternatives() {
        val book = current ?: return
        val title = book.title
        if (title.isBlank()) { toast("书名为空，无法换源"); return }
        val enabled = sources.filter { it.enabled && it.localId != book.sourceId }
        if (enabled.isEmpty()) { toast("没有其他启用的书源可换"); return }
        switchOpen = true
        switchCandidates = emptyList()
        toast("正在其他书源查找《$title》…")
        scope.launch {
            // 设置为 0 时 Semaphore(0) 会永久阻塞，必须夹紧到合法范围
            val gate = Semaphore(settings.searchConcurrency.coerceIn(1, 16))
            val found = coroutineScope {
                enabled.take(settings.maxSourcesPerSearch.coerceIn(1, 80)).map { s ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            runCatching { Engine.search(s, title) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
            }
            // 只保留书名高度相似的候选
            switchCandidates = found.filter {
                it.name.contains(title.take(4)) || title.contains(it.name.take(4))
            }.distinctBy { it.sourceId + it.bookUrl }.take(30)
            if (switchCandidates.isEmpty()) toast("没有找到匹配的换源结果")
        }
    }

    /** 切换到新书源：复用同一本书 id 与阅读进度，只换 sourceId/originUrl/tocUrl 并清目录缓存 */
    fun switchTo(candidate: com.readabook.model.SearchResult, onDone: () -> Unit = {}) {
        val book = current ?: return
        val src = sources.firstOrNull { it.localId == candidate.sourceId } ?: return
        busy = true
        scope.launch {
            val detail = withContext(Dispatchers.IO) {
                runCatching { Engine.detail(src, candidate.bookUrl) }.getOrNull()
            }
            val newChapters = withContext(Dispatchers.IO) {
                val probe = detail ?: book.copy(sourceId = src.localId, originUrl = candidate.bookUrl, tocUrl = candidate.bookUrl)
                runCatching { Engine.chapters(src, probe) }.getOrDefault(emptyList())
            }
            if (newChapters.isEmpty()) {
                busy = false
                toast("该书源取不到目录，换源失败")
                return@launch
            }
            withContext(Dispatchers.IO) {
                // 阶段二：换源保留阅读进度（按章号，不按 URL）。
                // deleteBook 会级联清空书签，必须先快照再按章号 clamp 还原。
                val oldProgress = store.progress(book.id)
                val oldIdx = oldProgress?.chapterIndex ?: chapterIndex
                val oldOffset = oldProgress?.charOffset ?: 0
                val oldBookmarks = store.bookmarks(book.id)
                store.deleteBook(book.id) // 级联清理旧缓存/目录/书签
                val switched = detail?.copy(id = book.id) ?: book.copy(
                    sourceId = src.localId, originUrl = candidate.bookUrl, tocUrl = candidate.bookUrl
                )
                store.saveBook(switched)
                store.saveChapters(book.id, newChapters)
                val keptIdx = oldIdx.coerceIn(0, newChapters.size - 1)
                store.saveProgress(com.readabook.model.Progress(
                    book.id, keptIdx, charOffset = oldOffset,
                    percent = (keptIdx + 1).toFloat() / newChapters.size,
                    deviceId = "android", updatedAt = System.currentTimeMillis()
                ))
                oldBookmarks.forEach { bm ->
                    store.saveBookmark(bm.copy(chapterIndex = bm.chapterIndex.coerceIn(0, newChapters.lastIndex)))
                }
            }
            val keptIdx = withContext(Dispatchers.IO) {
                (store.progress(book.id)?.chapterIndex ?: 0).coerceIn(0, newChapters.lastIndex)
            }
            current = withContext(Dispatchers.IO) { store.allBooks().firstOrNull { it.id == book.id } }
            chapters = newChapters
            chapterIndex = keptIdx
            text = withContext(Dispatchers.IO) { loadText(keptIdx) }
            busy = false
            switchOpen = false
            reload()
            toast("已换源：${src.name}，共 ${newChapters.size} 章（阅读进度按章号保留）")
            onDone()
        }
    }

    // ================= 阶段三增强：书源与搜索（#04-#12） =================

    /** #12 审计当前书源 */
    fun auditSourceText(s: BookSource): String {
        val r = com.readabook.extras.Extras.auditSource(s)
        return if (r.findings.isEmpty()) "未发现高风险规则（风险：${r.risk}）"
        else "风险：${r.risk}\n" + r.findings.joinToString("\n") { "· $it" }
    }

    /** #08 网页剪藏为本地书 */
    fun webClip(url: String, title: String) {
        val u = url.trim()
        if (!u.startsWith("http")) { toast("请输入 http(s) 开头的网址"); return }
        busy = true
        scope.launch {
            val html = withContext(Dispatchers.IO) {
                runCatching { com.readabook.net.Net.get(u).body }.getOrDefault("")
            }
            val text = com.readabook.extras.Extras.webClipToText(html)
            if (text.length < 50) { toast("正文太短或抓取失败"); busy = false; return@launch }
            val name = title.ifBlank { u.substringAfter("//").substringBefore("/").take(30) }
            val id = UUID.randomUUID().toString()
            val book = Book(id = id, title = name, kind = BookKind.LOCAL,
                addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis(),
                wordCount = text.length.toString())
            val chapters = splitTxt(text)
            withContext(Dispatchers.IO) {
                store.saveBook(book)
                store.saveChapters(id, chapters.mapIndexed { i, (cn, body) ->
                    Chapter(bookId = id, index = i, title = cn, url = "local:$i").also { store.putCache(id, i, body) }
                })
            }
            reload(); busy = false; toast("已剪藏《$name》")
        }
    }

    /** #07 OPDS 客户端 */
    var opdsEntries by mutableStateOf<List<com.readabook.extras.Extras.OpdsEntry>>(emptyList())
    fun fetchOpds() {
        val u = settings.opdsUrl.trim()
        if (!u.startsWith("http")) { toast("先在设置里填 OPDS 地址"); return }
        scope.launch {
            val xml = withContext(Dispatchers.IO) {
                runCatching { com.readabook.net.Net.get(u).body }.getOrDefault("")
            }
            opdsEntries = com.readabook.extras.Extras.parseOpds(xml)
            toast(if (opdsEntries.isEmpty()) "OPDS 目录为空或格式不符" else "找到 ${opdsEntries.size} 本")
        }
    }

    /** #11 搜索质量重排 */
    fun reRankSearchResults() {
        val health = sources.associate { it.localId to (if (it.health == "ok") 2 else if (it.health == "fail") 0 else 1) }
        results = com.readabook.extras.Extras.rankResults(results, health)
    }

    /** #50：更新桌面"继续阅读"动态快捷方式 */
    fun updateResumeShortcut() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N_MR1) return
        val book = current ?: return
        try {
            val sm = context.getSystemService(android.content.Context.SHORTCUT_SERVICE) as android.content.pm.ShortcutManager
            val intent = android.content.Intent(context, MainActivity::class.java).apply { action = "resume_reading" }
            val shortcut = android.content.pm.ShortcutInfo.Builder(context, "resume_reading")
                .setShortLabel("继续阅读")
                .setLongLabel("继续阅读《${book.title}》")
                .setIcon(android.graphics.drawable.Icon.createWithResource(context, android.R.drawable.ic_menu_view))
                .setIntent(intent)
                .build()
            sm.setDynamicShortcuts(listOf(shortcut))
        } catch (_: Exception) { }
    }

    /** #28 应用 AI 供应商预设 */
    fun applyProvider(key: String) {
        val p = com.readabook.extras.Extras.provider(key)
        saveSettings { it.copy(aiProviderPreset = key, aiBaseUrl = p.baseUrl, aiModel = p.model) }
        toast("已应用 ${p.label} 预设")
    }

    // ================= 阶段三增强：阅读体验（#13-#24） =================

    /** #21 自动翻页 */
    private var autoScrollJob: kotlinx.coroutines.Job? = null
    var autoScrolling by mutableStateOf(false)
    fun toggleAutoScroll() {
        if (autoScrolling) { autoScrollJob?.cancel(); autoScrolling = false; return }
        val speed = settings.autoScrollSpeed
        if (speed <= 0f) { toast("先在设置里调高翻页速度"); return }
        autoScrolling = true
        autoScrollJob = scope.launch {
            while (autoScrolling) {
                delay((1000f / speed).toLong().coerceIn(16L, 2000L))
                if (chapterIndex + 1 < chapters.size) goChapter(chapterIndex + 1)
                else autoScrolling = false
            }
        }
    }

    fun shutdown() {
        autoScrollJob?.cancel()
        sleepJobCancel()
        speaker?.shutdown()
        speaker = null
    }

    private fun sleepJobCancel() {
        sleepJob?.cancel()
        ttsSleepRemain = 0
    }
}
