package com.rounder.browser

import org.json.JSONArray
import org.json.JSONObject

/** One tile on the start page. [icon] names a drawing; without one the site's own icon is used. */
class Shortcut(val name: String, val url: String, val icon: String = "")

/** The start page's tiles. Personal and Work are lists of their own; Saved is the bookmarks. */
object Shortcuts {
    const val SAVED = "Saved"
    val SPACES = listOf("Personal", "Work", SAVED)

    private val first = mapOf(
        "Personal" to listOf(
            Shortcut("DuckDuckGo", "https://duckduckgo.com/", "globe"), Shortcut("Maps", "https://www.google.com/maps", "map"),
            Shortcut("Wikipedia", "https://www.wikipedia.org/", "book"), Shortcut("Mail", "https://mail.proton.me/", "mail"),
        ),
        "Work" to listOf(
            Shortcut("GitHub", "https://github.com/", "code"), Shortcut("Linear", "https://linear.app/", "bolt"),
            Shortcut("MDN", "https://developer.mozilla.org/", "book"), Shortcut("Docs", "https://www.notion.so/", "globe"),
        ),
    )

    private fun saved(profile: Profile) = Browser.app.getSharedPreferences("home-" + profile.id, 0)

    // What a guest changes is kept only as long as the guest is here.
    private var guest: Profile? = null
    private val guestTiles = HashMap<String, List<Shortcut>>()
    private fun guestTiles(): HashMap<String, List<Shortcut>> {
        if (guest !== Browser.profile) guestTiles.clear().also { guest = Browser.profile }
        return guestTiles
    }

    fun of(space: String): List<Shortcut> {
        if (space == SAVED) return Browser.store.bookmarks().sortedByDescending { it.changed }.take(11).map { Shortcut(it.title, it.url) }
        if (Browser.profile.isGuest) return guestTiles()[space] ?: first.getValue(space)
        val text = saved(Browser.profile).getString(space, null) ?: return first.getValue(space)
        return runCatching {
            val all = JSONArray(text)
            (0 until all.length()).map { all.getJSONObject(it) }.map { Shortcut(it.getString("name"), it.getString("url"), it.optString("icon")) }
        }.getOrDefault(first.getValue(space))
    }

    fun add(space: String, one: Shortcut) {
        if (space == SAVED) Browser.store.addBookmark(one.url, one.name) else set(space, of(space).filter { it.url != one.url } + one)
    }

    fun remove(space: String, one: Shortcut) {
        if (space == SAVED) Browser.store.removeBookmark(one.url) else set(space, of(space).filter { it.url != one.url })
    }

    /** Puts back a tile that was removed from [place]. */
    fun restore(space: String, one: Shortcut, place: Int) {
        if (space == SAVED) return add(space, one)
        set(space, of(space).toMutableList().apply { add(place.coerceIn(0, size), one) })
    }

    private fun set(space: String, tiles: List<Shortcut>) {
        if (Browser.profile.isGuest) { guestTiles()[space] = tiles; return }
        saved(Browser.profile).edit().putString(space, JSONArray(tiles.map { JSONObject().put("name", it.name).put("url", it.url).put("icon", it.icon) }).toString()).apply()
    }

    // Cards under Continue that were waved away. A site comes back when it is visited again.

    fun dismiss(visit: Visit) = saved(Browser.profile).run {
        val now = System.currentTimeMillis()
        val gone = JSONObject(getString("dismissed", "{}")!!)
        for (key in gone.keys().asSequence().toList()) if (now - gone.getLong(key) > 30L * 86_400_000) gone.remove(key)
        edit().putString("dismissed", gone.put(hostOf(visit.url), now).toString()).apply()
    }

    fun recent(): List<Visit> {
        if (Browser.profile.isGuest) return emptyList()
        val gone = JSONObject(saved(Browser.profile).getString("dismissed", "{}")!!)
        return Browser.store.history(limit = 60).distinctBy { hostOf(it.url) }.filter { it.last > gone.optLong(hostOf(it.url), 0) }.take(3)
    }
}

/** How many trackers were stopped today. */
object Shield {
    private val saved get() = Browser.app.getSharedPreferences("shield", 0)
    private var day = 0L
    private var count = 0

    private fun today() = java.time.LocalDate.now().toEpochDay()

    val blocked: Int
        get() {
            if (day != today()) {
                day = today()
                count = if (saved.getLong("day", 0) == day) saved.getInt("count", 0) else 0
            }
            return count
        }

    fun add(more: Int = 1) { count = blocked + more }
    fun save() = saved.edit().putLong("day", day).putInt("count", blocked).apply()
}
