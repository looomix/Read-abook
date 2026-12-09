// SPDX-License-Identifier: Apache-2.0
package com.readabook.engine

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookSource
import com.readabook.model.Chapter
import com.readabook.model.SearchResult
import com.readabook.net.Net
import com.readabook.rule.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/** 与桌面端同源的规则执行：搜索 / 详情 / 目录 / 正文。 */
object Engine {

    fun parseSources(raw: String): List<BookSource> {
        val text = raw.trim().removePrefix("\uFEFF")
        val arr = runCatching {
            AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(BookSource.serializer()), text
            )
        }.getOrNull()
        if (arr != null) return arr.map { normalize(it) }
        // 有些导出是 { "sources": [...] }，必须先于单对象解析，否则会被当成缺字段的空源
        val wrapped = runCatching {
            val obj = AppJson.parseToJsonElement(text) as? JsonObject ?: return@runCatching emptyList()
            val inner = obj["sources"] ?: obj["bookSource"] ?: return@runCatching emptyList()
            AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(BookSource.serializer()), inner.toString()
            ).map { normalize(it) }
        }.getOrDefault(emptyList())
        if (wrapped.isNotEmpty()) return wrapped
        val single = runCatching { AppJson.decodeFromString(BookSource.serializer(), text) }.getOrNull()
        return if (single != null) listOf(normalize(single)) else emptyList()
    }

    fun normalize(src: BookSource): BookSource = src.copy(
        localId = src.localId.ifBlank { UUID.randomUUID().toString() },
        addedAt = if (src.addedAt == 0L) System.currentTimeMillis() else src.addedAt,
        fingerprint = fingerprint(src)
    )

    fun fingerprint(s: BookSource): String {
        val seed = listOf(
            s.searchUrl, s.ruleSearch?.bookList, s.ruleSearch?.name,
            s.ruleBookInfo?.name, s.ruleBookInfo?.tocUrl,
            s.ruleToc?.chapterList, s.ruleContent?.content
        ).joinToString("|") { it ?: "" }
        return MessageDigest.getInstance("SHA-1").digest(seed.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun headers(s: BookSource) = Net.parseHeader(s.header)

    private data class Req(
        val url: String,
        val method: String = "GET",
        val body: String? = null,
        val charset: String? = null,
        val headers: Map<String, String> = emptyMap()
    )

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun req(tpl: String?, base: String, hdrs: Map<String, String>, vars: Map<String, String>): Req? {
        if (tpl.isNullOrBlank()) return null
        var raw = tpl.trim()
        if (raw.startsWith("@js:")) {
            raw = Rules.string(raw, Rules.Ctx(url = base, headers = hdrs, vars = vars.toMutableMap()))
        }
        var conf: JsonObject? = null
        val comma = raw.indexOf(',')
        if (comma > 0) {
            val tail = raw.substring(comma + 1).trim()
            if (tail.startsWith("{") && tail.endsWith("}")) {
                conf = runCatching { AppJson.parseToJsonElement(tail) as? JsonObject }.getOrNull()
                if (conf != null) raw = raw.substring(0, comma).trim()
            }
        }
        fun fill(text: String): String {
            var out = text
            for ((k, v) in vars) out = out.replace("{{$k}}", encode(v)).replace("{$k}", v)
            return out
        }
        var url = fill(raw)
        if (url.isBlank()) return null
        if (!url.startsWith("http")) url = Net.absolute(base, url)
        val method = conf?.get("method")?.jsonPrimitive?.content?.uppercase() ?: "GET"
        val body = conf?.get("body")?.jsonPrimitive?.content?.let { fill(it) }
        val charset = conf?.get("charset")?.jsonPrimitive?.content
        val extra = conf?.get("headers")?.jsonPrimitive?.content?.let { Net.parseHeader(it) }.orEmpty()
        return Req(url, method, body, charset, hdrs + extra)
    }

    private fun fetch(r: Req) =
        if (r.method == "POST") Net.post(r.url, r.body.orEmpty(), r.headers, r.charset)
        else Net.get(r.url, r.headers, r.charset)

    suspend fun search(s: BookSource, keyword: String, page: Int = 1): List<SearchResult> =
        withContext(Dispatchers.IO) {
            val vars = mapOf("key" to keyword, "page" to page.toString(), "searchKey" to keyword)
            val rq = req(s.searchUrl, s.url, headers(s), vars) ?: return@withContext emptyList()
            val resp = fetch(rq)
            if (!resp.ok) return@withContext emptyList()
            val ctx = Rules.Ctx(
                html = resp.body,
                json = if (resp.body.trimStart().startsWith("{") && s.ruleSearch?.bookList?.startsWith("$") == true) resp.body else null,
                url = resp.url,
                headers = headers(s),
                vars = mutableMapOf("key" to keyword, "page" to page.toString(), "searchKey" to keyword)
            )
            val items = Rules.list(s.ruleSearch?.bookList, ctx)
            val seen = HashSet<String>()
            items.mapNotNull { node ->
                runCatching {
                    val name = Rules.stringOn(s.ruleSearch?.name, node, ctx)
                    val bookUrl = Net.absolute(resp.url, Rules.stringOn(s.ruleSearch?.bookUrl ?: "@href", node, ctx))
                    if (name.isBlank() || bookUrl.isBlank() || !seen.add(bookUrl)) return@runCatching null
                    SearchResult(
                        sourceId = s.localId, sourceName = s.name, name = name,
                        author = s.ruleSearch?.author?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        cover = s.ruleSearch?.coverUrl?.let {
                            Net.absolute(resp.url, Rules.stringOn(it, node, ctx))
                        }.orEmpty(),
                        intro = s.ruleSearch?.intro?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        bookUrl = bookUrl,
                        lastChapter = s.ruleSearch?.lastChapter?.let { Rules.stringOn(it, node, ctx) }.orEmpty(),
                        kind = s.ruleSearch?.kind?.let { Rules.stringOn(it, node, ctx) }.orEmpty()
                    )
                }.getOrNull()
            }.take(60)
        }

    suspend fun detail(s: BookSource, bookUrl: String): Book? = withContext(Dispatchers.IO) {
        val resp = Net.get(bookUrl, headers(s))
        if (!resp.ok) return@withContext null
        val info = s.ruleBookInfo
        val ctx = Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s),
            vars = mutableMapOf("key" to "", "page" to "1", "baseUrl" to s.url))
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
            addedAt = System.currentTimeMillis(),
            lastReadAt = System.currentTimeMillis()
        )
    }

    suspend fun chapters(s: BookSource, book: Book): List<Chapter> = withContext(Dispatchers.IO) {
        val tocUrl = book.tocUrl.ifBlank { book.originUrl }
        val resp = Net.get(tocUrl, headers(s))
        if (!resp.ok) return@withContext emptyList()
        val toc = s.ruleToc
        val pre = toc?.preUpdateJs
        val body = if (!pre.isNullOrBlank()) {
            runCatching { Rules.string("@js:$pre", Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s))) }
                .getOrDefault(resp.body)
        } else resp.body
        val ctx = Rules.Ctx(html = body, url = resp.url, headers = headers(s))
        val nodes = Rules.list(toc?.chapterList, ctx)
        var idx = 0
        nodes.mapNotNull { node ->
            val title = Rules.stringOn(toc?.chapterName, node, ctx)
            val href = Rules.stringOn(toc?.chapterUrl ?: "@href", node, ctx)
            if (href.isBlank()) return@mapNotNull null
            val isVol = runCatching {
                toc?.isVolume?.let { Rules.stringOn(it, node, ctx) } ?: ""
            }.getOrDefault("").isNotBlank()
            Chapter(bookId = book.id, index = idx++, title = title.ifBlank { "第 ${idx} 章" },
                url = Net.absolute(resp.url, href), volume = isVol)
        }
    }

    suspend fun content(s: BookSource, ch: Chapter): String = withContext(Dispatchers.IO) {
        val resp = Net.get(ch.url, headers(s))
        if (!resp.ok) return@withContext ""
        val ctx = Rules.Ctx(html = resp.body, url = resp.url, headers = headers(s))
        var raw = Rules.string(s.ruleContent?.content, ctx)
        if (raw.isBlank()) raw = Rules.string("@js:java.ajax(result)", ctx)
        val text = if (raw.contains("<")) Rules.htmlToText(raw) else raw
        val cleaned = Rules.applyReplaceChain(text, s.ruleContent?.replaceRegex)
        cleaned.trim()
    }
}
