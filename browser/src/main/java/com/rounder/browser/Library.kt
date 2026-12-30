package com.rounder.browser

import android.content.Intent
import android.text.format.DateUtils
import android.view.View
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// Bookmarks

fun MainActivity.openBookmarks(folder: String = "") {
    val words = Body.Words()
    screen(folder.ifEmpty { "Bookmarks" }, actions = {
        if (folder.isEmpty()) addView(iconButton(R.drawable.ic_more, "More", Look.now.ink) {
            sheet("Bookmarks") { close ->
                row("Bring in bookmarks", "From a file saved by another browser", R.drawable.ic_download) { close(); importBookmarks() }
                row("Save them to a file", "Any other browser can read it", R.drawable.ic_upload) { close(); exportBookmarks() }
            }
        }) else addView(iconButton(R.drawable.ic_edit, "Rename folder", Look.now.ink) {
            askText("Rename folder", "Name", folder) { name ->
                Browser.store.bookmarks(folder).forEach { bookmark -> Browser.store.addBookmark(bookmark.url, bookmark.title, name) }
                closeAllScreens()
                openBookmarks()
            }
        })
    }) {
        val store = Browser.store
        if (store.bookmarks().isEmpty()) return@screen empty(R.drawable.ic_bookmark, "No bookmarks yet", "Open a page, then choose Add bookmark in the menu.")
        search("Search bookmarks", words) { typed ->
            if (typed.isEmpty() && folder.isEmpty()) for (name in store.folders()) {
                val count = store.bookmarks(name).size
                row(name, if (count == 1) "1 bookmark" else "$count bookmarks", R.drawable.ic_folder) { openBookmarks(name) }
            }
            val found = store.bookmarks(if (typed.isEmpty()) folder else null, typed)
            for (bookmark in found) row(
                bookmark.title, siteOf(bookmark.url), site = bookmark.url, onHold = { pageMenu(bookmark.url, bookmark.title) },
                end = endButton(R.drawable.ic_edit, "Edit ${bookmark.title}") { editBookmark(bookmark) },
            ) { closeAllScreens(); openHere(bookmark.url) }
            if (typed.isNotEmpty() && found.isEmpty()) note("Nothing matches.")
        }
    }
}

/** Loads a page in the tab in use, or a new one if that is showing something. */
fun MainActivity.openHere(url: String) {
    val tab = Browser.tabs.current
    if (tab != null && tab.url.isEmpty()) tab.load(url) else Browser.tabs.open(url, tab?.isPrivate == true)
}

fun MainActivity.editBookmark(bookmark: Bookmark) {
    var title = bookmark.title
    var url = bookmark.url
    var folder = bookmark.folder
    sheet("Edit bookmark") { close ->
        input("Name", title) { title = it }
        input("Address", url, android.text.InputType.TYPE_TEXT_VARIATION_URI) { url = it }
        val name = input("Folder (optional)", folder) { folder = it }
        for (known in Browser.store.folders().filter { it != folder }.take(4)) row(known, icon = R.drawable.ic_folder) { name.setText(known) }
        button("Save") {
            val address = addressFor(url, SEARCH_ENGINES.first())
            if (!isWeb(address)) return@button say("That address isn't complete")
            if (address != bookmark.url) Browser.store.removeBookmark(bookmark.url)
            Browser.store.addBookmark(address, title, folder)
            close()
            refreshAll()
        }
        row("Remove", icon = R.drawable.ic_trash, danger = true) {
            Browser.store.removeBookmark(bookmark.url)
            close()
            say("Bookmark removed", "Undo") { Browser.store.addBookmark(bookmark.url, bookmark.title, bookmark.folder); refreshAll() }
        }
    }
}

fun MainActivity.importBookmarks() {
    forResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/html", "application/octet-stream"))) { result ->
        val file = result?.data ?: return@forResult
        val store = Browser.store
        Icons.work.execute {
            val found = runCatching { BookmarkFile.read(contentResolver.openInputStream(file)!!.use { String(it.readUpTo(20_000_000)) }) }.getOrDefault(emptyList())
            for (one in found) if (store.bookmark(one.url) == null) store.addBookmark(one.url, one.title, one.folder)
            Browser.main.post {
                say(if (found.isEmpty()) "No bookmarks were found in that file" else "Added ${found.size} bookmarks")
                refreshAll()
            }
        }
    }
}

