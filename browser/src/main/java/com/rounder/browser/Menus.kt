package com.rounder.browser

import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.TranslationsController.RuntimeTranslation
import org.mozilla.geckoview.WebRequest

/** Takes a picture of the page for its card, then shows every tab. */
fun MainActivity.openTabs() {
    val tab = Browser.tabs.current
    val screen = TabsScreen(this, tab?.isPrivate == true)
    open(screen)
    if (tab != null) capture(360) { picture -> if (picture != null) { tab.setPicture(picture); screen.show() } }
}

fun MainActivity.openMenu() {
    val tab = Browser.tabs.current ?: return
    sheet(null, Look.of(tab)) { close ->
        fun act(action: () -> Unit) = { close(); action() }
        if (tab.url.isNotEmpty()) {
            section("This page")
            tiles(pageActions(tab).map { Body.Tile(it.icon, it.name, it.on, it.enabled, act(it.action)) })
        }
        section("Browser")
        tiles(browserActions().map { Body.Tile(it.icon, it.name, it.on, it.enabled, act(it.action)) })
    }
}

private fun MainActivity.pageActions(tab: Tab): List<Body.Tile> {
    val saved = Browser.store.bookmark(tab.url) != null
    return listOf(
        Body.Tile(R.drawable.ic_forward, "Forward", enabled = tab.canForward) { tab.session?.goForward() },
        Body.Tile(if (saved) R.drawable.ic_bookmark_on else R.drawable.ic_bookmark, if (saved) "Edit bookmark" else "Add bookmark", saved) { bookmarkPage(tab, saved) },
        Body.Tile(R.drawable.ic_share, "Share") { share(tab.url, tab.title) },
        Body.Tile(R.drawable.ic_find, "Find in page") { findInPage() },
        Body.Tile(R.drawable.ic_reader, "Reader", tab.reading) { toggleReader(tab) },
        Body.Tile(R.drawable.ic_languages, "Translate", tab.translated) { openTranslate() },
        Body.Tile(R.drawable.ic_zoom, "Zoom", Browser.prefs.siteZoom(tab.host) != Browser.prefs.zoom) { openZoom(tab) },
        Body.Tile(R.drawable.ic_desktop, "Desktop site", tab.desktop) { tab.showDesktop(!tab.desktop) },
        Body.Tile(R.drawable.ic_split, if (Browser.tabs.beside != null) "End split" else "Split screen", Browser.tabs.beside != null) { openSplit() },
        Body.Tile(R.drawable.ic_maximize, "Full screen") { setFullscreen(true) },
        Body.Tile(R.drawable.ic_save, "Save or print") { openSave(tab) },
        Body.Tile(R.drawable.ic_code, "Developer") { openDeveloper(tab) },
    )
}

private fun MainActivity.browserActions() = listOf(
    Body.Tile(R.drawable.ic_plus, "New tab") { Browser.tabs.open(null, false) },
    Body.Tile(R.drawable.ic_mask, "New private tab") { Browser.tabs.open(null, true) },
    Body.Tile(R.drawable.ic_bookmark, "Bookmarks") { openBookmarks() },
    Body.Tile(R.drawable.ic_history, "History") { openHistory() },
    Body.Tile(R.drawable.ic_download, "Downloads") { openDownloads() },
    Body.Tile(R.drawable.ic_offline, "Offline pages") { openOffline() },
    Body.Tile(R.drawable.ic_puzzle, "Extensions") { openAddons() },
    Body.Tile(R.drawable.ic_key, "Passwords") { openPasswords() },
    Body.Tile(R.drawable.ic_users, "Profiles") { openProfiles() },
    Body.Tile(R.drawable.ic_layers, "Tools") { openTools() },
    Body.Tile(R.drawable.ic_trash, "Clear data") { openClear() },
    Body.Tile(R.drawable.ic_settings, "Settings") { openSettings() },
)

/** Everything the app can do whose name has [words] in it, so the address field finds features too. */
fun MainActivity.actionsMatching(words: String): List<Body.Tile> {
    if (words.length < 3) return emptyList()
    val tab = Browser.tabs.current
    val settings = settingsFor(words).map { (section, setting) -> Body.Tile(R.drawable.ic_settings, setting) { openSettings(section) } }
    val all = (if (tab != null && tab.url.isNotEmpty()) pageActions(tab) else emptyList()) + browserActions() + toolActions()
    return (all.filter { it.enabled && words.trim().lowercase() in it.name.lowercase() } + settings).distinctBy { it.name }
}

