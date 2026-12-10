// SPDX-License-Identifier: Apache-2.0
package com.readabook.net

import com.readabook.model.AppJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.Charset
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

/** 失败归类，供健康面板展示与退避策略使用。 */
enum class FailKind {
    NONE, TIMEOUT, DNS, CONNECT, HTTP_4XX, HTTP_5XX, RATE_LIMIT, BLOCKED, EMPTY, PARSE;

    val label: String
        get() = when (this) {
            NONE -> "正常"
            TIMEOUT -> "超时"
            DNS -> "域名解析失败"
            CONNECT -> "连接被拒"
            HTTP_4XX -> "站点拒绝(4xx)"
            HTTP_5XX -> "站点异常(5xx)"
            RATE_LIMIT -> "限流(429)"
            BLOCKED -> "人机校验/封禁"
            EMPTY -> "内容为空"
            PARSE -> "规则解析为空"
        }
}

data class HttpResult(
    val code: Int,
    val url: String,
    val body: String,
    val error: String? = null,
    val kind: FailKind = FailKind.NONE
) {
    val ok: Boolean get() = error == null && code in 200..399
}

/** 统一的 HTTP 入口：Cookie 会话、重定向、超时、编码嗅探、按域限速与退避重试。 */
object Net {
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /** 同一站点最小请求间隔，避免把源站打挂后被封。 */
    private const val HOST_INTERVAL_MS = 350L
    private const val MAX_BODY = 12 * 1024 * 1024

    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
    private val hostGate = ConcurrentHashMap<String, AtomicLong>()
    private val globalGate = Semaphore(16)

    private val client: HttpClient = HttpClient.newBuilder()
        .cookieHandler(cookies)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    fun get(
        rawUrl: String,
        headers: Map<String, String> = emptyMap(),
        charset: String? = null,
        timeoutSec: Long = 15,
        retry: Boolean = true
    ): HttpResult = request("GET", rawUrl, headers, null, charset, timeoutSec, retry)

    fun post(
        rawUrl: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        charset: String? = null,
        timeoutSec: Long = 15,
        retry: Boolean = false
    ): HttpResult {
        val merged = if (headers.keys.none { it.equals("content-type", true) })
            headers + ("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8")
        else headers
        return request("POST", rawUrl, merged, body, charset, timeoutSec, retry)
    }

    private fun request(
        method: String,
        rawUrl: String,
        headers: Map<String, String>,
        body: String?,
        charset: String?,
        timeoutSec: Long,
        retry: Boolean
    ): HttpResult {
        val attempts = if (retry && method == "GET") 3 else 1
        var last: HttpResult? = null
        for (i in 0 until attempts) {
            val r = once(method, rawUrl, headers, body, charset, timeoutSec)
            if (r.ok) return r
            last = r
            val retryable = r.kind == FailKind.HTTP_5XX || r.kind == FailKind.RATE_LIMIT || r.kind == FailKind.TIMEOUT
            if (!retryable) return r
            if (i < attempts - 1) Thread.sleep(if (r.kind == FailKind.RATE_LIMIT) 1200L * (i + 1) else 500L * (i + 1))
        }
        return last ?: HttpResult(-1, rawUrl, "", "unknown", FailKind.CONNECT)
    }

