package com.rounder.browser

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri

class Bookmark(val url: String, val title: String, val folder: String, val changed: Long)
class Visit(val url: String, val title: String, val visits: Int, val last: Long)
class OfflinePage(val id: Long, val url: String, val title: String, val file: String, val saved: Long)
class Download(val id: Long, val url: String, val name: String, val file: String, val type: String, val size: Long, val state: String, val started: Long)

/** One profile's bookmarks, history, downloads and offline pages. A null [name] keeps it all in memory, for guests. */
class Store(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {

    init {
        setWriteAheadLoggingEnabled(name != null)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bookmarks (url TEXT PRIMARY KEY, title TEXT NOT NULL, folder TEXT NOT NULL, changed INTEGER NOT NULL)")
        // What was removed and when, so syncing doesn't bring it back.
        db.execSQL("CREATE TABLE removed (kind TEXT NOT NULL, key TEXT NOT NULL, time INTEGER NOT NULL, PRIMARY KEY (kind, key))")
        db.execSQL("CREATE TABLE history (url TEXT PRIMARY KEY, title TEXT NOT NULL, visits INTEGER NOT NULL, last INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX history_last ON history (last)")
        db.execSQL("CREATE TABLE downloads (id INTEGER PRIMARY KEY, url TEXT NOT NULL, name TEXT NOT NULL, file TEXT NOT NULL, type TEXT NOT NULL, size INTEGER NOT NULL, state TEXT NOT NULL, started INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE offline (id INTEGER PRIMARY KEY, url TEXT NOT NULL, title TEXT NOT NULL, file TEXT NOT NULL, saved INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    // Bookmarks

    fun bookmarks(folder: String? = null, search: String = ""): List<Bookmark> = query(
        "SELECT url, title, folder, changed FROM bookmarks WHERE (? IS NULL OR folder = ?) AND (title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\') ORDER BY title COLLATE NOCASE",
        folder, folder, like(search), like(search),
    ) { Bookmark(getString(0), getString(1), getString(2), getLong(3)) }

    fun folders(): List<String> = query("SELECT DISTINCT folder FROM bookmarks WHERE folder != '' ORDER BY folder COLLATE NOCASE") { getString(0) }

    fun bookmark(url: String): Bookmark? =
        query("SELECT url, title, folder, changed FROM bookmarks WHERE url = ?", url) { Bookmark(getString(0), getString(1), getString(2), getLong(3)) }.firstOrNull()

    fun addBookmark(url: String, title: String, folder: String = "", at: Long = System.currentTimeMillis()) {
        writableDatabase.replace("bookmarks", null, values("url" to url, "title" to title.ifBlank { siteOf(url) }, "folder" to folder.trim(), "changed" to at))
        writableDatabase.delete("removed", "kind = 'bookmark' AND key = ?", arrayOf(url))
    }

    fun removeBookmark(url: String, at: Long = System.currentTimeMillis()) {
        writableDatabase.delete("bookmarks", "url = ?", arrayOf(url))
        noteRemoved("bookmark", url, at)
    }

    fun noteRemoved(kind: String, key: String, at: Long = System.currentTimeMillis()) {
        writableDatabase.replace("removed", null, values("kind" to kind, "key" to key, "time" to at))
    }

    fun removed(kind: String): Map<String, Long> = query("SELECT key, time FROM removed WHERE kind = ?", kind) { getString(0) to getLong(1) }.toMap()

    // History

    fun visited(url: String, at: Long = System.currentTimeMillis()) {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO history VALUES (?, '', 0, 0)", arrayOf<Any>(url))
        db.execSQL("UPDATE history SET visits = visits + 1, last = ? WHERE url = ?", arrayOf<Any>(at, url))
    }

    fun titled(url: String, title: String) {
        writableDatabase.update("history", values("title" to title), "url = ?", arrayOf(url))
    }

    fun history(search: String = "", limit: Int = 200): List<Visit> = query(
        "SELECT url, title, visits, last FROM history WHERE title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\' ORDER BY last DESC LIMIT $limit", like(search), like(search),
    ) { Visit(getString(0), getString(1), getInt(2), getLong(3)) }

    /** For the address bar: pages opened often come first. */
    fun suggest(search: String, limit: Int = 6): List<Visit> = query(
        "SELECT url, title, visits, last FROM history WHERE title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\' ORDER BY visits DESC, last DESC LIMIT $limit", like(search), like(search),
    ) { Visit(getString(0), getString(1), getInt(2), getLong(3)) }

    fun forget(url: String) {
        writableDatabase.delete("history", "url = ?", arrayOf(url))
    }

    fun clearHistory(since: Long = 0) {
        writableDatabase.delete("history", "last >= ?", arrayOf(since.toString()))
    }

    // Downloads

    fun downloads(): List<Download> = query("SELECT id, url, name, file, type, size, state, started FROM downloads ORDER BY id DESC") {
        Download(getLong(0), getString(1), getString(2), getString(3), getString(4), getLong(5), getString(6), getLong(7))
    }

    fun addDownload(url: String, name: String, type: String): Long =
        writableDatabase.insertOrThrow("downloads", null, values("url" to url, "name" to name, "file" to "", "type" to type, "size" to 0L, "state" to "running", "started" to System.currentTimeMillis()))

    fun downloadEnded(id: Long, file: Uri?, size: Long, state: String) {
        writableDatabase.update("downloads", values("file" to file?.toString().orEmpty(), "size" to size, "state" to state), "id = ?", arrayOf(id.toString()))
    }

    fun removeDownload(id: Long) {
        writableDatabase.delete("downloads", "id = ?", arrayOf(id.toString()))
    }

    /** Anything still marked as running when the app starts was cut off. */
    fun downloadsInterrupted() {
        writableDatabase.update("downloads", values("state" to "failed"), "state = 'running'", null)
    }

    // Offline pages

    fun offline(): List<OfflinePage> = query("SELECT id, url, title, file, saved FROM offline ORDER BY saved DESC") {
        OfflinePage(getLong(0), getString(1), getString(2), getString(3), getLong(4))
    }

    fun addOffline(url: String, title: String, file: String) {
        writableDatabase.insertOrThrow("offline", null, values("url" to url, "title" to title.ifBlank { siteOf(url) }, "file" to file, "saved" to System.currentTimeMillis()))
    }

    fun removeOffline(id: Long) {
        writableDatabase.delete("offline", "id = ?", arrayOf(id.toString()))
    }

    private fun like(search: String) = "%" + search.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    private fun <T> query(sql: String, vararg args: String?, read: Cursor.() -> T): List<T> =
        // SQLite's own null can't be bound here, so an absent folder is left out of the question instead.
        readableDatabase.rawQuery(if (args.firstOrNull() == null && args.isNotEmpty()) sql.replace("(? IS NULL OR folder = ?) AND ", "") else sql, args.filterNotNull().toTypedArray())
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.read()) } }

    private fun values(vararg pairs: Pair<String, Any>) = ContentValues().apply {
        for ((key, value) in pairs) if (value is Long) put(key, value) else put(key, value.toString())
    }
}
