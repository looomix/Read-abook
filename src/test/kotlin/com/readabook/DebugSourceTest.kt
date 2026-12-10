// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.net.Net
import com.readabook.rule.Rules
import com.readabook.source.SourceService
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 单源排障：RAB_DEBUG_SOURCE=<json> RAB_DEBUG_NAME=<书源名>，打印每一步中间结果。 */
class DebugSourceTest {

    private fun files(): List<File> = System.getenv("RAB_LIVE_SOURCES").orEmpty()
        .split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }.map(::File).filter { it.exists() }

    @Test
    fun `debug one source`() = runBlocking {
        val name = System.getenv("RAB_DEBUG_NAME").orEmpty()
        val files = files()
        assumeTrue("未设置调试参数", name.isNotBlank() && files.isNotEmpty())
        val all = files.flatMap { SourceService.parseSources(it.readText()) }
        val s = all.firstOrNull { it.name.contains(name) }
        assumeTrue("未找到书源 $name", s != null)
        val src = s!!

        println("== 书源 ${src.name} / ${src.origin}")
        println("searchUrl=${src.searchUrl}")
        println("bookList=${src.ruleSearch?.bookList}")
        println("name=${src.ruleSearch?.name} bookUrl=${src.ruleSearch?.bookUrl}")
        val keyword = System.getenv("RAB_LIVE_KEYWORD") ?: "剑来"

        val hits = SourceService.search(src, keyword)
        println("search hits=${hits.size}")
        hits.take(3).forEach { println("  - ${it.name} | ${it.author} | ${it.bookUrl}") }
        val first = hits.firstOrNull() ?: return@runBlocking
        val book = SourceService.detail(src, first.bookUrl)
        println("detail=${book?.title} tocUrl=${book?.tocUrl}")
        val chapters = SourceService.chapters(src, book!!)
        println("chapters=${chapters.size}")
        chapters.take(3).forEach { println("  # ${it.index} ${it.title} ${it.url}") }
        chapters.firstOrNull()?.let {
            val text = SourceService.content(src, it)
            println("content len=${text.length} preview=${text.take(120)}")
        }

        // 直接把搜索页抓下来，看规则到底取了什么
        val vars = mutableMapOf("key" to keyword, "page" to "1", "searchKey" to keyword)
        val u = src.searchUrl!!.replace("{{key}}", java.net.URLEncoder.encode(keyword, "UTF-8")).replace("{{page}}", "1")
        val abs = if (u.startsWith("http")) u else Net.absolute(src.origin, u)
        println("direct url=$abs")
        val resp = Net.get(abs, Net.parseHeader(src.header))
        println("direct ok=${resp.ok} code=${resp.code} body=${resp.body.length}")
        if (resp.ok) {
            val ctx = Rules.Ctx(html = resp.body, url = resp.url, vars = vars)
            val nodes = Rules.list(src.ruleSearch?.bookList, ctx)
            println("raw nodes=${nodes.size}")
            nodes.take(3).forEach { println("  node=${Rules.textOf(it).take(60)}") }
        }
    }
}
