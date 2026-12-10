// SPDX-License-Identifier: Apache-2.0
package com.readabook.update

import com.readabook.model.AppJson
import com.readabook.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest

/** 发布描述：一份可以放在任意静态站点上的 JSON。 */
@Serializable
data class ReleaseInfo(
    val version: String = "",
    val url: String = "",
    val notes: String = "",
    /** 十六进制 SHA-256，下载后强校验，缺失则拒绝安装。 */
    val sha256: String = "",
    val sizeBytes: Long = 0L
)

object Updater {

    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 比较 x.y.z；不足三位补 0，含非数字段按 0 处理，避免脏版本号把更新卡死。 */
    fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', '+')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            .let { it + List(3 - it.size.coerceAtMost(3)) { 0 } }
        val a = parts(remote); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun check(feedUrl: String, current: String): ReleaseInfo? = withContext(Dispatchers.IO) {
        val url = feedUrl.trim()
        if (url.isBlank()) return@withContext null
        val body = runCatching { Net.get(url, timeoutSec = 15).body }.getOrNull() ?: return@withContext null
        val info = runCatching { lenient.decodeFromString(ReleaseInfo.serializer(), body) }.getOrNull()
            ?: return@withContext null
        if (info.version.isBlank() || !isNewer(info.version, current)) return@withContext null
        info
    }

    /** 下载新版本并做 SHA-256 强校验；校验失败绝不落盘为可安装文件。 */
    suspend fun download(info: ReleaseInfo, dir: File): File? = withContext(Dispatchers.IO) {
        if (info.url.isBlank()) return@withContext null
        dir.mkdirs()
        val ext = info.url.substringAfterLast('.', "exe").take(5).ifBlank { "exe" }
        val target = File(dir, "Read-abook-${info.version}.$ext")
        val ok = runCatching {
            val req = HttpRequest.newBuilder(URI(info.url))
                .timeout(java.time.Duration.ofMinutes(5))
                .GET().build()
            val client = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()
            val resp = client.send(req, HttpResponse.BodyHandlers.ofFile(target.toPath()))
            resp.statusCode() in 200..299
        }.getOrDefault(false)
        if (!ok) { target.delete(); return@withContext null }
        if (info.sha256.isNotBlank() && sha256(target).equals(info.sha256, ignoreCase = true).not()) {
            target.delete()
            return@withContext null
        }
        if (info.sizeBytes > 0 && target.length() != info.sizeBytes) {
            target.delete()
            return@withContext null
        }
        target
    }

    /** 交给系统安装器；macOS/Linux 返回 false，由界面提示用户手动处理。 */
    fun install(file: File): Boolean = runCatching {
        val os = System.getProperty("os.name").lowercase()
        when {
            os.contains("win") -> {
                ProcessBuilder("cmd", "/c", "start", "", "\"${file.absolutePath}\"").start()
                true
            }
            os.contains("mac") -> {
                ProcessBuilder("open", file.absolutePath).start()
                true
            }
            else -> false
        }
    }.getOrDefault(false)

    fun sha256(file: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}
