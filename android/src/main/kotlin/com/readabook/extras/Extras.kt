// SPDX-License-Identifier: Apache-2.0
package com.readabook.extras

import com.readabook.model.BookSource
import com.readabook.model.SearchResult

/** 阶段三增强能力（手机端纯逻辑层），与桌面端 Extras 保持同源。 */
object Extras {

    data class AuditResult(val risk: String, val findings: List<String>)

    /** #12 规则沙箱安全审计 */
    fun auditSource(s: BookSource): AuditResult {
        val rules = listOfNotNull(
            s.searchUrl, s.exploreUrl, s.loginUrl, s.jsLib,
            s.ruleSearch?.bookList, s.ruleSearch?.name, s.ruleSearch?.bookUrl,
            s.ruleBookInfo?.name, s.ruleBookInfo?.tocUrl, s.ruleBookInfo?.init,
            s.ruleToc?.chapterList, s.ruleToc?.preUpdateJs, s.ruleToc?.formatJs,
            s.ruleContent?.content, s.ruleContent?.webJs, s.ruleContent?.payAction
        ).joinToString("\n")
        val findings = mutableListOf<String>()
        listOf(
            "java.lang.Runtime" to "调用系统命令", "java.io.File" to "读写本地文件",
            "ProcessBuilder" to "启动子进程", "System.exit" to "可终止应用",
            "java.net.Socket" to "底层网络连接"
        ).forEach { (token, desc) ->
            if (rules.contains(token, ignoreCase = true)) findings += "检测到 $desc（$token）"
        }
        val ajax = Regex("java\\.(ajax|post|get)", RegexOption.IGNORE_CASE).findAll(rules).count()
        if (ajax >= 3) findings += "含 $ajax 处网络请求，书源可能访问第三方域名"
        val js = Regex("@js:").findAll(rules).count()
        val risk = when {
            findings.any { it.contains("系统命令") || it.contains("子进程") || it.contains("终止应用") } -> "high"
            findings.isNotEmpty() -> "medium"
            js > 0 -> "low"
            else -> "none"
        }
        return AuditResult(risk, findings)
    }

    /** #11 搜索质量评分与去重 */
    fun rankResults(results: List<SearchResult>, health: Map<String, Int> = emptyMap()): List<SearchResult> {
        fun norm(s: String) = s.trim().lowercase().replace(Regex("[\\s\\-_·:：()（）\\[\\]]"), "")
        fun score(r: SearchResult): Int {
            var v = (health[r.sourceId] ?: 1) * 2
            if (r.cover.isNotBlank()) v += 3
            if (r.intro.length >= 30) v += 2
            if (r.author.isNotBlank()) v += 2
            if (r.lastChapter.isNotBlank()) v += 4
            if (r.lastChapter.length >= 4) v += 1
            return v
        }
        // 与桌面端一致：去重保留评分更高的重复项
        val best = LinkedHashMap<String, SearchResult>()
        results.forEach { r ->
            val key = "${norm(r.name)}|${norm(r.author)}"
            val prev = best[key]
            if (prev == null || score(r) > score(prev)) best[key] = r
        }
        return best.values.sortedByDescending { score(it) }
    }

    /** #08 网页剪藏正文抽取 */
    fun webClipToText(html: String): String {
        if (html.isBlank()) return ""
        var t = Regex("(?is)<(script|style|nav|header|footer|aside|noscript)[^>]*>.*?</\\1>").replace(html, "")
        t = Regex("(?is)<br\\s*/?>").replace(t, "\n")
        t = Regex("(?is)</(p|div|h[1-6]|li|article|section)>").replace(t, "\n\n")
        t = Regex("(?s)<[^>]+>").replace(t, "")
        t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        return t.lines().map { it.trim() }.filter { it.length >= 2 }.distinct().joinToString("\n\n").trim()
    }

    data class OpdsEntry(val title: String, val author: String, val link: String, val summary: String)

    /** #07 OPDS 客户端解析 */
    fun parseOpds(xml: String): List<OpdsEntry> {
        if (!xml.contains("<entry", ignoreCase = true)) return emptyList()
        val blocks = Regex("(?is)<entry[^>]*>(.*?)</entry>").findAll(xml).map { it.groupValues[1] }
        fun tag(b: String, name: String) = Regex("(?is)<$name[^>]*>(.*?)</$name>").find(b)?.groupValues[1]
            ?.let { Regex("(?s)<[^>]+>").replace(it, "").trim() } ?: ""
        return blocks.map { b ->
            // 与桌面端一致：兼容只给 .txt/.epub 直链、未写 rel=acquisition 的最小 OPDS feed
            val link = Regex("(?is)<link[^>]*href=\"([^\"]+)\"[^>]*/>").findAll(b).map { it.groupValues[1] }
                .firstOrNull { it.contains("acquisition", ignoreCase = true) || it.endsWith(".txt") || it.endsWith(".epub") }
                ?: Regex("(?is)<link[^>]*href=\"([^\"]+)\"").find(b)?.groupValues[1].orEmpty()
            OpdsEntry(tag(b, "title"), tag(b, "name"), link, tag(b, "summary"))
        }.toList().filter { it.title.isNotBlank() }
    }

    /** #13 CSS 注入 */
    fun injectCss(html: String, css: String): String {
        if (css.isBlank()) return html
        val style = "<style type=\"text/css\">\n$css\n</style>"
        return if (html.contains("</head>", ignoreCase = true))
            html.replace(Regex("</head>", RegexOption.IGNORE_CASE), "$style\n</head>")
        else style + "\n" + html
    }

    fun verticalCss(): String = "body{writing-mode:vertical-rl;text-orientation:upright;}"

    /** #18 自动日夜 */
    fun shouldNight(nowHour: Int, startHour: Int = 18, endHour: Int = 6): Boolean =
        if (startHour > endHour) nowHour >= startHour || nowHour < endHour
        else nowHour in startHour until endHour

    /** #20 目录搜索 */
    fun filterChapters(titles: List<String>, query: String): List<Int> {
        if (query.isBlank()) return titles.indices.toList()
        val q = query.trim()
        return titles.mapIndexed { i, t -> i to t }
            .filter { (_, t) -> t.contains(q, ignoreCase = true) }
            .map { (i, _) -> i }
    }

    data class ProviderPreset(val key: String, val label: String, val baseUrl: String, val model: String)
    val PROVIDERS = listOf(
        ProviderPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        ProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        ProviderPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        ProviderPreset("ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:3b"),
        ProviderPreset("custom", "自定义", "", "")
    )
    fun provider(key: String): ProviderPreset = PROVIDERS.firstOrNull { it.key == key } ?: PROVIDERS.last()
}
