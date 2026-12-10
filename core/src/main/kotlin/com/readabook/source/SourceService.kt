// SPDX-License-Identifier: Apache-2.0
package com.readabook.source

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookSource
import com.readabook.model.Chapter
import com.readabook.model.SearchResult
import com.readabook.net.Net
import com.readabook.rule.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class ValidationResult(
    val ok: Boolean,
    val stage: String,
    val detail: String,
    val latencyMs: Long = 0
)

/** 书源的导入、校验、搜索、目录、正文与健康巡检。 */
object SourceService {

    fun parseSources(raw: String): List<BookSource> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val element = try {
            AppJson.parseToJsonElement(text)
        } catch (e: Exception) {
            // 兼容“一段 JS 变量赋值”的粘贴内容
            val start = text.indexOf('[')
            val end = text.lastIndexOf(']')
            if (start >= 0 && end > start) {
                return runCatching { parseSources(text.substring(start, end + 1)) }.getOrDefault(emptyList())
            }
            return emptyList()
        }
        val items = when (element) {
            is JsonArray -> element.map { it as? JsonObject }
            is JsonObject -> {
                val inner = element["bookSources"] ?: element["sources"]
                if (inner is JsonArray) inner.map { it as? JsonObject } else listOf(element)
            }
            else -> emptyList()
        }
        return items.filterNotNull().mapNotNull { obj ->
            runCatching {
                val src = AppJson.decodeFromJsonElement(BookSource.serializer(), obj)
                if (src.name.isBlank() || src.url.isBlank()) null
                else src.copy(
                    localId = if (src.localId.isBlank()) UUID.randomUUID().toString() else src.localId,
                    addedAt = if (src.addedAt == 0L) System.currentTimeMillis() else src.addedAt,
                    fingerprint = fingerprint(src)
                )
            }.getOrNull()
        }
    }

    fun fingerprint(s: BookSource): String {
        val seed = listOf(
            s.searchUrl, s.ruleSearch?.bookList, s.ruleSearch?.name,
            s.ruleBookInfo?.name, s.ruleBookInfo?.tocUrl,
            s.ruleToc?.chapterList, s.ruleContent?.content
        ).joinToString("|") { it ?: "" }
        return MessageDigest.getInstance("SHA-1").digest(seed.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)
    }

    fun validateStatic(s: BookSource): ValidationResult {
        if (s.name.isBlank() || s.url.isBlank()) {
            return ValidationResult(false, "语法", "缺少名称或地址")
        }
        val searchable = !s.searchUrl.isNullOrBlank() && !s.ruleSearch?.bookList.isNullOrBlank()
        val explorable = !s.exploreUrl.isNullOrBlank()
        if (!searchable && !explorable) {
            return ValidationResult(false, "语义", "搜索与发现规则均为空，无法找书")
        }
        if (s.ruleBookInfo?.name.isNullOrBlank()) {
            return ValidationResult(false, "语义", "缺少详情页书名规则")
        }
        if (s.ruleToc?.chapterList.isNullOrBlank()) {
            return ValidationResult(false, "语义", "缺少目录规则，无法展开章节")
        }
        if (s.ruleContent?.content.isNullOrBlank() && s.type == 0) {
            return ValidationResult(false, "语义", "缺少正文规则")
        }
        // 选择器/JS 可编译性检查
        return try {
            Rules.list(s.ruleSearch?.bookList, Rules.Ctx(html = "<div></div>", url = s.url, headers = headers(s)))
            ValidationResult(true, "语法", "结构完整")
        } catch (e: Exception) {
            ValidationResult(false, "语法", "规则无法解析：${e.message}")
        }
    }

    private fun headers(s: BookSource): Map<String, String> = Net.parseHeader(s.header)

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Legado 的 URL 可以直接带请求配置：`/s.php,{"method":"POST","body":"s={{key}}","charset":"gbk"}`。
     * 之前把整串当 URL 用，遇到 POST 源会全部 404，这里统一解析成请求。
     */
    private data class Req(
        val url: String,
        val method: String = "GET",
        val body: String? = null,
        val charset: String? = null,
        val headers: Map<String, String> = emptyMap()
    )

    private fun req(tpl: String?, base: String, headers: Map<String, String>, vars: Map<String, String>): Req? {
        if (tpl.isNullOrBlank()) return null
        var raw = tpl.trim()
        if (raw.startsWith("@js:")) {
            raw = Rules.string(raw, Rules.Ctx(url = base, headers = headers, vars = vars.toMutableMap()))
        }
        var conf: JsonObject? = null
        val comma = raw.indexOf(',')
        if (comma > 0) {
            val tail = raw.substring(comma + 1).trim()
            if (tail.startsWith("{") && tail.endsWith("}")) {
                // 书源里的请求配置常见单引号写法：{'method':'POST'}，严格 JSON 解析会失败
                conf = runCatching { AppJson.parseToJsonElement(tail) as? JsonObject }.getOrNull()
                    ?: runCatching { AppJson.parseToJsonElement(tail.replace('\'', '"')) as? JsonObject }.getOrNull()
                if (conf != null) raw = raw.substring(0, comma).trim()
            }
        }
        fun fill(text: String): String {
            var out = text
            for ((k, v) in vars) {
                out = out.replace("{{$k}}", encode(v)).replace("{$k}", v)
            }
            return out
        }
        var url = fill(raw)
        if (url.isBlank()) return null
        if (!url.startsWith("http")) url = Net.absolute(base, url)
        val method = conf?.get("method")?.toString()?.trim('"')?.uppercase() ?: "GET"
        val body = conf?.get("body")?.toString()?.trim('"')?.let { fill(it) }
        val charset = conf?.get("charset")?.toString()?.trim('"')
        val extra = conf?.get("headers")?.toString()?.let { Net.parseHeader(it) }.orEmpty()
        return Req(url, method, body, charset, headers + extra)
    }

    private fun fetch(r: Req): com.readabook.net.HttpResult =
        if (r.method == "POST") Net.post(r.url, r.body.orEmpty(), r.headers, r.charset)
        else Net.get(r.url, r.headers, r.charset)

    suspend fun search(s: BookSource, keyword: String, page: Int = 1): List<SearchResult> =
        searchImpl(s, keyword, page).first

    /** 搜索并带回失败类型，供书源体检区分"站点挂了"和"规则写错"，只发一次请求。 */
    private suspend fun searchImpl(s: BookSource, keyword: String, page: Int = 1): Pair<List<SearchResult>, com.readabook.net.FailKind> =
        withContext(Dispatchers.IO) {
            val vars = mapOf("key" to keyword, "page" to page.toString(), "searchKey" to keyword)
            val rq = req(s.searchUrl, s.url, headers(s), vars)
                ?: return@withContext emptyList<SearchResult>() to com.readabook.net.FailKind.PARSE
            val resp = fetch(rq)
            if (!resp.ok) return@withContext emptyList<SearchResult>() to resp.kind
            val ctx = Rules.Ctx(
                html = resp.body,
                json = if (resp.body.trimStart().startsWith("{") && s.ruleSearch?.bookList?.startsWith("$") == true) resp.body else null,
                url = resp.url,
                headers = headers(s),
                vars = mutableMapOf("key" to keyword, "page" to page.toString())
            )
            val items = Rules.list(s.ruleSearch?.bookList, ctx)
            val seen = HashSet<String>()
            val hits = items.mapNotNull { node ->
                runCatching {
                    val name = Rules.stringOn(s.ruleSearch?.name, node, ctx)
                    val bookUrl = Net.absolute(
                        resp.url,
                        Rules.stringOn(s.ruleSearch?.bookUrl ?: "@href", node, ctx)
                    )
                    if (name.isBlank() || bookUrl.isBlank()) return@runCatching null
                    if (!seen.add(bookUrl)) return@runCatching null
                    SearchResult(
                        sourceId = s.localId,
                        sourceName = s.name,
                        name = name,
                        author = s.ruleSearch?.author?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        cover = s.ruleSearch?.coverUrl?.let { Net.absolute(resp.url, Rules.stringOn(it, node, ctx)) }.orEmpty(),
                        intro = s.ruleSearch?.intro?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        bookUrl = bookUrl,
                        lastChapter = s.ruleSearch?.lastChapter?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        kind = s.ruleSearch?.kind?.let { Rules.stringOn(it, node, ctx) }.orEmpty()
                    )
                }.getOrNull()
            }
            hits to if (hits.isEmpty()) com.readabook.net.FailKind.PARSE else com.readabook.net.FailKind.NONE
        }

    suspend fun searchAll(sources: List<BookSource>, keyword: String, page: Int = 1): List<SearchResult> =
        coroutineScope {
            val enabled = sources.filter { it.enabled && !it.searchUrl.isNullOrBlank() }
            // 之前用 AtomicInteger + Thread.sleep 自旋占着 IO 线程，换成信号量后并发上限一样但不再空转
            val permits = kotlinx.coroutines.sync.Semaphore(10)
            val result = enabled.map { src ->
                async(Dispatchers.IO) {
                    permits.withPermit {
                        try {
                            withTimeoutOrNull(25_000) { search(src, keyword, page).take(40) } ?: emptyList()
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
            val health = enabled.associate { it.localId to (if (it.health == "ok") 2 else if (it.health == "fail") 0 else 1) }
            result.sortedWith(
                compareByDescending<SearchResult> { if (it.lastChapter.isNotBlank()) 1 else 0 }
                    .thenByDescending { health[it.sourceId] ?: 1 }
                    .thenByDescending { it.lastChapter.length }
            )
        }

    suspend fun detail(s: BookSource, bookUrl: String): Book = withContext(Dispatchers.IO) {
        val resp = req(bookUrl, bookUrl, headers(s), emptyMap())?.let { fetch(it) }
            ?: return@withContext Book(
                id = UUID.nameUUIDFromBytes((s.localId + bookUrl).toByteArray()).toString(),
                title = "未命名", sourceId = s.localId, originUrl = bookUrl, tocUrl = bookUrl
            )
        val ctx = Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s))
        val info = s.ruleBookInfo
        Book(
            id = UUID.nameUUIDFromBytes((s.localId + bookUrl).toByteArray()).toString(),
            title = Rules.string(info?.name, ctx).ifBlank { "未命名" },
            author = Rules.string(info?.author, ctx),
            cover = Net.absolute(resp.url, Rules.string(info?.coverUrl, ctx)),
            intro = Rules.string(info?.intro, ctx),
            sourceId = s.localId,
            originUrl = bookUrl,
            tocUrl = Net.absolute(resp.url, Rules.string(info?.tocUrl, ctx).ifBlank { bookUrl }),
            lastChapter = Rules.string(info?.lastChapter, ctx),
            wordCount = Rules.string(info?.wordCount, ctx),
            addedAt = System.currentTimeMillis()
        )
    }

    suspend fun chapters(s: BookSource, book: Book): List<Chapter> = withContext(Dispatchers.IO) {
        var url = book.tocUrl.ifBlank { book.originUrl }
        val all = mutableListOf<Chapter>()
        var page = 0
        while (page < 5 && url.isNotBlank()) {
            val resp = req(url, url, headers(s), emptyMap())?.let { fetch(it) } ?: break
            if (!resp.ok) break
            var body = resp.body
            s.ruleToc?.preUpdateJs?.takeIf { it.isNotBlank() }?.let { js ->
                val out = runCatching {
                    Rules.string("@js:$js", Rules.Ctx(html = body, url = resp.url, headers = headers(s)))
                }.getOrDefault("")
                if (out.isNotBlank()) body = out
            }
            val ctx = Rules.Ctx(html = body, url = resp.url, headers = headers(s))
            val nodes = Rules.list(s.ruleToc?.chapterList, ctx)
            nodes.forEach { node ->
                val title = Rules.stringOn(s.ruleToc?.chapterName, node, ctx)
                val href = Rules.stringOn(s.ruleToc?.chapterUrl ?: "@href", node, ctx)
                if (title.isNotBlank() && href.isNotBlank()) {
                    val isVol = runCatching { Rules.stringOn(s.ruleToc?.isVolume, node, ctx) }
                        .getOrDefault("").let { it == "true" || it == "1" }
                    all += Chapter(
                        bookId = book.id,
                        index = all.size,
                        title = title,
                        url = Net.absolute(resp.url, href),
                        volume = isVol
                    )
                }
            }
            val nextRaw = runCatching {
                Rules.list(s.ruleToc?.nextTocUrl, ctx).map { Rules.textOf(it) }.firstOrNull { it.isNotBlank() }
            }.getOrNull().orEmpty()
            val next = if (nextRaw.isBlank()) "" else Net.absolute(resp.url, nextRaw)
            url = if (next.isNotBlank() && next != resp.url && !all.isEmpty()) next else ""
            page++
        }
        all
    }

    /**
     * 抓正文。很多源把一章拆成多页（ruleContent.nextContentUrl），
     * 之前只取第一页，读者看到的是被截断的半章，这里按规则继续翻页（最多 5 页，防跑飞）。
     */
    suspend fun content(s: BookSource, chapter: Chapter): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        var next = chapter.url
        var guard = 0
        while (next.isNotBlank() && guard < 5) {
            guard++
            val rq = req(next, next, headers(s), emptyMap()) ?: break
            val resp = fetch(rq)
            if (!resp.ok) break
            val ctx = Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s))
            var raw = Rules.string(s.ruleContent?.content, ctx)
            if (raw.isBlank()) raw = Rules.string("@js:java.ajax(result)", ctx)
            var text = if (raw.contains("<")) Rules.htmlToText(raw) else raw
            text = Rules.applyReplaceChain(text, s.ruleContent?.replaceRegex).trim()
            if (text.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(text)
            }
            val pageUrl = Rules.string(s.ruleContent?.nextContentUrl, ctx)
            if (pageUrl.isBlank()) break
            val abs = Net.absolute(resp.url, pageUrl)
            if (abs == next) break
            next = abs
        }
        sb.toString().trim()
    }

    /** 单关键词试跑，同时带回失败归类。 */
    private suspend fun probeSearch(s: BookSource, keyword: String): Pair<List<SearchResult>, com.readabook.net.FailKind> =
        searchImpl(s, keyword, 1)

    /**
     * 书源调试器：不落库，把一条源在真实站点上逐段跑一遍，
     * 返回每一步命中数量与样例，用来区分"源失效"还是"规则写错"。
     */
    suspend fun debug(s: BookSource, keyword: String = "剑来"): List<String> = withContext(Dispatchers.IO) {
        val log = mutableListOf<String>()
        val static = validateStatic(s)
        log += "静态校验：" + if (static.ok) "通过" else "${static.stage} - ${static.detail}"
        val vars = mapOf("key" to keyword, "page" to "1", "searchKey" to keyword)
        val rq = req(s.searchUrl, s.url, headers(s), vars)
        if (rq == null) {
            log += "搜索地址：未配置"
            return@withContext log
        }
        val resp = fetch(rq)
        log += "搜索请求：${rq.method} ${rq.url}"
        log += "响应：HTTP ${resp.code}${resp.error?.let { " / $it" } ?: ""}，${resp.body.length} 字符"
        if (!resp.ok) return@withContext log
        val ctx = Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s),
            vars = mutableMapOf("key" to keyword))
        val nodes = Rules.list(s.ruleSearch?.bookList, ctx)
        log += "书目节点：${nodes.size} 个"
        nodes.take(3).forEachIndexed { i, n ->
            val name = Rules.stringOn(s.ruleSearch?.name, n, ctx)
            val url = Rules.stringOn(s.ruleSearch?.bookUrl ?: "@href", n, ctx)
            log += "  [$i] 书名=$name 链接=$url"
        }
        val firstUrl = nodes.firstOrNull()?.let { Rules.stringOn(s.ruleSearch?.bookUrl ?: "@href", it, ctx) }
        if (!firstUrl.isNullOrBlank()) {
            val detailUrl = Net.absolute(resp.url, firstUrl)
            val detailReq = req(detailUrl, detailUrl, headers(s), emptyMap()) ?: return@withContext log
            val d = fetch(detailReq)
            val dctx = Rules.Ctx(html = d.body, url = d.url, headers = headers(s))
            log += "详情页：HTTP ${d.code}，书名=" + Rules.string(s.ruleBookInfo?.name, dctx)
            val tocUrl = Net.absolute(d.url, Rules.string(s.ruleBookInfo?.tocUrl, dctx).ifBlank { d.url })
            val tocReq = req(tocUrl, tocUrl, headers(s), emptyMap()) ?: return@withContext log
            val t = fetch(tocReq)
            val tctx = Rules.Ctx(html = t.body, url = t.url, headers = headers(s))
            log += "目录页：HTTP ${t.code}，章节=" + Rules.list(s.ruleToc?.chapterList, tctx).size + " 个"
        }
        log
    }

    suspend fun check(s: BookSource, probe: String = ""): ValidationResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val static = validateStatic(s)
        if (!static.ok) return@withContext static.copy(latencyMs = System.currentTimeMillis() - t0)
        // 单个关键词可能天然搜不到，连试三个再判定，避免把好源误判为失效
        val probes = if (probe.isNotBlank()) listOf(probe) else listOf("剑来", "斗罗大陆", "我")
        var results = emptyList<SearchResult>()
        var lastKind = com.readabook.net.FailKind.NONE
        for (p in probes) {
            val probed = try { probeSearch(s, p) } catch (e: Exception) {
                emptyList<SearchResult>() to com.readabook.net.FailKind.CONNECT
            }
            results = probed.first
            lastKind = probed.second
            if (results.isNotEmpty()) break
        }
        val cost = System.currentTimeMillis() - t0
        when {
            results.isEmpty() && lastKind != com.readabook.net.FailKind.NONE ->
                ValidationResult(false, "网络", lastKind.label, cost)
            results.isEmpty() -> ValidationResult(false, "试跑", "搜索无结果（可能失效或需登录）", cost)
            results.none { it.bookUrl.isNotBlank() } -> ValidationResult(false, "试跑", "有结果但解析不出书籍地址", cost)
            else -> ValidationResult(true, "试跑", "命中 ${results.size} 条", cost)
        }
    }
}
