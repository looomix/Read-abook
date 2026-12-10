// SPDX-License-Identifier: Apache-2.0
package com.readabook.store

import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookSource
import com.readabook.model.Chapter
import com.readabook.model.Note
import com.readabook.model.Progress
import com.readabook.model.Settings
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import kotlinx.serialization.Serializable

/** 本地库：书源、书架、章节、进度、笔记、缓存、变更日志。 */
class Store(val dir: File) {

    private val conn: Connection

    init {
        dir.mkdirs()
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite:${File(dir, "readabook.db").absolutePath}")
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
        }
        migrate()
    }

    private fun migrate() {
        exec(
            """
            CREATE TABLE IF NOT EXISTS source(
                id TEXT PRIMARY KEY, name TEXT, group_name TEXT, enabled INTEGER,
                health TEXT, last_check INTEGER, json TEXT
            );
            CREATE TABLE IF NOT EXISTS book(
                id TEXT PRIMARY KEY, title TEXT, author TEXT, kind TEXT, source_id TEXT,
                group_name TEXT, last_read INTEGER, json TEXT
            );
            CREATE TABLE IF NOT EXISTS chapter(
                book_id TEXT, idx INTEGER, title TEXT, url TEXT,
                volume INTEGER DEFAULT 0, words INTEGER DEFAULT 0, html_path TEXT DEFAULT '',
                PRIMARY KEY(book_id, idx)
            );
            CREATE TABLE IF NOT EXISTS progress(
                book_id TEXT PRIMARY KEY, idx INTEGER, off INTEGER, hash TEXT,
                pct REAL, updated INTEGER, device TEXT
            );
            CREATE TABLE IF NOT EXISTS note(
                id TEXT PRIMARY KEY, book_id TEXT, idx INTEGER, json TEXT, created INTEGER
            );
            CREATE TABLE IF NOT EXISTS setting(k TEXT PRIMARY KEY, v TEXT);
            CREATE TABLE IF NOT EXISTS change_log(
                rev INTEGER PRIMARY KEY AUTOINCREMENT, entity TEXT, entity_id TEXT,
                payload TEXT, device TEXT, created INTEGER
            );
            CREATE TABLE IF NOT EXISTS content_cache(
                book_id TEXT, idx INTEGER, text TEXT, PRIMARY KEY(book_id, idx)
            );
            CREATE TABLE IF NOT EXISTS reading_stat(
                day TEXT PRIMARY KEY, chars INTEGER, ms INTEGER
            );
            CREATE TABLE IF NOT EXISTS bookmark(
                id TEXT PRIMARY KEY, book_id TEXT, idx INTEGER, off INTEGER, label TEXT, created INTEGER
            );
            CREATE TABLE IF NOT EXISTS ai_chunk(
                book_id TEXT, idx INTEGER, chunk INTEGER, text TEXT, vec TEXT, model TEXT,
                PRIMARY KEY(book_id, idx, chunk)
            );
            CREATE TABLE IF NOT EXISTS character_card(
                id TEXT PRIMARY KEY, book_id TEXT, name TEXT, idx INTEGER, json TEXT, created INTEGER
            );
            CREATE TABLE IF NOT EXISTS sync_state(k TEXT PRIMARY KEY, v TEXT);
            CREATE TABLE IF NOT EXISTS subscription(
                url TEXT PRIMARY KEY, name TEXT, enabled INTEGER, last_fetch INTEGER, count INTEGER
            );
            CREATE TABLE IF NOT EXISTS sync_conflict(
                id TEXT PRIMARY KEY, entity TEXT, label TEXT, local TEXT, remote TEXT, created INTEGER
            );
            CREATE TABLE IF NOT EXISTS skill(
                id TEXT PRIMARY KEY, name TEXT, prompt TEXT, builtin INTEGER
            );
            """.trimIndent()
        )
        // 老库升级：章节的卷/字数/EPUB HTML 路径是后加的字段，缺列就补，不丢历史数据
        ensureColumn("chapter", "volume", "INTEGER DEFAULT 0")
        ensureColumn("chapter", "words", "INTEGER DEFAULT 0")
        ensureColumn("chapter", "html_path", "TEXT DEFAULT ''")
    }

    private fun ensureColumn(table: String, column: String, ddl: String) {
        val exists = runCatching {
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info($table)").use { rs ->
                    var found = false
                    while (rs.next()) if (rs.getString("name") == column) found = true
                    found
                }
            }
        }.getOrDefault(true)
        if (!exists) runCatching { exec("ALTER TABLE $table ADD COLUMN $column $ddl") }
    }

    /** SQLite JDBC 单次 execute 只执行第一条语句，这里按分号拆分逐条执行。 */
    private fun exec(sql: String) = conn.createStatement().use { st ->
        sql.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { st.execute(it) }
    }

    @Synchronized
    fun allSources(): List<BookSource> = conn.prepareStatement("SELECT json FROM source ORDER BY name").use { ps ->
        ps.executeQuery().use { rs ->
            buildList { while (rs.next()) runCatching { AppJson.decodeFromString(BookSource.serializer(), rs.getString(1)) }.getOrNull()?.let(::add) }
        }
    }

    @Synchronized
    fun saveSource(s: BookSource) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO source(id,name,group_name,enabled,health,last_check,json) VALUES(?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, s.localId)
            ps.setString(2, s.name)
            ps.setString(3, s.group ?: "默认")
            ps.setInt(4, if (s.enabled) 1 else 0)
            ps.setString(5, s.health)
            ps.setLong(6, s.lastCheckAt)
            ps.setString(7, AppJson.encodeToString(BookSource.serializer(), s))
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteSource(id: String) {
        // 以前只删 source/book 两行，章节、缓存、笔记、进度全成了孤儿数据
        val bookIds = mutableListOf<String>()
        conn.prepareStatement("SELECT id FROM book WHERE source_id=?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> while (rs.next()) bookIds += rs.getString(1) }
        }
        bookIds.forEach { deleteBook(it) }
        conn.prepareStatement("DELETE FROM source WHERE id=?").use { it.setString(1, id); it.executeUpdate() }
    }

    @Synchronized
    fun allBooks(): List<Book> = conn.prepareStatement("SELECT json FROM book ORDER BY last_read DESC, title").use { ps ->
        ps.executeQuery().use { rs ->
            buildList { while (rs.next()) runCatching { AppJson.decodeFromString(Book.serializer(), rs.getString(1)) }.getOrNull()?.let(::add) }
        }
    }

    @Synchronized
    fun findBook(id: String): Book? = conn.prepareStatement("SELECT json FROM book WHERE id=?").use { ps ->
        ps.setString(1, id)
        ps.executeQuery().use { rs -> if (rs.next()) runCatching { AppJson.decodeFromString(Book.serializer(), rs.getString(1)) }.getOrNull() else null }
    }

    @Synchronized
    fun saveBook(b: Book) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO book(id,title,author,kind,source_id,group_name,last_read,json) VALUES(?,?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, b.id); ps.setString(2, b.title); ps.setString(3, b.author)
            ps.setString(4, b.kind.name); ps.setString(5, b.sourceId); ps.setString(6, b.groupId)
            ps.setLong(7, b.lastReadAt)
            ps.setString(8, AppJson.encodeToString(Book.serializer(), b))
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteBook(id: String) {
        listOf("book", "chapter", "progress", "note", "content_cache", "ai_chunk", "bookmark", "character_card").forEach { t ->
            conn.prepareStatement("DELETE FROM $t WHERE ${if (t == "book") "id" else "book_id"}=?").use { it.setString(1, id); it.executeUpdate() }
        }
    }

    @Synchronized
    fun chapters(bookId: String): List<Chapter> =
        conn.prepareStatement(
            "SELECT idx,title,url,volume,words,html_path FROM chapter WHERE book_id=? ORDER BY idx"
        ).use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        Chapter(
                            bookId, rs.getInt(1), rs.getString(2), rs.getString(3),
                            volume = rs.getInt(4) != 0,
                            wordCount = rs.getInt(5),
                            htmlPath = rs.getString(6).orEmpty()
                        )
                    )
                }
            }
        }

    @Synchronized
    fun saveChapters(bookId: String, list: List<Chapter>) {
        conn.autoCommit = false
        try {
            conn.prepareStatement("DELETE FROM chapter WHERE book_id=?").use { it.setString(1, bookId); it.executeUpdate() }
            conn.prepareStatement(
                "INSERT INTO chapter(book_id,idx,title,url,volume,words,html_path) VALUES(?,?,?,?,?,?,?)"
            ).use { ps ->
                list.forEach {
                    ps.setString(1, it.bookId); ps.setInt(2, it.index); ps.setString(3, it.title); ps.setString(4, it.url)
                    ps.setInt(5, if (it.volume) 1 else 0); ps.setInt(6, it.wordCount); ps.setString(7, it.htmlPath)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
        } finally {
            conn.autoCommit = true
        }
    }

    @Synchronized
    fun progress(bookId: String): Progress? =
        conn.prepareStatement("SELECT idx,off,hash,pct,updated,device FROM progress WHERE book_id=?").use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                if (rs.next()) Progress(bookId, rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getFloat(4), rs.getString(6), rs.getLong(5)) else null
            }
        }

    @Synchronized
    fun saveProgress(p: Progress) {
        conn.prepareStatement("INSERT OR REPLACE INTO progress(book_id,idx,off,hash,pct,updated,device) VALUES(?,?,?,?,?,?,?)").use { ps ->
            ps.setString(1, p.bookId); ps.setInt(2, p.chapterIndex); ps.setInt(3, p.charOffset)
            ps.setString(4, p.paraHash); ps.setFloat(5, p.percent); ps.setLong(6, p.updatedAt); ps.setString(7, p.deviceId)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun notes(bookId: String): List<Note> =
        conn.prepareStatement("SELECT json FROM note WHERE book_id=? ORDER BY idx, created").use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) runCatching { AppJson.decodeFromString(Note.serializer(), rs.getString(1)) }.getOrNull()?.let(::add) }
            }
        }

    @Synchronized
    fun saveNote(n: Note) {
        conn.prepareStatement("INSERT OR REPLACE INTO note(id,book_id,idx,json,created) VALUES(?,?,?,?,?)").use { ps ->
            ps.setString(1, n.id); ps.setString(2, n.bookId); ps.setInt(3, n.chapterIndex)
            ps.setString(4, AppJson.encodeToString(Note.serializer(), n)); ps.setLong(5, n.createdAt)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteNote(id: String) {
        conn.prepareStatement("DELETE FROM note WHERE id=?").use { it.setString(1, id); it.executeUpdate() }
    }

    @Synchronized
    fun cache(bookId: String, idx: Int): String? =
        conn.prepareStatement("SELECT text FROM content_cache WHERE book_id=? AND idx=?").use { ps ->
            ps.setString(1, bookId); ps.setInt(2, idx)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }

    @Synchronized
    fun putCache(bookId: String, idx: Int, text: String) {
        conn.prepareStatement("INSERT OR REPLACE INTO content_cache(book_id,idx,text) VALUES(?,?,?)").use { ps ->
            ps.setString(1, bookId); ps.setInt(2, idx); ps.setString(3, text); ps.executeUpdate()
        }
    }

    /** 整本导入时上千章逐条写库会明显拖慢导入，这里合成一个事务。 */
    @Synchronized
    fun putCacheBatch(bookId: String, items: List<Pair<Int, String>>) {
        if (items.isEmpty()) return
        conn.autoCommit = false
        try {
            conn.prepareStatement("INSERT OR REPLACE INTO content_cache(book_id,idx,text) VALUES(?,?,?)").use { ps ->
                items.forEach { (idx, text) ->
                    ps.setString(1, bookId); ps.setInt(2, idx); ps.setString(3, text); ps.addBatch()
                }
                ps.executeBatch()
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
        } finally {
            conn.autoCommit = true
        }
    }

    /** 备份前把 WAL 落盘，否则只拷 .db 会丢掉最近写入的内容。 */
    @Synchronized
    fun checkpoint() {
        runCatching {
            conn.createStatement().use { it.execute("PRAGMA wal_checkpoint(TRUNCATE)") }
        }
    }

    @Synchronized
    fun loadSettings(): Settings =
        conn.prepareStatement("SELECT v FROM setting WHERE k='main'").use { ps ->
            ps.executeQuery().use { rs ->
                if (rs.next()) runCatching { AppJson.decodeFromString(Settings.serializer(), rs.getString(1)) }.getOrDefault(Settings())
                else Settings()
            }
        }

    @Synchronized
    fun saveSettings(s: Settings) {
        conn.prepareStatement("INSERT OR REPLACE INTO setting(k,v) VALUES('main',?)").use { ps ->
            ps.setString(1, AppJson.encodeToString(Settings.serializer(), s)); ps.executeUpdate()
        }
    }

    @Synchronized
    fun appendChange(entity: String, entityId: String, payload: String, device: String) {
        conn.prepareStatement("INSERT INTO change_log(entity,entity_id,payload,device,created) VALUES(?,?,?,?,?)").use { ps ->
            ps.setString(1, entity); ps.setString(2, entityId); ps.setString(3, payload)
            ps.setString(4, device); ps.setLong(5, System.currentTimeMillis()); ps.executeUpdate()
        }
    }

    /** 带实体类型的增量读取，供局域网增量同步使用。 */
    @Synchronized
    fun changesSinceFull(rev: Long): List<Triple<Long, String, String>> =
        conn.prepareStatement("SELECT rev,entity,payload FROM change_log WHERE rev>? ORDER BY rev LIMIT 2000").use { ps ->
            ps.setLong(1, rev)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(Triple(rs.getLong(1), rs.getString(2), rs.getString(3))) }
            }
        }

    @Synchronized
    fun putAiChunks(bookId: String, idx: Int, chunks: List<Triple<Int, String, String>>, model: String = "") {
        conn.autoCommit = false
        try {
            conn.prepareStatement("DELETE FROM ai_chunk WHERE book_id=? AND idx=?").use { it.setString(1, bookId); it.setInt(2, idx); it.executeUpdate() }
            conn.prepareStatement("INSERT INTO ai_chunk(book_id,idx,chunk,text,vec,model) VALUES(?,?,?,?,?,?)").use { ps ->
                chunks.forEach { (i, text, vec) ->
                    ps.setString(1, bookId); ps.setInt(2, idx); ps.setInt(3, i); ps.setString(4, text); ps.setString(5, vec); ps.setString(6, model)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
        } finally {
            conn.autoCommit = true
        }
    }

    @Synchronized
    fun aiChunks(bookId: String, maxIdx: Int): List<Triple<Int, String, String>> =
        conn.prepareStatement("SELECT idx,text,vec FROM ai_chunk WHERE book_id=? AND idx<=? ORDER BY idx,chunk").use { ps ->
            ps.setString(1, bookId); ps.setInt(2, maxIdx)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(Triple(rs.getInt(1), rs.getString(2), rs.getString(3))) }
            }
        }

    // ---------------- 阅读统计 ----------------

    private fun today(): String = java.time.LocalDate.now().toString()

    @Synchronized
    fun addReading(chars: Int, ms: Long) {
        if (chars <= 0 && ms <= 0) return
        conn.prepareStatement(
            "INSERT INTO reading_stat(day,chars,ms) VALUES(?,?,?) " +
                "ON CONFLICT(day) DO UPDATE SET chars=chars+?, ms=ms+?"
        ).use { ps ->
            ps.setString(1, today()); ps.setInt(2, chars); ps.setLong(3, ms)
            ps.setInt(4, chars); ps.setLong(5, ms)
            ps.executeUpdate()
        }
    }

    /** 返回最近 n 天（含今天）的 (日期, 字数, 毫秒)，按日期升序。 */
    @Synchronized
    fun readingStats(days: Int = 7): List<Triple<String, Int, Long>> =
        conn.prepareStatement("SELECT day,chars,ms FROM reading_stat ORDER BY day DESC LIMIT ?").use { ps ->
            ps.setInt(1, days)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(Triple(rs.getString(1), rs.getInt(2), rs.getLong(3))) }.reversed()
            }
        }

    // ---------------- 书签 ----------------

    @Synchronized
    fun bookmarks(bookId: String): List<com.readabook.model.Bookmark> =
        conn.prepareStatement("SELECT id,idx,off,label,created FROM bookmark WHERE book_id=? ORDER BY idx, off").use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        com.readabook.model.Bookmark(
                            id = rs.getString(1), bookId = bookId, chapterIndex = rs.getInt(2),
                            charOffset = rs.getInt(3), label = rs.getString(4) ?: "", createdAt = rs.getLong(5)
                        )
                    )
                }
            }
        }

    @Synchronized
    fun saveBookmark(b: com.readabook.model.Bookmark) {
        conn.prepareStatement("INSERT OR REPLACE INTO bookmark(id,book_id,idx,off,label,created) VALUES(?,?,?,?,?,?)").use { ps ->
            ps.setString(1, b.id); ps.setString(2, b.bookId); ps.setInt(3, b.chapterIndex)
            ps.setInt(4, b.charOffset); ps.setString(5, b.label); ps.setLong(6, b.createdAt)
            ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteBookmark(id: String) {
        conn.prepareStatement("DELETE FROM bookmark WHERE id=?").use { it.setString(1, id); it.executeUpdate() }
    }

    // ---------------- 人物卡 ----------------

    @Synchronized
    fun saveCharacters(bookId: String, list: List<com.readabook.model.CharacterCard>) {
        conn.autoCommit = false
        try {
            list.forEach { c ->
                conn.prepareStatement(
                    "INSERT OR REPLACE INTO character_card(id,book_id,name,idx,json,created) VALUES(?,?,?,?,?,?)"
                ).use { ps ->
                    ps.setString(1, c.id); ps.setString(2, c.bookId); ps.setString(3, c.name)
                    ps.setInt(4, c.chapterIndex)
                    ps.setString(5, AppJson.encodeToString(com.readabook.model.CharacterCard.serializer(), c))
                    ps.setLong(6, c.createdAt)
                    ps.executeUpdate()
                }
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
        } finally {
            conn.autoCommit = true
        }
    }

    @Synchronized
    fun characters(bookId: String): List<com.readabook.model.CharacterCard> =
        conn.prepareStatement("SELECT json FROM character_card WHERE book_id=? ORDER BY idx, name").use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) runCatching {
                        AppJson.decodeFromString(com.readabook.model.CharacterCard.serializer(), rs.getString(1))
                    }.getOrNull()?.let(::add)
                }
            }
        }

    // ---------------- 同步游标 ----------------

    @Synchronized
    fun getState(key: String): String? =
        conn.prepareStatement("SELECT v FROM sync_state WHERE k=?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }

    @Synchronized
    fun putState(key: String, value: String) {
        conn.prepareStatement("INSERT OR REPLACE INTO sync_state(k,v) VALUES(?,?)").use { ps ->
            ps.setString(1, key); ps.setString(2, value); ps.executeUpdate()
        }
    }

    // ---------------- 体量与游标 ----------------

    @Synchronized
    fun cacheStats(): Pair<Int, Long> = conn.prepareStatement("SELECT COUNT(*), COALESCE(SUM(LENGTH(text)),0) FROM content_cache").use { ps ->
        ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) to rs.getLong(2) else 0 to 0L }
    }

    @Synchronized
    fun lastRev(): Long = conn.prepareStatement("SELECT COALESCE(MAX(rev),0) FROM change_log").use { ps ->
        ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
    }


    // ---------------- 书源订阅 ----------------

    @Serializable
    data class Subscription(val url: String, val name: String, val enabled: Boolean, val lastFetch: Long, val count: Int)

    @Synchronized
    fun subscriptions(): List<Subscription> =
        conn.prepareStatement("SELECT url,name,enabled,last_fetch,count FROM subscription ORDER BY name").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(Subscription(rs.getString(1), rs.getString(2), rs.getInt(3) == 1, rs.getLong(4), rs.getInt(5)))
                }
            }
        }

    @Synchronized
    fun saveSubscription(s: Subscription) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO subscription(url,name,enabled,last_fetch,count) VALUES(?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, s.url); ps.setString(2, s.name); ps.setInt(3, if (s.enabled) 1 else 0)
            ps.setLong(4, s.lastFetch); ps.setInt(5, s.count); ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteSubscription(url: String) {
        conn.prepareStatement("DELETE FROM subscription WHERE url=?").use { it.setString(1, url); it.executeUpdate() }
    }

    // ---------------- 同步冲突 ----------------

    @Synchronized
    fun conflicts(): List<com.readabook.model.SyncConflict> =
        conn.prepareStatement("SELECT id,entity,label,local,remote,created FROM sync_conflict ORDER BY created DESC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        com.readabook.model.SyncConflict(
                            rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getLong(6)
                        )
                    )
                }
            }
        }

    @Synchronized
    fun saveConflict(c: com.readabook.model.SyncConflict) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO sync_conflict(id,entity,label,local,remote,created) VALUES(?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, c.id); ps.setString(2, c.entity); ps.setString(3, c.label)
            ps.setString(4, c.local); ps.setString(5, c.remote); ps.setLong(6, c.at); ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteConflict(id: String) {
        conn.prepareStatement("DELETE FROM sync_conflict WHERE id=?").use { it.setString(1, id); it.executeUpdate() }
    }

    // ---------------- AI 技能 ----------------

    @Synchronized
    fun skills(): List<com.readabook.model.AiSkill> =
        conn.prepareStatement("SELECT id,name,prompt,builtin FROM skill ORDER BY builtin DESC,name").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        com.readabook.model.AiSkill(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4) == 1)
                    )
                }
            }
        }

    @Synchronized
    fun saveSkill(s: com.readabook.model.AiSkill) {
        conn.prepareStatement("INSERT OR REPLACE INTO skill(id,name,prompt,builtin) VALUES(?,?,?,?)").use { ps ->
            ps.setString(1, s.id); ps.setString(2, s.name); ps.setString(3, s.prompt)
            ps.setInt(4, if (s.builtin) 1 else 0); ps.executeUpdate()
        }
    }

    @Synchronized
    fun deleteSkill(id: String) {
        conn.prepareStatement("DELETE FROM skill WHERE id=?").use { it.setString(1, id); it.executeUpdate() }
    }

    @Synchronized
    fun highlights(bookId: String): List<com.readabook.model.Note> =
        conn.prepareStatement("SELECT json FROM note WHERE book_id=? ORDER BY idx,created").use { ps ->
            ps.setString(1, bookId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) runCatching {
                        AppJson.decodeFromString(com.readabook.model.Note.serializer(), rs.getString(1))
                    }.getOrNull()?.takeIf { it.kind == "highlight" }?.let(::add)
                }
            }
        }

    @Synchronized
    fun clearCache() {
        conn.createStatement().use { it.execute("DELETE FROM content_cache") }
    }

    @Synchronized
    fun close() {
        runCatching { conn.close() }
    }
}
