// SPDX-License-Identifier: Apache-2.0
package com.readabook.rule

import com.readabook.net.Net
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.security.MessageDigest
import java.util.Base64

/**
 * 书源规则求值器。
 * 支持 Legado 常见的四种取值方式：CSS、XPath、JSONPath、JS，
 * 以及 @text/@href/@attr.xxx/@html 这类取值后缀与 ##正则##替换。
 */
object Rules {

    data class Ctx(
        val html: String? = null,
        val json: String? = null,
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
        val charset: String? = null,
        val vars: MutableMap<String, String> = mutableMapOf()
    ) {
        /** 纯文本来源：优先 json，其次 html。 */
        val seedText: String get() = json ?: html ?: ""
    }

    sealed interface Node {
        data class Elm(val el: Element) : Node
        data class Jsn(val el: JsonElement) : Node
        data class Raw(val s: String) : Node
    }

    // ---------------- 对外入口 ----------------

    fun list(rule: String?, ctx: Ctx): List<Node> {
        if (rule.isNullOrBlank()) return rawNodes(ctx)
        val tpl = applyTemplate(rule, ctx)
        val (core, pattern, replacement) = splitRegex(tpl)
        val result = try {
            evalCore(core, ctx)
        } catch (e: Exception) {
            emptyList()
        }
        return if (pattern != null) result.map { n -> Node.Raw(applyRegex(textOf(n), pattern, replacement ?: "")) } else result
    }

    fun string(rule: String?, ctx: Ctx): String =
        if (rule.isNullOrBlank()) "" else list(rule, ctx).firstOrNull()?.let { textOf(it).trim() } ?: ""

    fun stringOn(rule: String?, node: Node, ctx: Ctx): String {
        if (rule.isNullOrBlank()) return textOf(node).trim()
        // Legado 里 `text`/`html`/`href` 这类裸词表示"取当前节点"，不是标签选择器
        val bare = rule.trim()
        if (node is Node.Elm && bare in BARE_TOKENS) {
            return applyAccessor(listOf(node), bare, ctx).firstOrNull()?.let { textOf(it).trim() } ?: ""
        }
        val childCtx = when (node) {
            is Node.Elm -> Ctx(html = node.el.outerHtml(), url = ctx.url, headers = ctx.headers, vars = ctx.vars)
            is Node.Jsn -> Ctx(json = node.el.toString(), url = ctx.url, headers = ctx.headers, vars = ctx.vars)
            is Node.Raw -> Ctx(html = node.s, url = ctx.url, headers = ctx.headers, vars = ctx.vars)
        }
        val local = string(rule, childCtx)
        if (local.isNotBlank()) return local
        // 有些源在详情页规则里直接对整页取值，做一次回退
        return string(rule, ctx)
    }

    fun textOf(node: Node): String = when (node) {
        is Node.Elm -> node.el.text()
        is Node.Jsn -> jsonToString(node.el)
        is Node.Raw -> node.s
    }

    private val BARE_TOKENS = setOf("text", "ownText", "textNodes", "html", "outerHtml", "all", "href", "src", "content")

    // ---------------- 内部求值 ----------------

    private fun rawNodes(ctx: Ctx): List<Node> = when {
        ctx.html != null -> listOf(Node.Raw(ctx.html))
        ctx.json != null -> listOf(Node.Jsn(kotlinx.serialization.json.Json.parseToJsonElement(ctx.json)))
        else -> emptyList()
    }

