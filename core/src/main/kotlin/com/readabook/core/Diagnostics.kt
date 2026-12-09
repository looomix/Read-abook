// SPDX-License-Identifier: Apache-2.0
package com.readabook.core

import com.readabook.model.Settings
import com.readabook.store.Store
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 极简日志 + 崩溃兜底。
 * 崩溃写到 crash.log，启动时可读出来提示用户导出诊断包；日志只在本地，不上传。
 */
object AppLog {
    private const val MAX_LINES = 400
    private val ring = CopyOnWriteArrayList<String>()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    val dir: File get() = File(System.getProperty("user.home"), ".readabook")

    fun info(msg: String) = add("I", msg)

    fun warn(msg: String) = add("W", msg)

    fun error(msg: String, t: Throwable? = null) {
        add("E", msg + (t?.let { " :: ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
    }

    private fun add(level: String, msg: String) {
        val line = "${fmt.format(Date())} [$level] $msg"
        ring += line
        while (ring.size > MAX_LINES) ring.removeAt(0)
        runCatching {
            val f = File(dir, "app.log")
            if (f.exists() && f.length() > 512 * 1024) f.delete()
            f.appendText(line + "\n")
        }
    }

    fun lines(): List<String> = ring.toList()

    fun lastCrash(): String? {
        val f = File(dir, "crash.log")
        if (!f.exists() || f.length() == 0L) return null
        return runCatching { f.readText().takeLast(4000) }.getOrNull()
    }

    fun clearCrash() {
        runCatching { File(dir, "crash.log").delete() }
    }

    /** 安装全局异常处理器：记录、写盘，尽量不让界面静默消失。 */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val text = buildString {
                    appendLine("time: ${Date()}")
                    appendLine("thread: ${t.name}")
                    appendLine(e.stackTraceToString())
                }
                File(dir, "crash.log").writeText(text)
            }
            error("未捕获异常：${e.message}", e)
            previous?.uncaughtException(t, e)
        }
    }
}

/** 自检与诊断包：把"能不能跑"这件事做成可自助判断的入口。 */
object Diagnostics {

    data class Check(val name: String, val ok: Boolean, val detail: String)

    fun selfCheck(store: Store, settings: Settings): List<Check> {
        val out = mutableListOf<Check>()
        val dir = store.dir
        out += Check("数据目录", dir.exists() && dir.canWrite(), dir.absolutePath)
        val db = File(dir, "readabook.db")
        out += Check("数据库", db.exists() && db.length() > 0, "${db.length() / 1024} KB")
        val (cacheRows, cacheBytes) = store.cacheStats()
        out += Check("正文缓存", true, "$cacheRows 章 / ${cacheBytes / 1024} KB")
        out += Check("书源", true, "${store.allSources().size} 个（启用 ${store.allSources().count { it.enabled }}）")
        out += Check("书架", true, "${store.allBooks().size} 本")
        val disk = dir.usableSpace / (1024 * 1024)
        out += Check("剩余磁盘", disk > 200, "$disk MB")
        out += Check("记忆占用", true, "${Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / (1024 * 1024) }} MB")
        out += Check("Java 运行时", true, System.getProperty("java.version") ?: "unknown")
        out += Check("上次崩溃", AppLog.lastCrash() == null, if (AppLog.lastCrash() == null) "无" else "有，可导出诊断包")
        out += Check("AI 接口", settings.aiBaseUrl.isNotBlank() && settings.aiApiKey.isNotBlank(), if (settings.aiBaseUrl.isBlank()) "未配置（不影响阅读）" else settings.aiBaseUrl)
        return out
    }

    /** 打包日志 + 自检结果（不含书源内容、不含 API Key），用于反馈问题。 */
    fun exportBundle(store: Store, settings: Settings): File {
        val out = File(System.getProperty("user.home"), "readabook-diagnostics-${System.currentTimeMillis()}.zip")
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("selfcheck.txt", selfCheck(store, settings).joinToString("\n") {
                (if (it.ok) "OK   " else "FAIL ") + it.name + " | " + it.detail
            })
            put("app.log", AppLog.lines().joinToString("\n"))
            AppLog.lastCrash()?.let { put("crash.log", it) }
            put(
                "settings.txt",
                listOf(
                    "fontSize" to settings.fontSize.toString(),
                    "lineHeight" to settings.lineHeight.toString(),
                    "theme" to settings.theme,
                    "pageMode" to settings.pageMode,
                    "columns" to settings.columns.toString(),
                    "ttsEngine" to settings.ttsEngine,
                    "aiConfigured" to (settings.aiBaseUrl.isNotBlank() && settings.aiApiKey.isNotBlank()).toString(),
                    "webdavConfigured" to settings.webdavUrl.isNotBlank().toString()
                ).joinToString("\n") { (k, v) -> "$k=$v" }
            )
        }
        return out
    }
}
