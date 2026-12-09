// SPDX-License-Identifier: Apache-2.0
package com.readabook.android

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.readabook.model.AppJson
import com.readabook.model.Book
import com.readabook.model.BookSource
import com.readabook.model.Bookmark
import com.readabook.model.Chapter
import com.readabook.model.Progress
import com.readabook.model.Settings

/** 本地库：和桌面端字段保持一致的子集，够手机端跑通书架、目录、正文与进度。 */
class Store(context: Context) {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, "readabook.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE source(id TEXT PRIMARY KEY, name TEXT, json TEXT)")
            db.execSQL("CREATE TABLE book(id TEXT PRIMARY KEY, title TEXT, last_read INTEGER, json TEXT)")
            db.execSQL("CREATE TABLE chapter(book_id TEXT, idx INTEGER, title TEXT, url TEXT, volume INTEGER, PRIMARY KEY(book_id, idx))")
            db.execSQL("CREATE TABLE progress(book_id TEXT PRIMARY KEY, idx INTEGER, off INTEGER, pct REAL, updated INTEGER)")
            db.execSQL("CREATE TABLE cache(book_id TEXT, idx INTEGER, text TEXT, PRIMARY KEY(book_id, idx))")
            db.execSQL("CREATE TABLE bookmark(id TEXT PRIMARY KEY, book_id TEXT, idx INTEGER, off INTEGER, label TEXT, created INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }

    private val prefs = context.getSharedPreferences("readabook", Context.MODE_PRIVATE)

    // ---------------- 设置 ----------------

    fun settings(): Settings = prefs.getString("settings", null)
        ?.let { runCatching { AppJson.decodeFromString(Settings.serializer(), it) }.getOrNull() }
        ?: Settings()

    fun saveSettings(s: Settings) {
        prefs.edit().putString("settings", AppJson.encodeToString(Settings.serializer(), s)).apply()
    }

    // ---------------- 书源 ----------------

    fun allSources(): List<BookSource> = helper.readableDatabase
        .rawQuery("SELECT json FROM source ORDER BY name", null).use { c ->
            buildList {
                while (c.moveToNext()) runCatching {
                    AppJson.decodeFromString(BookSource.serializer(), c.getString(0))
                }.getOrNull()?.let(::add)
            }
        }

    fun saveSource(s: BookSource) {
        val cv = ContentValues().apply {
            put("id", s.localId); put("name", s.name)
            put("json", AppJson.encodeToString(BookSource.serializer(), s))
        }
        helper.writableDatabase.insertWithOnConflict("source", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteSource(id: String) {
        helper.writableDatabase.delete("source", "id=?", arrayOf(id))
        helper.writableDatabase.delete("book", "json LIKE ?", arrayOf("%\"sourceId\":\"$id\"%"))
    }

    // ---------------- 书架 ----------------

    fun allBooks(): List<Book> = helper.readableDatabase
        .rawQuery("SELECT json FROM book ORDER BY last_read DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) runCatching {
                    AppJson.decodeFromString(Book.serializer(), c.getString(0))
                }.getOrNull()?.let(::add)
            }
        }

    fun saveBook(b: Book) {
        val cv = ContentValues().apply {
            put("id", b.id); put("title", b.title); put("last_read", b.lastReadAt)
            put("json", AppJson.encodeToString(Book.serializer(), b))
        }
        helper.writableDatabase.insertWithOnConflict("book", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteBook(id: String) {
        val db = helper.writableDatabase
        listOf("book", "chapter", "progress", "cache", "bookmark").forEach { t ->
            db.delete(t, if (t == "book") "id=?" else "book_id=?", arrayOf(id))
        }
    }

    fun chapters(bookId: String): List<Chapter> = helper.readableDatabase
        .rawQuery("SELECT idx,title,url,volume FROM chapter WHERE book_id=? ORDER BY idx", arrayOf(bookId)).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Chapter(bookId, c.getInt(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3) == 1)
                )
            }
        }

    fun saveChapters(bookId: String, list: List<Chapter>) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("chapter", "book_id=?", arrayOf(bookId))
            list.forEach { ch ->
                val cv = ContentValues().apply {
                    put("book_id", bookId); put("idx", ch.index); put("title", ch.title)
                    put("url", ch.url); put("volume", if (ch.volume) 1 else 0)
                }
                db.insertWithOnConflict("chapter", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun progress(bookId: String): Progress? = helper.readableDatabase
        .rawQuery("SELECT idx,off,pct,updated FROM progress WHERE book_id=?", arrayOf(bookId)).use { c ->
            if (c.moveToNext()) Progress(bookId, c.getInt(0), c.getInt(1), percent = c.getFloat(2),
                deviceId = "android", updatedAt = c.getLong(3)) else null
        }

    fun saveProgress(p: Progress) {
        val cv = ContentValues().apply {
            put("book_id", p.bookId); put("idx", p.chapterIndex); put("off", p.charOffset)
            put("pct", p.percent); put("updated", p.updatedAt)
        }
        helper.writableDatabase.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun cache(bookId: String, idx: Int): String? = helper.readableDatabase
        .rawQuery("SELECT text FROM cache WHERE book_id=? AND idx=?", arrayOf(bookId, idx.toString())).use { c ->
            if (c.moveToNext()) c.getString(0) else null
        }

    fun putCache(bookId: String, idx: Int, text: String) {
        val cv = ContentValues().apply { put("book_id", bookId); put("idx", idx); put("text", text) }
        helper.writableDatabase.insertWithOnConflict("cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun bookmarks(bookId: String): List<Bookmark> = helper.readableDatabase
        .rawQuery("SELECT id,idx,off,label,created FROM bookmark WHERE book_id=? ORDER BY idx,off", arrayOf(bookId)).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Bookmark(c.getString(0), bookId, c.getInt(1), c.getInt(2), c.getString(3) ?: "", c.getLong(4))
                )
            }
        }

    fun saveBookmark(b: Bookmark) {
        val cv = ContentValues().apply {
            put("id", b.id); put("book_id", b.bookId); put("idx", b.chapterIndex)
            put("off", b.charOffset); put("label", b.label); put("created", b.createdAt)
        }
        helper.writableDatabase.insertWithOnConflict("bookmark", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteBookmark(id: String) {
        helper.writableDatabase.delete("bookmark", "id=?", arrayOf(id))
    }
}