    private fun evalCore(coreRaw: String, ctx: Ctx): List<Node> {
        val core = coreRaw.trim()
        if (core.isEmpty()) return rawNodes(ctx)

        if (core.startsWith("@js:")) {
            val seed = ctx.json ?: ctx.html ?: ""
            return listOf(Node.Raw(runJs(core.removePrefix("@js:"), seed, ctx)))
        }
        if (core.startsWith("@css:")) {
            return css(core.removePrefix("@css:"), ctx)
        }
        if (core.startsWith("@xpath:")) {
            return xpath(core.removePrefix("@xpath:"), ctx)
        }
        if (core.startsWith("@json:")) {
            return jsonPath(core.removePrefix("@json:"), ctx)
        }
        if (core.startsWith("//") || core.startsWith("(/")) {
            val clean = core.substringBeforeLast("@").trim().ifEmpty { core }
            val accessor = core.substringAfterLast("@").trim()
            val nodes = xpath(clean, ctx)
            return if (accessor.isNotEmpty() && accessor != clean) applyAccessor(nodes, accessor, ctx) else nodes
        }

        if (core.startsWith(":")) {
            return regexNodes(core.substring(1), ctx)
        }

        val segments = splitSegments(core)
        if (segments.isEmpty()) return rawNodes(ctx)

        var nodes = selectFirst(segments.first(), ctx)
        segments.drop(1).forEach { acc ->
            nodes = applyAccessor(nodes, acc, ctx)
        }
        return nodes
    }

    /** 冒号/@ 混用的规则里，JS 段可能包含 @ 字符，这里做保守切分。 */
    private fun splitSegments(core: String): List<String> {
        if (core.contains("@js:")) {
            val head = core.substringBefore("@js:")
            val js = core.substringAfter("@js:")
            return if (head.isBlank()) listOf("@js:$js") else head.split("@").filter { it.isNotBlank() } + "@js:$js"
        }
        return core.split("@").filter { it.isNotBlank() }
    }

    private fun selectFirst(seg: String, ctx: Ctx): List<Node> {
        val s = seg.trim()
        return when {
            s.startsWith("class.") -> css("." + s.removePrefix("class."), ctx)
            s.startsWith("tag.") -> css(s.removePrefix("tag."), ctx)
            s.startsWith("id.") -> css("#" + s.removePrefix("id."), ctx)
            s.startsWith("@css:") -> css(s.removePrefix("@css:"), ctx)
            s.startsWith("@xpath:") -> xpath(s.removePrefix("@xpath:"), ctx)
            s.startsWith("@json:") -> jsonPath(s.removePrefix("@json:"), ctx)
            s.startsWith("@js:") -> listOf(Node.Raw(runJs(s.removePrefix("@js:"), ctx.json ?: ctx.html ?: "", ctx)))
            s.startsWith("//") -> xpath(s, ctx)
            s.startsWith(":") -> regexNodes(s.substring(1), ctx)
            s.startsWith("$") -> jsonPath(s, ctx)
            ctx.html == null && ctx.json != null -> jsonPath(s, ctx)
            else -> css(s, ctx)
        }
    }

