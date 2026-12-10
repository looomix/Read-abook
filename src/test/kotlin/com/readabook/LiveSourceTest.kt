// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.model.BookSource
import com.readabook.source.SourceService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 真实书源联调（手动触发，默认跳过，不参与常规 CI）。
 *
 * 用法：把网上下载的 Legado 书源 JSON 放在任意目录，然后
 *   set RAB_LIVE_SOURCES=D:\sources\a.json;D:\sources\b.json
 *   set RAB_LIVE_KEYWORD=剑来
 *   ./gradlew test --tests "*LiveSourceTest*"
 * 报告写到 build/live-report.txt。
 */
class LiveSourceTest {

    private val keyword = System.getenv("RAB_LIVE_KEYWORD")?.takeIf { it.isNotBlank() } ?: "剑来"

    private fun sourceFiles(): List<File> =
        System.getenv("RAB_LIVE_SOURCES").orEmpty()
            .split(';', ',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map(::File)
            .filter { it.exists() && it.length() > 0 }

    @Test
    fun `run public sources end to end`() = runBlocking {
        val files = sourceFiles()
        assumeTrue("未设置 RAB_LIVE_SOURCES，跳过真实书源联调", files.isNotEmpty())

        val parsed = files.flatMap { f ->
            val text = runCatching { f.readText() }.getOrDefault("")
            val list = SourceService.parseSources(text)
            println("[parse] ${f.name}: ${list.size} 个书源，${text.length} 字符")
            list
        }
        assumeTrue("书源 JSON 解析为空", parsed.isNotEmpty())

        val withSearch = parsed.filter { it.enabled && !it.searchUrl.isNullOrBlank() }
        val valid = withSearch.filter { SourceService.validateStatic(it).ok }
        val invalid = withSearch.size - valid.size

        // 默认把静态校验通过的源全跑一遍，可用 RAB_LIVE_LIMIT 限制数量
        val limit = System.getenv("RAB_LIVE_LIMIT")?.toIntOrNull() ?: 40
        val sample = valid.distinctBy { it.origin }.take(limit)

        val report = StringBuilder()
        report.appendLine("书源文件：${files.joinToString { it.name }}")
        report.appendLine("总数 ${parsed.size}，可搜索 ${withSearch.size}，静态校验通过 ${valid.size}，未通过 $invalid")
        report.appendLine("抽样 ${sample.size} 个，关键词「$keyword」")
        report.appendLine("")

        var fullOk = 0
        var searchOk = 0
        var tocOk = 0
        var contentOk = 0
        var slowest = 0L

        for ((i, s) in sample.withIndex()) {
            val t0 = System.currentTimeMillis()
            var line = "%2d. %-24s".format(i + 1, s.name.take(24))
            val result = withTimeoutOrNull(45_000) {
                val hits = SourceService.search(s, keyword)
                val book = hits.firstOrNull()?.let { runCatching { SourceService.detail(s, it.bookUrl) }.getOrNull() }
                val chapters = book?.let { runCatching { SourceService.chapters(s, it) }.getOrNull() }.orEmpty()
                val text = chapters.firstOrNull()?.let { runCatching { SourceService.content(s, it) }.getOrNull() }.orEmpty()
                Quad(hits.size, book?.title.orEmpty(), chapters.size, text.length)
            }
            val cost = System.currentTimeMillis() - t0
            slowest = maxOf(slowest, cost)
            if (result == null) {
                line += " TIMEOUT(>45s) ${cost}ms"
            } else {
                line += " 搜索=${result.hits} 书名=${result.title.take(16)} 目录=${result.toc} 正文=${result.content}字 ${cost}ms"
                if (result.hits > 0) searchOk++
                if (result.toc >= 5) tocOk++
                if (result.content >= 200) contentOk++
                if (result.hits > 0 && result.toc >= 5 && result.content >= 200) fullOk++
            }
            report.appendLine(line)
        }

        report.appendLine("")
        report.appendLine("搜索命中 $searchOk/${sample.size}，目录≥5章 $tocOk，正文≥200字 $contentOk，全链路通过 $fullOk，最慢 ${slowest}ms")

        val out = File("build/live-report.txt").apply { parentFile.mkdirs() }
        out.writeText(report.toString())
        println(report)

        // 至少有一个源跑通完整链路，否则说明导入/规则引擎/网络确有阻断，需要人工看报告
        assertTrue("没有任何书源跑通完整链路，详见 ${out.absolutePath}", fullOk > 0)
    }

    private data class Quad(val hits: Int, val title: String, val toc: Int, val content: Int)

    private fun assertTrue(msg: String, ok: Boolean) = kotlin.test.assertTrue(ok, msg)
}
