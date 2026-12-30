package com.rounder.browser

import android.app.ActivityManager
import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

class Group(val id: String, var name: String, var colour: Int)

/** Every open tab in a profile. Only a few keep a live page; the rest are asleep until chosen. */
class Tabs(private val file: File?, private val profile: Profile) {
    val all = mutableListOf<Tab>()
    val groups = mutableListOf<Group>()
    private val closed = ArrayDeque<Tab>()

    var current: Tab? = null
        private set
    /** The second page when the screen is split. */
    var beside: Tab? = null
        private set

    /** How many pages stay loaded, by how much memory the phone has. */
    private val awakeLimit: Int = run {
        val memory = ActivityManager.MemoryInfo().also { Browser.app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        (memory.totalMem / 1_600_000_000L).toInt().coerceIn(2, 6)
    }

    val canReopen get() = closed.isNotEmpty()

    init {
        if (file != null && Browser.prefs.keepTabs) runCatching { restore(JSONObject(String(AtomicFile(file).readFully()))) }
    }

    fun visible(isPrivate: Boolean) = all.filter { it.isPrivate == isPrivate }.sortedByDescending { it.pinned }

    fun open(url: String?, isPrivate: Boolean = profile.isGuest, select: Boolean = true, after: Tab? = null): Tab {
        val tab = Tab(profile, isPrivate || profile.isGuest)
        add(tab, after, select)
        if (url != null) tab.load(url)
        return tab
    }

    fun add(tab: Tab, after: Tab? = null, select: Boolean = true) {
        val place = after?.let(all::indexOf)?.takeIf { it >= 0 }
        all.add(if (place != null) place + 1 else all.size, tab)
        if (after != null && after.isPrivate == tab.isPrivate) tab.group = after.group
        if (select) select(tab) else changed()
    }

    fun select(tab: Tab) {
        if (tab === beside) beside = null
        val old = current
        if (old !== tab) old?.leave()
        current = tab
        tab.lastSeen = System.currentTimeMillis()
        rest(awakeLimit)
        Browser.ui?.onTabChosen()
        changed()
    }

    fun split(tab: Tab?) {
        beside = tab?.takeIf { it !== current }
        Browser.ui?.onTabChosen()
    }

    /** Makes the other half of a split screen the one the address bar is for. */
    fun focusBeside() {
        val other = beside ?: return
        beside = current
        current = other
        Browser.ui?.onTabChosen()
    }

    fun close(tab: Tab) {
        val list = visible(tab.isPrivate)
        val place = list.indexOf(tab)
        if (place < 0) return
        all.remove(tab)
        for (other in all) if (other.opener === tab) other.opener = null
        if (tab === beside) beside = null
        tab.sleep()
        if (!tab.isPrivate && tab.url.isNotEmpty()) {
            closed.addLast(tab)
            if (closed.size > 25) closed.removeFirst()
        } else tab.forgetPicture()
        groups.removeAll { group -> all.none { it.group == group.id } }
        if (tab === current) {
            current = null
            val next = tab.opener?.takeIf { it in all } ?: list.getOrNull(place + 1) ?: list.getOrNull(place - 1) ?: visible(false).lastOrNull()
            if (next != null) select(next) else open(null)
        }
        changed()
    }

    fun closeAll(isPrivate: Boolean) = visible(isPrivate).filterNot { it.pinned }.forEach(::close)

    fun reopen() {
        val tab = closed.removeLastOrNull() ?: return
        if (groups.none { it.id == tab.group }) tab.group = null
        add(tab)
    }

    fun duplicate(tab: Tab) {
        val copy = Tab(profile, tab.isPrivate).apply { copyFrom(tab) }
        add(copy, after = tab)
    }

    /** The tab [steps] to the side, for swiping along the address bar. */
    fun neighbour(steps: Int): Tab? {
        val list = visible(current?.isPrivate == true)
        return list.getOrNull(list.indexOf(current) + steps)
    }

    fun group(tab: Tab, name: String): Group {
        val group = Group(newId(), name, groups.size % GROUP_COLOURS.size)
        groups += group
        tab.group = group.id
        changed()
        return group
    }

    /** Puts the least recently used pages to sleep until only [keep] are loaded. Playing pages are left alone. */
    fun rest(keep: Int) {
        val awake = all.filter { it.isAwake && it !== current && it !== beside && !it.isPlaying && !it.isBusy }
        awake.sortedByDescending { it.lastSeen }.drop((keep - 1).coerceAtLeast(0)).forEach { tab ->
            // The engine forgets private sign-ins with the last private page, so one always stays.
            if (!tab.isPrivate || all.count { it.isPrivate && it.isAwake } > 1) tab.sleep()
        }
    }

    fun sleepAll() = all.forEach { it.sleep() }

    fun changed() {
        Browser.ui?.onTabsChanged()
        Browser.main.removeCallbacks(saving)
        Browser.main.postDelayed(saving, 1500)
    }

    private val saving = Runnable { save() }

    fun save() {
        val file = file ?: return
        val kept = all.filter { !it.isPrivate && it.url.isNotEmpty() }
        val json = JSONObject()
            .put("current", kept.indexOf(current))
            .put("tabs", JSONArray(kept.map { it.toJson() }))
            .put("groups", JSONArray(groups.map { JSONObject().put("id", it.id).put("name", it.name).put("colour", it.colour) }))
        runCatching {
            AtomicFile(file).run {
                val out = startWrite()
                out.write(json.toString().toByteArray())
                finishWrite(out)
            }
        }
    }

    private fun restore(json: JSONObject) {
        val saved = json.getJSONArray("tabs")
        for (i in 0 until saved.length()) all += Tab(profile, false).apply { fromJson(saved.getJSONObject(i)) }
        val named = json.getJSONArray("groups")
        for (i in 0 until named.length()) named.getJSONObject(i).run { groups += Group(getString("id"), getString("name"), getInt("colour")) }
        current = all.getOrNull(json.getInt("current"))
    }
}
