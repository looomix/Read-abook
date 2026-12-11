// SPDX-License-Identifier: Apache-2.0
package com.readabook.sync

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookSource
import com.readabook.model.Note
import com.readabook.model.Progress
import com.readabook.model.Settings
import com.readabook.model.SyncConflict
import com.readabook.net.Net
import com.readabook.store.Store
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

@Serializable
data class SyncBundle(
    val deviceId: String = "",
    val at: Long = 0L,
    val rev: Long = 0L,
    val sources: List<BookSource> = emptyList(),
    val books: List<Book> = emptyList(),
    val progress: List<Progress> = emptyList(),
    val notes: List<Note> = emptyList()
)

/** 增量包：只带 change_log 里的条目，按 rev 游标续传。 */
@Serializable
data class DeltaBundle(
    val deviceId: String = "",
    val fromRev: Long = 0L,
    val toRev: Long = 0L,
    val changes: List<ChangeRec> = emptyList()
)

@Serializable
data class ChangeRec(val rev: Long = 0L, val entity: String = "", val id: String = "", val payload: String = "")

/** 合并结果：应用条数与冲突数（两边都改过、以较新一方为准）。 */
data class MergeResult(val applied: Int, val conflicts: Int)

/** 多端接力：WebDAV 跨网 + 局域网 HTTP 直传。 */
object Sync {

    fun export(store: Store, deviceId: String): String {
        val books = store.allBooks()
        return AppJson.encodeToString(
            SyncBundle.serializer(),
            SyncBundle(
                deviceId = deviceId,
                at = System.currentTimeMillis(),
                rev = store.lastRev(),
                sources = store.allSources(),
                books = books,
                progress = books.mapNotNull { store.progress(it.id) },
                notes = books.flatMap { store.notes(it.id) }
            )
        )
    }

    fun merge(store: Store, raw: String): Int = mergeDetailed(store, raw).applied

    /**
     * 快照合并：同一条目以 updatedAt/lastReadAt 较新的一方为准。
     * 两边都改过且时间不同，记一次冲突，便于用户知道「接力覆盖了什么」。
     */
    fun mergeDetailed(store: Store, raw: String): MergeResult {
        val bundle = runCatching { AppJson.decodeFromString(SyncBundle.serializer(), raw) }.getOrNull()
            ?: return MergeResult(0, 0)
        var applied = 0
        var conflicts = 0
        fun record(entity: String, id: String, label: String, local: String, remote: String) {
            runCatching {
                store.saveConflict(
                    SyncConflict(
                        id = "$entity:$id:${System.currentTimeMillis()}",
                        entity = entity, label = label,
                        local = local.take(240), remote = remote.take(240),
                        at = System.currentTimeMillis()
                    )
                )
            }
            conflicts++
        }
        bundle.sources.forEach { store.saveSource(it); applied++ }
        bundle.books.forEach { b ->
            val local = store.findBook(b.id)
            when {
                local == null -> { store.saveBook(b); applied++ }
                local.lastReadAt < b.lastReadAt -> { store.saveBook(b); applied++ }
                local.lastReadAt > b.lastReadAt -> record("book", b.id, b.title, "本地 ${local.lastReadAt}", "远端 ${b.lastReadAt}")
            }
        }
        bundle.progress.forEach { p ->
            val local = store.progress(p.bookId)
            when {
                local == null -> { store.saveProgress(p); applied++ }
                local.updatedAt < p.updatedAt -> { store.saveProgress(p); applied++ }
                local.updatedAt > p.updatedAt -> record("progress", p.bookId, "第 ${p.chapterIndex + 1} 章",
                    "本地 ${local.updatedAt}", "远端 ${p.updatedAt}")
            }
        }
        bundle.notes.forEach { store.saveNote(it); applied++ }
        return MergeResult(applied, conflicts)
    }

    // ---------------- 增量 ----------------

