// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.rule.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 规则引擎的离线回归：不依赖网络，固定样本 + 典型 Legado 写法。
 * 真实书源好不好用取决于站点，但"规则能不能按 Legado 语义解析"必须稳定可测。
 */
class RuleEngineTest {

    private fun ctx(html: String? = null, json: String? = null, url: String = "https://demo.test") =
        Rules.Ctx(html = html, json = json, url = url, vars = mutableMapOf("key" to "剑来"))

    @Test
    fun `JSONPath 列表与字段取值`() {
        val body = """
            {"search":[{"book_name":"剑来","book_list_url":"/book/1","author":"烽火"},
                       {"book_name":"雪中悍刀行","book_list_url":"/book/2","author":"烽火"}]}
        """.trimIndent()
        val c = ctx(json = body)
        val nodes = Rules.list("$..search[*]", c)
        assertEquals(2, nodes.size)
        assertEquals("剑来", Rules.stringOn("$.book_name", nodes[0], c))
        assertEquals("剑来", Rules.stringOn("$.book_name", nodes[0], c))
        assertEquals("雪中悍刀行", Rules.stringOn("$.book_name", nodes[1], c))
        assertEquals("/book/2", Rules.stringOn("$.book_list_url", nodes[1], c))
    }

    @Test
    fun `嵌套 CSS 与属性取值`() {
        val html = """
            <div class="toplist"><ul>
              <li><a href="/b/1" onclick="go('1')">剑来</a><span class="author">烽火</span></li>
              <li><a href="/b/2">雪中</a><span class="author">烽火</span></li>
            </ul></div>
        """.trimIndent()
        val c = ctx(html = html)
        val items = Rules.list("class.toplist@ul@li", c)
        assertEquals(2, items.size)
        assertEquals("剑来", Rules.stringOn("a@text", items[0], c))
        // href 会按页面地址补全成绝对地址，直接给书源用
        assertEquals("https://demo.test/b/1", Rules.stringOn("a@href", items[0], c))
        assertEquals("烽火", Rules.stringOn("class.author@text", items[0], c))
        // onclick 这类非标准属性名也要能取到
        assertEquals("go('1')", Rules.stringOn("a@onclick", items[0], c))
    }

    @Test
    fun `属性优先的列表规则以当前节点开头`() {
        val html = """
            <div class="v-list-item" onclick="open('42', '', '')">
              <div class="v-title">剑来</div>
            </div>
        """.trimIndent()
        val c = ctx(html = html)
        val items = Rules.list("class.v-list-item", c)
        assertEquals(1, items.size)
        // 规则直接从当前项属性起步，而不是在整页上找选择器
        assertEquals("open('42', '', '')", Rules.stringOn("@onclick", items[0], c))
        assertEquals("42", Rules.stringOn("@onclick@js:result.match(/\\('(.*?)', '', ''\\)/)[1]", items[0], c))
        assertEquals("剑来", Rules.stringOn("class.v-title@text", items[0], c))
    }

    @Test
    fun `js 分支与字符串方法可用`() {
        val html = "<div class=\"box\" data-id=\"a-9\">内容</div>"
        val c = ctx(html = html)
        val items = Rules.list("class.box", c)
        // result 必须以真正的 JS 字符串注入，match 才能调用
        assertEquals("9", Rules.stringOn("@data-id@js:result.match(/a-(\\d+)/)[1]", items[0], c))
        assertEquals("内容", Rules.stringOn("text", items[0], c))
    }

    @Test
    fun `双竖线备选分支`() {
        val html = """<div class="row"><em class="x">甲</em></div>"""
        val c = ctx(html = html)
        assertEquals("甲", Rules.string("class.none@text||class.x@text", c))
    }

    @Test
    fun `感叹号排除首项`() {
        val html = """
            <table class="grid"><tr><td>书名</td></tr>
            <tr><td>剑来</td></tr><tr><td>雪中</td></tr></table>
        """.trimIndent()
        val c = ctx(html = html)
        val rows = Rules.list("class.grid@tag.tr!0", c)
        assertEquals(2, rows.size)
        assertEquals("剑来", Rules.stringOn("tag.td@text", rows[0], c))
        assertEquals("雪中", Rules.stringOn("tag.td@text", rows[1], c))
    }

    @Test
    fun `标签式规则与模板函数`() {
        val html = """<div class="p"><p>第一段</p><p>第二段</p></div>"""
        val c = ctx(html = html)
        val text = Rules.string("<css>class.p@text</css>", c)
        assertTrue(text.contains("第一段"))
        val encoded = Rules.string("{{java.encodeURI(key)}}", c)
        assertEquals("%E5%89%91%E6%9D%A5", encoded)
    }

    @Test
    fun `死循环 js 不会拖死线程`() {
        val c = ctx(html = "<div>x</div>")
        val start = System.currentTimeMillis()
        val r = Rules.string("@js:while(true){}", c)
        val cost = System.currentTimeMillis() - start
        // 指令上限命中后规则判失败返回空串，但必须很快返回
        assertEquals("", r)
        assertTrue("占用 ${cost}ms", cost < 10_000)
    }
}
