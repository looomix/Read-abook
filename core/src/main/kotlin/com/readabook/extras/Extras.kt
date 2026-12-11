// SPDX-License-Identifier: Apache-2.0
package com.readabook.extras

import com.readabook.model.BookSource
import com.readabook.model.SearchResult

/**
 * 阶段三增强能力（桌面端纯逻辑层）。
 * 每个函数无 UI 依赖，便于单测与手机端同源复用思路。
 */
object Extras {

    // ---------- #12 规则沙箱安全审计 ----------
    data class AuditResult(val risk: String, val findings: List<String>)

    /** 静态扫描书源 JS 规则中的高危能力，导入前提示用户。 */
    fun auditSource(s: BookSource): AuditResult {
        val rules = listOfNotNull(
            s.searchUrl, s.exploreUrl, s.loginUrl, s.jsLib,
            s.ruleSearch?.bookList, s.ruleSearch?.name, s.ruleSearch?.bookUrl,
            s.ruleBookInfo?.name, s.ruleBookInfo?.tocUrl, s.ruleBookInfo?.init,
            s.ruleToc?.chapterList, s.ruleToc?.preUpdateJs, s.ruleToc?.formatJs,
            s.ruleContent?.content, s.ruleContent?.webJs, s.ruleContent?.payAction
        ).joinToString("\n")
        val findings = mutableListOf<String>()
        val dangerous = listOf(
            "java.lang.Runtime" to "调用系统命令",
            "java.io.File" to "读写本地文件",
            "ProcessBuilder" to "启动子进程",
            "System.exit" to "可终止应用",
            "java.net.Socket" to "底层网络连接"
        )
        dangerous.forEach { (token, desc) ->
            if (rules.contains(token, ignoreCase = true)) findings += "检测到 $desc（$token）"
        }
        val ajaxCount = Regex("java\\.(ajax|post|get)", RegexOption.IGNORE_CASE).findAll(rules).count()
        val jsCount = Regex("@js:").findAll(rules).count()
        if (ajaxCount >= 3) findings += "含 $ajaxCount 处网络请求，书源可能访问第三方域名"
        val risk = when {
            findings.any { it.contains("系统命令") || it.contains("子进程") || it.contains("终止应用") } -> "high"
            findings.isNotEmpty() -> "medium"
            jsCount > 0 -> "low"
            else -> "none"
        }
        return AuditResult(risk, findings)
    }

    // ---------- #11 搜索结果质量评分与去重 ----------
    /** 按书名+作者归一化去重，并按完整性/字数/更新时间打分排序。 */
    fun rankResults(results: List<SearchResult>, health: Map<String, Int> = emptyMap()): List<SearchResult> {
        fun norm(s: String) = s.trim().lowercase()
            .replace(Regex("[\\s\\-_·:：()（）\\[\\]]"), "")
        fun score(r: SearchResult): Int {
            var v = 0
            if (r.cover.isNotBlank()) v += 3
            if (r.intro.length >= 30) v += 2
            if (r.author.isNotBlank()) v += 2
            if (r.lastChapter.isNotBlank()) v += 4
            if (r.lastChapter.length >= 4) v += 1
            v += (health[r.sourceId] ?: 1) * 2
            return v
        }
        // 去重时保留评分更高的一条，而不是先到的那条；否则一条缺封面/简介的重复项
        // 会永远压掉信息完整的同一本书。
        val best = LinkedHashMap<String, SearchResult>()
        results.forEach { r ->
            val key = "${norm(r.name)}|${norm(r.author)}"
            val prev = best[key]
            if (prev == null || score(r) > score(prev)) best[key] = r
        }
        return best.values.sortedByDescending { score(it) }
    }

    // ---------- #08 网页剪藏 / URL 转书 ----------
    /** 从 HTML 中抽取正文（简单阅读视图）：移除脚本样式导航，保留段落。 */
    fun webClipToText(html: String): String {
        if (html.isBlank()) return ""
        var t = html
        t = Regex("(?is)<(script|style|nav|header|footer|aside|noscript)[^>]*>.*?</\\1>").replace(t, "")
        t = Regex("(?is)<br\\s*/?>").replace(t, "\n")
        t = Regex("(?is)</(p|div|h[1-6]|li|article|section)>").replace(t, "\n\n")
        t = Regex("(?s)<[^>]+>").replace(t, "")
        t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        return t.lines().map { it.trim() }.filter { it.length >= 2 }
            .distinct().joinToString("\n\n").trim()
    }

    // ---------- #07 OPDS 客户端解析 ----------
    data class OpdsEntry(val title: String, val author: String, val link: String, val summary: String)

