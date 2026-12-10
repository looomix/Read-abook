// SPDX-License-Identifier: Apache-2.0
package com.readabook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.readabook.ai.Ai
import com.readabook.i18n.I18n
import com.readabook.sync.Sync
import com.readabook.sync.AutoSync
import com.readabook.sync.Backup
import com.readabook.sync.Offline
import com.readabook.update.ReleaseInfo
import com.readabook.update.Updater
import com.readabook.sync.Pairing
import com.readabook.format.Importer
import com.readabook.notes.Notebook
import com.readabook.security.Secrets
import com.readabook.studio.Studio
import com.readabook.studio.VerifiedRef
import com.readabook.tts.Audio
import com.readabook.tts.SleepTimer
import com.readabook.ui.PageBreaker
import com.readabook.core.AppLog
import com.readabook.core.Diagnostics
import com.readabook.library.Library
import com.readabook.model.*
import com.readabook.source.SourceService
import com.readabook.source.ValidationResult
import com.readabook.store.Store
import com.readabook.tts.Narrator
import com.readabook.tts.Tts
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID

enum class Screen { SHELF, SEARCH, SOURCES, NOTES, GRAPH, TOOLS, SETTINGS, READER }

const val APP_VERSION = "1.0.0"

/** 待确认的导入：先算差异，再让用户决定，避免一份烂源把好源覆盖掉。 */
data class ImportPreview(
    val added: List<BookSource>,
    val updated: List<BookSource>,
    val conflict: List<BookSource>,
    val skipped: Int
)

data class SearchHit(val chapterIndex: Int, val chapterTitle: String, val offset: Int, val snippet: String)