private fun MainActivity.exportBookmarks() {
    forResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/html").putExtra(Intent.EXTRA_TITLE, "bookmarks.html")) { result ->
        val file = result?.data ?: return@forResult
        val text = BookmarkFile.write(Browser.store.bookmarks())
        val ok = runCatching { contentResolver.openOutputStream(file, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess
        say(if (ok) "Bookmarks saved" else "The file couldn't be written")
    }
}

/** The bookmarks file that all browsers have shared since Netscape. */
object BookmarkFile {
    private val PIECE = Regex("""<H3[^>]*>(.*?)</H3>|<A\s[^>]*?HREF="([^"]*)"[^>]*>(.*?)</A>|(</DL>)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    /** What browsers call their own top folders, which mean nothing here. */
    private val TOP = setOf("bookmarks bar", "bookmarks toolbar", "bookmarks menu", "bookmarks", "other bookmarks", "mobile bookmarks", "favorites bar", "favourites bar")

    fun read(html: String): List<Bookmark> {
        val folders = ArrayDeque<String>()
        val found = mutableListOf<Bookmark>()
        for (piece in PIECE.findAll(html)) {
            val (folder, url, title, end) = piece.destructured
            when {
                end.isNotEmpty() -> folders.removeLastOrNull()
                url.isNotEmpty() -> plain(url).takeIf(::isWeb)?.let { found += Bookmark(it, plain(title), folders.lastOrNull { name -> name.lowercase() !in TOP }.orEmpty(), 0) }
                else -> folders += plain(folder)
            }
        }
        return found.distinctBy { it.url }
    }

    fun write(all: List<Bookmark>) = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        for ((folder, inside) in all.groupBy { it.folder }.toSortedMap()) {
            if (folder.isNotEmpty()) append("<DT><H3>${html(folder)}</H3>\n<DL><p>\n")
            for (one in inside) append("<DT><A HREF=\"${html(one.url)}\" ADD_DATE=\"${one.changed / 1000}\">${html(one.title)}</A>\n")
            if (folder.isNotEmpty()) append("</DL><p>\n")
        }
        append("</DL><p>\n")
    }

    private fun html(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun plain(html: String) = html.replace(Regex("<[^>]*>"), "").replace(Regex("&#(\\d{1,7});")) { runCatching { String(Character.toChars(it.groupValues[1].toInt())) }.getOrDefault("") }
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&").trim()
}

// History

fun MainActivity.openHistory() {
    val words = Body.Words()
    screen("History", actions = { addView(iconButton(R.drawable.ic_trash, "Clear data", Look.now.ink) { openClear() }) }) {
        if (Browser.store.history(limit = 1).isEmpty()) return@screen empty(R.drawable.ic_history, "Nothing here yet", if (Browser.profile.isGuest) "Guests leave no history." else "Pages you open will be listed here. Private tabs aren't.")
        search("Search history", words) { typed ->
            val found = Browser.store.history(typed, 300)
            var day: LocalDate? = null
            for (visit in found) {
                val on = Instant.ofEpochMilli(visit.last).atZone(ZoneId.systemDefault()).toLocalDate()
                if (on != day) section(dayName(on))
                day = on
                row(visit.title.ifBlank { siteOf(visit.url) }, siteOf(visit.url), site = visit.url, onHold = { pageMenu(visit.url, visit.title) }, end = endButton(R.drawable.ic_close, "Remove ${visit.title}") {
                    Browser.store.forget(visit.url)
                    refreshAll()
                }) { closeAllScreens(); openHere(visit.url) }
            }
            if (found.isEmpty()) note("Nothing matches.")
        }
    }
}

/** "just now", "5 minutes ago", "yesterday". */
fun ago(time: Long): String = if (System.currentTimeMillis() - time < 60_000) "just now"
    else DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase()

private fun dayName(day: LocalDate): String = when (day) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
}

fun MainActivity.openClear() {
    val spans = listOf(3_600_000L to "Last hour", 86_400_000L to "Last day", 7 * 86_400_000L to "Last week", 0L to "Everything")
    var span = 0L
    var history = true
    val chosen = Engine.CLEARING.associateWith { it.flags and org.mozilla.geckoview.StorageController.ClearFlags.PERMISSIONS == 0L }.toMutableMap()
    var tabs = false
    sheet("Clear data") { close ->
        val when_ = Body(ui, look, sides)
        fun showSpan() {
            when_.removeAllViews()
            when_.pick("History from", spans, span) { span = it; showSpan() }
        }
        toggle("History", "The pages you opened", history) { history = it }
        addView(when_)
        showSpan()
        for (one in Engine.CLEARING) toggle(one.name, one.about, chosen.getValue(one)) { chosen[one] = it }
        toggle("Open tabs", "Closes all of them", tabs) { tabs = it }
        note("Cookies, files and permissions are always cleared completely, for every profile. Bookmarks, passwords and downloads stay.")
        button("Clear") {
            close()
            if (history) Browser.store.clearHistory(if (span == 0L) 0 else System.currentTimeMillis() - span)
            if (history && span == 0L) Icons.clear()
            if (tabs) { closeAllScreens(); Browser.tabs.closeAll(false); Browser.tabs.closeAll(true) }
            Engine.clear(chosen.filterValues { it }.keys.fold(0L) { all, one -> all or one.flags }) { say("Cleared"); refreshAll() }
        }
    }
}

// Downloads

fun MainActivity.openDownloads() {
    var watching: Screen? = null
    val tick = object : Runnable {
        override fun run() {
            val screen = watching ?: return
            if (!screen.isAttachedToWindow || Downloads.running.isEmpty()) return
            screen.refresh()
            Browser.main.postDelayed(this, 1000)
        }
    }
    watching = screen("Downloads", actions = {
        if (Browser.store.downloads().any { it.state != "running" }) addView(iconButton(R.drawable.ic_trash, "Clear the list", Look.now.ink) {
            ask("Clear the list?", "The files stay on your phone.", "Clear") {
                Browser.store.downloads().filter { it.state != "running" }.forEach { Downloads.remove(it, andFile = false) }
                refreshAll()
            }
        })
    }) {
        val all = Browser.store.downloads()
        if (all.isEmpty()) return@screen empty(R.drawable.ic_download, "No downloads", "Files you download go to your phone's Download folder and are listed here.")
        for (one in all) {
            val running = Downloads.running[one.id]
            if (running != null) {
                val left = if (running.speed > 0 && running.total > 0) ", " + DateUtils.formatElapsedTime((running.total - running.got) / running.speed) + " left" else ""
                row(one.name, Downloads.sizeText(running.got) + (if (running.total > 0) " of " + Downloads.sizeText(running.total) else "") + left, R.drawable.ic_download, end = endButton(R.drawable.ic_close, "Stop ${one.name}") { running.stop() })
                if (running.percent >= 0) addView(View(ui).apply { pivotX = 0f; scaleX = running.percent / 100f; setBackgroundColor(look.ink) }, android.view.ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
                continue
            }
            val about = when (one.state) {
                "done" -> Downloads.sizeText(one.size) + ", " + ago(one.started)
                "stopped" -> "Stopped"
                else -> "Didn't finish"
            }
            row(one.name, about, R.drawable.ic_file, end = endButton(R.drawable.ic_more, "More for ${one.name}") { downloadMenu(one) }, onHold = { downloadMenu(one) }) {
                if (one.state == "done") Downloads.open(this@openDownloads, android.net.Uri.parse(one.file), one.type) else downloadMenu(one)
            }
        }
    }
    tick.run()
}

private fun MainActivity.downloadMenu(one: Download) = sheet(one.name) { close ->
    if (one.state == "done") row("Share", icon = R.drawable.ic_share) { close(); Downloads.share(this@downloadMenu, one) }
    else if (isWeb(one.url)) row("Try again", icon = R.drawable.ic_reload) { close(); Downloads.remove(one, false); closeAllScreens(); Browser.tabs.open(one.url) }
    if (isWeb(one.url)) row("Copy where it came from", icon = R.drawable.ic_link) { close(); copy(one.url) }
    row("Remove from this list", icon = R.drawable.ic_close) { Downloads.remove(one, false); close() }
    if (one.state == "done") row("Delete the file", icon = R.drawable.ic_trash, danger = true) { Downloads.remove(one, true); close() }
}

// Offline pages

fun MainActivity.openOffline() {
    screen("Offline pages") {
        val all = Browser.store.offline()
        if (all.isEmpty()) return@screen empty(R.drawable.ic_offline, "No saved pages", "Open a page, then choose Save or print in the menu to keep it here.")
        for (page in all) row(
            page.title, siteOf(page.url) + ", saved " + ago(page.saved), site = page.url,
            end = endButton(R.drawable.ic_trash, "Delete ${page.title}") { Offline.remove(page); refreshAll() },
        ) { closeAllScreens(); Offline.open(page) }
    }
}

fun MainActivity.openOtherTabs() {
    screen("Your other devices") {
        for ((device, tabs) in SyncFile.otherTabs()) {
            section(device)
            for ((url, title) in tabs) row(title, siteOf(url), site = url, onHold = { pageMenu(url, title) }) { closeAllScreens(); openHere(url) }
        }
    }
}