    /** 解析 OPDS 1.2 Atom feed 的 entry 列表。 */
    fun parseOpds(xml: String): List<OpdsEntry> {
        if (!xml.contains("<entry", ignoreCase = true)) return emptyList()
        val blocks = Regex("(?is)<entry[^>]*>(.*?)</entry>").findAll(xml).map { it.groupValues[1] }
        fun tag(block: String, name: String): String =
            Regex("(?is)<$name[^>]*>(.*?)</$name>").find(block)?.groupValues[1]
                ?.let { Regex("(?s)<[^>]+>").replace(it, "").trim() } ?: ""
        return blocks.map { b ->
            val link = Regex("(?is)<link[^>]*href=\"([^\"]+)\"[^>]*/>")
                .findAll(b).map { it.groupValues[1] }
                .firstOrNull { it.contains("acquisition", ignoreCase = true) || it.endsWith(".txt") || it.endsWith(".epub") }
                ?: Regex("(?is)<link[^>]*href=\"([^\"]+)\"").find(b)?.groupValues[1].orEmpty()
            OpdsEntry(tag(b, "title"), tag(b, "name"), link, tag(b, "summary"))
        }.toList().filter { it.title.isNotBlank() }
    }

    // ---------- #17 主题导入导出 ----------
    data class ThemePackage(val name: String, val json: String)

    fun exportTheme(json: String, name: String): ThemePackage = ThemePackage(name, json)

    /** 校验主题 JSON 是否含必要字段。 */
    fun validateTheme(json: String): Boolean =
        json.contains("\"theme\"") && json.contains("\"fontSize\"")

    // ---------- #13 EPUB CSS 注入 ----------
    /** 把用户 CSS 注入 HTML 的 </head> 前；无 head 则前置 style。 */
    fun injectCss(html: String, css: String): String {
        if (css.isBlank()) return html
        val style = "<style type=\"text/css\">\n$css\n</style>"
        return if (html.contains("</head>", ignoreCase = true))
            html.replace(Regex("</head>", RegexOption.IGNORE_CASE), "$style\n</head>")
        else style + "\n" + html
    }

    /** 中文竖排：给 body 追加 writing-mode 样式。 */
    fun verticalCss(): String =
        "body{writing-mode:vertical-rl;text-orientation:upright;}"

    // ---------- #18 自动日夜：按小时判断是否应切夜间 ----------
    fun shouldNight(nowHour: Int, startHour: Int = 18, endHour: Int = 6): Boolean =
        if (startHour > endHour) nowHour >= startHour || nowHour < endHour
        else nowHour in startHour until endHour

    // ---------- #20 目录搜索 ----------
    fun filterChapters(titles: List<String>, query: String): List<Int> {
        if (query.isBlank()) return titles.indices.toList()
        val q = query.trim()
        return titles.mapIndexed { i, t -> i to t }
            .filter { (_, t) -> t.contains(q, ignoreCase = true) }
            .map { (i, _) -> i }
    }

    // ---------- #28 AI 供应商预设 ----------
    data class ProviderPreset(val key: String, val label: String, val baseUrl: String, val model: String)
    val PROVIDERS = listOf(
        ProviderPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        ProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        ProviderPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        ProviderPreset("ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:3b"),
        ProviderPreset("custom", "自定义", "", "")
    )
    fun provider(key: String): ProviderPreset = PROVIDERS.firstOrNull { it.key == key } ?: PROVIDERS.last()

    // ---------- #35 Anki / Obsidian 导出 ----------
    /** Anki 卡片 TSV：正面=摘录，背面=笔记，第三列=标签。 */
    fun toAnkiTsv(cards: List<Triple<String, String, String>>): String = buildString {
        cards.forEach { (front, back, tags) ->
            append(front.replace("\n", "<br>")).append('\t')
            append(back.replace("\n", "<br>")).append('\t')
            append(tags).append('\n')
        }
    }

    /** Obsidian 双链 Markdown：按标签分节，锚点用书名双链。 */
    fun toObsidian(notes: List<Triple<String, String, String>>): String = buildString {
        append("# 阅读笔记\n\n")
        notes.groupBy { it.third.ifBlank { "未分类" } }.forEach { (tag, items) ->
            append("## #").append(tag).append("\n\n")
            items.forEach { (title, body, _) ->
                append("### [[").append(title).append("]]\n").append(body).append("\n\n")
            }
        }
    }

    // ---------- #36 阅读周报 ----------
    fun weeklyReport(bookTitles: List<String>, totalMinutes: Int, noteCount: Int, highlightCount: Int): String {
        val top = bookTitles.take(3).ifEmpty { listOf("（本周尚无阅读记录）") }
        return buildString {
            append("# 本周阅读周报\n\n")
            append("阅读时长：").append(totalMinutes / 60).append(" 小时 ").append(totalMinutes % 60).append(" 分\n")
            append("笔记 ").append(noteCount).append(" 条 · 高亮 ").append(highlightCount).append(" 处\n\n")
            append("## 主要阅读\n")
            top.forEachIndexed { i, t -> append(i + 1).append(". ").append(t).append('\n') }
            append("\n> 由本地阅读统计自动生成，数据仅存本机。\n")
        }
    }
}
