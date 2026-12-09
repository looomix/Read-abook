// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.ai.Ai
import com.readabook.format.Importer
import com.readabook.model.AppJson
import com.readabook.model.CharacterCard
import com.readabook.model.Settings
import com.readabook.notes.Notebook
import com.readabook.security.Secrets
import com.readabook.studio.LocalEmbed
import com.readabook.studio.Studio
import com.readabook.store.Store
import com.readabook.sync.Offline
import com.readabook.sync.Opds
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoadmapTest {

    private fun tempDir(name: String): File =
        File(System.getProperty("java.io.tmpdir"), "read-abook-test-$name-${System.nanoTime()}").apply { mkdirs() }

    @Test
    fun `multi format importer handles txt and markdown`() {
        val dir = tempDir("import")
        val store = Store(dir)
        val txt = File(dir, "a.txt").apply { writeText("第一章 开始\n正文内容。\n第二章 后来\n更多内容。") }
        val md = File(dir, "b.md").apply { writeText("# 序章\n你好\n# 第一章\n世界") }
        val a = Importer.import(store, txt)
        val b = Importer.import(store, md)
        assertEquals("TXT", a.book.format)
        assertEquals(2, a.chapters.size)
        assertEquals("MD", b.book.format)
        assertEquals(2, b.chapters.size)
        assertTrue(store.cache(a.book.id, 0).orEmpty().contains("开始"))
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `unsupported extension is rejected`() {
        val dir = tempDir("bad")
        val store = Store(dir)
        val file = File(dir, "x.exe").apply { writeText("bad") }
        val ok = runCatching { Importer.import(store, file) }.isFailure
        assertTrue(ok)
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `local embedding is deterministic and normalized`() {
        val a = LocalEmbed.embed("林冲雪夜上梁山")
        val b = LocalEmbed.embed("林冲雪夜上梁山")
        val c = LocalEmbed.embed("天气很好")
        assertEquals(LocalEmbed.DIM, a.size)
        assertTrue(a.indices.all { a[it] == b[it] })
        assertTrue(Ai.cosine(a, a) > 0.99)
        assertTrue(Ai.cosine(a, c) < Ai.cosine(a, b))
    }

    @Test
    fun `citation verification rejects invented quotes`() {
        val texts = mapOf(0 to "他推开房门，看见桌上放着一封信。信上没有署名。")
        val refs = listOf(
            Ai.Ref(0, "他推开房门，看见桌上放着一封信"),
            Ai.Ref(0, "他其实早就知道凶手是谁")
        )
        val verified = Studio.verifyRefs(refs, texts)
        assertTrue(verified[0].verified)
        assertFalse(verified[1].verified)
    }

    @Test
    fun `knowledge graph derives co occurrence edges`() {
        val cards = listOf(
            CharacterCard("1", "b", "甲", chapterIndex = 0),
            CharacterCard("2", "b", "乙", chapterIndex = 0)
        )
        val graph = Studio.buildGraph(cards, mapOf(0 to "甲和乙在桥上见面。", 1 to "甲独自离开。"))
        assertEquals(2, graph.nodes.size)
        assertTrue(graph.edges.any { it.weight == 1 })
    }

    @Test
    fun `text tools clean replace and convert`() {
        val raw = " 第一章  \n\n\nwww.spam.test 广告\n旧词出现\n第二段  "
        val out = Studio.cleanText(raw, "旧词 => 新词")
        assertFalse(out.contains("spam"))
        assertTrue(out.contains("新词"))
        assertTrue(Studio.toTraditional("读书").contains("讀"))
    }

    @Test
    fun `highlight spans map to original offsets`() {
        val dir = tempDir("notes")
        val store = Store(dir)
        val book = Importer.import(store, File(dir, "n.txt").apply { writeText("第一章\n甲乙丙丁") }).book
        val note = Notebook.highlight(book.id, 0, "第一章", "乙丙", "甲乙丙丁", "#C8A24A")
        val spans = Notebook.spans("甲乙丙丁", listOf(note))
        assertEquals(1 until 3, spans.first().first)
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `secrets encrypt settings without changing plaintext API`() {
        val dir = tempDir("secret")
        val store = Store(dir)
        val original = Settings(webdavPass = "s3cret!", aiApiKey = "sk-test-123456", syncEncryptPass = "backup-pass")
        val protected = Secrets.protect(dir, original)
        val raw = AppJson.encodeToString(Settings.serializer(), protected)
        assertFalse(raw.contains("s3cret!"))
        assertFalse(raw.contains("sk-test-123456"))
        val revealed = Secrets.reveal(dir, protected)
        assertEquals("s3cret!", revealed.webdavPass)
        assertEquals("sk-test-123456", revealed.aiApiKey)
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `offline package round trip creates a separate book`() {
        val dir = tempDir("offline")
        val store = Store(dir)
        val book = Importer.import(store, File(dir, "o.txt").apply { writeText("第一章 起点\n正文") }).book
        val zip = File(dir, "out.zip")
        assertTrue(Offline.exportBook(store, book, zip).ok)
        val result = Offline.importBook(store, zip)
        assertTrue(result.ok)
        assertTrue(result.book!!.id != book.id)
        assertEquals(2, store.allBooks().size)
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `opds feed exposes shelf`() {
        val dir = tempDir("opds")
        val store = Store(dir)
        store.saveBook(com.readabook.model.Book(id = "x", title = "示例书", lastReadAt = 1L))
        val feed = Opds.feed(store, "127.0.0.1", 8765)
        assertTrue(feed.contains("示例书"))
        assertTrue(feed.contains("application/atom+xml"))
        store.close()
        dir.deleteRecursively()
    }

    @Test
    fun `reading streak and heatmap are stable`() {
        val today = java.time.LocalDate.now().toString()
        val yesterday = java.time.LocalDate.now().minusDays(1).toString()
        val stats = listOf(
            Triple(yesterday, 100, 1000L),
            Triple(today, 200, 2000L)
        )
        assertEquals(2, Notebook.streak(stats))
        assertEquals(28, Notebook.heatmap(stats, 28).size)
        assertEquals(4, Notebook.heatmap(stats, 28).last().level)
    }

    @Test
    fun `builtin skills are seeded`() {
        assertTrue(Studio.builtinSkills().size >= 4)
        assertTrue(Studio.applySkill("约束", "").contains("约束"))
        assertTrue(Studio.applySkill("约束", "技能").contains("边界"))
    }
}
