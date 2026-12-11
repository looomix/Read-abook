// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.extras.Extras
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.SearchResult
import com.readabook.store.Store
import com.readabook.sync.Sync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 本轮逻辑审查的回归用例：覆盖增强工具纯逻辑与同步冲突落库。 */
class RegressionTest {

    private fun tempStore(): Store = Store(Files.createTempDirectory("rab-regression").toFile())

    private fun hit(name: String, url: String, cover: String = "") = SearchResult(
        sourceId = "s1", sourceName = "源", name = name, author = "作者",
        cover = cover, intro = "简介".repeat(12), bookUrl = url,
        lastChapter = "第100章", kind = ""
    )

    @Test
    fun `auto theme wraps across midnight`() {
        assertTrue(Extras.shouldNight(23))
        assertTrue(Extras.shouldNight(2))
        assertTrue(!Extras.shouldNight(12))
    }

    @Test
    fun `rank results deduplicates and prefers richer metadata`() {
        val ranked = Extras.rankResults(
            listOf(hit("书名", "u1"), hit("书名", "u2", cover = "https://img"))
        )
        assertEquals(1, ranked.size)
        assertTrue(ranked.first().cover.isNotBlank())
    }

    @Test
    fun `opds parser accepts minimal direct-link feed`() {
        val xml = """<feed><entry><title>样书</title><author><name>作者</name></author>
            <link href="https://example.com/a.epub"/></entry></feed>"""
        val entries = Extras.parseOpds(xml)
        assertEquals(1, entries.size)
        assertEquals("样书", entries.first().title)
        assertEquals("https://example.com/a.epub", entries.first().link)
    }

    @Test
    fun `css injection works without head element`() {
        val html = "<html><body>正文</body></html>"
        assertTrue(Extras.injectCss(html, "body{color:red}").startsWith("<style"))
    }

    @Test
    fun `merge records conflicts instead of only counting them`() {
        val local = tempStore()
        val remote = tempStore()
        try {
            val book = Book(id = "conflict-1", title = "冲突书", kind = BookKind.ONLINE,
                lastReadAt = 2_000L)
            local.saveBook(book)
            val bundle = com.readabook.sync.SyncBundle(
                deviceId = "remote", at = 1L,
                books = listOf(book.copy(lastReadAt = 1_000L))
            )
            val raw = com.readabook.model.AppJson.encodeToString(
                com.readabook.sync.SyncBundle.serializer(), bundle
            )
            val result = Sync.mergeDetailed(local, raw)
            assertEquals(0, result.applied)
            assertEquals(1, result.conflicts)
            assertEquals(1, local.conflicts().size)
        } finally {
            local.close()
            remote.close()
        }
    }
}
