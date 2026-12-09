// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * 系统 TTS 朗读：按段落排队，回调当前段落下标，供正文跟读高亮。
 * 引擎不可用时回调 onError，UI 只需提示一句，不做重试风暴。
 */
class Speaker(
    context: Context,
    private val onIndex: (Int) -> Unit,
    private val onFinished: () -> Unit,
    private val onError: (String) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var paragraphs: List<String> = emptyList()
    private var cursor = 0
    private var rate = 1f

    init {
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) onError("系统朗读引擎初始化失败")
            else {
                tts?.language = Locale.SIMPLIFIED_CHINESE
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val idx = utteranceId?.substringAfterLast('#')?.toIntOrNull() ?: return
                        onIndex(idx)
                    }

                    override fun onDone(utteranceId: String?) {
                        cursor++
                        if (cursor < paragraphs.size) speakAt(cursor) else onFinished()
                    }

                    override fun onError(utteranceId: String?) {
                        onError("朗读被系统中断")
                    }
                })
            }
        }
    }

    fun isReady(): Boolean = ready

    fun speak(list: List<String>, from: Int = 0, speed: Float = 1f) {
        if (!ready) { onError("系统朗读尚未就绪"); return }
        paragraphs = list.filter { it.isNotBlank() }
        if (paragraphs.isEmpty()) { onFinished(); return }
        cursor = from.coerceIn(0, paragraphs.lastIndex)
        rate = speed
        tts?.setSpeechRate(rate)
        speakAt(cursor)
    }

    private fun speakAt(i: Int) {
        val text = paragraphs.getOrNull(i) ?: return
        onIndex(i)
        val id = "rab#${UUID.randomUUID()}#$i"
        tts?.speak(text.take(1800), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun pause() { tts?.stop() }

    fun stop() {
        tts?.stop()
        paragraphs = emptyList()
        cursor = 0
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
    }
}