private fun MainActivity.bookmarkPage(tab: Tab, saved: Boolean) {
    if (saved) return editBookmark(Browser.store.bookmark(tab.url)!!)
    Browser.store.addBookmark(tab.url, tab.title)
    say("Bookmarked", "Edit") { Browser.store.bookmark(tab.url)?.let(::editBookmark) }
}

private fun MainActivity.toggleReader(tab: Tab) {
    if (tab.reading) {
        tab.tools.ask("reader-close")
        tab.reading = false
        return onTabUpdated(tab)
    }
    tab.tools.ask("reader-open", "dark" to Look.of(tab).isDark, "size" to 19 * Browser.prefs.textSize / 100) { opened ->
        if (opened == true) { tab.reading = true; onTabUpdated(tab) } else say("There's no article on this page to read")
    }
}

private fun MainActivity.openZoom(tab: Tab) = sheet("Zoom on " + siteOf(tab.url), Look.of(tab)) { _ ->
    percentage(50..300, 10, Browser.prefs.siteZoom(tab.host)) { percent ->
        Browser.prefs.setSiteZoom(tab.host, percent)
        tab.tools.setUp()
    }
    note("Remembered for this website.")
}

private fun MainActivity.openSave(tab: Tab) = sheet("Save or print", Look.of(tab)) { close ->
    row("Keep for offline", "Opens later without a connection", R.drawable.ic_offline) {
        close()
        say("Saving the page")
        Offline.save(tab) { ok -> if (ok) say("Saved for offline", "See") { openOffline() } else say("This page couldn't be saved") }
    }
    row("Save as PDF", "Goes to your downloads", R.drawable.ic_file) { close(); Printing.savePdf(tab) }
    row("Print", icon = R.drawable.ic_printer) { close(); tab.session?.printPageContent() }
}

private fun MainActivity.openDeveloper(tab: Tab) = sheet("Developer", Look.of(tab)) { close ->
    fun tool(panel: String) = { close(); tab.tools.ask("devtools", "panel" to panel) { if (it == null) say("Developer tools can't run on this page") } }
    row("Console and network", "Messages, requests, storage and more", R.drawable.ic_terminal, onClick = tool("console"))
    row("Inspect element", "Tap a part of the page to see how it is made", R.drawable.ic_inspect, onClick = tool("elements"))
    row("Page source", icon = R.drawable.ic_code) { close(); Browser.tabs.open("view-source:" + tab.url, tab.isPrivate, after = tab) }
    toggle("Debugging over USB", "For Firefox on a computer, at about:debugging", Browser.prefs.usbDebugging, R.drawable.ic_desktop) { Browser.prefs.usbDebugging = it; Engine.apply() }
}

fun MainActivity.openTranslate() {
    val tab = Browser.tabs.current ?: return
    val session = tab.session ?: return
    val translation = session.sessionTranslation ?: return say("This page can't be translated")
    if (tab.translated) {
        translation.restoreOriginalPage().whenDone({ say("Reload the page to see the original") }) { tab.translated = false }
        return
    }
    RuntimeTranslation.listSupportedLanguages().whenDone({ say("Translation isn't available on this phone") }) { support ->
        if (support == null) return@whenDone say("Translation isn't available on this phone")
        val from = support.fromLanguages.orEmpty().mapNotNull { language -> language.code to (language.localizedDisplayName ?: language.code) }
        val to = support.toLanguages.orEmpty().map { language -> language.code to (language.localizedDisplayName ?: language.code) }
        val own = java.util.Locale.getDefault().language
        var source = tab.language?.let { tag -> from.firstOrNull { it.first == tag || it.first == tag.substringBefore("-") } }?.first ?: "en"
        var target = Browser.prefs.translateTo.ifEmpty { if (to.any { it.first == own } && own != source) own else "en" }

        fun choose() {
            sheet("Translate this page", Look.of(tab)) { close ->
                pick("From", from, source, about = "Choose a language") { source = it; close(); choose() }
                pick("To", to, target, about = "Choose a language") { target = it; close(); choose() }
                button("Translate") {
                    close()
                    if (source == target) return@button say("Those are the same language")
                    Browser.prefs.translateTo = target
                    showTask("Translating. The first time takes longer", "Hide") { hideTask() }
                    translation.translate(source, target, null).whenDone({ hideTask(); say("This page couldn't be translated") }) {
                        hideTask()
                        tab.translated = true
                    }
                }
                note("Translating happens on your phone, so nobody sees what you read. Each language is downloaded once.")
            }
        }
        choose()
    }
}

