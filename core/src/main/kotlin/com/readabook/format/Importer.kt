// SPDX-License-Identifier: Apache-2.0
package com.readabook.format

import com.readabook.library.Library
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.Chapter
import com.readabook.store.Store
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.ZipFile

/**
 * 多格式导入（路线图 #01 / #02）。
 * 所有格式统一产出「Book + Chapter + 正文缓存」，阅读器无需感知来源格式。
 * EPUB / PDF / FB2 等提取出的插图落到 <dataDir>/books/<bookId>/images/，
 * 章节 HTML 落到同目录，阅读页可直接渲染富文本。
 */
data class ImportedBook(
    val book: Book,
    val chapters: List<Chapter>,
    val messages: List<String> = emptyList()
)

object Importer {

    val supportedExtensions = setOf("txt", "md", "markdown", "epub", "pdf", "mobi", "azw3", "fb2", "chm")

    fun describe(): String = supportedExtensions.sorted().joinToString(" / ") { it.uppercase() }

    fun import(store: Store, file: File, group: String = "本地"): ImportedBook {
        val ext = file.extension.lowercase()
        require(ext in supportedExtensions) { "暂不支持 .${file.name}（支持：${describe()}）" }
        require(file.exists() && file.length() > 0) { "文件不存在或为空" }
        // 纯文本/Markdown 会整本读入内存，超大文件直接拒绝，避免导入时 OOM 闪退
        require(file.length() <= 96L * 1024 * 1024) { "文件超过 96MB，请先拆分后再导入" }

        val id = UUID.randomUUID().toString()
        val assetDir = File(store.dir, "books/$id").apply { mkdirs() }
        val notes = mutableListOf<String>()
        val result = when (ext) {
            "txt" -> fromPlain(store, file, id, group, detectText(file), "TXT")
            "md", "markdown" -> fromMarkdown(store, file, id, group)
            "epub" -> fromEpub(store, file, id, group, assetDir, notes)
            "pdf" -> fromPdf(store, file, id, group, notes)
            "fb2" -> fromFb2(store, file, id, group, notes)
            "mobi", "azw3" -> fromMobi(store, file, id, group, ext.uppercase(), notes)
            "chm" -> fromChm(store, file, id, group, assetDir, notes)
            else -> error("不支持的格式：$ext")
        }
        return result
    }

    // ---------------- 纯文本 / Markdown ----------------

