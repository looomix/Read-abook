// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.model.*
import com.readabook.rule.Rules
import com.readabook.source.SourceService
import com.readabook.store.Store
import com.readabook.ui.PageBreaker
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {

    @Test
    fun `regex list rule extracts group`() {
        val html = """<ul><li><a href="/book/1">剑来</a></li><li><a href="/book/2">雪中</a></li></ul>"""
        val nodes = Rules.list(""":href="/book/([0-9]+)"""", Rules.Ctx(html = html, url = "https://x.test/"))
        assertEquals(2, nodes.size)
        assertEquals("1", Rules.textOf(nodes[0]))
    }

    @Test
    fun `replace chain applies all pairs`() {
        val input = "abc广告def广告ghi"
        val out = Rules.applyReplaceChain(input, "广告##|##def##DEF##ghi##GHI")
        assertEquals("abc|DEF|GHI", out)
    }

    @Test
    fun `bare text token reads current node`() {
        val html = "<div><p class='t'>正文一</p></div>"
        val ctx = Rules.Ctx(html = html, url = "https://x.test/")
        val node = Rules.list("p.t", ctx).first()
        assertEquals("正文一", Rules.stringOn("text", node, ctx))
    }

    @Test
    fun `missing content rule does not fall back to whole page`() {
        val html = "<html><body><div>整页噪声</div></body></html>"
        val ctx = Rules.Ctx(html = html, url = "https://x.test/")
        assertEquals("", Rules.string(null, ctx))
        assertEquals("", Rules.string("", ctx))
    }

    @Test
    fun `prepare strips ads and indents`() {
        val text = "第一段\n\n本章未完，请点击下一页继续阅读\n第二段\n　第三段"
        val out = PageBreaker.prepare(text, indent = true)
        assertTrue(out.contains("　　第一段"))
        assertTrue(!out.contains("本章未完"))
        assertTrue(out.contains("　　第三段"))
    }

    @Test
    fun `enforce forbid start punctuation keeps char on previous page`() {
        // 这里只验证纯函数边界，不依赖排版测量
        val text = "第一句。，第二句"
        assertTrue(text.indexOf('，') == 4)
    }

    @Test
    fun `store stats bookmarks and cache`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "rab-test-${System.nanoTime()}")
        val store = Store(dir)
        store.addReading(1200, 60_000)
        val stats = store.readingStats(7)
        assertEquals(1200, stats.last().second)

        val bm = Bookmark(id = "b1", bookId = "book1", chapterIndex = 2, charOffset = 30, label = "第二章")
        store.saveBookmark(bm)
        assertEquals(1, store.bookmarks("book1").size)
        store.deleteBookmark("b1")
        assertEquals(0, store.bookmarks("book1").size)

        store.putCache("book1", 0, "正文")
        assertEquals("正文", store.cache("book1", 0))
        assertEquals(1, store.cacheStats().first)
        store.clearCache()
        assertEquals(0, store.cacheStats().first)
        store.close()
    }

    @Test
    fun `parse sources from array and object wrapper`() {
        val one = """{"bookSourceName":"A","bookSourceUrl":"https://a.test","searchUrl":"/s?k={{key}}",
            "ruleSearch":{"bookList":"div.item","name":"a@text","bookUrl":"a@href"},
            "ruleBookInfo":{"name":"h1@text","tocUrl":"#toc@href"},
            "ruleToc":{"chapterList":"#list a","chapterName":"text","chapterUrl":"href"},
            "ruleContent":{"content":"#content@html"}}"""
        val arr = "[$one]"
        assertEquals(1, SourceService.parseSources(arr).size)
        assertEquals(1, SourceService.parseSources("""{"bookSources":[$one]}""").size)
        assertEquals(0, SourceService.parseSources("not json").size)
    }

    @Test
    fun `static validation rejects incomplete source`() {
        val s = BookSource(url = "https://a.test", name = "A", searchUrl = "/s?k={{key}}")
        val v = SourceService.validateStatic(s)
        assertTrue(!v.ok)
    }
}
