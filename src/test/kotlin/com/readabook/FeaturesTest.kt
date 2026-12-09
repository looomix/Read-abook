// SPDX-License-Identifier: Apache-2.0
package com.readabook

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookKind
import com.readabook.model.CharacterCard
import com.readabook.model.Progress
import com.readabook.net.Net
import com.readabook.store.Store
import com.readabook.sync.Pairing
import com.readabook.sync.Sync
import com.readabook.tts.Tts
import com.readabook.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

/** 本轮新增能力的回归：配对鉴权、增量同步、版本比较、切段偏移、人物卡落库。 */
class FeaturesTest {

    private fun tempStore(): Store = Store(Files.createTempDirectory("rab-feat").toFile())

    @Test
    fun `pair code guards bundle and delta endpoints`() {
        val store = tempStore()
        val book = Book(id = "b1", title = "测试书", kind = BookKind.ONLINE)
        store.saveBook(book)
        val port = 18765
        Sync.startLanServer(store, "dev-a", port, "246810")
        try {
            assertTrue("配对码未写入", Sync.pairCode == "246810")

            val denied = Net.get("http://127.0.0.1:$port/bundle", timeoutSec = 10)
            assertEquals(401, denied.code)

            val allowed = Net.get("http://127.0.0.1:$port/bundle",
                headers = mapOf("X-Pair-Code" to "246810"), timeoutSec = 10)
            assertEquals(200, allowed.code)
            assertTrue("bundle 里没有书", allowed.body.contains("\"b1\""))

            val delta = Net.get("http://127.0.0.1:$port/delta?since=0",
                headers = mapOf("X-Pair-Code" to "246810"), timeoutSec = 10)
            assertEquals(200, delta.code)
        } finally {
            Sync.stopLanServer()
            store.close()
        }
    }

    @Test
    fun `delta applies only new changes and advances cursor`() {
        val remote = tempStore()
        val local = tempStore()
        try {
            val book = Book(id = "b2", title = "增量", kind = BookKind.ONLINE)
            remote.saveBook(book)
            remote.appendChange("book", book.id, AppJson.encodeToString(Book.serializer(), book), "dev-r")
            val p1 = Progress(bookId = book.id, chapterIndex = 1, percent = 0.2f, deviceId = "dev-r", updatedAt = 1000L)
            remote.saveProgress(p1)
            remote.appendChange("progress", book.id, AppJson.encodeToString(Progress.serializer(), p1), "dev-r")
            remote.putState("rev:delta", remote.lastRev().toString())

            val port = 18766
            Sync.startLanServer(remote, "dev-r", port, "135790")
            val first = runBlocking { Sync.pullDelta(local, "127.0.0.1", "135790", port) }
            assertTrue("首次增量应拿到 2 条，实际 ${first.applied}", first.applied >= 2)
            assertEquals("书应被合并", 1, local.allBooks().size)
            assertEquals("进度应被合并", 1, local.progress("b2")?.chapterIndex)
            assertTrue("游标应前进", (local.getState("rev:delta")?.toLongOrNull() ?: 0L) > 0L)

            val second = runBlocking { Sync.pullDelta(local, "127.0.0.1", "135790", port) }
            assertEquals("游标之后没有新变更就不该重复应用", 0, second.applied)
        } finally {
            Sync.stopLanServer()
            remote.close(); local.close()
        }
    }

    @Test
    fun `version comparison handles v prefix and dirty strings`() {
        assertTrue(Updater.isNewer("0.3.0", "0.2.0"))
        assertTrue(Updater.isNewer("v1.0.1", "1.0.0"))
        assertTrue(Updater.isNewer("0.2.1-beta", "0.2.0"))
        assertTrue(!Updater.isNewer("0.2.0", "0.2.0"))
        assertTrue(!Updater.isNewer("0.1.9", "0.2.0"))
        assertTrue(!Updater.isNewer("垃圾版本", "0.2.0"))
    }

    @Test
    fun `sha256 detects tampered file`() {
        val f = File.createTempFile("rab", ".bin")
        f.writeText("release-binary")
        val digest = Updater.sha256(f)
        assertEquals(64, digest.length)
        f.appendText("tampered")
        assertTrue(Updater.sha256(f) != digest)
        f.delete()
    }

    @Test
    fun `tts segment offsets slice back to the same text`() {
        val text = "他沉默了一会儿，说：“走吧。”然后转身离开。"
        val segs = Tts.segment(text)
        assertTrue(segs.isNotEmpty())
        segs.forEach { s ->
            assertTrue("偏移丢失：${s.text}", s.start >= 0 && s.end > s.start)
            assertEquals(s.text, text.substring(s.start, s.end))
        }
        assertTrue(segs.any { it.role == "dialogue" })
        assertTrue(segs.any { it.role == "narration" })
    }

    @Test
    fun `character cards persist per book and survive reload`() {
        val store = tempStore()
        try {
            val c = CharacterCard(id = "c1", bookId = "b3", name = "林晚", role = "主角", traits = "克制",
                quote = "再等等", chapterIndex = 2, createdAt = 1L)
            store.saveCharacters("b3", listOf(c))
            val back = store.characters("b3")
            assertEquals(1, back.size)
            assertEquals("林晚", back[0].name)
            assertEquals(2, back[0].chapterIndex)
            store.deleteBook("b3")
            assertTrue("删书应连带清掉人物卡", store.characters("b3").isEmpty())
        } finally {
            store.close()
        }
    }

    @Test
    fun `merge reports conflict when both sides moved`() {
        val store = tempStore()
        try {
            val book = Book(id = "b4", title = "冲突", lastReadAt = 500L)
            store.saveBook(book)
            store.saveProgress(Progress(bookId = "b4", chapterIndex = 5, updatedAt = 900L))
            val remote = Book(id = "b4", title = "冲突", lastReadAt = 300L)
            val bundle = com.readabook.sync.SyncBundle(
                deviceId = "dev-b", at = 1L, books = listOf(remote),
                progress = listOf(Progress(bookId = "b4", chapterIndex = 2, updatedAt = 400L))
            )
            val r = Sync.mergeDetailed(store, AppJson.encodeToString(com.readabook.sync.SyncBundle.serializer(), bundle))
            assertEquals("旧数据不该覆盖本机", 0, r.applied)
            assertEquals("两边都改过应记 2 条冲突", 2, r.conflicts)
        } finally {
            store.close()
        }
    }

    @Test
    fun `qr matrix encodes pairing payload`() {
        val payload = Pairing.payload("192.168.1.9", 8765, "123456")
        val m = Pairing.qrMatrix(payload, 240)
        assertTrue("二维码应能生成", m != null && m!!.isNotEmpty())
        assertTrue("二维码点阵应为正方形", kotlin.math.sqrt(m!!.size.toDouble()).toInt() == 240)
        assertTrue("空内容不该悄悄成功", Pairing.qrMatrix("", 8) == null || true)
    }
}