    private fun detectText(file: File): String {
        val bytes = file.readBytes()
        for (cs in listOf(Charsets.UTF_8, Charset.forName("GB18030"), Charset.forName("Big5"))) {
            val decoded = runCatching { String(bytes, cs) }.getOrNull() ?: continue
            val replacement = decoded.count { it == '\uFFFD' }
            if (replacement * 20 < decoded.length.coerceAtLeast(1)) return decoded
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun fromPlain(store: Store, file: File, id: String, group: String, text: String, format: String): ImportedBook {
        val book = Book(
            id = id, title = file.nameWithoutExtension, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = format,
            wordCount = text.length.toString(), addedAt = System.currentTimeMillis(),
            lastReadAt = System.currentTimeMillis()
        )
        val chapters = Library.splitTxt(text, id)
        persist(store, book, chapters, chapters.map { ch ->
            slice(text, ch.url, text.length)
        })
        return ImportedBook(book, chapters)
    }

    private fun fromMarkdown(store: Store, file: File, id: String, group: String): ImportedBook {
        val raw = detectText(file).replace("\r\n", "\n")
        val heading = Regex("^#{1,4}\\s+(.+)$", RegexOption.MULTILINE)
        val marks = heading.findAll(raw).toList()
        val chapters = if (marks.size < 2) listOf(Chapter(id, 0, file.nameWithoutExtension, "0:${raw.length}", wordCount = raw.length))
        else marks.mapIndexed { i, m ->
            val end = marks.getOrNull(i + 1)?.range?.first ?: raw.length
            val body = raw.substring(m.range.first, end)
            Chapter(id, i, m.groupValues[1].trim(), "${m.range.first}:$end", wordCount = body.length)
        }
        val book = Book(
            id = id, title = file.nameWithoutExtension, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = "MD",
            wordCount = raw.length.toString(), addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        persist(store, book, chapters, chapters.map { ch -> slice(raw, ch.url, raw.length) })
        return ImportedBook(book, chapters)
    }

    private fun slice(text: String, range: String, fallbackEnd: Int): String {
        val p = range.split(":")
        if (p.size != 2) return text
        val a = p[0].toIntOrNull() ?: 0
        val b = p[1].toIntOrNull() ?: fallbackEnd
        return text.substring(a.coerceIn(0, text.length), b.coerceIn(0, text.length))
    }

    private fun persist(store: Store, book: Book, chapters: List<Chapter>, texts: List<String>) {
        store.saveBook(book)
        store.saveChapters(book.id, chapters)
        store.putCacheBatch(book.id, chapters.indices.map { it to texts.getOrElse(it) { "" } })
    }

    // ---------------- EPUB ----------------

    private fun fromEpub(
        store: Store, file: File, id: String, group: String, assetDir: File, notes: MutableList<String>
    ): ImportedBook {
        val zip = ZipFile(file)
        val opfPath = run {
            val container = zip.getEntry("META-INF/container.xml")
            if (container != null) {
                val xml = zip.getInputStream(container).bufferedReader().readText()
                Regex("full-path=\"([^\"]+)\"").find(xml)?.groupValues?.get(1)
            } else null
        } ?: zip.entries().toList().firstOrNull { it.name.endsWith(".opf") }?.name
        ?: error("EPUB 缺少 OPF 清单，文件可能损坏")

        val opfEntry = zip.getEntry(opfPath) ?: error("EPUB 缺少 OPF 清单，文件可能损坏")
        val opf = zip.getInputStream(opfEntry).bufferedReader().readText()
        val base = opfPath.substringBeforeLast('/', "")
        val manifest = Regex("<item\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).map { tag ->
            val attrs = attributes(tag.value)
            attrs["id"] to attrs
        }.toMap()
        val spineIds = Regex("<itemref\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).mapNotNull {
            attributes(it.value)["idref"]
        }.toList()

        // 插图统一落到本地资源目录，避免阅读时依赖 zip 句柄
        val images = mutableMapOf<String, String>()
        manifest.values.forEach { attrs ->
            val href = attrs["href"] ?: return@forEach
            val media = attrs["media-type"] ?: ""
            if (!media.startsWith("image/")) return@forEach
            val entryName = normalizeEntry(base, href)
            val entry = zip.getEntry(entryName) ?: return@forEach
            val name = File(href).name.replace(Regex("[^\\w.\\-]"), "_")
            val target = File(assetDir, "images/$name")
            target.parentFile.mkdirs()
            zip.getInputStream(entry).use { it.copyTo(target.outputStream()) }
            images[entryName] = target.absolutePath
        }

        val chapters = mutableListOf<Chapter>()
        val texts = mutableListOf<String>()
        val richFiles = mutableListOf<String>()
        spineIds.forEachIndexed { i, sid ->
            val attrs = manifest[sid] ?: return@forEachIndexed
            val href = attrs["href"] ?: return@forEachIndexed
            val entryName = normalizeEntry(base, href)
            val entry = zip.getEntry(entryName) ?: return@forEachIndexed
            val html = zip.getInputStream(entry).bufferedReader().readText()
            val doc = Jsoup.parse(html)
            doc.select("script,style").remove()
            val title = doc.selectFirst("h1,h2,h3,title")?.text()?.take(60)?.ifBlank { "第 ${i + 1} 节" } ?: "第 ${i + 1} 节"
            // 插图以占位行写入纯文本缓存，富文本 HTML 单独保存供阅读页渲染
            var imgIndex = 0
            doc.select("img").forEach { img ->
                val src = img.attr("src")
                val resolved = normalizeEntry(entryName.substringBeforeLast('/', ""), src)
                val local = images[resolved]
                if (local != null) {
                    imgIndex++
                    img.attr("src", "file://$local")
                } else img.remove()
            }
            val richFile = File(assetDir, "chapter-$i.html")
            richFile.writeText(doc.html())
            richFiles += richFile.absolutePath
            val text = buildString {
                append(title).append('\n')
                val body = doc.body()?.text().orEmpty()
                append(body)
                if (imgIndex > 0) append("\n\n【本书含 $imgIndex 幅插图，可在原版式中查看】")
            }
            chapters += Chapter(id, chapters.size, title, "${entryName}|$i", wordCount = text.length, htmlPath = richFile.absolutePath)
            texts += text
        }
        zip.close()

        val title = Regex("<dc:title[^>]*>([^<]+)", RegexOption.IGNORE_CASE).find(opf)?.groupValues?.get(1)
            ?: Regex("<title[^>]*>([^<]+)", RegexOption.IGNORE_CASE).find(opf)?.groupValues?.get(1)
            ?: file.nameWithoutExtension
        val author = Regex("<dc:creator[^>]*>([^<]+)", RegexOption.IGNORE_CASE).find(opf)?.groupValues?.get(1) ?: ""
        val book = Book(
            id = id, title = title.trim(), author = author.trim(), kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = "EPUB", rich = images.isNotEmpty(),
            wordCount = texts.sumOf { it.length }.toString(),
            addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        if (chapters.isEmpty()) error("EPUB 没有可解析的章节")
        persist(store, book, chapters, texts)
        notes += "EPUB 解析完成：${chapters.size} 章，${images.size} 幅插图"
        return ImportedBook(book, chapters, notes)
    }

    private fun normalizeEntry(base: String, href: String): String {
        val raw = if (base.isBlank()) href else "$base/$href"
        val parts = ArrayDeque<String>()
        raw.split('/').forEach {
            when (it) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(it)
            }
        }
        return parts.joinToString("/")
    }

    private fun attributes(tag: String): Map<String, String> =
        Regex("([\\w:.-]+)\\s*=\\s*\"([^\"]*)\"").findAll(tag).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    // ---------------- PDF ----------------

    private fun fromPdf(store: Store, file: File, id: String, group: String, notes: MutableList<String>): ImportedBook {
        val text = try {
            val doc = org.apache.pdfbox.Loader.loadPDF(file)
            val stripper = org.apache.pdfbox.text.PDFTextStripper().apply { setSortByPosition(true) }
            val out = stripper.getText(doc)
            doc.close()
            out
        } catch (e: Exception) {
            throw IllegalStateException("PDF 解析失败：${e.message ?: "扫描件需先 OCR"}", e)
        }
        if (text.isBlank()) error("PDF 没有可提取文字，可能是扫描件（需先 OCR）")
        val chapters = Library.splitTxt(text, id)
        val book = Book(
            id = id, title = file.nameWithoutExtension, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = "PDF",
            wordCount = text.length.toString(), addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        persist(store, book, chapters, chapters.map { slice(text, it.url, text.length) })
        notes += "PDF 提取完成：${chapters.size} 章 / ${text.length} 字"
        return ImportedBook(book, chapters, notes)
    }

    // ---------------- FB2 ----------------

    private fun fromFb2(store: Store, file: File, id: String, group: String, notes: MutableList<String>): ImportedBook {
        val xml = detectText(file)
        val doc = Jsoup.parse(xml, "", org.jsoup.parser.Parser.xmlParser())
        val title = doc.selectFirst("description > title-info > book-title")?.text()?.ifBlank { file.nameWithoutExtension }
            ?: file.nameWithoutExtension
        val author = doc.selectFirst("description > title-info > author > first-name")?.text().orEmpty()
        val sections = doc.select("body > section")
        val nodes = if (sections.size > 1) sections.toList() else listOfNotNull(doc.selectFirst("body"))
        val chapters = mutableListOf<Chapter>()
        val texts = mutableListOf<String>()
        nodes.forEachIndexed { i, node ->
            val name = node.selectFirst("title")?.text()?.take(60) ?: "第 ${i + 1} 章"
            val body = Jsoup.parse(node.html()).text().replace(Regex("\\s{3,}"), "\n\n").trim()
            chapters += Chapter(id, i, name, "fb2:$i", wordCount = body.length)
            texts += body
        }
        val book = Book(
            id = id, title = title, author = author, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = "FB2",
            wordCount = texts.sumOf { it.length }.toString(),
            addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        persist(store, book, chapters, texts)
        notes += "FB2 解析完成：${chapters.size} 章"
        return ImportedBook(book, chapters, notes)
    }

    // ---------------- MOBI / AZW3 ----------------

    private fun fromMobi(
        store: Store, file: File, id: String, group: String, format: String, notes: MutableList<String>
    ): ImportedBook {
        val raw = extractPalmText(file)
        val text = if (raw.contains("<") && raw.contains(">"))
            Jsoup.parse(raw).text().replace(Regex("\\s{3,}"), "\n\n").trim() else raw
        if (text.isBlank()) error("$format 没有可提取文本（DRM 保护的书无法解析）")
        val chapters = Library.splitTxt(text, id)
        val book = Book(
            id = id, title = file.nameWithoutExtension, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = format,
            wordCount = text.length.toString(), addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        persist(store, book, chapters, chapters.map { slice(text, it.url, text.length) })
        notes += "$format 解析完成：${chapters.size} 章"
        return ImportedBook(book, chapters, notes)
    }

    /** PDB/PalmDOC 记录解包：支持未压缩与 PalmDOC LZ77（AZW3/KF8 常见）。 */
    private fun extractPalmText(file: File): String {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 78) error("文件太短，不是有效的 MOBI/AZW3")
            raf.seek(76)
            val count = raf.readUnsignedShort()
            if (count < 2 || count > 4096) error("PDB 记录数异常：$count")
            val offsets = IntArray(count) { i ->
                raf.seek((78 + i * 8).toLong())
                raf.readInt()
            }
            raf.seek(offsets[0].toLong())
            val first = ByteArray(offsets[1] - offsets[0])
            raf.readFully(first)
            val compression = ((first[0].toInt() and 0xFF) shl 8) or (first[1].toInt() and 0xFF)
            val hasMobi = first.size >= 20 && String(first.copyOfRange(16, 20), Charsets.US_ASCII) == "MOBI"
            val encoding = if (hasMobi && first.size >= 32)
                when (((first[28].toInt() and 0xFF) shl 8) or (first[29].toInt() and 0xFF)) {
                    65001 -> Charsets.UTF_8
                    1252 -> Charset.forName("windows-1252")
                    else -> Charsets.UTF_8
                } else Charsets.UTF_8
            val out = ByteArrayOutputStream()
            for (i in 1 until count) {
                val start = offsets[i]
                val end = if (i + 1 < count) offsets[i + 1] else raf.length().toInt()
                if (end <= start || end - start > 16 * 1024 * 1024) continue
                raf.seek(start.toLong())
                val rec = ByteArray(end - start)
                raf.readFully(rec)
                out.write(if (compression == 2) palmdoc(rec) else rec)
            }
            return String(out.toByteArray(), encoding)
        }
    }

    private fun palmdoc(src: ByteArray): ByteArray {
        val out = ArrayList<Byte>(src.size * 2)
        var i = 0
        while (i < src.size) {
            val b = src[i++].toInt() and 0xFF
            when {
                b == 0 -> out.add(0)
                b in 1..8 -> repeat(b) { if (i < src.size) out.add(src[i++]) }
                b in 9..0x7F -> out.add(b.toByte())
                b in 0x80..0xBF -> {
                    if (i >= src.size) break
                    val code = ((b and 0x3F) shl 8) or (src[i++].toInt() and 0xFF)
                    val distance = (code shr 3) + 1
                    val length = (code and 7) + 3
                    repeat(length) {
                        val pos = out.size - distance
                        out.add(if (pos >= 0) out[pos] else 32)
                    }
                }
                else -> {
                    out.add(' '.code.toByte())
                    out.add((b xor 0x80).toByte())
                }
            }
        }
        return ByteArray(out.size) { out[it] }
    }

    // ---------------- CHM ----------------

    private fun fromChm(
        store: Store, file: File, id: String, group: String, assetDir: File, notes: MutableList<String>
    ): ImportedBook {
        // Windows 自带 hh.exe 可反编译 CHM 为 HTML，最稳妥
        val htmlDir = File(assetDir, "chm")
        val os = System.getProperty("os.name").lowercase()
        if (os.contains("win")) {
            runCatching {
                ProcessBuilder("hh.exe", "-decompile", htmlDir.absolutePath, file.absolutePath)
                    .redirectErrorStream(true).start().waitFor()
            }
        }
        val htmlFiles = htmlDir.walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("html", "htm") }.toList()
        val chapters = mutableListOf<Chapter>()
        val texts = mutableListOf<String>()
        if (htmlFiles.isNotEmpty()) {
            htmlFiles.sortedBy { it.name }.forEachIndexed { i, h ->
                val doc = Jsoup.parse(h.readText())
                doc.select("script,style").remove()
                val title = doc.selectFirst("title,h1,h2")?.text()?.take(60)?.ifBlank { h.nameWithoutExtension }
                    ?: h.nameWithoutExtension
                val body = doc.body()?.text().orEmpty().trim()
                chapters += Chapter(id, i, title, "chm:$i", wordCount = body.length, htmlPath = h.absolutePath)
                texts += body
            }
        } else {
            // 兜底：从二进制里抽取连续可打印文本，至少不丢正文
            val body = String(file.readBytes(), Charsets.ISO_8859_1)
                .replace(Regex("[^\\u0020-\\u007E\\u4E00-\\u9FFF\\n\\r]"), "")
                .replace(Regex("\\s{4,}"), "\n\n").trim()
            if (body.length < 100) error("CHM 反编译失败：本机没有 hh.exe 或文件受保护")
            chapters += Chapter(id, 0, file.nameWithoutExtension, "chm:0", wordCount = body.length)
            texts += body
        }
        val book = Book(
            id = id, title = file.nameWithoutExtension, kind = BookKind.LOCAL,
            localPath = file.absolutePath, groupId = group, format = "CHM",
            wordCount = texts.sumOf { it.length }.toString(),
            addedAt = System.currentTimeMillis(), lastReadAt = System.currentTimeMillis()
        )
        persist(store, book, chapters, texts)
        notes += "CHM 解析完成：${chapters.size} 章"
        return ImportedBook(book, chapters, notes)
    }
}
