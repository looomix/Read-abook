// SPDX-License-Identifier: Apache-2.0
package com.readabook.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.ByteBuffer
import java.nio.file.Files
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

/**
 * 语音合成：系统语音为默认兜底，OpenAI 兼容接口与 Edge 流式接口按需启用。
 *
 * Edge 接口属于第三方非公开协议，应用不再内置任何厂商令牌；
 * 仅当用户通过环境变量 READABOOK_EDGE_TOKEN 提供自有凭据时才启用。
 */
internal object TtsConst {
    const val EDGE_TOKEN_ENV = "READABOOK_EDGE_TOKEN"

    fun edgeToken(): String = System.getenv(EDGE_TOKEN_ENV)?.trim().orEmpty()

    /** 按 5 分钟取整的 Windows tick 与用户提供的 token 做 SHA-256。 */
    fun gec(token: String): String {
        val winEpochSec = 11644473600L
        var ticks = (System.currentTimeMillis() / 1000 + winEpochSec) * 10_000_000L
        ticks -= ticks % 3_000_000_000L
        val raw = ticks.toString() + token
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray()).joinToString("") { "%02X".format(it) }
    }
}

object Tts {

    /** 朗读片段；start/end 是该片段在传入文本里的字符区间，供阅读页跟读高亮。 */
    data class Segment(val text: String, val role: String, val start: Int = -1, val end: Int = -1)

    val edgeVoices = listOf(
        "zh-CN-XiaoxiaoNeural" to "晓晓 · 女声",
        "zh-CN-YunxiNeural" to "云希 · 男声",
        "zh-CN-YunjianNeural" to "云健 · 男声（叙事）",
        "zh-CN-XiaoyiNeural" to "晓伊 · 女声（活泼）",
        "zh-CN-YunyangNeural" to "云扬 · 男声（播报）"
    )

    /** 按中文引号切分旁白与对话，供分角色朗读使用；同时记下原文本区间。 */
    fun segment(text: String): List<Segment> {
        val out = mutableListOf<Segment>()
        val quote = Regex("([“「『][^”」』]{1,400}[”」』])")
        var last = 0
        quote.findAll(text).forEach { m ->
            if (m.range.first > last) out += Segment(text.substring(last, m.range.first), "narration", last, m.range.first)
            out += Segment(m.value, "dialogue", m.range.first, m.range.last + 1)
            last = m.range.last + 1
        }
        if (last < text.length) out += Segment(text.substring(last), "narration", last, text.length)
        return out.filter { it.text.isNotBlank() }
    }

    suspend fun synthesize(
        text: String,
        voice: String,
        rate: Float,
        engine: String,
        apiBase: String = "",
        apiKey: String = "",
        model: String = "tts-1"
    ): File? = withContext(Dispatchers.IO) {
        val safe = text.trim()
        if (safe.isEmpty()) return@withContext null
        val dir = File(System.getProperty("java.io.tmpdir"), "readabook-tts").apply { mkdirs() }
        cleanupTemp(dir)
        val out = File(dir, "tts-${UUID.randomUUID()}.wav")
        when (engine) {
            "edge" -> if (TtsConst.edgeToken().isEmpty() ||
                !edgeToWav(safe, voice.ifBlank { "zh-CN-XiaoxiaoNeural" }, rate, out)
            ) systemToWav(safe, rate, out) else true
            "openai" -> openAiToWav(safe, voice.ifBlank { "alloy" }, rate, apiBase, apiKey, model, out)
            else -> systemToWav(safe, rate, out)
        }
        if (out.exists() && out.length() > 1000) out else null
    }

    private fun ratePercent(rate: Float): String = "${((rate - 1f) * 100).toInt()}%"