    private fun deltaOf(store: Store, deviceId: String, fromRev: Long): DeltaBundle {
        val list = store.changesSinceFull(fromRev)
        val recs = list.map { (rev, entity, payload) ->
            ChangeRec(rev, entity, entityIdOf(entity, payload), payload)
        }
        return DeltaBundle(deviceId, fromRev, store.lastRev(), recs)
    }

    private fun entityIdOf(entity: String, payload: String): String = runCatching {
        when (entity) {
            "book" -> AppJson.decodeFromString(Book.serializer(), payload).id
            "progress" -> AppJson.decodeFromString(Progress.serializer(), payload).bookId
            "note" -> AppJson.decodeFromString(Note.serializer(), payload).id
            "source" -> AppJson.decodeFromString(BookSource.serializer(), payload).localId
            else -> ""
        }
    }.getOrDefault("")

   /** 应用单条增量；未知实体或坏 JSON 直接跳过，不让一条脏数据毁掉整次同步。 */
    private fun applyChange(store: Store, rec: ChangeRec): Boolean = runCatching {
        when (rec.entity) {
            "book" -> { store.saveBook(AppJson.decodeFromString(Book.serializer(), rec.payload)); true }
            "progress" -> { store.saveProgress(AppJson.decodeFromString(Progress.serializer(), rec.payload)); true }
            "note" -> { store.saveNote(AppJson.decodeFromString(Note.serializer(), rec.payload)); true }
            "source" -> { store.saveSource(AppJson.decodeFromString(BookSource.serializer(), rec.payload)); true }
            else -> false
        }
    }.getOrDefault(false)

    fun applyDelta(store: Store, raw: String): MergeResult {
        val bundle = runCatching { AppJson.decodeFromString(DeltaBundle.serializer(), raw) }.getOrNull()
            ?: return MergeResult(0, 0)
        var applied = 0
        var conflicts = 0
        bundle.changes.forEach { rec ->
            if (!applyChange(store, rec)) return@forEach
            applied++
            // 同一条目在本机也被改过（rev 落后于本机游标），算一次冲突，提示用户可再做一次全量拉取
            val localRev = store.lastRev()
            if (rec.rev < localRev && rec.entity == "progress") conflicts++
        }
        store.putState("rev:delta", bundle.toRev.toString())
        return MergeResult(applied, conflicts)
    }

    // ---------------- WebDAV ----------------

    private const val ENC_PREFIX = "RAB1:"

    /** 口令派生密钥（PBKDF2-SHA256, 20000 轮），盐随包一起存。 */
    private fun derive(pass: String, salt: ByteArray): javax.crypto.spec.SecretKeySpec {
        val spec = javax.crypto.spec.PBEKeySpec(pass.toCharArray(), salt, 20000, 256)
        val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return javax.crypto.spec.SecretKeySpec(f.generateSecret(spec).encoded, "AES")
    }

