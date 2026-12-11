// SPDX-License-Identifier: Apache-2.0
package com.readabook.tts

import com.readabook.model.Settings
import com.readabook.store.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 听书增强：朗读过滤、角色音色映射、定时停止、整章导出与倍速不变调（#23 #25 #26）。
 */
object Audio {

    /** 过滤规则：每行一条正则，命中即删除。例：^作者有话.*$ */
    fun filter(text: String, rules: String): String {
        var out = text
        rules.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.forEach { rule ->
            out = runCatching { out.replace(Regex(rule, RegexOption.MULTILINE), "") }.getOrDefault(out)
        }
        return out
    }

    /** 判断一段文字是否命中过滤规则（朗读时按段过滤，避免整体删除后偏移错位）。 */
    fun matchesAny(text: String, rules: String): Boolean =
        rules.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.any { rule ->
            runCatching { Regex(rule, RegexOption.MULTILINE).containsMatchIn(text) }.getOrDefault(false)
        }

    /** 角色音色映射：每行 `角色=音色ID`。 */
    fun voiceFor(role: String, rules: String, fallback: String): String {
        rules.lineSequence().map { it.trim() }.filter { it.contains('=') }.forEach { line ->
            val (name, voice) = line.split('=', limit = 2)
            if (name.trim() == role && voice.isNotBlank()) return voice.trim()
        }
        return fallback
    }

    /** 整章导出：逐段合成后打包为 zip（每段一个 wav，按序号命名）。 */
    suspend fun exportChapter(
        store: Store,
        bookId: String,
        index: Int,
        settings: Settings,
        cfgVoice: String = "",
        target: File
    ): Pair<Int, String> {
        val text = store.cache(bookId, index).orEmpty()
        if (text.isBlank()) return 0 to "本章没有正文缓存"
        val clean = filter(text, settings.ttsFilters)
        val segments = Tts.segment(clean).take(200)
        if (segments.isEmpty()) return 0 to "没有可朗读片段"
        val tempDir = File(System.getProperty("java.io.tmpdir"), "read-abook-export-$bookId-$index").apply { mkdirs() }
        var ok = 0
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            segments.forEachIndexed { i, seg ->
                val voice = voiceFor(seg.role, settings.roleVoices, cfgVoice.ifBlank { settings.ttsVoice })
                val file = Tts.synthesize(seg.text.take(600), voice, settings.ttsRate, settings.ttsEngine,
                    settings.aiBaseUrl, settings.aiApiKey) ?: return@forEachIndexed
                zip.putNextEntry(ZipEntry("%03d-%s.wav".format(i + 1, seg.role)))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                file.delete()
                ok++
            }
        }
        tempDir.deleteRecursively()
        return ok to if (ok == segments.size) "导出完成：$ok 段" else "部分失败：$ok/${segments.size} 段"
    }
}

/** 定时停止：到点后调用 onStop，用户可随时取消。 */
class SleepTimer(
    private val scope: CoroutineScope,
    private val onStop: () -> Unit,
    private val onFade: ((Float) -> Unit)? = null
) {
    private var job: Job? = null
    var remainMinutes: Int = 0
        private set

    fun start(minutes: Int) {
        cancel()
        require(minutes in 1..240)
        remainMinutes = minutes
        job = scope.launch {
            var left = minutes * 60
            val fadeSecs = if (onFade != null) 8 else 0
            while (isActive && left > 0) {
                delay(1000)
                left--
                remainMinutes = (left + 59) / 60
                // #43：最后 8 秒渐弱
                if (fadeSecs > 0 && left in 1..fadeSecs) {
                    onFade?.invoke(left.toFloat() / fadeSecs)
                }
            }
            if (isActive) {
                onStop()
                remainMinutes = 0
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        remainMinutes = 0
    }
}