/** Held on a link, a picture or a video. */
fun showLinkMenu(ui: MainActivity, tab: Tab, element: ContextElement) {
    val link = element.linkUri?.takeIf(::isWeb)
    val media = element.srcUri
    if (link == null && media == null) return
    ui.sheet(element.linkText?.trim()?.take(80)?.ifEmpty { null } ?: element.altText?.ifEmpty { null } ?: siteOf(link ?: media!!), Look.of(tab)) { close ->
        if (link != null) linkRows(ui, link, element.linkText.orEmpty(), tab, close)
        if (media != null && element.type != ContextElement.TYPE_NONE) {
            val kind = when (element.type) { ContextElement.TYPE_IMAGE -> "image"; ContextElement.TYPE_VIDEO -> "video"; else -> "sound" }
            if (element.type == ContextElement.TYPE_IMAGE) row("Open image", icon = R.drawable.ic_image) { close(); Browser.tabs.open(media, tab.isPrivate, after = tab) }
            if (isWeb(media)) {
                row("Download $kind", icon = R.drawable.ic_download) { close(); download(tab, media) }
                row("Copy $kind address", icon = R.drawable.ic_link) { close(); ui.copy(media) }
            }
        }
    }
}

private fun Body.linkRows(ui: MainActivity, link: String, title: String, tab: Tab?, close: () -> Unit) {
    val isPrivate = tab?.isPrivate == true
    row("Open in a new tab", icon = R.drawable.ic_plus) {
        close()
        val opened = Browser.tabs.open(link, isPrivate, select = false, after = tab)
        ui.say("Opened in a new tab", "Go there") { Browser.tabs.select(opened) }
    }
    if (!isPrivate) row("Open in a private tab", icon = R.drawable.ic_mask) { close(); Browser.tabs.open(link, true) }
    if (tab != null && Browser.tabs.beside == null) row("Open beside this page", icon = R.drawable.ic_split) { close(); Browser.tabs.split(Browser.tabs.open(link, isPrivate, select = false, after = tab)) }
    row("Copy address", icon = R.drawable.ic_link) { close(); ui.copy(link) }
    row("Share", icon = R.drawable.ic_share) { close(); ui.share(link, title) }
    if (tab != null) row("Download link", icon = R.drawable.ic_download) { close(); download(tab, link) }
}

/** Fetches a file with the page's own cookies, as its site expects. */
private fun download(tab: Tab, url: String) {
    val request = WebRequest.Builder(url).referrer(tab.url).build()
    // Another profile keeps its cookies apart, and these requests can't be told which, so they go without any.
    val flags = if (tab.isPrivate) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else if (tab.profile.context != null) GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS else GeckoWebExecutor.FETCH_FLAGS_NONE
    GeckoWebExecutor(Engine.start(Browser.app)).fetch(request, flags).whenDone({ Browser.ui?.say("The download didn't start") }) { response ->
        val body = response?.body
        if (body == null || response.statusCode >= 400) return@whenDone Browser.ui?.say("The site refused the download") ?: Unit
        val headers = response.headers.entries.associate { it.key.lowercase() to it.value }
        val type = headers["content-type"]?.substringBefore(";")?.trim().orEmpty()
        Downloads.keep(url, Downloads.nameFor(url, headers["content-disposition"], type), type, headers["content-length"]?.toLongOrNull() ?: -1, body)
    }
}

/** Held on a page in the start page, bookmarks or history. */
fun MainActivity.pageMenu(url: String, title: String) = sheet(title.ifBlank { siteOf(url) }) { close ->
    linkRows(this@pageMenu, url, title, null, close)
    val bookmark = Browser.store.bookmark(url)
    if (bookmark != null) {
        row("Edit bookmark", icon = R.drawable.ic_edit) { close(); editBookmark(bookmark) }
        row("Remove bookmark", icon = R.drawable.ic_trash) { Browser.store.removeBookmark(url); close(); say("Bookmark removed", "Undo") { Browser.store.addBookmark(url, bookmark.title, bookmark.folder); refreshAll() } }
    } else {
        row("Bookmark", icon = R.drawable.ic_bookmark) { Browser.store.addBookmark(url, title); close(); say("Bookmarked") }
        row("Remove from history", icon = R.drawable.ic_trash) { Browser.store.forget(url); close() }
    }
}
