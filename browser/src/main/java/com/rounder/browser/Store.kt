package com.rounder.browser

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class Bookmark(val url: String, val title: String, val folder: String, val changed: Long)
class Visit(val url: String, val title: String, val visits: Int, val last: Long)
class OfflinePage(val id: Long, val url: String, val title: String, val file: String, val saved: Long)
class Download(val id: Long, val url: String, val name: String, val file: String, val type: String, val size: Long, val state: String, val started: Long)

/**
 * One profile's bookmarks, history, downloads and offline pages. A null [name] keeps it all in memory: for guests, and
 * with [locked], the file it is then read from and written to, never in the open.
 */
class Store(context: Context, name: String?, private val locked: File? = null) : SQLiteOpenHelper(context, name, null, 1) {
    private val writer = if (locked != null) Executors.newSingleThreadExecutor() else null
    private val waiting = AtomicBoolean()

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
        val locked = locked ?: return
        try {
            Safe.read(locked)?.let { fill(db, it) }
        } catch (_: Exception) {
            // Set aside rather than written over, in case it is only unreadable for now.
            runCatching { locked.copyTo(File(locked.path + ".unreadable"), overwrite = true) }
            for (table in TABLES) db.delete(table, null, null)
        }
    }

    // Kept locked

    private fun edit(): SQLiteDatabase {
        if (writer != null && waiting.compareAndSet(false, true)) Browser.main.postDelayed({ flush() }, 2000)
        return writableDatabase
    }

    /** Writes down what changed, without holding anyone up. */
    fun flush() {
        if (writer == null || writer.isShutdown || !waiting.compareAndSet(true, false)) return
        writer.execute { runCatching { Safe.write(locked!!, everything(), locked = true) } }
    }

    override fun close() {
        flush()
        writer?.run { shutdown(); awaitTermination(5, TimeUnit.SECONDS) }
        super.close()
    }

    /** Every table, one after the other. */
    fun everything(): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        for (table in TABLES) readableDatabase.rawQuery("SELECT * FROM $table", null).use { cursor ->
            out.writeInt(cursor.columnCount)
            for (i in 0 until cursor.columnCount) out.writeUTF(cursor.getColumnName(i))
            while (cursor.moveToNext()) {
                out.writeBoolean(true)
                for (i in 0 until cursor.columnCount) if (cursor.getType(i) == Cursor.FIELD_TYPE_INTEGER) { out.writeByte(1); out.writeLong(cursor.getLong(i)) } else {
                    val text = cursor.getString(i).orEmpty().toByteArray()
                    out.writeByte(2)
                    out.writeInt(text.size)
                    out.write(text)
                }
            }
            out.writeBoolean(false)
        }
        return bytes.toByteArray()
    }

    /** Takes over what [everything] of another store gave. */
    fun fill(all: ByteArray) = writableDatabase.run {
        beginTransaction()
        try {
            for (table in TABLES) delete(table, null, null)
            fill(this, all)
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    private fun fill(db: SQLiteDatabase, all: ByteArray) {
        val data = DataInputStream(ByteArrayInputStream(all))
        for (table in TABLES) {
            val columns = List(data.readInt()) { data.readUTF() }
            db.compileStatement("INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})").use { row ->
                while (data.readBoolean()) {
                    for (i in 1..columns.size) if (data.readByte().toInt() == 1) row.bindLong(i, data.readLong()) else row.bindString(i, String(ByteArray(data.readInt()).also(data::readFully)))
                    row.executeInsert()
                }
            }
        }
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
        edit().replace("bookmarks", null, values("url" to url, "title" to title.ifBlank { siteOf(url) }, "folder" to folder.trim(), "changed" to at))
        edit().delete("removed", "kind = 'bookmark' AND key = ?", arrayOf(url))
    }

    fun removeBookmark(url: String, at: Long = System.currentTimeMillis()) {
        edit().delete("bookmarks", "url = ?", arrayOf(url))
        noteRemoved("bookmark", url, at)
    }

    fun noteRemoved(kind: String, key: String, at: Long = System.currentTimeMillis()) {
        edit().replace("removed", null, values("kind" to kind, "key" to key, "time" to at))
    }

    fun removed(kind: String): Map<String, Long> = query("SELECT key, time FROM removed WHERE kind = ?", kind) { getString(0) to getLong(1) }.toMap()

    // History

    fun visited(url: String, at: Long = System.currentTimeMillis()) {
        val db = edit()
        db.execSQL("INSERT OR IGNORE INTO history VALUES (?, '', 0, 0)", arrayOf<Any>(url))
        db.execSQL("UPDATE history SET visits = visits + 1, last = ? WHERE url = ?", arrayOf<Any>(at, url))
    }

    fun titled(url: String, title: String) {
        edit().update("history", values("title" to title), "url = ?", arrayOf(url))
    }

    fun history(search: String = "", limit: Int = 200): List<Visit> = query(
        "SELECT url, title, visits, last FROM history WHERE title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\' ORDER BY last DESC LIMIT $limit", like(search), like(search),
    ) { Visit(getString(0), getString(1), getInt(2), getLong(3)) }

    /** For the address bar: pages opened often come first. */
    fun suggest(search: String, limit: Int = 6): List<Visit> = query(
        "SELECT url, title, visits, last FROM history WHERE title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\' ORDER BY visits DESC, last DESC LIMIT $limit", like(search), like(search),
    ) { Visit(getString(0), getString(1), getInt(2), getLong(3)) }

    fun forget(url: String) {
        edit().delete("history", "url = ?", arrayOf(url))
    }

    fun clearHistory(since: Long = 0) {
        edit().delete("history", "last >= ?", arrayOf(since.toString()))
    }

    // Downloads

    fun downloads(): List<Download> = query("SELECT id, url, name, file, type, size, state, started FROM downloads ORDER BY id DESC") {
        Download(getLong(0), getString(1), getString(2), getString(3), getString(4), getLong(5), getString(6), getLong(7))
    }

    fun addDownload(url: String, name: String, type: String): Long =
        edit().insertOrThrow("downloads", null, values("url" to url, "name" to name, "file" to "", "type" to type, "size" to 0L, "state" to "running", "started" to System.currentTimeMillis()))

    fun downloadEnded(id: Long, file: Uri?, size: Long, state: String) {
        edit().update("downloads", values("file" to file?.toString().orEmpty(), "size" to size, "state" to state), "id = ?", arrayOf(id.toString()))
    }

    fun removeDownload(id: Long) {
        edit().delete("downloads", "id = ?", arrayOf(id.toString()))
    }

    /** Anything still marked as running when the app starts was cut off. */
    fun downloadsInterrupted() {
        edit().update("downloads", values("state" to "failed"), "state = 'running'", null)
    }

    // Offline pages

    fun offline(): List<OfflinePage> = query("SELECT id, url, title, file, saved FROM offline ORDER BY saved DESC") {
        OfflinePage(getLong(0), getString(1), getString(2), getString(3), getLong(4))
    }

    fun addOffline(url: String, title: String, file: String) {
        edit().insertOrThrow("offline", null, values("url" to url, "title" to title.ifBlank { siteOf(url) }, "file" to file, "saved" to System.currentTimeMillis()))
    }

    fun removeOffline(id: Long) {
        edit().delete("offline", "id = ?", arrayOf(id.toString()))
    }

    private fun like(search: String) = "%" + search.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    private fun <T> query(sql: String, vararg args: String?, read: Cursor.() -> T): List<T> =
        // SQLite's own null can't be bound here, so an absent folder is left out of the question instead.
        readableDatabase.rawQuery(if (args.firstOrNull() == null && args.isNotEmpty()) sql.replace("(? IS NULL OR folder = ?) AND ", "") else sql, args.filterNotNull().toTypedArray())
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.read()) } }

    private fun values(vararg pairs: Pair<String, Any>) = ContentValues().apply {
        for ((key, value) in pairs) if (value is Long) put(key, value) else put(key, value.toString())
    }

    private companion object {
        val TABLES = listOf("bookmarks", "removed", "history", "downloads", "offline")
    }
}
