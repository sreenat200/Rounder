package com.rounder.browser

import android.content.Intent
import android.net.Uri
import android.os.Build
import java.security.GeneralSecurityException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps bookmarks, passwords, addresses and the list of open tabs the same on several devices, through one
 * locked file in a place they all reach, such as Google Drive. There is no server of our own, and
 * nobody without the password can read the file.
 */
object SyncFile {
    private val saved get() = Browser.app.getSharedPreferences("sync-" + Browser.profile.id, 0)
    val file: Uri? get() = saved.getString("file", null)?.let(Uri::parse)
    val last: Long get() = saved.getLong("last", 0)
    val isOn get() = file != null && !Browser.profile.isGuest
    private val device: String
        get() = saved.getString("device", null) ?: newId().also { saved.edit().putString("device", it).apply() }

    @Volatile private var busy = false

    fun connect(file: Uri, password: String, done: (String?) -> Unit) {
        val app = Browser.app
        runCatching { app.contentResolver.takePersistableUriPermission(file, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        val vault = Browser.vault ?: return done("Guests can't sync")
        saved.edit().putString("file", file.toString()).putLong("last", 0).apply()
        vault.setSecret("sync", password)
        sync { problem ->
            if (problem != null) disconnect()
            done(problem)
        }
    }

    fun disconnect() {
        file?.let { runCatching { Browser.app.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        saved.edit().remove("file").remove("last").remove("devices").apply()
        Browser.vault?.setSecret("sync", "")
    }

    /** [done] gets what went wrong, or null. */
    fun sync(done: (String?) -> Unit = {}) {
        val uri = file ?: return done("Sync is off")
        if (busy) return done("Already syncing")
        val store = Browser.store
        val vault = Browser.vault ?: return done("Guests can't sync")
        val tabs = Browser.tabs.visible(false).filter { isWeb(it.url) }.take(100).map { it.url to it.name }
        busy = true
        Icons.work.execute {
            val files = Browser.app.contentResolver
            val problem = runCatching {
                val password = vault.secret("sync")
                val old = files.openInputStream(uri)!!.use { it.readBytes() }
                val theirs = if (old.isEmpty()) JSONObject() else JSONObject(String(PasswordLock.unlock(password, old)))
                val merged = merge(theirs, store, vault)
                val devices = merged.optJSONObject("devices") ?: JSONObject().also { merged.put("devices", it) }
                devices.put(device, JSONObject().put("name", Build.MODEL).put("time", System.currentTimeMillis()).put("tabs", JSONArray(tabs.map { JSONObject().put("url", it.first).put("title", it.second) })))
                val new = PasswordLock.lock(password, merged.toString().toByteArray())
                files.openOutputStream(uri, "wt")!!.use { it.write(new) }
                saved.edit().putLong("last", System.currentTimeMillis()).putString("devices", Safe.lockText(devices.toString())).apply()
            }.exceptionOrNull()
            busy = false
            val words = when (problem) {
                null -> null
                is GeneralSecurityException -> "The password doesn't fit this file"
                else -> "The sync file couldn't be reached"
            }
            Browser.main.post { done(words) }
        }
    }

    /** Writes the list of other devices again after [Safe] was switched on or off. */
    fun keepAgain() {
        val text = saved.getString("devices", null) ?: return
        runCatching { saved.edit().putString("devices", Safe.lockText(Safe.openText(text))).apply() }
    }

    /** Tabs open on the other devices, by device name. */
    fun otherTabs(): Map<String, List<Pair<String, String>>> {
        val devices = runCatching { JSONObject(Safe.openText(saved.getString("devices", "{}")!!)) }.getOrDefault(JSONObject())
        return devices.keys().asSequence().filter { it != device }.map { devices.getJSONObject(it) }.sortedByDescending { it.getLong("time") }.associate { one ->
            val tabs = one.getJSONArray("tabs")
            one.getString("name") to (0 until tabs.length()).map { tabs.getJSONObject(it) }.map { it.getString("url") to it.getString("title") }
        }
    }

    /** For each thing, whichever happened last wins: the newest change, or the removal. Both sides end up equal. */
    fun merge(theirs: JSONObject, store: Store, vault: Vault): JSONObject {
        val result = JSONObject().put("devices", theirs.optJSONObject("devices") ?: JSONObject())

        fun <T> kind(name: String, removedKind: String, mine: List<T>, key: (T) -> String, time: (T) -> Long, write: (T) -> JSONObject, read: (JSONObject) -> T, keep: (T) -> Unit, drop: (T) -> Unit) {
            val here = mine.associateBy(key)
            val there = theirs.optJSONArray(name).items().map(read).associateBy(key)
            val gone = store.removed(removedKind).toMutableMap()
            theirs.optJSONObject("removed-$name")?.let { all -> for (one in all.keys()) gone[one] = maxOf(gone[one] ?: 0, all.getLong(one)) }
            val left = mutableListOf<JSONObject>()
            for (one in here.keys + there.keys) {
                val newest = listOfNotNull(here[one], there[one]).maxBy(time)
                if ((gone[one] ?: 0) >= time(newest)) {
                    here[one]?.let(drop)
                    continue
                }
                gone.remove(one)
                left += write(newest)
                if (here[one]?.let(time) != time(newest)) keep(newest)
            }
            for ((one, at) in gone) store.noteRemoved(removedKind, one, at)
            result.put(name, JSONArray(left)).put("removed-$name", JSONObject(gone as Map<*, *>))
        }

        kind("bookmarks", "bookmark", store.bookmarks(), { it.url }, { it.changed },
            { JSONObject().put("url", it.url).put("title", it.title).put("folder", it.folder).put("changed", it.changed) },
            { Bookmark(it.getString("url"), it.getString("title"), it.getString("folder"), it.getLong("changed")) },
            { store.addBookmark(it.url, it.title, it.folder, it.changed) }, { store.removeBookmark(it.url) })
        kind("logins", "login", vault.logins, { it.key }, { it.changed },
            { JSONObject().put("id", it.id).put("origin", it.origin).put("user", it.user).put("password", it.password).put("realm", it.realm).put("action", it.action).put("changed", it.changed) },
            { Login(it.getString("id"), it.getString("origin"), it.getString("user"), it.getString("password"), it.getString("realm"), it.getString("action"), it.getLong("changed")) },
            vault::put, vault::remove)
        kind("addresses", "address", vault.addresses, { it.id }, { it.changed },
            {
                JSONObject().put("id", it.id).put("name", it.name).put("street", it.street).put("city", it.city).put("region", it.region)
                    .put("postcode", it.postcode).put("country", it.country).put("phone", it.phone).put("email", it.email).put("changed", it.changed)
            },
            { Address(it.getString("id"), it.getString("name"), it.getString("street"), it.getString("city"), it.getString("region"), it.getString("postcode"), it.getString("country"), it.getString("phone"), it.getString("email"), it.getLong("changed")) },
            vault::put, vault::remove)
        return result
    }
}

fun JSONArray?.items(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
