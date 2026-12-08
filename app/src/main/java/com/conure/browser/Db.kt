// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Entry(val id: Long, val title: String, val url: String, val folder: String = "", val time: Long = 0)

/** All browsing data stays in this app-private database. Nothing is sent anywhere. */
class Db(context: Context) : SQLiteOpenHelper(context, "conure.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY, title TEXT NOT NULL, url TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX history_time ON history(time)")
        db.execSQL("CREATE TABLE bookmarks(id INTEGER PRIMARY KEY, title TEXT NOT NULL, url TEXT NOT NULL UNIQUE, folder TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE shortcuts(id INTEGER PRIMARY KEY, title TEXT NOT NULL, url TEXT NOT NULL)")
        db.execSQL("CREATE TABLE searches(id INTEGER PRIMARY KEY, query TEXT NOT NULL UNIQUE, time INTEGER NOT NULL)")
        listOf(
            "Wikipedia" to "https://www.wikipedia.org",
            "YouTube" to "https://m.youtube.com",
            "GitHub" to "https://github.com",
            "BBC" to "https://www.bbc.com"
        ).forEach { (title, url) ->
            db.insert("shortcuts", null, ContentValues().apply { put("title", title); put("url", url) })
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun addVisit(url: String, title: String) {
        val db = writableDatabase
        val last = history("", 1).firstOrNull()
        val values = ContentValues().apply {
            put("url", url); put("title", title); put("time", System.currentTimeMillis())
        }
        if (last?.url == url) {
            db.update("history", values, "id=?", arrayOf(last.id.toString()))
        } else {
            db.insert("history", null, values)
            db.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY time DESC LIMIT 5000)")
        }
    }

    fun setVisitTitle(url: String, title: String) {
        writableDatabase.update("history", ContentValues().apply { put("title", title) }, "url=?", arrayOf(url))
    }

    fun history(filter: String, limit: Int): List<Entry> {
        val like = "%$filter%"
        return readableDatabase.rawQuery(
            "SELECT id,title,url,time FROM history WHERE title LIKE ? OR url LIKE ? ORDER BY time DESC LIMIT $limit",
            arrayOf(like, like)
        ).list { Entry(it.getLong(0), it.getString(1), it.getString(2), time = it.getLong(3)) }
    }

    fun bookmarks(filter: String = ""): List<Entry> {
        val like = "%$filter%"
        return readableDatabase.rawQuery(
            "SELECT id,title,url,folder FROM bookmarks WHERE title LIKE ? OR url LIKE ? ORDER BY folder, title COLLATE NOCASE",
            arrayOf(like, like)
        ).list { Entry(it.getLong(0), it.getString(1), it.getString(2), it.getString(3)) }
    }

    fun isBookmarked(url: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM bookmarks WHERE url=?", arrayOf(url)).use { it.moveToFirst() }

    /** Adds a bookmark when id is 0, otherwise edits it. */
    fun saveBookmark(id: Long, title: String, url: String, folder: String) {
        val values = ContentValues().apply { put("title", title); put("url", url); put("folder", folder) }
        val db = writableDatabase
        if (id == 0L) {
            db.insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            db.updateWithOnConflict("bookmarks", values, "id=?", arrayOf(id.toString()), SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun removeBookmark(url: String) {
        writableDatabase.delete("bookmarks", "url=?", arrayOf(url))
    }

    fun shortcuts(): List<Entry> = readableDatabase
        .rawQuery("SELECT id,title,url FROM shortcuts ORDER BY id", null)
        .list { Entry(it.getLong(0), it.getString(1), it.getString(2)) }

    fun saveShortcut(id: Long, title: String, url: String) {
        val values = ContentValues().apply { put("title", title); put("url", url) }
        if (id == 0L) writableDatabase.insert("shortcuts", null, values)
        else writableDatabase.update("shortcuts", values, "id=?", arrayOf(id.toString()))
    }

    fun addSearch(query: String) {
        val values = ContentValues().apply { put("query", query); put("time", System.currentTimeMillis()) }
        writableDatabase.insertWithOnConflict("searches", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun searches(): List<Entry> = readableDatabase
        .rawQuery("SELECT id,query,time FROM searches ORDER BY time DESC LIMIT 300", null)
        .list { Entry(it.getLong(0), it.getString(1), "", time = it.getLong(2)) }

    fun delete(table: String, id: Long) {
        writableDatabase.delete(table, "id=?", arrayOf(id.toString()))
    }

    fun clear(table: String) {
        writableDatabase.delete(table, null, null)
    }

    private fun <T> Cursor.list(map: (Cursor) -> T): List<T> = use {
        val out = ArrayList<T>()
        while (moveToNext()) out.add(map(this))
        out
    }
}
