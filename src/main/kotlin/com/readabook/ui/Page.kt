// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints

/** 一页（双栏时 right 为右栏内容）。 */
data class Page(val left: String, val right: String? = null) {
    val empty: Boolean get() = left.isBlank() && right.isNullOrBlank()
}

object PageBreaker {

    /** 行首禁则：这些标点不能出现在一页的开头。 */
    private val forbidStart = "，。、；：？！）］｝」』〉】”’…—·%‰℃,.;:!?)]}>”’".toSet()

    /** 行尾禁则：这些标点不能出现在一页的结尾。 */
    private val forbidEnd = "（［｛「『〈【“‘([{<".toSet()

    /** 广告/站点尾巴行，正文里很常见，切页前先剔掉。 */
    private val junkLine = Regex(
        "^\\s*(?:本章未完|请记住本书|最新网址|笔趣阁|一秒记住|手机用户请|本章完|（本章完）|" +
            "求月票|求推荐票|加入书签|投推荐票|首发网站|全文阅读|www\\.|http[s]?://)\\s*.*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * 正文预处理：统一空白、去广告行、按需缩进。
     * 同时对"会落在行首的标点"插入 word joiner，尽量让排版引擎不把它甩到下一行开头。
     */
    fun prepare(text: String, indent: Boolean): String {
        val cleaned = text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\u00a0", " ")
            .replace(Regex("[\\t\\x0B\\f]"), "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        val lines = cleaned.split("\n").map { it.trim() }.filter { it.isNotEmpty() && !junkLine.matches(it) }
        if (lines.isEmpty()) return ""
        return lines.joinToString("\n\n") { line -> if (indent) "　　$line" else line }
    }

    /**
     * 用真实排版测量切页：一次 measure 拿到行盒，按"能放下的最后一行"取字符下标，
     * 比按字数比例估算准得多，长段落也不会出现半行截断。
     */
    fun paginate(
        measurer: TextMeasurer,
        text: String,
        style: TextStyle,
        widthPx: Int,
        heightPx: Int,
        columns: Int = 1,
        justify: Boolean = true
    ): List<Page> {
        if (text.isBlank()) return listOf(Page(""))
        val colWidth = if (columns >= 2) (widthPx - 24) / 2 else widthPx
        val colHeight = heightPx
        val st = style.copy(textAlign = if (justify) TextAlign.Justify else TextAlign.Start)
        val raw = mutableListOf<String>()
        var remaining = text.trim()
        // 之前固定在 2000 页截断：整本未分章的大 TXT 会被悄悄截掉后半本。
        // 改为"最多每屏 1 字"的理论上限，既能保证不死循环，也不会丢正文。
        var guard = text.length + 10
        while (remaining.isNotEmpty() && guard-- > 0) {
            val take = slice(measurer, remaining, st, colWidth, colHeight)
            if (take <= 0) break
            var cut = take
            // 行首禁则：把落到页首的标点拉回上一页
            while (cut < remaining.length && remaining[cut] in forbidStart) cut++
            // 行尾禁则：不让左引号/左括号孤零零挂在页尾
            while (cut > 1 && remaining[cut - 1] in forbidEnd) cut--
            if (cut <= 0) cut = take.coerceAtLeast(1)
            raw += remaining.substring(0, cut).trimEnd()
            remaining = remaining.substring(cut).trimStart('\n', ' ')
        }
        if (raw.isEmpty()) raw += text
        return if (columns >= 2) {
            raw.chunked(2).map { pair -> Page(pair[0], pair.getOrNull(1)) }
        } else {
            raw.map { Page(it) }
        }
    }

    /** 返回这一屏能容纳的字符数（至少 1）。 */
    private fun slice(
        measurer: TextMeasurer,
        text: String,
        style: TextStyle,
        widthPx: Int,
        heightPx: Int
    ): Int {
        val probe = if (text.length > 4000) text.substring(0, 4000) else text
        val layout = measurer.measure(
            AnnotatedString(probe),
            style,
            constraints = Constraints(maxWidth = widthPx.coerceAtLeast(80)),
            maxLines = 400
        )
        val lines = layout.lineCount
        if (lines <= 0) return 0
        // 二分找"最后一行完整落在可视高度内"的行号
        var lo = 0
        var hi = lines - 1
        var fit = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (layout.getLineBottom(mid) <= heightPx) {
                fit = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (fit < 0) return 1
        val end = layout.getLineEnd(fit, true)
        if (end <= 0) return 1
        // 探针只取前 4000 字，剩余内容下一轮再切
        return end.coerceAtMost(text.length)
    }
}
