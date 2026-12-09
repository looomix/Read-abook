// SPDX-License-Identifier: Apache-2.0
package com.readabook.notes

import com.readabook.ai.Ai
import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.Note
import com.readabook.net.Net
import com.readabook.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate

/**
 * 标注、笔记导出、词典与阅读统计（路线图 #13 #14 #15 #16 #17）。
 */
object Notebook {

    data class DictEntry(val word: String, val phonetic: String, val meaning: String, val source: String)

    private val offlineDict = mapOf(
        "serendipity" to "n. 意外发现美好事物的运气；机缘巧合",
        "epiphany" to "n. 顿悟；灵光一现",
        "melancholy" to "n. 忧郁； adj. 忧郁的",
        "resilience" to "n. 韧性；复原力",
        "nostalgia" to "n. 怀旧；乡愁",
        "ineffable" to "adj. 难以言表的",
        "lucid" to "adj. 清晰易懂的；清醒的",
        "poignant" to "adj. 辛酸的；动人的",
        "ambivalence" to "n. 矛盾情绪",
        "cache" to "n. 缓存；储藏处",
        "read" to "v. 阅读；朗读",
        "book" to "n. 书；账簿"
    )

    // ---------------- #14 笔记 / 高亮导出 ----------------

    fun exportMarkdown(store: Store, book: Book, target: File): Boolean = runCatching {
        val notes = store.notes(book.id)
        val head = buildString {
            append("# 《${book.title}》阅读笔记\n\n")
            append("> 作者：${book.author.ifBlank { "佚名" }} · 导出时间：${java.time.LocalDateTime.now()}\n\n")
            append("共 ${notes.size} 条（高亮 ${notes.count { it.kind == "highlight" }} 条）\n\n")
        }
        val body = notes.groupBy { it.chapterIndex }.toSortedMap().entries.joinToString("\n\n") { (idx, list) ->
            val title = list.firstOrNull()?.chapterTitle?.ifBlank { "第 ${idx + 1} 章" } ?: "第 ${idx + 1} 章"
            "## ${title}\n\n" + list.joinToString("\n\n") { n ->
                when (n.kind) {
                    "highlight" -> "> ${n.text}\n\n${n.content}"
                    else -> "**笔记** · ${n.text}\n\n${n.content}"
                }
            }
        }
        target.writeText(head + body)
        true
    }.getOrDefault(false)

    fun exportJson(store: Store, book: Book, target: File): Boolean = runCatching {
        val notes = store.notes(book.id)
        target.writeText(AppJson.encodeToString(ListSerializer(Note.serializer()), notes))
        true
    }.getOrDefault(false)

    /** 导出全部 books：Obsidian / Notion 可直接导入的 Markdown 目录。 */
    fun exportAll(store: Store, dir: File): Int {
        dir.mkdirs()
        var count = 0
        store.allBooks().forEach { book ->
            val safe = book.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            if (exportMarkdown(store, book, File(dir, "$safe.md"))) count++
        }
        return count
    }

    // ---------------- #13 划词高亮 ----------------

    fun highlight(bookId: String, chapterIndex: Int, chapterTitle: String, selected: String, body: String, color: String): Note {
        val at = body.indexOf(selected)
        return Note(
            id = java.util.UUID.randomUUID().toString(),
            bookId = bookId, chapterIndex = chapterIndex, chapterTitle = chapterTitle,
            startOffset = at.coerceAtLeast(0),
            endOffset = if (at >= 0) at + selected.length else 0,
            text = selected.take(300), content = "", color = color, kind = "highlight",
            createdAt = System.currentTimeMillis()
        )
    }

    /** 把已有高亮套到正文上：返回需要着色的字符区间。 */
    fun spans(body: String, highlights: List<Note>): List<Pair<IntRange, String>> {
        val out = mutableListOf<Pair<IntRange, String>>()
        highlights.forEach { h ->
            val range = when {
                h.startOffset in body.indices && h.endOffset > h.startOffset && h.endOffset <= body.length ->
                    h.startOffset until h.endOffset
                h.text.isNotBlank() -> {
                    val at = body.indexOf(h.text)
                    if (at >= 0) at until (at + h.text.length) else return@forEach
                }
                else -> return@forEach
            }
            if (range.first < range.last) out += range to h.color
        }
        return out
    }

    // ---------------- #15 词典 / 划词翻译 ----------------

    suspend fun lookup(word: String): DictEntry? = withContext(Dispatchers.IO) {
        val key = word.trim().lowercase().ifBlank { return@withContext null }
        offlineDict[key]?.let { return@withContext DictEntry(key, "", it, "内置词典") }
        val resp = runCatching {
            Net.get("https://api.dictionaryapi.dev/api/v2/entries/en/$key", timeoutSec = 10)
        }.getOrNull()
        if (resp?.ok != true) return@withContext null
        val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(resp.body) }.getOrNull()
            ?: return@withContext null
        val first = (root as? kotlinx.serialization.json.JsonArray)?.firstOrNull()?.jsonObject ?: return@withContext null
        val phonetic = first["phonetic"]?.jsonPrimitive?.content.orEmpty()
        val meaning = first["meanings"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("definitions")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("definition")?.jsonPrimitive?.content.orEmpty()
        if (meaning.isBlank()) null else DictEntry(key, phonetic, meaning, "DictionaryAPI")
    }

    suspend fun translate(text: String, target: String, cfg: Ai.Cfg): String = withContext(Dispatchers.IO) {
        if (!cfg.ready || text.isBlank()) return@withContext ""
        Ai.chat(
            cfg,
            listOf(
                "system" to "你是严谨的翻译助手，只输出译文，不加解释。",
                "user" to "把下面内容翻译成$target，保留原有段落：\n${text.take(2000)}"
            ),
            temperature = 0.2
        )
    }

    // ---------------- #16 阅读热力图 / 连续天数 ----------------

    fun streak(stats: List<Triple<String, Int, Long>>): Int {
        val active = stats.filter { it.second > 0 }.map { it.first }.toSet()
        if (active.isEmpty()) return 0
        var day = LocalDate.now()
        if (!active.contains(day.toString())) day = day.minusDays(1)
        var n = 0
        while (active.contains(day.toString())) {
            n++
            day = day.minusDays(1)
        }
        return n
    }

    data class HeatCell(val day: String, val chars: Int, val level: Int)

    fun heatmap(stats: List<Triple<String, Int, Long>>, days: Int = 28): List<HeatCell> {
        val byDay = stats.associate { it.first to it.second }
        val max = byDay.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        return (days - 1 downTo 0).map { i ->
            val d = LocalDate.now().minusDays(i.toLong()).toString()
            val chars = byDay[d] ?: 0
            val level = when {
                chars <= 0 -> 0
                chars < max * 0.25 -> 1
                chars < max * 0.5 -> 2
                chars < max * 0.75 -> 3
                else -> 4
            }
            HeatCell(d, chars, level)
        }
    }
}
