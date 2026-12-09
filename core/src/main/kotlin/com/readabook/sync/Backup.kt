// SPDX-License-Identifier: Apache-2.0
package com.readabook.sync

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.Chapter
import com.readabook.model.Settings
import com.readabook.store.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 整书离线包 / 全量备份 / 自动同步 / OPDS（路线图 #06 #27 #28）。
 */
object Offline {

    data class Result(val ok: Boolean, val message: String, val book: Book? = null)

    /** 把一本书（正文 + 章节元数据 + 插图资源）打成可移植的 zip。 */
    fun exportBook(store: Store, book: Book, target: File): Result = runCatching {
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            zip.putEntry("book.json", AppJson.encodeToString(Book.serializer(), book))
            val chapters = store.chapters(book.id)
            zip.putEntry("chapters.json", AppJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(Chapter.serializer()), chapters
            ))
            val notes = store.notes(book.id)
            zip.putEntry("notes.json", AppJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(com.readabook.model.Note.serializer()), notes
            ))
            chapters.forEachIndexed { i, ch ->
                val text = store.cache(book.id, i).orEmpty()
                zip.putEntry("content/$i.txt", text)
            }
            val assetDir = File(store.dir, "books/${book.id}")
            if (assetDir.exists()) assetDir.walkTopDown().filter { it.isFile }.forEach { f ->
                zip.putEntry("assets/${f.relativeTo(assetDir).path.replace('\\', '/')}", f.readBytes())
            }
        }
        Result(true, "已导出《${book.title}》：${target.name}", book)
    }.getOrElse { Result(false, "导出失败：${it.message ?: "未知错误"}") }

    /** 从离线包恢复为一本新的本地书，不覆盖现有书架。 */
    fun importBook(store: Store, file: File): Result = runCatching {
        ZipFile(file).use { zip ->
            val book = AppJson.decodeFromString(Book.serializer(), zip.read("book.json") ?: error("缺少 book.json"))
            val chapters = AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(Chapter.serializer()),
                zip.read("chapters.json") ?: error("缺少 chapters.json")
            )
            val id = UUID.randomUUID().toString()
            val assetDir = File(store.dir, "books/$id").apply { mkdirs() }
            val assetRoot = assetDir.canonicalPath + File.separator

            // 资源只解压一次；同时阻止 ../ 形式的 Zip Slip 路径穿越。
            zip.entries().toList().filter { !it.isDirectory && it.name.startsWith("assets/") }.forEach { e ->
                val out = File(assetDir, e.name.removePrefix("assets/")).canonicalFile
                if (!out.path.startsWith(assetRoot)) return@forEach
                out.parentFile?.mkdirs()
                zip.getInputStream(e).use { it.copyTo(out.outputStream()) }
            }

            val restored = chapters.mapIndexed { i, ch ->
                val html = File(assetDir, "chapter-$i.html")
                val htmlName = ch.htmlPath.substringAfterLast('/', "")
                val restoredHtml = if (htmlName.isNotBlank()) File(assetDir, htmlName) else html
                if (ch.htmlPath.isNotBlank() && restoredHtml.exists()) {
                    ch.copy(htmlPath = restoredHtml.absolutePath, bookId = id)
                } else {
                    ch.copy(bookId = id, htmlPath = if (html.exists()) html.absolutePath else "")
                }
            }
            val newBook = book.copy(
                id = id, kind = BookKind.LOCAL, sourceId = "", localPath = file.absolutePath,
                format = book.format.ifBlank { "TXT" }, addedAt = System.currentTimeMillis(),
                lastReadAt = System.currentTimeMillis()
            )
            store.saveBook(newBook)
            store.saveChapters(id, restored)
            restored.forEachIndexed { i, _ -> store.putCache(id, i, zip.read("content/$i.txt").orEmpty()) }
            zip.read("notes.json")?.let { raw ->
                val notes = AppJson.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(com.readabook.model.Note.serializer()), raw
                )
                notes.forEach { store.saveNote(it.copy(id = UUID.randomUUID().toString(), bookId = id)) }
            }
            Result(true, "已恢复《${newBook.title}》：${restored.size} 章", newBook)
        }
    }.getOrElse { Result(false, "导入失败：${it.message ?: "包格式不正确"}") }

    private fun ZipOutputStream.putEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private fun ZipOutputStream.putEntry(name: String, text: String) = putEntry(name, text.toByteArray())

    private fun ZipFile.read(name: String): String? =
        getEntry(name)?.let { e -> getInputStream(e).bufferedReader().use { it.readText() } }
}

