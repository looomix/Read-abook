// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import com.readabook.engine.Engine
import com.readabook.model.BookSource
import com.readabook.model.RuleBookInfo
import com.readabook.model.RuleContent
import com.readabook.model.RuleSearch
import com.readabook.model.RuleToc
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 端到端打真 HTTP：验证 Android 侧 Net + Rules + Engine 在 JVM 上同样跑得通。 */
class EngineTest {

    private val server = MockWebServer()
    private lateinit var base: String

    private val searchHtml = """
        <div class="item"><a href="/book/1" class="name">剑来</a><span class="author">烽火</span></div>
        <div class="item"><a href="/book/2" class="name">雪中</a><span class="author">烽火</span></div>
    """.trimIndent()

    private val detailHtml = """
        <h1 class="name">剑来</h1><span class="author">烽火</span>
        <p class="intro">少年负剑</p><a class="toc" href="/toc/1">目录</a>
    """.trimIndent()

    private val tocHtml = """
        <div class="toc"><a href="/ch/1">第1章 少年</a></div>
        <div class="toc"><a href="/ch/2">第2章 出门</a></div>
    """.trimIndent()

    private val contentHtml = """
        <div id="content">第一段。第二段。<br>第三段。</div>
    """.trimIndent()

    private fun html(body: String): MockResponse =
        MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(body)

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/search") -> html(searchHtml)
                    path.startsWith("/book/") -> html(detailHtml)
                    path.startsWith("/toc/") -> html(tocHtml)
                    path.startsWith("/ch/") -> html(contentHtml)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        base = server.url("/").toString().trimEnd('/')
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun source() = BookSource(
        url = base,
        name = "假站点",
        searchUrl = "$base/search?key={{key}}",
        ruleSearch = RuleSearch(bookList = "div.item", name = "a.name", author = "span.author", bookUrl = "a"),
        ruleBookInfo = RuleBookInfo(name = "h1.name", author = "span.author", intro = "p.intro", tocUrl = "a.toc@href"),
        ruleToc = RuleToc(chapterList = "div.toc", chapterName = "a", chapterUrl = "a@href"),
        ruleContent = RuleContent(content = "div#content"),
        localId = "src-1"
    )

    @Test
    fun `search returns parsed items`() = runBlocking {
        val hits = Engine.search(source(), "剑来")
        assertEquals(2, hits.size)
        assertEquals("剑来", hits[0].name)
        assertEquals("烽火", hits[0].author)
        assertTrue(hits[0].bookUrl.startsWith(base))
    }

    @Test
    fun `detail toc and content chain works`() = runBlocking {
        val src = source()
        val book = Engine.detail(src, "$base/book/1")
        assertTrue("详情必须抓到书名", book != null && book.title == "剑来")
        val chapters = Engine.chapters(src, book!!)
        assertEquals(2, chapters.size)
        assertEquals("第1章 少年", chapters[0].title)
        val text = Engine.content(src, chapters[0])
        assertTrue("正文不该为空", text.contains("第一段"))
        assertTrue("正文应已转成纯文本", !text.contains("<div"))
    }

    @Test
    fun `source parsing accepts array object and wrapper`() {
        val a = Engine.parseSources("""[{"bookSourceUrl":"http://a","bookSourceName":"A"}]""")
        assertEquals(1, a.size)
        assertEquals("A", a[0].name)
        assertTrue(a[0].localId.isNotBlank())

        val b = Engine.parseSources("""{"bookSourceUrl":"http://b","bookSourceName":"B"}""")
        assertEquals(1, b.size)

        val c = Engine.parseSources("""{"sources":[{"bookSourceUrl":"http://c","bookSourceName":"C"}]}""")
        assertEquals(1, c.size)
        assertEquals("C", c[0].name)
    }
}
