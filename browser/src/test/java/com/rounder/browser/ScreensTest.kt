package com.rounder.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File
import java.time.LocalDateTime
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Draws every screen into build/screens, to look at. A screen that can't be drawn fails. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
class ScreensTest {
    private lateinit var ui: MainActivity
    private var activity: ActivityController<MainActivity>? = null

    @Before fun fill() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Browser.key = { key }
        Browser.start(RuntimeEnvironment.getApplication())
        Browser.prefs.theme = "dark"
    }

    private fun open() {
        activity?.pause()?.stop()?.destroy()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().also { ui = it.get() }
        settle()
    }

    private fun settle() = ShadowLooper.idleMainLooper(700, java.util.concurrent.TimeUnit.MILLISECONDS)

    private fun shot(name: String) {
        settle()
        val root = ui.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1784, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 824, 1784)
        settle()
        val picture = Bitmap.createBitmap(824, 1784, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(picture))
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun someData() {
        val store = Browser.store
        for ((url, title) in listOf("https://en.wikipedia.org/" to "Wikipedia", "https://github.com/" to "GitHub", "https://www.theguardian.com/" to "The Guardian", "https://news.ycombinator.com/" to "Hacker News", "https://www.bbc.co.uk/" to "BBC")) store.addBookmark(url, title, if ("news" in url) "News" else "")
        for ((i, one) in listOf("https://developer.mozilla.org/en-US/" to "MDN Web Docs", "https://www.openstreetmap.org/" to "OpenStreetMap", "https://archive.org/" to "Internet Archive").withIndex()) { store.visited(one.first, System.currentTimeMillis() - i * 50_000_000L); store.titled(one.first, one.second) }
        store.addDownload("https://a.com/a.pdf", "Boarding pass.pdf", "application/pdf").let { store.downloadEnded(it, null, 482_000, "done") }
        store.addDownload("https://a.com/b.zip", "Holiday photos.zip", "application/zip").let { store.downloadEnded(it, null, 0, "failed") }
        store.addOffline("https://en.wikipedia.org/wiki/Moon", "Moon", "x.html")
        Browser.vault!!.put(Login("1", "https://github.com", "asha", "x", "", "", 1))
        Browser.vault!!.put(Card("1", "Asha Rao", "4111111111111111", "8", "2029"))
        Browser.vault!!.put(Address("1", "Asha Rao", "12 Lake Road", "Mysuru", "Karnataka", "570001", "IN", "", "", 1))
    }

    private fun tab(url: String, title: String, private: Boolean = false) = Tab(Browser.profile, private).apply { this.url = url; this.title = title }

    @Test fun home() {
        val plain = Look.PLAIN.keys
        for (style in plain) { Browser.prefs.homeStyle = style; open(); shot("$style-first") }
        someData()
        for (style in plain) {
            Browser.prefs.homeStyle = style
            Browser.prefs.theme = "dark"; open(); shot("$style-dark"); switchPrivate(); shot("$style-private"); switchPrivate(); ui.openMenu(); shot("$style-menu"); ui.closeAllScreens()
            Browser.prefs.theme = "light"; open(); shot("$style-light"); ui.editAddress(); shot("$style-typing"); ui.closeAllScreens(); ui.openSettings("Appearance"); shot("$style-settings")
        }
        ui.openScanner(); shot("scanner"); ui.closeAllScreens()
        ui.showCode("https://en.wikipedia.org/wiki/Mysore_Palace"); shot("code-web"); ui.closeAllScreens()
        ui.showCode("upi://pay?pa=shop@bank&pn=Kaapi%20House&am=120"); shot("code-pay"); ui.closeAllScreens()
        val more = (1..6).map { Shortcut("Site $it", "https://site$it.example/") }
        for (one in more) Shortcuts.add("Personal", one)
        for (style in plain) { Browser.prefs.homeStyle = style; open(); shot("$style-more") }
        for (one in more) Shortcuts.remove("Personal", one)
        Browser.prefs.theme = "dark"
        Browser.prefs.homeStyle = "sky"
        open(); shot("sky-first")
        open(); shot("sky")
        ui.editAddress(); shot("sky-typing"); ui.closeAllScreens()
        switchPrivate(); shot("sky-private"); ui.editAddress(); shot("sky-private-typing"); ui.closeAllScreens(); switchPrivate()
        Browser.prefs.theme = "light"
        open(); shot("sky-light"); ui.editAddress(); shot("sky-light-typing"); ui.closeAllScreens(); ui.openSettings(); shot("sky-light-settings")
        Browser.prefs.theme = "dark"
        Browser.prefs.homeStyle = "search"
        open(); shot("search")
        ui.editAddress(); shot("search-typing")
        ui.closeAllScreens()
        Browser.prefs.theme = "light"
        open(); shot("search-light")
        Browser.prefs.theme = "dark"
        open(); switchPrivate(); shot("search-private")
        ui.editAddress(); shot("search-private-typing"); ui.closeAllScreens()
        switchPrivate()
        assertEquals(listOf(1, 0), listOf(Browser.tabs.visible(false).size, Browser.tabs.visible(true).size))
        Browser.prefs.homeStyle = "obsidian"
        open(); shot("home")
        ui.editAddress(); shot("address")
        ui.closeAllScreens()
        Browser.prefs.theme = "light"
        open(); shot("home-light")
        Browser.tabs.open(null, true); shot("home-private-light")
        Browser.prefs.theme = "dark"
        open(); shot("home-private")
        Browser.tabs.open(null, false)
        for (style in listOf("swiss", "arc", "zen", "spaces")) { Browser.prefs.homeStyle = style; open(); shot("home-$style") }
        for (one in listOf("https://www.bbc.co.uk/news" to "BBC News", "https://en.wikipedia.org/wiki/Hampi" to "Hampi - Wikipedia", "https://github.com/" to "GitHub")) Browser.tabs.add(tab(one.first, one.second), select = false)
        open(); shot("spaces-personal")
        for (space in listOf("Work", "Saved")) { Browser.prefs.homeSpace = space; open(); shot("spaces-" + space.lowercase()) }
        Browser.prefs.homeSpace = "Personal"
        Browser.prefs.theme = "light"; open(); shot("spaces-light"); Browser.prefs.theme = "dark"
        Browser.tabs.open(null, true); shot("spaces-private"); Browser.tabs.close(Browser.tabs.current!!)
        Browser.prefs.homeStyle = "obsidian"
        Browser.tabs.open(null, false)
        open()
        fun find(name: String, view: View = ui.window.decorView): View? = if (view.contentDescription == name) view else (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(name, group.getChildAt(it)) } }
        (find("Edit") ?: ui.window.decorView.let { root -> ArrayList<View>().also { root.findViewsWithText(it, "Edit", View.FIND_VIEWS_WITH_TEXT) }.first() }).performClick(); shot("home-edit")
        find("Remove Wikipedia")!!.performClick(); shot("home-removed")
        find("Add a shortcut")!!.performClick(); shot("home-add"); ui.closeAllScreens()
        find("Work")!!.performClick(); shot("home-work")
        Browser.prefs.barOnTop = true
        Browser.tabs.open(null, false)
        open(); shot("home-top")
    }

    /** Little room must not push the search or the buttons off the screen. */
    @Test @Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun sideways() {
        someData()
        for (style in Look.PLAIN.keys + "sky") { Browser.prefs.homeStyle = style; sidewaysIn(style) }
    }

    private fun sidewaysIn(style: String) {
        open()
        settle()
        val root = ui.window.decorView
        Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }.let { picture -> File("build/screens/side-$style.png").apply { parentFile!!.mkdirs() }.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        fun find(view: View): View? = if (view.contentDescription == "Hold to talk") view else (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        val place = IntArray(2).also { find(ui.window.decorView)!!.getLocationInWindow(it) }
        assertTrue("$style ${place[1]}", place[1] in 0..620)
    }

    @Test fun listening() {
        for ((style, _) in HomeStyle.STYLES) {
            Browser.prefs.homeStyle = style; open()
            val home = every(ui.window.decorView).filterIsInstance<Home>().first()
            home.onListening("", false); home.onLoudness(0.8f); shot("mic-$style")
            if (style == "clock") { home.onListening("filter coffee near Mysore Palace", false); shot("mic-words"); home.onListening("filter", true); shot("mic-cancel") }
            home.onListening(null, false)
        }
        Browser.prefs.homeStyle = "clock"; Browser.prefs.homeClock = false; open(); shot("clock-off")
        ui.openSettings("Appearance"); shot("clock-off-settings"); ui.closeAllScreens()
        ui.editAddress(); every(ui.window.decorView).filterIsInstance<AddressPanel>().first().run { onListening("", false); onLoudness(0.8f) }; shot("mic-typing")
        Browser.prefs.homeClock = true
    }

    private fun every(view: View): List<View> = listOf(view) + if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { every(view.getChildAt(it)) } else emptyList()
    private fun named(words: String) = every(ui.window.decorView).last { it.isShown && it.contentDescription?.startsWith(words) == true }

    @Test fun engines() {
        someData()
        for (style in listOf("clock", "search", "swiss")) {
            Browser.prefs.homeStyle = style; open()
            ui.editAddress(); shot("engine-$style")
            named("Search engine").performClick(); shot("engine-$style-list")
            every(ui.window.decorView).filterIsInstance<android.widget.TextView>().last { it.isShown && it.text.toString() == "Google" }.let { (it.parent.parent as View).performClick() }
            shot("engine-$style-google")
            org.junit.Assert.assertEquals("google", Browser.prefs.search)
            Browser.prefs.search = "duckduckgo"
            ui.closeAllScreens()
        }
        Browser.prefs.theme = "light"; Browser.prefs.homeStyle = "quiet"; open(); ui.editAddress(); named("Search engine").performClick(); shot("engine-light-list")
    }

    /** Switched on in an open browser, it looks the same as after a fresh start. */
    @Test fun lockSwitchedOn() {
        PrivateLock.startAgain()
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        open()
        Browser.prefs.lockAll = true; PrivateLock.justChecked()
        activity!!.pause().stop()
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 8_000)
        activity!!.restart().start().resume()
        shot("locked-switched-on")
        org.junit.Assert.assertTrue(every(ui.window.decorView).filterIsInstance<PrivateLock>().single().covers)
        Browser.prefs.lockAll = false
        PrivateLock.startAgain()
    }

    @Test fun lock() {
        Browser.prefs.lockAll = true
        PrivateLock.startAgain()
        // The phone is set up with a PIN, or there would be nothing to ask for.
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        open(); shot("locked")
        ui.openSettings(); shot("locked-settings")
        val lock = every(ui.window.decorView).filterIsInstance<PrivateLock>().single()
        org.junit.Assert.assertTrue(lock.covers)
        // Right after it was switched on, and every time after that, coming back asks again.
        lock.isAsking = false; PrivateLock.justChecked()
        activity!!.pause().stop()
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 8_000)
        activity!!.restart().start().resume()
        org.junit.Assert.assertTrue("locked after eight seconds", lock.covers)
        Browser.prefs.lockAll = false
        PrivateLock.startAgain()
    }

    @Test fun page() {
        someData()
        open()
        val tabs = Browser.tabs
        val first = tab("https://en.wikipedia.org/wiki/Moon", "Moon - Wikipedia")
        tabs.add(first)
        first.canBack = true
        first.progress = 60
        ui.onTabUpdated(first)
        shot("page")
        ui.openMenu(); shot("menu"); ui.closeAllScreens()
        tabs.add(tab("https://github.com/", "GitHub"), select = false)
        tabs.add(tab("https://news.ycombinator.com/", "Hacker News").apply { pinned = true }, select = false)
        tabs.group(tabs.all.last { it.title == "GitHub" }, "Work")
        ui.openTabs(); shot("tabs")
        ui.tabMenu(tabs.all.last()) {}; shot("tab-menu"); ui.closeAllScreens()
        ui.say("Bookmarked", "Edit"); ui.showTask("Recording your taps", "Done") {}; shot("messages")
        ui.findInPage()
        Browser.prefs.theme = "light"
        open(); ui.openTabs(); shot("tabs-light"); ui.closeAllScreens()
        ui.openMenu(); shot("menu-light"); ui.say("Mysore.pdf is ready", "Open"); shot("menu-message")
    }

    @Test fun screens() {
        someData()
        Automations.save(Automation("1", "Morning paper", listOf(Step.of("open", "url" to "https://www.bbc.co.uk/news"), Step.of("tap", "words" to "Sign in"), Step.of("wait", "seconds" to 3), Step.of("pdf"))))
        Schedule.save(Task("1", "The Guardian", "https://www.theguardian.com/", "", LocalDateTime.now().plusHours(2), "weekdays"))
        open()
        val all = listOf<Pair<String, MainActivity.() -> Unit>>(
            "bookmarks" to { openBookmarks() }, "bookmark-edit" to { editBookmark(Browser.store.bookmarks().first()) }, "history" to { openHistory() }, "clear" to { openClear() },
            "downloads" to { openDownloads() }, "offline" to { openOffline() }, "passwords" to { openPasswords() }, "profiles" to { openProfiles() },
            "tools" to { openTools() }, "automations" to { openAutomations() }, "automation" to { openAutomation(Automations.all.first()) }, "schedule" to { openSchedule() },
            "sync" to { openSync() }, "remote" to { openRemote() }, "settings" to { openSettings() }, "help" to { openHelp() }, "about" to { openAbout() },
        ) + listOf("General", "Appearance", "Privacy", "Security", "Sites", "Connection", "Accessibility").map { section -> "settings-$section" to fun MainActivity.() { openSettings(section) } }
        for ((name, show) in all) { ui.show(); shot(name); ui.closeAllScreens(); settle() }
    }
}