class AppState(val store: Store) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ttsJob: Job? = null
    private val narrator = Narrator()

    var screen by mutableStateOf(Screen.SHELF)
    var dark by mutableStateOf(false)
    var settings by mutableStateOf(Secrets.reveal(store.dir, store.loadSettings()))
    var sources by mutableStateOf(store.allSources())
    var books by mutableStateOf(store.allBooks())
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var results by mutableStateOf<List<SearchResult>>(emptyList())

    var currentBook by mutableStateOf<Book?>(null)
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
    var chapterIndex by mutableStateOf(0)
    var chapterText by mutableStateOf("")
    var loadingText by mutableStateOf(false)
    var tocOpen by mutableStateOf(false)
    var styleOpen by mutableStateOf(false)
    var noteOpen by mutableStateOf(false)
    var aiOpen by mutableStateOf(false)
    var aiAnswer by mutableStateOf("")
    var aiRefs by mutableStateOf<List<Pair<Int, String>>>(emptyList())
    var aiQuestion by mutableStateOf("")
    var aiBusy by mutableStateOf(false)
    var pageIndex by mutableStateOf(0)
    var pageCount by mutableStateOf(1)
    var ttsPlaying by mutableStateOf(false)
    var ttsPaused by mutableStateOf(false)
    var ttsProgress by mutableStateOf(0f)
    var ttsRange by mutableStateOf<IntRange?>(null)
    var ttsSegText by mutableStateOf("")

    // 人物卡 / 更新 / 配对
    var characters by mutableStateOf<List<CharacterCard>>(emptyList())
    var charBusy by mutableStateOf(false)
    var updateInfo by mutableStateOf<ReleaseInfo?>(null)
    var updateBusy by mutableStateOf(false)
    var pairCodeState by mutableStateOf("")

    // 书源导入 / 调试 / 诊断
    var pendingImport by mutableStateOf<ImportPreview?>(null)
    var debugSource by mutableStateOf<BookSource?>(null)
    var debugLog by mutableStateOf<List<String>>(emptyList())
    var debugRunning by mutableStateOf(false)
    var checks by mutableStateOf<List<Diagnostics.Check>>(emptyList())

    // 书内搜索 / 书签 / 统计
    var findQuery by mutableStateOf("")
    var findHits by mutableStateOf<List<SearchHit>>(emptyList())
    var findBusy by mutableStateOf(false)
    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList())
    var stats by mutableStateOf(store.readingStats(28))
    /** 当前章内字符偏移，离开阅读页时随进度一起落库，下次打开能回到原位置。 */
    var pageOffset by mutableStateOf(0)
    /** 打开书/跳转章节后需要定位到的字符偏移，由阅读页在分页完成后消费。 */
    var pendingSeek by mutableStateOf<Int?>(null)
    var crashNotice by mutableStateOf(AppLog.lastCrash())

    // 标注与知识管理
    var notes by mutableStateOf<List<Note>>(emptyList())
    var highlights by mutableStateOf<List<Note>>(emptyList())
    var graph by mutableStateOf(KnowledgeGraph(emptyList(), emptyList()))
    var refs by mutableStateOf<List<VerifiedRef>>(emptyList())
    var selection by mutableStateOf<IntRange?>(null)
    var selectedText by mutableStateOf("")
    var dictEntry by mutableStateOf<Notebook.DictEntry?>(null)

    // 生态与工程
    var subscriptions by mutableStateOf<List<Store.Subscription>>(emptyList())
    var skills by mutableStateOf<List<AiSkill>>(emptyList())
    var conflicts by mutableStateOf<List<SyncConflict>>(emptyList())
    var updateFile by mutableStateOf<File?>(null)
    var lastImportMessage by mutableStateOf("")
    var sleepRemain by mutableStateOf(0)

    private val sleepTimer = SleepTimer(scope) { stopTts() }
    private var autoSync: AutoSync? = null

    private var sessionStart = 0L
    private var sessionChars = 0
    private var settingsSaveJob: Job? = null
    private val aiCache = HashMap<String, Ai.Answer>()

    /** 设备标识在构造期就定下来并落库，避免 lazy 首次访问发生在 Compose 组合中触发状态写。 */
    val deviceId: String

    init {
        val loaded = settings
        deviceId = loaded.deviceId.ifBlank {
            UUID.randomUUID().toString().take(8).also {
                settings = loaded.copy(deviceId = it)
                store.saveSettings(Secrets.protect(store.dir, settings))
            }
        }
        I18n.set(I18n.of(settings.language))
        AppLog.info("启动：${store.dir.absolutePath}")
        if (store.skills().isEmpty()) Studio.builtinSkills().forEach { store.saveSkill(it) }
        refreshLibraryData()
        autoSync = AutoSync(store, { settings }, { deviceId }) { msg -> toast(msg) }
            .also { it.start(scope) }
    }

    private fun refreshLibraryData() {
        skills = store.skills()
        subscriptions = store.subscriptions()
        conflicts = store.conflicts()
    }

    fun toast(msg: String) {
        message = msg
        scope.launch {
            delay(2600)
            if (message == msg) message = null
        }
    }

    /**
     * 设置项每次变更立即更新界面，落库延后 400ms 合并。
     * 之前滑杆每拖一像素、密码框每敲一个字符都同步写一次 SQLite + AES 加密，长文本输入会明显卡顿。
     */
    fun saveSettings(block: (Settings) -> Settings) {
        settings = block(settings)
        I18n.set(I18n.of(settings.language))
        settingsSaveJob?.cancel()
        settingsSaveJob = scope.launch {
            delay(400)
            runCatching { store.saveSettings(Secrets.protect(store.dir, settings)) }
        }
    }

    /** 退出前把未落库的设置写完。 */
    fun flushSettings() {
        settingsSaveJob?.cancel()
        runCatching { store.saveSettings(Secrets.protect(store.dir, settings)) }
    }

    fun reload() {
        sources = store.allSources()
        books = store.allBooks()
    }

    // ---------------- 书源 ----------------

    fun importSources(raw: String) {
        val parsed = SourceService.parseSources(raw)
        if (parsed.isEmpty()) {
            toast("没有识别到合法书源，请检查 JSON 结构")
            return
        }
        val existing = store.allSources()
        val byUrl = existing.associateBy { it.url }
        val byFp = existing.associateBy { it.fingerprint }
        val added = mutableListOf<BookSource>()
        val updated = mutableListOf<BookSource>()
        val conflict = mutableListOf<BookSource>()
        var skipped = 0
        parsed.forEach { s ->
            val old = byUrl[s.url]
            val same = byFp[s.fingerprint]
            when {
                old == null && same == null -> added += s
                old != null && old.fingerprint == s.fingerprint -> skipped++
                old != null -> updated += s.copy(localId = old.localId, health = old.health, failCount = old.failCount)
                else -> conflict += s
            }
        }
        if (added.isEmpty() && updated.isEmpty() && conflict.isEmpty()) {
            toast("全部 $skipped 个书源已存在且规则一致，无需更新")
            return
        }
        pendingImport = ImportPreview(added, updated, conflict, skipped)
    }

    fun confirmImport(includeUpdates: Boolean) {
        val p = pendingImport ?: return
        pendingImport = null
        var n = 0
        (p.added + p.conflict).forEach { s ->
            val v = SourceService.validateStatic(s)
            store.saveSource(s.copy(
                health = if (v.ok) "unknown" else "fail",
                note = if (v.ok) "待检测" else "${v.stage}：${v.detail}"
            ))
            n++
        }
        if (includeUpdates) p.updated.forEach { s ->
            val v = SourceService.validateStatic(s)
            store.saveSource(s.copy(
                health = if (v.ok) "unknown" else "fail",
                note = if (v.ok) "已更新" else "${v.stage}：${v.detail}"
            ))
            n++
        }
        reload()
        toast("导入完成：新增/覆盖 $n 个，跳过 ${p.skipped} 个未变")
        checkAll(onlyNew = true)
    }

    fun cancelImport() { pendingImport = null }

    fun deleteSource(s: BookSource) {
        store.deleteSource(s.localId)
        reload()
        toast("已移除《${s.name}》")
    }

    fun toggleSource(s: BookSource) {
        store.saveSource(s.copy(enabled = !s.enabled))
        reload()
    }

    /** 批量检测；onlyNew 只测未检测过的，onlyFail 只测失败过的。 */
    fun checkAll(onlyNew: Boolean = false, onlyFail: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            val all = store.allSources()
            val list = when {
                onlyFail -> all.filter { it.health == "fail" }
                onlyNew -> all.filter { it.health == "unknown" }
                else -> all
            }
            if (list.isEmpty()) {
                withContext(Dispatchers.Main) { busy = false; toast("没有需要检测的书源") }
                return@launch
            }
            val okCount = java.util.concurrent.atomic.AtomicInteger(0)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            try {
                // 串行体检在几十个源时要跑十几分钟，这里 4 路并发 + 单源 60 秒硬超时
                coroutineScope {
                    val permits = kotlinx.coroutines.sync.Semaphore(4)
                    list.map { s ->
                        async(Dispatchers.IO) {
                            permits.withPermit {
                                val r = withTimeoutOrNull(60_000) {
                                    runCatching { SourceService.check(s) }
                                        .getOrElse { ValidationResult(false, "异常", it.message ?: "检测失败") }
                                } ?: ValidationResult(false, "超时", "60 秒无响应")
                                if (r.ok) okCount.incrementAndGet()
                                runCatching {
                                    store.saveSource(s.copy(
                                        health = if (r.ok) "ok" else "fail",
                                        lastCheckAt = System.currentTimeMillis(),
                                        failCount = if (r.ok) 0 else s.failCount + 1,
                                        note = "${r.stage}：${r.detail}"
                                    ))
                                }
                                val n = done.incrementAndGet()
                                withContext(Dispatchers.Main) { toast("书源检测 $n/${list.size}") }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    reload()
                    busy = false
                }
            }
            toast("检测完成：${okCount.get()}/${list.size} 正常")
        }
    }

    fun openDebug(s: BookSource) {
        debugSource = s
        debugLog = listOf("正在试跑…")
        runDebug(s, query.ifBlank { "剑来" })
    }

    fun runDebug(s: BookSource, keyword: String) {
        debugRunning = true
        scope.launch {
            val log = runCatching { SourceService.debug(s, keyword) }
                .getOrElse { listOf("调试失败：${it.message}") }
            withContext(Dispatchers.Main) {
                debugLog = log
                debugRunning = false
            }
        }
    }

    fun closeDebug() { debugSource = null; debugLog = emptyList() }

    // ---------------- 找书 ----------------

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) { toast("先输入书名或作者"); return }
        searching = true
        scope.launch {
            val r = SourceService.searchAll(store.allSources(), q)
            withContext(Dispatchers.Main) {
                results = r
                searching = false
                if (r.isEmpty()) toast("没有结果，可能需要更新书源")
            }
        }
    }

    fun addToShelf(result: SearchResult, onDone: (Book) -> Unit = {}) {
        val src = store.allSources().firstOrNull { it.localId == result.sourceId } ?: return
        scope.launch {
            val book = runCatching { SourceService.detail(src, result.bookUrl) }.getOrNull()
            val target = (book ?: Book(
                id = UUID.nameUUIDFromBytes((src.localId + result.bookUrl).toByteArray()).toString(),
                title = result.name, author = result.author, cover = result.cover,
                intro = result.intro, sourceId = src.localId, originUrl = result.bookUrl,
                lastChapter = result.lastChapter
            )).let { d ->
                d.copy(
                    author = d.author.ifBlank { result.author },
                    intro = d.intro.ifBlank { result.intro },
                    cover = d.cover.ifBlank { result.cover },
                    lastReadAt = System.currentTimeMillis()
                )
            }
            store.saveBook(target)
            store.appendChange("book", target.id, AppJson.encodeToString(Book.serializer(), target), deviceId)
            withContext(Dispatchers.Main) { reload(); toast("已加入书架：${target.title}") }
            onDone(target)
        }
    }

    fun importTxt(file: File) {
        scope.launch {
            val book = runCatching { Library.importTxt(store, file) }.getOrElse {
                withContext(Dispatchers.Main) { toast("导入失败：${it.message}") }
                return@launch
            }
            withContext(Dispatchers.Main) { reload(); toast("已导入《${book.title}》") }
        }
    }

    fun removeBook(book: Book) {
        store.deleteBook(book.id)
        if (currentBook?.id == book.id) currentBook = null
        reload()
        toast("已从书架移除《${book.title}》")
    }

    // ---------------- 阅读 ----------------

    fun openBook(book: Book) {
        currentBook = book
        sessionStart = System.currentTimeMillis()
        sessionChars = 0
        loadingText = true
        scope.launch {
            var reload = false
            runCatching {
                val src = store.allSources().firstOrNull { it.localId == book.sourceId }
                val chs = Library.ensureChapters(store, src, book)
                val p = store.progress(book.id)
                val idx = p?.chapterIndex?.coerceIn(0, (chs.size - 1).coerceAtLeast(0)) ?: 0
                val text = Library.chapterText(store, src, book, idx)
                withContext(Dispatchers.Main) {
                    chapters = chs
                    chapterIndex = idx
                    chapterText = text.ifBlank {
                        if (chs.isEmpty()) "这本书还没有章节。请检查书源，或在「书源」里试跑该源。" else ""
                    }
                    pageIndex = 0
                    pageOffset = 0
                    // 上次读到的章内位置，等分页完成后由阅读页消费
                    pendingSeek = p?.takeIf { it.chapterIndex == idx && it.charOffset > 0 }?.charOffset
                    bookmarks = store.bookmarks(book.id)
                    characters = store.characters(book.id)
                    screen = Screen.READER
                    reload = text.isBlank() && chs.isNotEmpty()
                }
                prefetch(idx + 1)
            }.onFailure { e ->
                AppLog.error("打开图书失败", e)
                withContext(Dispatchers.Main) {
                    toast("打开《${book.title}》失败：${e.message ?: "未知错误"}")
                    screen = Screen.SHELF
                }
            }
            withContext(Dispatchers.Main) { loadingText = false }
            if (reload) loadChapter(chapterIndex)
        }
    }

    fun loadChapter(index: Int) {
        val book = currentBook ?: return
        if (index !in chapters.indices) return
        flushSession()
        loadingText = true
        chapterIndex = index
        pageIndex = 0
        pageOffset = 0
        scope.launch {
            var text = ""
            var failure: Throwable? = null
            try {
                val src = store.allSources().firstOrNull { it.localId == book.sourceId }
                text = Library.chapterText(store, src, book, index)
            } catch (e: Throwable) {
                failure = e
            }
            withContext(Dispatchers.Main) {
                chapterText = if (text.isBlank()) "（本章抓取为空，可能是书源失效或需要登录。可在「书源」里试跑排查。）" else text
                // 无论成功失败都必须复位，否则异常时加载指示会一直转，看起来就是卡死
                loadingText = false
                bookmarks = runCatching { store.bookmarks(book.id) }.getOrDefault(emptyList())
                failure?.let { toast("本章加载失败：${it.message ?: "未知错误"}") }
            }
            if (text.isNotBlank()) {
                runCatching { persistProgress(index, 0) }
                prefetch(index + 1)
            }
        }
    }

    /** 后台预取下一章，翻章时直接命中缓存。 */
    private fun prefetch(index: Int) {
        val book = currentBook ?: return
        if (index !in chapters.indices) return
        if (store.cache(book.id, index) != null) return
        scope.launch {
            val src = store.allSources().firstOrNull { it.localId == book.sourceId }
            runCatching { Library.chapterText(store, src, book, index) }
        }
    }

    fun nextChapter() { if (chapterIndex < chapters.size - 1) loadChapter(chapterIndex + 1) }
    fun prevChapter() { if (chapterIndex > 0) loadChapter(chapterIndex - 1) }

    fun persistProgress(index: Int, offset: Int) {
        val book = currentBook ?: return
        val hash = Library.paraHash(chapterText.take(if (offset in 1..chapterText.length) offset else chapterText.length))
        val p = Progress(
            bookId = book.id, chapterIndex = index, charOffset = offset, paraHash = hash,
            percent = Library.progressPercent(index, chapters.size),
            deviceId = deviceId, updatedAt = System.currentTimeMillis()
        )
        store.saveProgress(p)
        store.appendChange("progress", book.id, AppJson.encodeToString(Progress.serializer(), p), deviceId)
        store.saveBook(book.copy(lastReadAt = System.currentTimeMillis()))
    }

    /** 换章/退出阅读时把本次时长与字数记进统计。 */
    fun flushSession() {
        if (sessionStart <= 0L) return
        val ms = System.currentTimeMillis() - sessionStart
        if (sessionChars > 0 && ms > 5000) runCatching { store.addReading(sessionChars, ms) }
        stats = runCatching { store.readingStats(28) }.getOrDefault(stats)
        sessionStart = System.currentTimeMillis()
        sessionChars = 0
    }

    fun leaveReader() {
        flushSession()
        stopTts()
        persistProgress(chapterIndex, pageOffset)
        sessionStart = 0
        screen = Screen.SHELF
    }

    fun addNote(text: String, content: String) {
        val book = currentBook ?: return
        val n = Note(
            id = UUID.randomUUID().toString(), bookId = book.id,
            chapterIndex = chapterIndex,
            chapterTitle = chapters.getOrNull(chapterIndex)?.title ?: "",
            startOffset = 0, endOffset = 0, text = text, content = content,
            createdAt = System.currentTimeMillis()
        )
        store.saveNote(n)
        toast("笔记已保存")
    }

    fun notes() = currentBook?.let { store.notes(it.id) } ?: emptyList()

    fun addBookmark(offset: Int) {
        val book = currentBook ?: return
        val b = Bookmark(
            id = UUID.randomUUID().toString(), bookId = book.id, chapterIndex = chapterIndex,
            charOffset = offset, label = chapters.getOrNull(chapterIndex)?.title ?: "",
            createdAt = System.currentTimeMillis()
        )
        store.saveBookmark(b)
        bookmarks = store.bookmarks(book.id)
        toast("已添加书签")
    }

    fun deleteBookmark(id: String) {
        store.deleteBookmark(id)
        currentBook?.let { bookmarks = store.bookmarks(it.id) }
    }

    /** 书内搜索：先查缓存，缺口按需抓取，限制总量避免把源站打爆。 */
    fun searchInBook() {
        val q = findQuery.trim()
        val book = currentBook ?: return
        if (q.isEmpty()) { toast("输入要查找的词"); return }
        findBusy = true
        scope.launch {
            val hits = mutableListOf<SearchHit>()
            val src = store.allSources().firstOrNull { it.localId == book.sourceId }
            var fetched = 0
            for (ch in chapters) {
                if (hits.size >= 80 || fetched >= 40) break
                val text = store.cache(book.id, ch.index) ?: run {
                    fetched++
                    runCatching { Library.chapterText(store, src, book, ch.index) }.getOrDefault("")
                }
                if (text.isBlank()) continue
                var from = 0
                while (hits.size < 80) {
                    val at = text.indexOf(q, from)
                    if (at < 0) break
                    val start = (at - 12).coerceAtLeast(0)
                    val end = (at + q.length + 18).coerceAtMost(text.length)
                    hits += SearchHit(ch.index, ch.title, at, text.substring(start, end).replace("\n", " "))
                    from = at + q.length
                }
            }
            withContext(Dispatchers.Main) {
                findHits = hits
                findBusy = false
                if (hits.isEmpty()) toast("全书没有找到「$q」")
            }
        }
    }

    // ---------------- 听书 ----------------

    fun toggleTts() {
        if (ttsPlaying) { stopTts(); return }
        if (chapterText.isBlank()) { toast("本章没有可朗读内容"); return }
        ttsPlaying = true
        ttsPaused = false
        ttsJob = scope.launch {
            // 用与阅读页完全一致的文本切段，偏移才能直接用于高亮；
            // 先套用"朗读过滤"正则，再切分，这样偏移依旧对得上原文本
            val display = PageBreaker.prepare(chapterText, settings.indent)
            val segments = Tts.segment(display)
                .filterNot { seg -> Audio.matchesAny(seg.text, settings.ttsFilters) }
            if (segments.isEmpty()) { toast("本章内容被朗读过滤规则全部跳过"); return@launch }
            // 生产/消费分离：合成第 i 段时，i+1 已在队列里，播放不空档
            val files = Channel<Pair<Int, File?>>(capacity = 2)
            val producer = launch {
                var failures = 0
                for ((i, seg) in segments.withIndex()) {
                    if (!ttsPlaying) break
                    // 分角色朗读：旁白/对话分别取设置里映射的音色，未配置则回落到默认
                    val fallback = settings.ttsVoice.ifBlank { "zh-CN-XiaoxiaoNeural" }
                    val voice = if (!settings.ttsRoleSwitch) fallback
                    else Audio.voiceFor(seg.role, settings.roleVoices, fallback)
                    val file = Tts.synthesize(
                        seg.text.take(600), voice, settings.ttsRate, settings.ttsEngine,
                        settings.aiBaseUrl, settings.aiApiKey
                    )
                    if (file == null) {
                        failures++
                        if (failures >= 2) {
                            withContext(Dispatchers.Main) {
                                toast("朗读引擎不可用：检查网络，或在设置里改用系统语音 / OpenAI")
                            }
                            break
                        }
                    } else {
                        failures = 0
                    }
                    files.send(i to file)
                }
                files.close()
            }
            var played = 0
            try {
                for ((i, file) in files) {
                    if (!ttsPlaying) break
                    if (file != null) {
                        while (ttsPaused && ttsPlaying) delay(150)
                        val seg = segments.getOrNull(i)
                        withContext(Dispatchers.Main) {
                            ttsRange = seg?.takeIf { it.start >= 0 && it.end > it.start }?.let { it.start until it.end }
                            ttsSegText = seg?.text?.trim()?.take(48) ?: ""
                        }
                        narrator.play(file)
                        played++
                        withContext(Dispatchers.Main) { ttsProgress = played.toFloat() / segments.size.coerceAtLeast(1) }
                        val ms = Tts.durationMs(file).takeIf { it > 0 } ?: (file.length() / 40)
                        if (waitWhilePlaying(ms.coerceAtMost(90_000L))) break
                    }
                }
            } finally {
                producer.cancel()
                withContext(Dispatchers.Main) {
                    ttsPlaying = false; ttsPaused = false; ttsProgress = 0f
                    ttsRange = null; ttsSegText = ""
                }
                narrator.stop()
            }
        }
    }

    /** 等这一段播完；被用户停止时返回 true。 */
    private suspend fun waitWhilePlaying(ms: Long): Boolean {
        var left = ms
        while (left > 0) {
            if (!ttsPlaying) return true
            if (ttsPaused) { delay(150); continue }
            val step = 150L.coerceAtMost(left)
            delay(step)
            left -= step
        }
        return !ttsPlaying
    }

    fun pauseTts() {
        if (!ttsPlaying) return
        ttsPaused = !ttsPaused
        if (ttsPaused) narrator.pause() else narrator.resume()
    }

    fun stopTts() {
        ttsPlaying = false
        ttsPaused = false
        ttsJob?.cancel()
        ttsJob = null
        narrator.stop()
        ttsProgress = 0f
        ttsRange = null
        ttsSegText = ""
    }

    // ---------------- AI ----------------

    private fun aiCfg(): Ai.Cfg = Ai.Cfg(settings.aiBaseUrl, settings.aiApiKey, settings.aiModel, settings.aiEmbedModel)

    fun askAi(question: String) {
        val cfg = aiCfg()
        if (!cfg.ready) toast("未配置生成模型，将只展示本地检索到的原文片段")
        val book = currentBook ?: return
        val q = question.trim()
        if (q.isEmpty()) { toast("先写一个问题"); return }
        val skillPrompt = skills.firstOrNull { it.id == settings.activeSkill }?.prompt.orEmpty()
        val effectivePersona = Studio.applySkill(settings.aiPersona, skillPrompt)
        val key = "${book.id}|$chapterIndex|$effectivePersona|$q"
        aiCache[key]?.let {
            aiAnswer = it.text
            aiRefs = it.refs.map { r -> r.chapterIndex to r.snippet }
            return
        }
        aiBusy = true
        aiAnswer = ""
        aiRefs = emptyList()
        scope.launch {
            val ans = Ai.ask(store, book.id, chapterIndex, cfg, effectivePersona, q)
            val texts = ans.refs.associate { r -> r.chapterIndex to store.cache(book.id, r.chapterIndex).orEmpty() }
            withContext(Dispatchers.Main) {
                aiAnswer = ans.text.ifBlank { "没有拿到回答，检查索引是否已建立。" }
                aiRefs = ans.refs.map { it.chapterIndex to it.snippet }
                refs = Studio.verifyRefs(ans.refs, texts) + Studio.extractQuotes(ans.text, texts)
                aiBusy = false
                if (ans.text.isNotBlank()) aiCache[key] = ans
            }
        }
    }

    fun buildIndex() {
        val cfg = aiCfg()
        val book = currentBook ?: return
        if (chapters.isEmpty()) { toast("还没有章节，无法建索引"); return }
        aiBusy = true
        scope.launch {
            // 只索引"读到当前章"为止，既符合防剧透承诺，也避免把整本书正文一次性堆进内存
            val upTo = chapterIndex.coerceIn(0, chapters.lastIndex)
            val map = (0..upTo).associateWith { Library.readTextSync(store, book, it) }
            val built = runCatching { Ai.indexBook(store, book.id, map, cfg) }.isSuccess
            withContext(Dispatchers.Main) {
                aiBusy = false
                aiCache.clear()
                toast(
                    if (built) "已索引前 ${upTo + 1} 章（读到哪索引到哪，不剧透后文）"
                    else "索引失败，检查文本"
                )
            }
        }
    }

    fun summarizeChapter() {
        val cfg = aiCfg()
        if (!cfg.ready) { toast("先在设置里填 AI 接口与 Key"); return }
        if (chapterText.isBlank()) return
        aiBusy = true
        aiAnswer = ""
        scope.launch {
            val text = Ai.summarize(cfg, chapters.getOrNull(chapterIndex)?.title ?: "本章", chapterText)
            withContext(Dispatchers.Main) {
                aiAnswer = text.ifBlank { "摘要生成失败" }
                aiBusy = false
            }
        }
    }

    fun jumpTo(chapter: Int) {
        if (chapter in chapters.indices) { loadChapter(chapter); tocOpen = false; aiOpen = false }
    }

    // ---------------- 同步 ----------------

    fun syncPush() {
        scope.launch {
            val ok = Sync.webdavPut(settings, Sync.export(store, deviceId))
            withContext(Dispatchers.Main) { toast(if (ok) "已上传到 WebDAV" else "上传失败，检查配置") }
        }
    }

    fun syncPull() {
        scope.launch {
            val raw = Sync.webdavGet(settings)
            if (raw == null) {
                withContext(Dispatchers.Main) { toast("没有找到远端备份") }
                return@launch
            }
            val n = Sync.merge(store, raw)
            withContext(Dispatchers.Main) { reload(); toast("合并 $n 条记录") }
        }
    }

    fun lanPull(host: String, code: String) {
        scope.launch {
            val r = runCatching { Sync.pullFrom(store, host, code) }.getOrNull()
            withContext(Dispatchers.Main) {
                reload()
                toast(if (r == null) "拉取失败：检查地址与配对码" else "全量合并 ${r.applied} 条，冲突 ${r.conflicts} 条")
            }
        }
    }

    fun lanPullDelta(host: String, code: String) {
        scope.launch {
            val r = runCatching { Sync.pullDelta(store, host, code) }.getOrNull()
            withContext(Dispatchers.Main) {
                reload()
                toast(if (r == null) "增量拉取失败：检查地址与配对码" else "增量合并 ${r.applied} 条")
            }
        }
    }

    fun lanPush(host: String, code: String) {
        scope.launch {
            val ok = Sync.pushTo(store, deviceId, host, code)
            withContext(Dispatchers.Main) { toast(if (ok) "已推送到 $host" else "推送失败：检查地址与配对码") }
        }
    }

    // ---------------- 配对 ----------------

    data class PairInfo(val hosts: List<String>, val port: Int, val code: String) {
        val payload: String get() = Pairing.payload(hosts.firstOrNull() ?: "", port, code)
    }

    /** 手动启动配对服务：端口被占或设置里关了局域网同步时也能单独拉起。 */
    fun startPairing(port: Int = 8765) {
        AppLog.info("手动启动配对服务，端口 $port")
        runCatching { Sync.startLanServer(store, deviceId, port) }
            .onSuccess { refreshPairing(port); AppLog.info("配对服务已启动，码=$pairCodeState"); toast("配对服务已启动") }
            .onFailure { AppLog.warn("配对服务启动失败：${it.message}"); toast("配对服务启动失败：${it.message ?: "端口被占用"}") }
    }

    /** 启服时调用，把配对码与二维码内容同步到 UI。 */
    fun refreshPairing(port: Int) {
        pairCodeState = Sync.pairCode
    }

    fun pairInfo(port: Int = 8765): PairInfo = PairInfo(Pairing.localIps(), port, pairCodeState)

    // ---------------- 人物卡 ----------------

    fun extractCharacters() {
        val cfg = aiCfg()
        if (!cfg.ready) { toast("先在设置里填 AI 接口与 Key"); return }
        val book = currentBook ?: return
        if (chapterText.isBlank()) return
        charBusy = true
        scope.launch {
            val list = runCatching {
                Ai.characters(cfg, book.id, chapterIndex, chapters.getOrNull(chapterIndex)?.title ?: "", chapterText)
            }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                if (list.isNotEmpty()) {
                    store.saveCharacters(book.id, list)
                    characters = store.characters(book.id)
                    toast("识别到 ${list.size} 个人物")
                } else {
                    toast("本章没有抽到人物，换一章试试")
                }
                charBusy = false
            }
        }
    }

    // ---------------- 更新 ----------------

    fun checkUpdate() {
        val feed = settings.updateFeed.trim()
        if (feed.isEmpty()) { toast("先在设置里填发布信息地址"); return }
        updateBusy = true
        scope.launch {
            val info = runCatching { Updater.check(feed, APP_VERSION) }.getOrNull()
            withContext(Dispatchers.Main) {
                updateInfo = info
                updateBusy = false
                toast(if (info == null) "已是最新版本（$APP_VERSION）" else "发现新版本 ${info.version}")
            }
        }
    }

    // ---------------- 维护 ----------------

    fun runSelfCheck() {
        scope.launch {
            val list = Diagnostics.selfCheck(store, settings)
            withContext(Dispatchers.Main) { checks = list }
        }
    }

    fun exportDiagnostics() {
        scope.launch {
            val f = runCatching { Diagnostics.exportBundle(store, settings) }.getOrNull()
            withContext(Dispatchers.Main) {
                toast(if (f != null) "诊断包：${f.name}" else "导出失败")
            }
        }
    }

    fun clearCache() {
        store.clearCache()
        toast("正文缓存已清空")
    }

    fun clearCrashNotice() {
        AppLog.clearCrash()
        crashNotice = null
    }

    // ---------------- 多格式导入（路线图 #01 #02） ----------------

    fun importBook(file: File) {
        scope.launch {
            val result = runCatching { Importer.import(store, file) }
            withContext(Dispatchers.Main) {
                result.onSuccess { imported ->
                    reload()
                    lastImportMessage = imported.messages.joinToString("；").ifBlank {
                        "已导入《${imported.book.title}》：${imported.chapters.size} 章（${imported.book.format}）"
                    }
                    toast(lastImportMessage)
                }.onFailure { toast("导入失败：${it.message ?: "未知错误"}") }
            }
        }
    }

    // ---------------- 标注 / 笔记 / 知识（#13 #14 #15 #16 #17） ----------------

    /**
     * 刷新批注与关系图。之前直接在 UI 线程读全库批注并重建图，
     * 长篇（上千章）打开阅读页会明显顿住，这里整体挪到 IO 线程。
     */
    fun refreshAnnotations() {
        val book = currentBook ?: return
        val snapshot = chapters
        scope.launch {
            val n = runCatching { store.notes(book.id) }.getOrDefault(emptyList())
            val h = runCatching { store.highlights(book.id) }.getOrDefault(emptyList())
            val cards = runCatching { store.characters(book.id) }.getOrDefault(emptyList())
            val texts = snapshot.associate { it.index to store.cache(book.id, it.index).orEmpty() }
            val g = runCatching { Studio.buildGraph(cards, texts) }.getOrDefault(KnowledgeGraph(emptyList(), emptyList()))
            withContext(Dispatchers.Main) {
                notes = n
                highlights = h
                graph = g
                if (cards.isNotEmpty()) characters = cards
            }
        }
    }

    fun addHighlight(selected: String, color: String) {
        val book = currentBook ?: return
        if (selected.isBlank()) { toast("先拖选一段文字"); return }
        val n = Notebook.highlight(book.id, chapterIndex, chapterTitleValue(), selected, chapterText, color)
        store.saveNote(n)
        selection = null
        selectedText = ""
        refreshAnnotations()
        toast("已划线（${color}）")
    }

    fun removeHighlight(id: String) {
        store.deleteNote(id)
        refreshAnnotations()
    }

    fun exportNotes(markdown: Boolean, target: File) {
        val book = currentBook ?: return
        val ok = if (markdown) Notebook.exportMarkdown(store, book, target) else Notebook.exportJson(store, book, target)
        toast(if (ok) "已导出到 ${target.name}" else "导出失败")
    }

    fun exportAllNotes(dir: File) {
        val n = Notebook.exportAll(store, dir)
        toast("已导出 $n 本书的笔记")
    }

    fun lookupSelection() {
        val word = selectedText.trim()
        if (word.isBlank()) { toast("先选中一个词"); return }
        scope.launch {
            val entry = Notebook.lookup(word)
            withContext(Dispatchers.Main) {
                dictEntry = entry
                if (entry == null) toast("没有查到「$word」")
            }
        }
    }

    fun jumpToHit(chapter: Int, offset: Int) {
        if (chapter !in chapters.indices) return
        // 之前先 jumpTo 再按"旧章节"的文本算页号，落点经常跳错章
        pendingSeek = offset.coerceAtLeast(0)
        jumpTo(chapter)
    }

    /** AI 翻译选中段落，结果复用伴读面板展示。 */
    fun translateSelection() {
        val word = selectedText.trim()
        if (word.isBlank()) { toast("先选中一段文字"); return }
        val cfg = aiCfg()
        if (!cfg.ready) { toast("翻译需要先在设置里填写 AI 接口与 Key"); return }
        aiBusy = true
        scope.launch {
            val out = runCatching { Notebook.translate(word, "中文", cfg) }.getOrNull()
            withContext(Dispatchers.Main) {
                aiBusy = false
                if (out.isNullOrBlank()) toast("翻译失败，检查接口配置") else { aiAnswer = out; aiOpen = true }
            }
        }
    }

    /** 跨书问答：在系列/同作者的多本书之间找线索，只取各自的已读进度，不越界。 */
    fun askCrossBooks(question: String) {
        val q = question.trim()
        if (q.isBlank()) return
        if (books.size < 2) { toast("书架里至少要有两本书才能跨书问答"); return }
        val cfg = aiCfg()
        if (!cfg.ready && !settings.localEmbedding) { toast("先在设置里填 AI 接口与 Key"); return }
        aiBusy = true
        scope.launch {
            val chosen = books.take(6)
            val upTo = chosen.associate { b -> b.id to ((store.progress(b.id)?.chapterIndex ?: 0)) }
            val ans = runCatching {
                Studio.askAcrossBooks(store, chosen.map { it.id }, upTo, cfg, settings.aiPersona, q)
            }.getOrNull()
            withContext(Dispatchers.Main) {
                aiBusy = false
                if (ans == null) toast("跨书检索失败") else {
                    aiAnswer = ans.text
                    aiRefs = ans.refs.map { it.chapterIndex to it.snippet }
                    aiOpen = true
                }
            }
        }
    }

    fun chapterTitleValue(): String = chapters.getOrNull(chapterIndex)?.title ?: "第 ${chapterIndex + 1} 章"

    fun applyTextTools(text: String): String {
        val cleaned = Studio.cleanText(text, settings.replaceRules)
        val converted = if (settings.convertTraditional) Studio.toTraditional(cleaned) else cleaned
        return Studio.repairMojibake(converted)
    }

    // ---------------- 书源订阅 / AI 技能 / 冲突（#03 #04 #12 #27） ----------------

    fun addSubscription(url: String, name: String) {
        if (url.isBlank()) { toast("填入订阅地址"); return }
        store.saveSubscription(Store.Subscription(url.trim(), name.ifBlank { url }, true, 0L, 0))
        refreshLibraryData()
        toast("已添加订阅")
    }

    fun removeSubscription(url: String) {
        store.deleteSubscription(url)
        refreshLibraryData()
    }

    fun refreshSubscriptions() {
        scope.launch {
            var total = 0
            // 同一条订阅连续刷新不能把书源越刷越多：按 url 复用已有 localId，并保留体检状态
            val existing = runCatching { store.allSources() }.getOrDefault(emptyList()).associateBy { it.url }
            subscriptions.filter { it.enabled }.forEach { sub ->
                val body = runCatching { com.readabook.net.Net.get(sub.url).body }.getOrNull().orEmpty()
                val parsed = SourceService.parseSources(body)
                if (parsed.isNotEmpty()) {
                    parsed.forEach { s ->
                        val old = existing[s.url]
                        store.saveSource(
                            if (old == null) s.copy(localId = s.localId.ifBlank { java.util.UUID.randomUUID().toString() })
                            else s.copy(
                                localId = old.localId, addedAt = old.addedAt, health = old.health,
                                lastCheckAt = old.lastCheckAt, failCount = old.failCount, note = old.note
                            )
                        )
                    }
                    total += parsed.size
                }
                store.saveSubscription(sub.copy(lastFetch = System.currentTimeMillis(), count = parsed.size))
            }
            withContext(Dispatchers.Main) {
                refreshLibraryData(); reload()
                toast("订阅刷新完成：新增/更新 $total 个源")
            }
        }
    }

    fun addSkill(name: String, prompt: String) {
        if (name.isBlank() || prompt.isBlank()) { toast("请填写名称与提示词"); return }
        store.saveSkill(AiSkill(java.util.UUID.randomUUID().toString(), name.trim(), prompt.trim()))
        refreshLibraryData()
        toast("技能已保存")
    }

    fun removeSkill(id: String) {
        store.deleteSkill(id)
        if (settings.activeSkill == id) saveSettings { it.copy(activeSkill = "") }
        refreshLibraryData()
    }

    fun repairSource(source: BookSource, sampleHtml: String) {
        scope.launch {
            val fixed = runCatching { Studio.repairSource(aiCfg(), source, sampleHtml) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (fixed != null) {
                    store.saveSource(fixed.copy(localId = source.localId, health = "unknown", note = "AI 修复待检测"))
                    reload(); toast("已修复《${source.name}》规则，请试跑确认")
                } else toast("修复失败：检查 AI 配置或样例 HTML")
            }
        }
    }

    fun resolveConflict(id: String, keepRemote: Boolean) {
        if (!keepRemote) {
            store.deleteConflict(id)
            refreshLibraryData()
            toast("已保留本地")
            return
        }
        // 之前先删冲突再异步合并，界面提示"已采用远端"时其实还没合完
        scope.launch {
            val raw = Sync.webdavGet(settings)
            val merged = raw?.let { runCatching { Sync.mergeDetailed(store, it) }.getOrNull() }
            if (merged != null) runCatching { store.deleteConflict(id) }
            withContext(Dispatchers.Main) {
                reload(); refreshLibraryData()
                toast(if (merged == null) "拉取远端失败，已保留本地" else "已采用远端：合并 ${merged.applied} 条")
            }
        }
    }

    // ---------------- 备份 / 离线包 / 更新（#06 #28 #30） ----------------

    fun exportOffline(book: Book, target: File) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { Offline.exportBook(store, book, target) }
            toast(r.message)
        }
    }

    fun importOffline(file: File) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { Offline.importBook(store, file) }
            withContext(Dispatchers.Main) { reload() }
            toast(r.message)
        }
    }

    fun createBackup(target: File) {
        scope.launch {
            val n = withContext(Dispatchers.IO) { Backup.create(store, target, settings.backupIncludeLocalBooks) }
            toast("备份完成：$n 个文件")
        }
    }

    fun downloadUpdate() {
        val info = updateInfo ?: return
        updateBusy = true
        scope.launch {
            val file = withContext(Dispatchers.IO) { Updater.download(info, File(store.dir, "updates")) }
            withContext(Dispatchers.Main) {
                updateBusy = false
                updateFile = file
                toast(if (file != null) "已下载并通过 SHA-256 校验：${file.name}" else "下载或校验失败，请手动前往发布页")
            }
        }
    }

    fun installUpdate() {
        val file = updateFile ?: return
        if (!Updater.install(file)) toast("当前系统不支持自动安装，请手动运行 ${file.absolutePath}")
    }

    // ---------------- 听书定时（#23） ----------------

    fun startSleep(minutes: Int) {
        sleepTimer.start(minutes)
        sleepRemain = minutes
        toast("已设置 ${minutes} 分钟后停止朗读")
    }

    fun cancelSleep() {
        sleepTimer.cancel()
        sleepRemain = 0
    }

    fun shutdown() {
        autoSync?.stop()
        sleepTimer.cancel()
        stopTts()
        // 先把未落库的设置写完、停掉所有后台任务，再关连接，避免"写已关闭的库"
        runCatching { flushSettings() }
        scope.cancel()
        Sync.stopLanServer()
        store.close()
    }
}
