// SPDX-License-Identifier: Apache-2.0
package com.readabook.library

import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.BookSource
import com.readabook.model.Chapter
import com.readabook.model.Progress
import com.readabook.source.SourceService
import com.readabook.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

object Library {

    private val chapterPattern = Regex(
        "^\\s*(?:第\\s*[0-9〇零一二三四五六七八九十百千两]+\\s*[章节回卷集部篇]|序章|楔子|引子|前言|后记|尾声|番外)[^\\n]{0,40}$",
        RegexOption.MULTILINE
    )

    fun paraHash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.take(400).toByteArray())
            .joinToString("") { "%02x".format(it) }.take(12)

    suspend fun ensureChapters(store: Store, source: BookSource?, book: Book): List<Chapter> =
        withContext(Dispatchers.IO) {
            val existing = store.chapters(book.id)
            if (existing.isNotEmpty()) return@withContext existing
            if (book.kind == BookKind.LOCAL) {
                val text = runCatching { File(book.localPath).readText() }.getOrDefault("")
                val chapters = splitTxt(text, book.id)
                store.saveChapters(book.id, chapters)
                return@withContext chapters
            }
            val src = source ?: return@withContext emptyList()
            val list = SourceService.chapters(src, book)
            store.saveChapters(book.id, list)
            list
        }

    suspend fun chapterText(store: Store, source: BookSource?, book: Book, index: Int): String =
        withContext(Dispatchers.IO) {
            store.cache(book.id, index)?.let { return@withContext it }
            val text = when (book.kind) {
                BookKind.LOCAL -> {
                    val chapters = store.chapters(book.id)
                    // 目录被刷新/进度越界时 chapters[index] 会抛 IndexOutOfBounds，之前会把整条加载链路打断
                    val chapter = chapters.getOrNull(index) ?: return@withContext ""
                    readLocal(File(book.localPath), chapter)
                }
                BookKind.ONLINE -> {
                    val src = source ?: return@withContext ""
                    val chapter = store.chapters(book.id).getOrNull(index) ?: return@withContext ""
                    SourceService.content(src, chapter)
                }
            }
            if (text.isNotBlank()) store.putCache(book.id, index, text)
            text
        }

    fun importTxt(store: Store, file: File, group: String = "本地"): Book {
        val text = runCatching { file.readText() }.getOrDefault("")
        val book = Book(
            id = UUID.randomUUID().toString(),
            title = file.nameWithoutExtension,
            author = "",
            kind = BookKind.LOCAL,
            localPath = file.absolutePath,
            groupId = group,
            addedAt = System.currentTimeMillis(),
            lastReadAt = System.currentTimeMillis(),
            wordCount = text.length.toString()
        )
        val chapters = splitTxt(text, book.id)
        store.saveBook(book)
        store.saveChapters(book.id, chapters)
        // 导入即切片缓存，之后打开任一章节都无需再读整本
        chapters.forEachIndexed { i, ch ->
            val range = ch.url.split(":")
            if (range.size == 2) {
                val a = range[0].toIntOrNull() ?: 0
                val b = range[1].toIntOrNull() ?: text.length
                store.putCache(book.id, i, text.substring(a.coerceIn(0, text.length), b.coerceIn(0, text.length)))
            }
        }
        return book
    }

    /** 从纯文本直接建一本本地书（网页剪藏 / URL 转书用）。 */
    fun importTextAsBook(store: Store, title: String, text: String, group: String = "剪藏"): Book {
        val book = Book(
            id = UUID.randomUUID().toString(), title = title, kind = BookKind.LOCAL,
            groupId = group, addedAt = System.currentTimeMillis(),
            lastReadAt = System.currentTimeMillis(), wordCount = text.length.toString()
        )
        val chapters = splitTxt(text, book.id)
        store.saveBook(book)
        store.saveChapters(book.id, chapters)
        chapters.forEachIndexed { i, ch ->
            val range = ch.url.split(":")
            if (range.size == 2) {
                val a = range[0].toIntOrNull() ?: 0
                val b = range[1].toIntOrNull() ?: text.length
                store.putCache(book.id, i, text.substring(a.coerceIn(0, text.length), b.coerceIn(0, text.length)))
            }
        }
        return book
    }

    fun splitTxt(text: String, bookId: String = "local"): List<Chapter> {
        if (text.isBlank()) return emptyList()
        val matches = chapterPattern.findAll(text).toList()
        if (matches.isEmpty()) {
            return listOf(Chapter(bookId, 0, "全文", "", wordCount = text.length))
        }
        val result = mutableListOf<Chapter>()
        matches.forEachIndexed { i, m ->
            val start = m.range.first
            val end = matches.getOrNull(i + 1)?.range?.first ?: text.length
            val title = m.value.trim()
            result += Chapter(bookId, i, title, "$start:$end", wordCount = end - start)
        }
        return result
    }

    /** 本地 TXT 的章节正文按字符区间从文件读取，避免整本进内存。 */
    private fun readLocal(file: File, chapter: Chapter): String {
        val range = chapter.url.split(":")
        // 离线包/EPUB 的 url 不是 "起:止" 形式，正文只存在缓存里，不能把 zip 当文本读
        if (range.size != 2) return if (file.isFile && file.length() < 64L * 1024 * 1024) {
            runCatching { file.readText() }.getOrDefault("")
        } else ""
        val start = range[0].toIntOrNull() ?: 0
        val end = range[1].toIntOrNull() ?: return ""
        return runCatching {
            val text = file.readText()
            // 之前用文件字节数当区间上界，中文字符数小于字节数，越界时 substring 会抛异常后静默返回空章
            val from = start.coerceIn(0, text.length)
            val to = end.coerceIn(from, text.length)
            text.substring(from, to)
        }.getOrDefault("")
    }

    /** 供 AI 索引等场景同步取文本：优先缓存，其次读本地文件。 */
    fun readTextSync(store: Store, book: Book, index: Int): String {
        store.cache(book.id, index)?.let { return it }
        if (book.kind == BookKind.LOCAL) {
            val ch = store.chapters(book.id).getOrNull(index) ?: return ""
            return readLocal(File(book.localPath), ch)
        }
        return ""
    }

    fun progressPercent(index: Int, total: Int): Float =
        if (total <= 0) 0f else (index.toFloat() / total).coerceIn(0f, 1f)
}