object Backup {

    /** 全量备份：数据库 + 本地书资源，供换机或重装前保存。 */
    fun create(store: Store, target: File, includeLocalBooks: Boolean = true): Int = runCatching {
        var files = 0
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            val db = File(store.dir, "readabook.db")
            if (db.exists()) {
                zip.putNextEntry(ZipEntry("readabook.db")); db.inputStream().use { it.copyTo(zip) }; zip.closeEntry(); files++
            }
            if (includeLocalBooks) {
                val root = File(store.dir, "books")
                if (root.exists()) root.walkTopDown().filter { it.isFile }.forEach { f ->
                    zip.putNextEntry(ZipEntry("books/" + f.relativeTo(root).path.replace('\\', '/')))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry(); files++
                }
            }
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(("{\"app\":\"Read abook\",\"at\":${System.currentTimeMillis()},\"files\":$files}").toByteArray())
            zip.closeEntry()
        }
        files
    }.getOrDefault(0)

    /** 备份恢复需要关闭数据库连接，因此落地到临时目录并给出明确提示。 */
    fun restorePreview(file: File): List<String> = runCatching {
        ZipFile(file).use { zip -> zip.entries().toList().map { it.name }.take(200) }
    }.getOrDefault(emptyList())
}

/** 定时自动同步：失败不打断阅读，冲突写入 visible 列表。 */
class AutoSync(
    private val store: Store,
    private val settings: () -> Settings,
    private val deviceId: () -> String,
    private val onResult: (String) -> Unit
) {
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        stop()
        job = scope.launch {
            while (isActive) {
                val s = settings()
                if (s.autoSync && s.webdavUrl.isNotBlank()) {
                    val result = runCatching { perform(s) }.getOrDefault(Result.failure(Exception("同步异常")))
                    withContext(Dispatchers.Main) {
                        onResult(result.getOrNull() ?: "自动同步失败：${result.exceptionOrNull()?.message ?: "未知"}")
                    }
                }
                delay(s.autoSyncMinutes.coerceIn(1, 720) * 60_000L)
            }
        }
    }

    private suspend fun perform(s: Settings): Result<String> {
        val remote = Sync.webdavGet(s) ?: return Result.success("远端暂无备份")
        val localRev = store.lastRev()
        val r = Sync.mergeDetailed(store, remote)
        if (r.conflicts > 0) {
            val id = UUID.randomUUID().toString()
            store.saveConflict(com.readabook.model.SyncConflict(
                id = id, entity = "snapshot", label = "WebDAV 快照",
                local = "本机 rev=$localRev", remote = "远端 ${remote.length} 字节",
                at = System.currentTimeMillis()
            ))
        }
        Sync.webdavPut(s, Sync.export(store, deviceId()))
        return Result.success("自动同步完成：应用 ${r.applied} 条，冲突 ${r.conflicts} 条")
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

/** OPDS 1.2 目录：任何支持 OPDS 的阅读器都能通过局域网地址订阅书架。 */
object Opds {
    fun feed(store: Store, host: String, port: Int): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<feed xmlns=\"http://www.w3.org/2005/Atom\" xmlns:opds=\"http://opds-spec.org/2010/catalog\">")
        append("<id>urn:uuid:read-abook-shelf</id><title>Read abook 书架</title><updated>${java.time.Instant.now()}</updated>")
        append("<link rel=\"self\" href=\"http://$host:$port/opds\" type=\"application/atom+xml\"/>")
        store.allBooks().forEach { b ->
            append("<entry><id>urn:uuid:${b.id}</id><title>${escape(b.title)}</title>")
            append("<author><name>${escape(b.author.ifBlank { "佚名" })}</name></author>")
            append("<summary>${escape(b.intro.take(200))}</summary>")
            append("<updated>${java.time.Instant.ofEpochMilli(b.lastReadAt)}</updated>")
            append("<link rel=\"http://opds-spec.org/acquisition\" href=\"http://$host:$port/book/${b.id}\" type=\"text/plain\"/>")
            append("</entry>")
        }
        append("</feed>")
    }

    fun bookText(store: Store, id: String): String =
        store.chapters(id).joinToString("\n\n") { store.cache(id, it.index).orEmpty() }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
