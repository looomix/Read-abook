// SPDX-License-Identifier: Apache-2.0
package com.readabook.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import com.readabook.model.AppJson
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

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

/**
 * Android 侧 HTTP：与桌面端保持同一套语义（同域限速、GET 退避、Cookie 会话、编码嗅探），
 * 底层换成 OkHttp，因为 java.net.http 在 Android 上不存在。
 */
object Net {
    const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private const val HOST_INTERVAL_MS = 300L
    private const val MAX_BODY = 12 * 1024 * 1024

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val hostGate = ConcurrentHashMap<String, AtomicLong>()
    private val globalGate = Semaphore(12)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    cookieStore.getOrPut(url.host) { mutableListOf() }.apply {
                        cookies.forEach { c -> removeAll { it.name == c.name && it.path == c.path } ; add(c) }
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    cookieStore[url.host].orEmpty().filter { it.matches(url) }
            })
            .build()
    }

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
            if (i < attempts - 1) Thread.sleep(if (r.kind == FailKind.RATE_LIMIT) 1000L * (i + 1) else 400L * (i + 1))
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
            val builder = Request.Builder().url(rawUrl)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
            headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k.trim(), v.trim()) }
            if (method == "POST") {
                builder.post((body ?: "").toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType()))
            }
            val call = client.newBuilder()
                .callTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
                .connectTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
                .build()
                .newCall(builder.build())
            call.execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                val cut = if (bytes.size > MAX_BODY) bytes.copyOf(MAX_BODY) else bytes
                val contentType = resp.header("Content-Type").orEmpty()
                val cs = charset ?: charsetOf(contentType) ?: sniffCharset(cut) ?: "UTF-8"
                val text = String(cut, safeCharset(cs))
                val code = resp.code
                val kind = when {
                    code == 429 -> FailKind.RATE_LIMIT
                    code in 400..499 -> FailKind.HTTP_4XX
                    code in 500..599 -> FailKind.HTTP_5XX
                    text.isBlank() -> FailKind.EMPTY
                    else -> FailKind.NONE
                }
                val blocked = text.contains("人机验证") || text.contains("captcha") ||
                    text.contains("Just a moment") || text.contains("cf-chl")
                return HttpResult(code, resp.request.url.toString(), text, null,
                    if (blocked) FailKind.BLOCKED else kind)
            }
        } catch (e: java.net.SocketTimeoutException) {
            return HttpResult(-1, rawUrl, "", e.message, FailKind.TIMEOUT)
        } catch (e: java.net.UnknownHostException) {
            return HttpResult(-1, rawUrl, "", e.message, FailKind.DNS)
        } catch (e: Exception) {
            return HttpResult(-1, rawUrl, "", e.message, FailKind.CONNECT)
        } finally {
            globalGate.release()
        }
    }

    private fun pace(host: String) {
        if (host.isBlank()) return
        val now = System.currentTimeMillis()
        val gate = hostGate.getOrPut(host) { AtomicLong(0L) }
        val last = gate.get()
        if (now - last < HOST_INTERVAL_MS) Thread.sleep(HOST_INTERVAL_MS - (now - last))
        gate.set(System.currentTimeMillis())
    }

    private fun charsetOf(contentType: String): String? =
        Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(contentType)?.groupValues?.get(1)

    private fun sniffCharset(bytes: ByteArray): String? {
        val head = String(bytes.take(2048).toByteArray(), Charsets.ISO_8859_1)
        val raw = Regex("charset[=\"\\s:]+([\\w-]+)", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1) ?: return null
        return when (raw.lowercase()) {
            "gb2312", "gbk" -> "GBK"
            "big5" -> "Big5"
            else -> raw
        }
    }

    private fun safeCharset(name: String): Charset = runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)

    fun parseHeader(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = AppJson.parseToJsonElement(header) as? JsonObject ?: return emptyMap()
            obj.entries.filter { it.value is JsonPrimitive }
                .associate { it.key to it.value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    fun absolute(base: String, relative: String): String {
        if (relative.isBlank()) return base
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return runCatching { URI(base).resolve(relative).toString() }.getOrDefault(relative)
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