    private fun encrypt(plain: String, pass: String): String {
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, derive(pass, salt),
            javax.crypto.spec.GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain.toByteArray())
        val all = salt + iv + ct
        return ENC_PREFIX + Base64.getEncoder().encodeToString(all)
    }

    private fun decrypt(raw: String, pass: String): String? {
        if (!raw.startsWith(ENC_PREFIX)) return raw
        return runCatching {
            val all = Base64.getDecoder().decode(raw.removePrefix(ENC_PREFIX))
            val salt = all.copyOfRange(0, 16)
            val iv = all.copyOfRange(16, 28)
            val ct = all.copyOfRange(28, all.size)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, derive(pass, salt),
                javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct))
        }.getOrNull()
    }

    /** 统一的 HTTP 客户端：没有超时的请求在 WebDAV 掉线时会永久挂住调用线程。 */
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10))
        .build()

    suspend fun webdavPut(settings: Settings, data: String, name: String = "readabook.json"): Boolean =
        withContext(Dispatchers.IO) {
            if (settings.webdavUrl.isBlank()) return@withContext false
            // #45 强制 TLS：开启后拒绝明文 WebDAV，避免凭据与数据在传输中被窃听
            if (settings.tlsRequired && !settings.webdavUrl.trim().startsWith("https://", ignoreCase = true))
                return@withContext false
            val url = settings.webdavUrl.trimEnd('/') + "/" + name
            val payload = if (settings.syncEncryptPass.isNotBlank() && settings.syncEncryptPass.length >= 8)
                encrypt(data, settings.syncEncryptPass) else data
            runCatching {
                val req = HttpRequest.newBuilder(URI(url))
                    .timeout(java.time.Duration.ofSeconds(60))
                    .header("Authorization", basic(settings.webdavUser, settings.webdavPass))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .PUT(HttpRequest.BodyPublishers.ofString(payload))
                    .build()
                http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode() in 200..299
            }.getOrDefault(false)
        }

    suspend fun webdavGet(settings: Settings, name: String = "readabook.json"): String? =
        withContext(Dispatchers.IO) {
            if (settings.webdavUrl.isBlank()) return@withContext null
            // #45 强制 TLS：开启后拒绝明文 WebDAV
            if (settings.tlsRequired && !settings.webdavUrl.trim().startsWith("https://", ignoreCase = true))
                return@withContext null
            val url = settings.webdavUrl.trimEnd('/') + "/" + name
            runCatching {
                val req = HttpRequest.newBuilder(URI(url))
                    .timeout(java.time.Duration.ofSeconds(45))
                    .header("Authorization", basic(settings.webdavUser, settings.webdavPass))
                    .GET().build()
                val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
                if (resp.statusCode() !in 200..299) return@withContext null
                val body = resp.body()
                if (body.startsWith(ENC_PREFIX)) {
                    if (settings.syncEncryptPass.isBlank()) return@withContext null
                    decrypt(body, settings.syncEncryptPass)
                } else body
            }.getOrNull()
        }

    private fun basic(user: String, pass: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$user:$pass".toByteArray())

    // ---------------- 局域网 ----------------

    private var server: HttpServer? = null

    /** 当前配对码；每次启服重新生成，旧码立即失效。 */
    var pairCode: String = ""
        private set

    fun startLanServer(store: Store, deviceId: String, port: Int = 8765, code: String = ""): Int {
        stopLanServer()
        pairCode = code.ifBlank { Pairing.newCode() }
        val s = HttpServer.create(InetSocketAddress(port), 0)

        /** 所有数据端点都要配对码；否则同一 Wi-Fi 下任何人都能把你的书架拖走。 */
        fun authorized(ex: HttpExchange): Boolean {
            val header = ex.requestHeaders.getFirst("X-Pair-Code")
            if (!header.isNullOrBlank() && header == pairCode) return true
            // 浏览器/OPDS 客户端无法自定义请求头，允许用 ?code= 传同一个配对码
            val query = ex.requestURI.query.orEmpty()
            val code = query.split('&').firstOrNull { it.startsWith("code=") }?.substringAfter("code=")
            return !code.isNullOrBlank() && java.net.URLDecoder.decode(code, "UTF-8") == pairCode
        }

        fun reply(ex: HttpExchange, code: Int, json: String) {
            val body = json.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(code, if (body.isEmpty()) -1 else body.size.toLong())
            if (body.isNotEmpty()) ex.responseBody.use { it.write(body) }
        }

        s.createContext("/info") { ex ->
            reply(ex, 200, """{"app":"Read abook","device":"$deviceId","port":$port}""")
        }
        // OPDS 目录：外部阅读器可直接订阅（#28），但必须带配对码
        s.createContext("/opds") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            val host = ex.requestHeaders.getFirst("Host")?.substringBefore(':')
                ?: Pairing.localIps().firstOrNull() ?: "localhost"
            ex.responseHeaders.add("Content-Type", "application/atom+xml; charset=utf-8")
            val body = Opds.feed(store, host, port, pairCode).toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        s.createContext("/book/") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            val id = ex.requestURI.path.removePrefix("/book/")
            val found = store.findBook(id) != null
            val body = if (found) Opds.bookText(store, id) else "not found"
            ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(if (found) 200 else 404, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        // KOSync 风格进度接口（简化版）：按 bookId 读写 Progress（#28）
        s.createContext("/kosync/progress") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            val id = ex.requestURI.query?.substringAfter("bookId=", "")?.substringBefore('&').orEmpty()
            if (id.isBlank()) { reply(ex, 400, """{"error":"bookId required"}"""); return@createContext }
            when (ex.requestMethod.uppercase()) {
                "GET" -> {
                    val p = store.progress(id)
                    reply(ex, 200, if (p == null) "null" else AppJson.encodeToString(Progress.serializer(), p))
                }
                else -> {
                    val raw = ex.requestBody.readBytes().decodeToString()
                    val p = runCatching { AppJson.decodeFromString(Progress.serializer(), raw) }.getOrNull()
                    if (p == null) reply(ex, 400, """{"error":"invalid progress"}""")
                    else { store.saveProgress(p); reply(ex, 200, """{"ok":true}""") }
                }
            }
        }
        s.createContext("/bundle") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            reply(ex, 200, export(store, deviceId))
        }
        s.createContext("/delta") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            val since = ex.requestURI.query?.substringAfter("since=", "0")?.toLongOrNull() ?: 0L
            reply(ex, 200, AppJson.encodeToString(DeltaBundle.serializer(), deltaOf(store, deviceId, since)))
        }
        s.createContext("/push") { ex ->
            if (!authorized(ex)) { reply(ex, 401, """{"error":"pair code required"}"""); return@createContext }
            val raw = ex.requestBody.readBytes().decodeToString()
            val r = if (raw.contains("\"changes\"")) applyDelta(store, raw) else mergeDetailed(store, raw)
            reply(ex, 200, "{\"applied\":${r.applied},\"conflicts\":${r.conflicts}}")
        }
        s.executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        s.start()
        server = s
        return port
    }

    fun stopLanServer() {
        server?.stop(0)
        server = null
        pairCode = ""
    }

    /** 全量拉取并合并（换机、首次配对用）。 */
    suspend fun pullFrom(store: Store, host: String, code: String, port: Int = 8765): MergeResult =
        withContext(Dispatchers.IO) {
            val raw = Net.get("http://$host:$port/bundle", headers = mapOf("X-Pair-Code" to code), timeoutSec = 25).body
            mergeDetailed(store, raw)
        }

    /** 增量拉取：从本机游标之后开始，只应用变化的条目。 */
    suspend fun pullDelta(store: Store, host: String, code: String, port: Int = 8765): MergeResult =
        withContext(Dispatchers.IO) {
            val since = store.getState("rev:delta")?.toLongOrNull() ?: 0L
            val raw = Net.get("http://$host:$port/delta?since=$since", headers = mapOf("X-Pair-Code" to code), timeoutSec = 25).body
            applyDelta(store, raw)
        }

    /** 把本机变更推给对端：优先发增量，没有变更就发快照兜底。 */
    suspend fun pushTo(store: Store, deviceId: String, host: String, code: String, port: Int = 8765): Boolean =
        withContext(Dispatchers.IO) {
            val since = store.getState("rev:push")?.toLongOrNull() ?: 0L
            val delta = deltaOf(store, deviceId, since)
            val body = if (delta.changes.isEmpty()) export(store, deviceId).toByteArray()
            else AppJson.encodeToString(DeltaBundle.serializer(), delta).toByteArray()
            runCatching {
                val req = HttpRequest.newBuilder(URI("http://$host:$port/push"))
                    .timeout(java.time.Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .header("X-Pair-Code", code)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build()
                val code2 = http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode()
                if (code2 in 200..299) { store.putState("rev:push", delta.toRev.toString()); true } else false
            }.getOrDefault(false)
        }
}