    /**
     * Legado 的 `:` 规则：把整段响应当纯文本做正则提取，取第 1 个捕获组。
     * 这是老书源里非常常见的一种写法（`:href="(.*?)"`、`:class="odd"[^>]*>(.*?)<`）。
     * 正则里如果带 `##替换##`，按正则替换后返回。
     */
    private fun regexNodes(expr: String, ctx: Ctx): List<Node> {
        val text = ctx.seedText
        if (text.isBlank() || expr.isBlank()) return emptyList()
        val (pattern, repl) = splitRegex(expr.trim())
        return try {
            val re = Regex(pattern, setOf(RegexOption.DOT_MATCHES_ALL))
            val matches = re.findAll(text).take(500).toList()
            matches.map { m ->
                val value = if (repl != null) re.replace(m.value, repl) else (m.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: m.value)
                Node.Raw(value)
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Legado 的 `replaceRegex` 可以写多组：`a##b`、`a##b##c##d`，
     * 旧实现只取前两组，导致第二组之后的替换全部丢失。
     */
    fun applyReplaceChain(input: String, spec: String?): String {
        if (spec.isNullOrBlank()) return input
        val parts = spec.split("##")
        var out = input
        var i = 0
        while (i + 1 < parts.size) {
            val p = parts[i]
            val r = parts[i + 1]
            if (p.isNotBlank()) {
                out = runCatching { Regex(p).replace(out, r) }.getOrDefault(out)
            }
            i += 2
        }
        return out
    }

    private fun css(selector: String, ctx: Ctx): List<Node> {
        val html = ctx.html ?: return emptyList()
        val doc = Jsoup.parse(html, ctx.url)
        val sel = selector.trim().ifEmpty { "body" }
        return try {
            doc.select(sel).map { Node.Elm(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun xpath(expr: String, ctx: Ctx): List<Node> {
        val html = ctx.html ?: return emptyList()
        val doc = Jsoup.parse(html, ctx.url)
        return try {
            doc.selectXpath(expr).map { Node.Elm(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun jsonPath(expr: String, ctx: Ctx): List<Node> {
        val json = ctx.json ?: ctx.html ?: return emptyList()
        val root = try {
            kotlinx.serialization.json.Json.parseToJsonElement(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val tokens = parseJsonPath(expr)
        var current: List<JsonElement> = listOf(root)
        for (tk in tokens) {
            current = when (tk) {
                is Tok.Key -> current.mapNotNull { (it as? JsonObject)?.get(tk.name) }
                is Tok.Index -> current.mapNotNull { (it as? JsonArray)?.getOrNull(tk.i) }
                Tok.All -> current.flatMap { el ->
                    when (el) {
                        is JsonArray -> el.toList()
                        is JsonObject -> el.values.toList()
                        else -> listOf(el)
                    }
                }
            }
        }
        return current.map { Node.Jsn(it) }
    }

    private sealed interface Tok {
        data class Key(val name: String) : Tok
        data class Index(val i: Int) : Tok
        object All : Tok
    }

    private fun parseJsonPath(raw: String): List<Tok> {
        var p = raw.trim()
        if (p.startsWith("$")) p = p.substring(1)
        val out = mutableListOf<Tok>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                out += Tok.Key(buf.toString())
                buf.clear()
            }
        }
        var i = 0
        while (i < p.length) {
            when (val c = p[i]) {
                '.' -> flush()
                '[' -> {
                    flush()
                    val end = p.indexOf(']', i)
                    if (end < 0) return out
                    val inner = p.substring(i + 1, end).trim().trim('\'', '"')
                    if (inner == "*") out += Tok.All else inner.toIntOrNull()?.let { out += Tok.Index(it) } ?: out.let { out += Tok.Key(inner) }
                    i = end
                }
                '*' -> {
                    flush(); out += Tok.All
                }
                else -> buf.append(c)
            }
            i++
        }
        flush()
        return out
    }

    private fun applyAccessor(nodes: List<Node>, accessor: String, ctx: Ctx): List<Node> {
        val a = accessor.trim()
        if (a.isEmpty()) return nodes
        if (a.startsWith("@js:") || a.startsWith("js:")) {
            val code = a.removePrefix("@js:").removePrefix("js:")
            return nodes.map { Node.Raw(runJs(code, textOf(it), ctx)) }
        }
        return nodes.mapNotNull { n ->
            when (n) {
                is Node.Elm -> {
                    val el = n.el
                    when {
                        a == "text" -> Node.Raw(el.text())
                        a == "ownText" -> Node.Raw(el.ownText())
                        a == "textNodes" -> Node.Raw(el.textNodes().joinToString("") { it.text() })
                        a == "html" || a == "all" -> Node.Raw(el.html())
                        a == "outerHtml" -> Node.Raw(el.outerHtml())
                        a == "href" -> Node.Raw(Net.absolute(ctx.url, el.attr("href")))
                        a == "src" -> Node.Raw(Net.absolute(ctx.url, el.attr("src")))
                        a == "content" -> Node.Raw(el.attr("content"))
                        a.startsWith("attr.") -> Node.Raw(el.attr(a.removePrefix("attr.")))
                        a == "children" -> Node.Elm(el.child(0))
                        a == "parent" -> Node.Elm(el.parent() ?: el)
                        a.toIntOrNull() != null -> {
                            val idx = a.toInt()
                            el.children().getOrNull(idx)?.let { Node.Elm(it) }
                        }
                        else -> Node.Raw(el.text())
                    }
                }
                is Node.Jsn -> when {
                    a == "text" || a == "string" -> Node.Raw(jsonToString(n.el))
                    else -> Node.Raw(jsonToString(n.el))
                }
                is Node.Raw -> Node.Raw(n.s)
            }
        }
    }

    private fun jsonToString(el: JsonElement): String = when (el) {
        is JsonPrimitive -> el.content
        is JsonArray -> el.joinToString(", ") { if (it is JsonPrimitive) it.content else it.toString() }
        else -> el.toString()
    }

    private fun splitRegex(rule: String): Triple<String, String?, String?> {
        val parts = rule.split("##")
        return if (parts.size >= 3) {
            Triple(parts[0], parts[1], parts.subList(2, parts.size).joinToString("##"))
        } else {
            Triple(rule, null, null)
        }
    }

    private fun applyRegex(input: String, pattern: String, replacement: String): String = try {
        Regex(pattern).replace(input, replacement)
    } catch (e: Exception) {
        input
    }

    private fun applyTemplate(rule: String, ctx: Ctx): String {
        if (!rule.contains("{{")) return rule
        return Regex("\\{\\{([^}]*)\\}\\}").replace(rule) { m ->
            val key = m.groupValues[1].trim()
            when {
                ctx.vars.containsKey(key) -> ctx.vars[key] ?: ""
                key.startsWith("$") && ctx.json != null -> jsonPath(key, ctx).firstOrNull()?.let { textOf(it) } ?: ""
                else -> m.value
            }
        }
    }

    // ---------------- JS ----------------

    /** 书源 JS 里会读写的键值对，进程内保存，够跑完一次规则链。 */
    private val jsStore = java.util.concurrent.ConcurrentHashMap<String, String>()

    class JsHelpers(private val ctx: Ctx) {
        fun ajax(url: String): String = Net.get(Net.absolute(ctx.url, url), ctx.headers, ctx.charset).body
        fun get(url: String): String = ajax(url)
        fun post(url: String, body: String): String =
            Net.post(Net.absolute(ctx.url, url), body, ctx.headers, ctx.charset).body
        fun base64Decode(s: String): String =
            runCatching { String(Base64.getDecoder().decode(s.trim()), Charsets.UTF_8) }.getOrDefault("")
        fun base64Encode(s: String): String =
            Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))
        fun base64DecodeDefault(s: String): String =
            runCatching { String(java.util.Base64.getMimeDecoder().decode(s.trim())) }.getOrDefault("")
        fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        fun uri(s: String): String = Net.absolute(ctx.url, s)
        fun log(s: Any?): String { println("[js] $s"); return s?.toString() ?: "" }
        fun toast(s: Any?) = log(s)

        // ---- 键值存储（cookie/source 共用同一张表，前缀区分） ----
        fun put(key: String, value: Any?): String {
            jsStore[key] = value?.toString() ?: ""
            return value?.toString() ?: ""
        }
        fun getValue(key: String): String = jsStore[key] ?: ""
        fun setCookie(url: String, cookie: String): String {
            jsStore["cookie:$url"] = cookie
            return cookie
        }
        fun getCookie(url: String): String = jsStore["cookie:$url"] ?: ""
        fun setKey(key: String, value: Any?): String = put(key, value)
        fun getKey(key: String): String = getValue(key)

        // ---- 文本工具 ----
        fun htmlFormat(s: String): String = Rules.htmlToText(s)
        fun timeFormat(ms: Long, pattern: String = "yyyy-MM-dd HH:mm"): String =
            runCatching {
                java.time.format.DateTimeFormatter.ofPattern(pattern)
                    .format(java.time.LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(if (ms > 1_000_000_000_000L) ms else ms * 1000),
                        java.time.ZoneId.systemDefault()
                    ))
            }.getOrDefault("")
        fun random(max: Int): Int = if (max <= 0) 0 else java.util.concurrent.ThreadLocalRandom.current().nextInt(max)
        fun getString(rule: String): String = Rules.string(rule, ctx)
        fun getElements(rule: String): String = Rules.list(rule, ctx).joinToString(",") { Rules.textOf(it) }
    }

    /** 每次求值最多执行的指令数，防止书源里的死循环 JS 卡死整个 App（阶段一：稳定性） */
    private const val JS_INSTRUCTION_LIMIT = 500_000

    /** 带指令上限的 ContextFactory：超限直接抛异常，单条规则判失败但主流程继续 */
    private val safeFactory = object : ContextFactory() {
        override fun observeInstructionCount(cx: Context?, instructionCount: Int) {
            if (instructionCount > JS_INSTRUCTION_LIMIT) {
                throw RuntimeException("JS 指令超限（>$JS_INSTRUCTION_LIMIT），已中断以防卡死")
            }
        }
        override fun hasFeature(cx: Context?, featureIndex: Int): Boolean = true
    }

    private fun runJs(code: String, seed: String, ctx: Ctx): String {
        val cx = safeFactory.enterContext()
        try {
            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.instructionObserverThreshold = 10_000
            val scope = cx.initStandardObjects()
            ScriptableObject.putProperty(scope, "result", Context.javaToJS(seed, scope))
            ScriptableObject.putProperty(scope, "baseUrl", ctx.url)
            ScriptableObject.putProperty(scope, "sourceUrl", ctx.url)
            ScriptableObject.putProperty(scope, "src", ctx.html ?: "")
            ScriptableObject.putProperty(scope, "java", Context.javaToJS(JsHelpers(ctx), scope))
            // 常用全局函数别名，兼容 Legado 书源写法
            cx.evaluateString(
                scope,
                """
                var ajax = function(u){ return java.ajax(u); };
                var base64Decode = function(s){ return java.base64Decode(s); };
                var base64Encode = function(s){ return java.base64Encode(s); };
                var md5Encode = function(s){ return java.md5(s); };
                var sha1Encode = function(s){ return java.sha1(s); };
                var htmlFormat = function(s){ return java.htmlFormat(s); };
                var timeFormat = function(t, p){ return java.timeFormat(t, p || "yyyy-MM-dd HH:mm"); };
                var randomInt = function(n){ return java.random(n); };
                var cookie = {
                    getCookie: function(u){ return java.getCookie(u || baseUrl); },
                    setCookie: function(u, c){ return java.setCookie(u || baseUrl, c); }
                };
                var source = {
                    getKey: function(k){ return java.getKey(k); },
                    put: function(k, v){ return java.setKey(k, v); },
                    get: function(k){ return java.getKey(k); }
                };
                """.trimIndent(),
                "prelude", 1, null
            )
            val r = cx.evaluateString(scope as Scriptable, code, "rule.js", 1, null)
            return Context.toString(r)
        } catch (e: Exception) {
            println("[rule-js] ${e.message}")
            return ""
        } finally {
            Context.exit()
        }
    }

    // ---------------- 文本工具 ----------------

    fun htmlToText(html: String): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parse(html)
        doc.select("script,style").remove()
        doc.select("br").append("\\n")
        doc.select("p,div,h1,h2,h3,li,tr").prepend("\\n").append("\\n")
        return doc.body()?.wholeText()
            ?.replace("\\n", "\n")
            ?.replace(Regex("\\n{3,}"), "\n\n")
            ?.replace(Regex("[\\t\\x0B\\f\\r]"), "")
            ?.trim()
            ?: ""
    }
}