    /** 朗读缓存不清理会一直涨（每段一个 wav），超过一天的直接删掉。 */
    private fun cleanupTemp(dir: File) {
        runCatching {
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) f.delete()
            }
        }
    }

    // ---------------- Edge TTS ----------------

    private fun edgeToWav(text: String, voice: String, rate: Float, out: File): Boolean {
        val mp3 = File(out.parentFile, out.nameWithoutExtension + ".mp3")
        val ok = runCatching { edgeSynthesize(text, voice, rate, mp3) }.getOrElse {
            false
        }
        if (!ok || !mp3.exists()) return false
        val c = convert(mp3, out)
        runCatching { mp3.delete() }
        return c
    }

    private fun edgeSynthesize(text: String, voice: String, rate: Float, target: File): Boolean {
        val token = TtsConst.edgeToken()
        if (token.isEmpty()) return false
        val id = UUID.randomUUID().toString().replace("-", "")
        val url = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
                "?TrustedClientToken=$token&ConnectionId=$id" +
                "&Sec-MS-GEC=${TtsConst.gec(token)}&Sec-MS-GEC-Version=1-134.0.3124.95"
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
        val buf = java.io.ByteArrayOutputStream()
        val done = CompletableFuture<Boolean>()
        val socket = client.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .buildAsync(URI(url), object : WebSocket.Listener {
                override fun onOpen(ws: WebSocket) {
                    val ts = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).toString()
                    val config = "X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                            """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
                    ws.sendText(config, true)
                    val ssml = "X-RequestId:$id\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${ts}Z\r\nPath:ssml\r\n\r\n" +
                            "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
                            "<voice name='$voice'><prosody rate='${ratePercent(rate)}' pitch='+0Hz'>" +
                            escapeXml(text) + "</prosody></voice></speak>"
                    ws.sendText(ssml, true)
                    ws.request(1)
                }

                override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                    if (data.contains("Path:turn.end")) {
                        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done")
                        done.complete(true)
                    }
                    ws.request(1)
                    return null
                }

                override fun onBinary(ws: WebSocket, data: ByteBuffer, last: Boolean): CompletionStage<*>? {
                    val bytes = ByteArray(data.remaining()).also { data.get(it) }
                    if (bytes.size > 2) {
                        val headerLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                        if (headerLen in 0 until bytes.size) {
                            buf.write(bytes, headerLen, bytes.size - headerLen)
                        }
                    }
                    ws.request(1)
                    return null
                }

                override fun onError(ws: WebSocket, error: Throwable) {
                    done.completeExceptionally(error)
                }
            }).get(12, java.util.concurrent.TimeUnit.SECONDS)

        return try {
            val finished = done.get(30, java.util.concurrent.TimeUnit.SECONDS)
            socket.abort()
            if (!finished) return false
            target.writeBytes(buf.toByteArray())
            target.length() > 1000
        } catch (e: Exception) {
            runCatching { socket.abort() }
            false
        }
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    // ---------------- OpenAI 兼容 ----------------

    private fun openAiToWav(
        text: String, voice: String, rate: Float, base: String, key: String, model: String, out: File
    ): Boolean {
        if (base.isBlank() || key.isBlank()) return false
        val body = buildJsonObject {
            put("model", model)
            put("voice", voice)
            put("input", text)
            put("speed", rate.toDouble())
            put("response_format", "wav")
        }.toString()
        // 直接以字节方式读取响应，避免文本解码破坏音频，也避免重复计费请求。
        return runCatching { rawPost(base.trimEnd('/') + "/audio/speech", body, key, out) }.getOrDefault(false)
    }

    private fun rawPost(url: String, body: String, key: String, out: File): Boolean {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
        val req = java.net.http.HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(45))
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        if (resp.statusCode() !in 200..299) return false
        out.writeBytes(resp.body())
        return out.length() > 1000
    }

    // ---------------- 系统语音 ----------------

    private fun systemToWav(text: String, rate: Float, out: File): Boolean {
        val os = System.getProperty("os.name").lowercase()
        return try {
            val process = when {
                os.contains("win") -> {
                    val ps = """
                        Add-Type -AssemblyName System.Speech
                        ${'$'}s = New-Object System.Speech.Synthesis.SpeechSynthesizer
                        ${'$'}s.Rate = ${((rate - 1f) * 10).toInt().coerceIn(-5, 5)}
                        ${'$'}s.SetOutputToWaveFile('${out.absolutePath.replace("\\", "\\\\")}')
                        ${'$'}s.Speak('${text.replace("'", "''").take(3000)}')
                        ${'$'}s.Dispose()
                    """.trimIndent()
                    ProcessBuilder("powershell", "-NoProfile", "-Command", ps).start()
                }
                os.contains("mac") -> ProcessBuilder("say", "-o", out.absolutePath, text.take(3000)).start()
                else -> ProcessBuilder("espeak-ng", "-v", "zh", "-s", (175 * rate).toInt().toString(), "-w", out.absolutePath, text.take(3000)).start()
            }
            // 系统语音偶尔会卡住不退出，必须给超时，否则整个朗读协程永久挂起
            if (!process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return false
            }
            out.exists() && out.length() > 1000
        } catch (e: Exception) {
            false
        }
    }

    private fun convert(src: File, dst: File): Boolean = try {
        val p = ProcessBuilder("ffmpeg", "-y", "-i", src.absolutePath, "-ar", "24000", "-ac", "1", dst.absolutePath)
            .redirectErrorStream(true).start()
        p.waitFor()
        dst.exists() && dst.length() > 1000
    } catch (e: Exception) {
        false
    }

    fun durationMs(file: File): Long = runCatching {
        AudioSystem.getAudioFileFormat(file).properties()["duration"]?.let { (it as? Long)?.div(1000) } ?: 0L
    }.getOrDefault(0L)
}

/** 简易播放器：单段循环播放，支持暂停/恢复/停止。 */
class Narrator {
    private var clip: Clip? = null

    fun play(file: File) {
        stop()
        // 合成/转码失败时文件可能不是合法音频，直接 open 会抛异常把朗读协程打断
        runCatching {
            val stream = AudioSystem.getAudioInputStream(file)
            val c = AudioSystem.getClip()
            c.open(stream)
            clip = c
            c.start()
        }.onFailure { println("[tts] 播放失败：${it.message}") }
    }

    fun pause() { clip?.stop() }

    fun resume() { clip?.start() }

    /** #43 渐弱：gain 0..1 映射到分贝，供定时结束前淡出。 */
    fun setVolume(gain: Float) {
        val c = clip ?: return
        runCatching {
            val ctrl = c.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN)
                    as javax.sound.sampled.FloatControl
            val db = if (gain <= 0.0001f) ctrl.minimum
                     else (20f * kotlin.math.log10(gain)).coerceIn(ctrl.minimum, ctrl.maximum)
            ctrl.value = db
        }
    }

    fun stop() {
        clip?.let { runCatching { it.stop(); it.close() } }
        clip = null
    }
}
