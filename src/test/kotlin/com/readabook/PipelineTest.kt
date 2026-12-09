// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.library.Library
import com.readabook.model.BookSource
import com.readabook.model.Settings
import com.readabook.source.SourceService
import com.readabook.store.Store
import com.readabook.sync.Sync
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 端到端：本地起一个假站点，跑通"导入源 → 搜索 → 详情 → 目录 → 正文 → 净化 → 落库"，
 * 再用 TXT 验证分章与缓存，最后验证同步导出/合并。整个链路不依赖外网。
 */
class PipelineTest {

    private lateinit var server: HttpServer
    private var port = 0
    private val dirs = mutableListOf<File>()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        port = server.address.port
        val base = "http://127.0.0.1:$port"

        fun html(ex: com.sun.net.httpserver.HttpExchange, body: String) {
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.createContext("/search") { ex ->
            html(ex, """
                <div class="item"><a href="/book/1">剑来</a><span class="author">烽火戏诸侯</span></div>
                <div class="item"><a href="/book/2">雪中悍刀行</a><span class="author">烽火戏诸侯</span></div>
            """.trimIndent())
        }
        server.createContext("/book/1") { ex ->
            html(ex, """
                <h1>剑来</h1><span id="author">烽火戏诸侯</span>
                <a id="toc" href="/toc/1">目录</a>
                <div id="intro">一个少年提剑走江湖。</div>
            """.trimIndent())
        }
        server.createContext("/toc/1") { ex ->
            html(ex, """
                <div id="list">
                  <span class="vol">第一卷 初入江湖</span>
                  <a href="/c/1">第一章 惊蛰</a>
                  <a href="/c/2">第二章 老槐</a>
                </div>
            """.trimIndent())
        }
        server.createContext("/c/1") { ex ->
            html(ex, """
                <div id="content"><p>第一章正文开始。</p><p>广告：本章未完，请点击下一页继续阅读</p>
                <p>正文继续，讲一个少年。</p></div>
            """.trimIndent())
        }
        server.createContext("/c/2") { ex ->
            html(ex, """<div id="content"><p>第二章正文，风起。</p></div>""")
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        dirs.forEach { it.deleteRecursively() }
    }

    private fun newStore(): Store {
        val d = File(System.getProperty("java.io.tmpdir"), "rab-e2e-${System.nanoTime()}")
        dirs += d
        return Store(d)
    }

    private fun source() = BookSource(
        url = "http://127.0.0.1:$port",
        name = "测试源",
        searchUrl = "/search?key={{key}}",
        group = "测试",
        ruleSearch = com.readabook.model.RuleSearch(
            bookList = "div.item", name = "a@text", author = "span.author@text", bookUrl = "a@href"
        ),
        ruleBookInfo = com.readabook.model.RuleBookInfo(
            name = "h1@text", author = "#author@text", intro = "#intro@text", tocUrl = "#toc@href"
        ),
        ruleToc = com.readabook.model.RuleToc(
            chapterList = "#list a", chapterName = "text", chapterUrl = "href",
            isVolume = "@js:result == '第一卷 初入江湖' ? 'true' : 'false'"
        ),
        ruleContent = com.readabook.model.RuleContent(
            content = "#content@text", replaceRegex = "本章未完.*?阅读##"
        )
    )

    @Test
    fun `search detail chapters content end to end`() = runBlocking {
        val s = source()
        assertEquals(true, SourceService.validateStatic(s).ok)

        val results = SourceService.search(s, "剑来")
        assertEquals(2, results.size)
        assertEquals("剑来", results[0].name)

        val book = SourceService.detail(s, results[0].bookUrl)
        assertEquals("剑来", book.title)
        assertEquals("烽火戏诸侯", book.author)

        val chapters = SourceService.chapters(s, book)
        assertEquals(2, chapters.size)
        assertEquals("第一章 惊蛰", chapters[0].title)

        val text = SourceService.content(s, chapters[0])
        assertTrue(text.contains("第一章正文开始"), text)
        assertTrue(!text.contains("本章未完"), text)

        val check = SourceService.check(s)
        assertTrue(check.ok, check.detail)

        val log = SourceService.debug(s)
        assertTrue(log.any { it.contains("书目节点：2") }, log.joinToString("\n"))
    }

    @Test
    fun `txt import splits chapters and caches`() = runBlocking {
        val store = newStore()
        val txt = File(System.getProperty("java.io.tmpdir"), "rab-${System.nanoTime()}.txt")
        txt.writeText(
            """
            第一章 起点
            正文一。
            第二章 转折
            正文二。
            第三章 收束
            正文三。
            """.trimIndent()
        )
        dirs += txt
        val book = Library.importTxt(store, txt)
        val chapters = store.chapters(book.id)
        assertEquals(3, chapters.size)
        assertEquals("第一章 起点", chapters[0].title)
        val text = Library.chapterText(store, null, book, 1)
        assertTrue(text.contains("正文二"), text)
        // 第二次读命中缓存
        assertTrue(store.cache(book.id, 1) != null)
    }

    @Test
    fun `sync export and merge into another store`() {
        val a = newStore()
        val b = newStore()
        val book = com.readabook.model.Book(id = "b1", title = "书", lastReadAt = 100)
        a.saveBook(book)
        a.saveProgress(com.readabook.model.Progress(bookId = "b1", chapterIndex = 3, updatedAt = 100, percent = 0.3f))
        a.addReading(2000, 60_000)
        val payload = Sync.export(a, "dev-a")
        val applied = Sync.merge(b, payload)
        assertTrue(applied >= 2, "applied=$applied")
        assertEquals(3, b.progress("b1")?.chapterIndex)
    }
}