    private fun once(
        method: String,
        rawUrl: String,
        headers: Map<String, String>,
        body: String?,
        charset: String?,
        timeoutSec: Long
    ): HttpResult {
        val host = runCatching { URI(rawUrl).host.orEmpty() }.getOrDefault("")
        pace(host)
        globalGate.acquire()
        try {
            val uri = URI(rawUrl)
            val builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
            // 有些书源带 Host/Connection/Content-Length 等受限头，直接塞给 HttpClient 会抛 IllegalArgumentException，
            // 结果本该成功的请求被当成"连接失败"。
            val restricted = setOf(
                "host", "connection", "content-length", "upgrade", "expect",
                "transfer-encoding", "keep-alive", "proxy-connection", "te", "trailer"
            )
            headers.forEach { (k, v) ->
                val key = k.trim()
                if (key.isNotBlank() && v.isNotBlank() && key.lowercase() !in restricted) {
                    runCatching { builder.header(key, v.trim()) }
                }
            }
            if (method == "POST") {
                builder.POST(HttpRequest.BodyPublishers.ofString(body ?: "", Charsets.UTF_8))
            } else {
                builder.GET()
            }
            val resp = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
            val bytes = if (resp.body().size > MAX_BODY) resp.body().copyOf(MAX_BODY) else resp.body()
            val contentType = resp.headers().firstValue("content-type").orElse("")
            val cs = charset ?: charsetOf(contentType) ?: sniffCharset(bytes) ?: "UTF-8"
            val text = String(bytes, safeCharset(cs))
            val code = resp.statusCode()
            val kind = when {
                code == 429 -> FailKind.RATE_LIMIT
                code in 400..499 -> FailKind.HTTP_4XX
                code >= 500 -> FailKind.HTTP_5XX
                else -> FailKind.NONE
            }
            val blocked = looksBlocked(text)
            return HttpResult(
                code = code,
                url = resp.uri().toString(),
                body = text,
                error = if (kind == FailKind.NONE) null else "HTTP $code",
                kind = if (blocked && kind == FailKind.NONE) FailKind.BLOCKED else kind
            )
        } catch (e: Exception) {
            return HttpResult(-1, rawUrl, "", e.message ?: e.javaClass.simpleName, classify(e))
        } finally {
            globalGate.release()
        }
    }

    private fun pace(host: String) {
        if (host.isBlank()) return
        val last = hostGate.getOrPut(host) { AtomicLong(0) }
        while (true) {
            val now = System.currentTimeMillis()
            val prev = last.get()
            if (now - prev < HOST_INTERVAL_MS) {
                Thread.sleep((HOST_INTERVAL_MS - (now - prev)).coerceAtLeast(1))
                continue
            }
            if (last.compareAndSet(prev, now)) return
        }
    }

    private fun classify(e: Exception): FailKind {
        val msg = (e.message ?: "").lowercase()
        val name = e.javaClass.simpleName.lowercase()
        return when {
            e is java.net.http.HttpTimeoutException || name.contains("timeout") || msg.contains("timed out") -> FailKind.TIMEOUT
            e is java.net.UnknownHostException -> FailKind.DNS
            e is java.net.ConnectException || msg.contains("connection refused") -> FailKind.CONNECT
            else -> FailKind.CONNECT
        }
    }

    private fun looksBlocked(body: String): Boolean {
        if (body.length > 4000) return false
        val head = body.take(4000)
        return Regex("验证码|人机验证|请开启JavaScript|Just a moment|cloudflare|访问过于频繁|安全验证")
            .containsMatchIn(head)
    }

    private fun charsetOf(contentType: String): String? {
        val m = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(contentType)
        return m?.groupValues?.get(1)
    }

    private fun sniffCharset(bytes: ByteArray): String? {
        val head = String(bytes.take(2048).toByteArray(), Charsets.ISO_8859_1)
        val m = Regex("charset[=\"\\s:]+([\\w-]+)", RegexOption.IGNORE_CASE).find(head)
        val raw = m?.groupValues?.get(1) ?: return null
        return when (raw.lowercase()) {
            "gb2312", "gbk" -> "GBK"
            "big5" -> "Big5"
            else -> raw
        }
    }

    private fun safeCharset(name: String): Charset = try {
        Charset.forName(name)
    } catch (e: Exception) {
        Charsets.UTF_8
    }

    /** 解析 Legado 的 header 字段（JSON 字符串）。 */
    fun parseHeader(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        return try {
            val obj = AppJson.parseToJsonElement(header) as? JsonObject ?: return emptyMap()
            obj.entries.filter { it.value is kotlinx.serialization.json.JsonPrimitive }
                .associate { it.key to it.value.jsonPrimitive.content }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun absolute(base: String, relative: String): String {
        if (relative.isBlank()) return base
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return try {
            URI(base).resolve(relative).toString()
        } catch (e: Exception) {
            relative
        }
    }
}
