package com.rounder.browser

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.InputType
import kotlin.reflect.KMutableProperty0
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/** One setting, found by its name or by [also], other words people may look for. */
private class Setting(val section: String, val name: String, val also: String, val show: Body.(icon: Int) -> Unit)

private val SECTIONS = listOf(
    Triple("General", "Search, start page, tabs", R.drawable.ic_settings),
    Triple("Appearance", "Theme, address bar, text", R.drawable.ic_type),
    Triple("Privacy", "Ads, trackers, cookies", R.drawable.ic_shield),
    Triple("Security", "High security, encryption, lock", R.drawable.ic_lock),
    Triple("Sites", "Camera, location, pop-ups", R.drawable.ic_globe),
    Triple("Connection", "Secure DNS, proxy, data saver", R.drawable.ic_server),
    Triple("Accessibility", "Zoom, contrast, motion", R.drawable.ic_accessibility),
)

/** Collects settings as they are described below. */
private class Settings(val ui: MainActivity) {
    val all = mutableListOf<Setting>()
    var section = ""
    val prefs get() = Browser.prefs

    fun flag(name: String, about: String?, value: KMutableProperty0<Boolean>, also: String = "", then: () -> Unit = {}) {
        all += Setting(section, name, also) { icon -> toggle(name, about, value.get(), icon) { value.set(it); then() } }
    }

    fun <T> pick(name: String, options: List<Pair<T, String>>, value: KMutableProperty0<T>, also: String = "", explain: Map<T, String> = emptyMap(), then: () -> Unit = {}) {
        all += Setting(section, name, also) { icon -> pick(name, options, value.get(), icon, explain = explain) { value.set(it); then(); ui.refreshAll() } }
    }

    fun link(name: String, about: () -> String?, also: String = "", action: () -> Unit) {
        all += Setting(section, name, also) { icon -> row(name, about(), icon) { action() } }
    }

    fun engine() = Engine.apply()
}

private fun MainActivity.allSettings(): List<Setting> = Settings(this).apply {
    section = "General"
    pick("Search engine", SEARCH_ENGINES.map { it.id to it.name } + ("custom" to "Your own"), prefs::search, "google duckduckgo bing") {
        if (prefs.search == "custom") askOwnEngine { refreshAll() }
    }
    flag("Search suggestions", "Sends what you type to DuckDuckGo, without cookies. Never from private tabs", prefs::suggestions)
    link("Home page", { prefs.home.ifEmpty { "Start page" } }, "start homepage") {
        sheet("Home page") { close ->
            row("Start page", "Your shortcuts and recent pages", chosen = prefs.home.isEmpty()) { prefs.home = ""; close() }
            row("A website", prefs.home.ifEmpty { null }, chosen = prefs.home.isNotEmpty()) {
                close()
                askText("Home page", "Address", prefs.home.ifEmpty { "https://" }, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { originOf(it) ?: return@askText say("That address isn't complete"); prefs.home = addressFor(it, SEARCH_ENGINES.first()); refreshAll() }
            }
        }
    }
    flag("Keep tabs", "Open the same tabs next time", prefs::keepTabs, "restore session")
    pick("Links to other apps", listOf("ask" to "Ask each time", "always" to "Always open the app", "never" to "Stay in the browser"), prefs::otherApps, "external apps")
    flag("Ask before downloading", null, prefs::askDownload, "downloads")
    link("Default browser", { "Open links from other apps here" }, "default") { askToBeDefault() }

    section = "Appearance"
    pick("Home screen", HomeStyle.STYLES, prefs::homeStyle, "start page style design", mapOf("clock" to "The time and date, the search and a row of icons", "quiet" to "The search in the middle, with almost nothing else", "index" to "The date and your last pages as a list", "workspace" to "The search and eight shortcuts in one panel by your thumb", "sky" to "An evening sky, your last pages and a white search in reach of your thumb", "search" to "A large field on a panel, with your recent pages under it", "obsidian" to "Recent cards, shortcuts and a dock", "swiss" to "Cream paper with a greeting. Always light", "arc" to "Pins above a ringed search", "zen" to "Black, with only the last page and the search", "spaces" to "A colour for each list, favourites as icons and your open tabs below")) { restyle("Appearance") }
    if (prefs.homeStyle in setOf("obsidian", "swiss", "arc", "zen")) pick("Accent colour", HomeStyle.ACCENTS, prefs::accent, "home screen")
    if (prefs.homeStyle == "clock") flag("Clock on the home screen", "The time and the date", prefs::homeClock, "start page hide time date") { refreshAll() }
    flag("Recent pages on the home screen", null, prefs::homeRecent, "start page continue") { refreshAll() }
    flag("Shortcuts on the home screen", null, prefs::homeShortcuts, "start page tiles") { refreshAll() }
    pick("Theme", listOf("system" to "Same as the phone", "light" to "Light", "dark" to "Dark"), prefs::theme, "dark mode light night") { restyle("Appearance") }
    flag("Dark pages", "Darkens websites that are only light", prefs::darkPages, "dark mode night") { Browser.tabs.all.forEach { it.tools.setUp() } }
    pick("Address bar", listOf(false to "At the bottom", true to "At the top"), prefs::barOnTop, "toolbar position") { restyle("Appearance") }
    flag("Hide the bar while scrolling", null, prefs::hideBar, "toolbar") { onTabChosen() }
    link("Text size", { "${prefs.textSize}%" }, "font bigger") {
        sheet("Text size on websites") { percentage(50..250, 10, prefs.textSize) { prefs.textSize = it; engine() } }
    }
    pick("Smallest text", listOf(0 to "As the site chose", 10 to "Small", 13 to "Medium", 16 to "Large", 20 to "Very large"), prefs::smallestText, "font minimum") { engine() }
    flag("Fonts from websites", "Off uses the phone's own font everywhere", prefs::siteFonts) { engine() }
    flag("Always ask for desktop sites", "For new tabs", prefs::desktop, "computer version")

    section = "Privacy"
    flag("Block ads", "Stops about 47,000 ad and tracking addresses. YouTube's own ads need uBlock Origin, in Extensions", prefs::blockAds, "ad blocker adblock") { PageTools.sendAdSettings() }
    link("Sites that may show ads", { prefs.adsAllowed.size.let { if (it == 0) "None" else "$it" } }, "ad blocker exceptions") { siteList("Sites that may show ads", prefs::adsAllowed) { PageTools.sendAdSettings() } }
    pick("Tracking protection", listOf("standard" to "Standard", "strict" to "Strict", "off" to "Off"), prefs::tracking, "trackers", mapOf("standard" to "Blocks known trackers without breaking sites", "strict" to "Blocks more. Some sites may not work", "off" to "Sites can follow you")) { engine() }
    pick("Cookies", listOf("separate" to "Keep each site's apart", "own" to "Only from the site you visit", "none" to "Block all", "all" to "Allow all"), prefs::cookies, "third party", mapOf("separate" to "Recommended. Sign-ins work, following you doesn't", "none" to "You won't be able to sign in to sites")) { engine() }
    flag("Tell sites not to sell my data", "Sends the Global Privacy Control signal", prefs::doNotSell, "do not track") { engine() }
    flag("Clear data when I leave", "History, cookies and files, when the app is closed", prefs::clearOnExit)
    link("Clear data now", { null }, "browsing history cookies cache delete") { openClear() }
    link("Passwords and autofill", { null }, "cards addresses payment") { openPasswords() }

    section = "Security"
    all += Setting(section, "High security", "strict protection encryption safe") { icon ->
        toggle("High security", "The strictest protection at once. A few older sites, and Wi-Fi with a sign-in page, may not work", prefs.highSecurity, icon) { on ->
            HighSecurity.set(on)
            engine()
            refreshAll()
            say(if (on) "High security is on. Restart to finish" else "Restart the browser to finish", "Restart") { restart() }
        }
    }
    all += Setting(section, "Encrypt what I do", "encryption history bookmarks tabs aes") { icon ->
        toggle("Encrypt what I do", "Locks history, bookmarks, the list of downloads and open tabs with AES-256. Only this phone can open them", prefs.encrypt, icon) { on ->
            if (Downloads.running.isNotEmpty()) say("Wait until your downloads are finished")
            else if (Browser.encrypt(on)) say(if (on) "Encrypted" else "No longer encrypted")
            else say("That didn't work, so nothing was changed")
            refreshAll()
        }
    }
    all += Setting(section, "Lock the browser", "fingerprint face pin app lock") { icon ->
        toggle("Lock the browser", "Asks for your fingerprint, face or PIN each time you come back", prefs.lockAll, icon) { on ->
            if (on && !hasScreenLock) { refreshAll(); return@toggle say("Set a screen lock in Android first") }
            // Someone who only borrowed the phone can't switch it either way.
            checkOwner { ok ->
                if (ok) { prefs.lockAll = on; PrivateLock.justChecked(); keepFromScreenshots() }
                refreshAll()
            }
        }
    }
    flag("Lock private tabs", "Asks for your fingerprint, face or PIN when you come back", prefs::lockPrivate, "incognito")
    pick("Secure connections", listOf("always" to "Always", "private" to "Only in private tabs", "off" to "When a site offers it"), prefs::httpsOnly, "https only") { engine() }
    section = "Sites"
    flag("Location", "Sites can ask", prefs::location, "gps permission")
    flag("Camera", "Sites can ask", prefs::camera, "permission")
    flag("Microphone", "Sites can ask", prefs::microphone, "permission")
    flag("Notifications", "Sites can ask", prefs::notifications, "permission")
    pick("Pop-ups", listOf("ask" to "Block and tell me", "block" to "Block", "allow" to "Allow"), prefs::popups, "popup blocker")
    pick("Videos that start by themselves", listOf("silent" to "Only without sound", "all" to "Allow", "none" to "Never"), prefs::autoplay, "autoplay")
    flag("JavaScript", "Most sites need it", prefs::javascript) { prefs.javascriptExceptions = emptySet() }
    link("JavaScript exceptions", { prefs.javascriptExceptions.size.let { if (it == 0) "None" else "$it" } }) { siteList("JavaScript exceptions", prefs::javascriptExceptions) {} }
    all += Setting(section, "WebGPU", "graphics gpu ai experimental") { icon ->
        toggle("WebGPU", "Experimental. Lets websites use the graphics chip directly, for AI and 3D", prefs.webGpu, icon) { on ->
            fun set() { prefs.webGpu = on; engine(); refreshAll(); say("Restart the browser to finish", "Restart") { restart() } }
            if (!on) return@toggle set()
            refreshAll() // it stays off until the answer
            ask("Turn on WebGPU?", "The makers of the engine keep this off on Android because it isn't finished. Websites may crash, and a harmful one could use a fault in the graphics driver. Turn it on only while you need it, for sites you trust.", "Turn on") { set() }
        }
    }
    link("What each site may use", { "The answers you gave" }, "permissions controls") { openPermissions() }
    link("Android's permissions for this app", { null }) { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }

    section = "Connection"
    pick("Secure DNS", listOf("off" to "Use the network's", "prefer" to "When it works", "only" to "Always"), prefs::dns, "doh https", mapOf("off" to "Your provider sees which sites you look up", "prefer" to "Hides the names of sites from your provider", "only" to "Sites won't open if the DNS server doesn't answer")) { engine() }
    pick("DNS server", DNS, prefs::dnsServer, "cloudflare quad9") { engine() }
    pick("Proxy", listOf("off" to "Off", "http" to "HTTP", "socks" to "SOCKS5"), prefs::proxy, "vpn") { if (prefs.proxy != "off" && prefs.proxyHost.isEmpty()) askProxy() else engine() }
    link("Proxy server", { if (prefs.proxyHost.isEmpty()) "Not set" else "${prefs.proxyHost}:${prefs.proxyPort}" }, "vpn") { askProxy() }
    link("VPN", { "Set up in Android" }) { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
    pick("Data saver", listOf("off" to "Off", "mobile" to "On mobile data", "always" to "Always"), prefs::dataSaver, "images", mapOf("mobile" to "Leaves out pictures and web fonts", "always" to "Leaves out pictures and web fonts")) { engine() }

    section = "Accessibility"
    flag("Zoom on every site", "Even where a site forbids it", prefs::zoomAnywhere, "pinch") { engine() }
    link("Zoom for all sites", { "${prefs.zoom}%" }) { sheet("Zoom for all sites") { percentage(50..300, 10, prefs.zoom) { prefs.zoom = it; Browser.tabs.all.forEach { tab -> tab.tools.setUp() } } } }
    flag("High contrast", "Replaces the colours of websites", prefs::highContrast) { engine() }
    flag("Underline links", null, prefs::underlineLinks) { engine() }
    flag("Less movement", "Asks websites to leave out animations. The app itself follows Android's setting", prefs::lessMotion, "reduce motion animation") { engine() }
    link("Android's accessibility settings", { "Screen reader, colours, text size of the app" }) { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
}.all

private val DNS = listOf(
    "https://mozilla.cloudflare-dns.com/dns-query" to "Cloudflare",
    "https://dns.quad9.net/dns-query" to "Quad9, blocks harmful sites",
    "https://dns.google/dns-query" to "Google",
    "https://dns.adguard-dns.com/dns-query" to "AdGuard, blocks ads",
)

/** The settings whose names hold [words], with the section each is in. */
fun MainActivity.settingsFor(words: String): List<Pair<String, String>> = allSettings().filter { fits(it, words) }.map { it.section to it.name }

private fun fits(setting: Setting, words: String) = words.trim().lowercase().split(" ").all { it in (setting.name + " " + setting.also).lowercase() }

fun MainActivity.openSettings(section: String? = null) {
    if (section != null) return screen(section) { for (setting in allSettings()) if (setting.section == section) setting.show(this, 0) }.let {}
    var words: Body.Words? = null
    screen("Settings", actions = { page ->
        addView(iconButton(if (words == null) R.drawable.ic_search else R.drawable.ic_close, if (words == null) "Search settings" else "Stop searching", Look.now.ink) {
            words = if (words == null) Body.Words() else null
            page.refresh()
        })
    }) {
        val all = allSettings()
        fun part(name: String) = SECTIONS.first { it.first == name }.let { (name, about, icon) -> row(name, about, icon) { openSettings(name) } }
        fun one(name: String, icon: Int) = all.first { it.name == name }.show(this, icon)
        fun everything() {
            section("Global")
            part("Sites")
            part("Privacy")
            part("Security")
            part("Connection")
            section("Defaults")
            one("Default browser", R.drawable.ic_window)
            one("Home screen", R.drawable.ic_home)
            one("Search engine", R.drawable.ic_search)
            one("Theme", R.drawable.ic_moon)
            part("General")
            section("Storage")
            row("Passwords and autofill", null, R.drawable.ic_key) { openPasswords() }
            row("Downloads", null, R.drawable.ic_download) { openDownloads() }
            row("Offline pages", null, R.drawable.ic_offline) { openOffline() }
            row("Clear data", null, R.drawable.ic_trash) { openClear() }
            section("Look and feel")
            part("Appearance")
            part("Accessibility")
            section("More")
            row("Extensions", null, R.drawable.ic_puzzle) { openAddons() }
            row("Tools", "QR codes, automations, sync, remote control", R.drawable.ic_layers) { openTools() }
            row("Help", null, R.drawable.ic_help) { openHelp() }
            row("About", "Version ${BuildConfig.VERSION_NAME}, updates", R.drawable.ic_info) { openAbout() }
            row("Reset settings", "Bookmarks, passwords and tabs stay", R.drawable.ic_reset) {
                ask("Reset settings?", "Everything in Settings goes back to how it came, including what you allowed websites. Your bookmarks, passwords, history and tabs stay.", "Reset") {
                    Browser.prefs.reset()
                    Engine.clear(org.mozilla.geckoview.StorageController.ClearFlags.PERMISSIONS)
                    restyle()
                }
            }
        }
        val typing = words ?: return@screen everything()
        val field = search("Search settings", typing) { typed ->
            if (typed.isEmpty()) return@search
            val found = all.filter { fits(it, typed) }
            for (setting in found) setting.show(this, 0)
            if (found.isEmpty()) note("No setting has that name.")
        }
        if (typing.text.isEmpty()) field.startTyping()
    }
}

fun MainActivity.askOwnEngine(done: () -> Unit) =
    askText("Your own search engine", "Address with %s where the words go", Browser.prefs.customSearch.ifEmpty { "https://" }, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
        if (isWeb(it) && "%s" in it) Browser.prefs.customSearch = it else say("The address needs %s in it. DuckDuckGo is used until then")
        done()
    }

private fun MainActivity.askProxy() {
    val prefs = Browser.prefs
    var host = prefs.proxyHost
    var port = prefs.proxyPort.takeIf { it > 0 }?.toString().orEmpty()
    sheet("Proxy server") { close ->
        input("Address", host, InputType.TYPE_TEXT_VARIATION_URI) { host = it.trim() }
        input("Port", port, InputType.TYPE_CLASS_NUMBER) { port = it }
        button("Save") {
            if (host.isEmpty() || port.toIntOrNull() !in 1..65535) return@button say("Type an address and a port")
            prefs.proxyHost = host
            prefs.proxyPort = port.toInt()
            Engine.apply()
            close()
        }
        note("The proxy can see which sites you open. A user name and password are asked for when it needs them.")
    }
}

private fun MainActivity.siteList(title: String, value: KMutableProperty0<Set<String>>, then: () -> Unit) {
    screen(title) {
        for (host in value.get().sorted()) row(host, end = endButton(R.drawable.ic_close, "Remove $host") { value.set(value.get() - host); then(); refreshAll() })
        if (value.get().isEmpty()) note("No sites yet. You can also add one from the lock in the address bar.")
        button("Add a site", strong = false) {
            askText("Add a site", "Address, such as example.com", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
                value.set(value.get() + hostOf(originOf(it) ?: return@askText say("That address isn't complete")))
                then()
                refreshAll()
            }
        }
    }
}

private fun MainActivity.openPermissions() {
    val storage = Engine.start(this).storageController
    var known = emptyList<ContentPermission>()
    val screen = screen("What each site may use") {
        val media = SiteChoices.all()
        val sites = (known.map { hostOf(it.uri) } + media.keys).distinct().sorted()
        if (sites.isEmpty()) empty(R.drawable.ic_shield_check, "No answers yet", "When a site asks for your camera, location or similar, your answer is listed here.")
        for (host in sites) {
            section(host)
            for (one in known.filter { hostOf(it.uri) == host }) toggle(one.label!!, null, one.value == ContentPermission.VALUE_ALLOW) { storage.setPermission(one, if (it) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY) }
            for ((what, allowed) in media[host].orEmpty()) toggle(what.replaceFirstChar(Char::uppercase), null, allowed) { SiteChoices.set(host, what, it) }
        }
    }
    storage.allPermissions.whenDone { all ->
        known = all.orEmpty().filter { it.label != null && it.value != ContentPermission.VALUE_PROMPT }
        if (screen.isAttachedToWindow) screen.refresh()
    }
}

// Help and about

private val HELP = listOf(
    "Move between tabs" to "Swipe sideways along the address. Swipe up from it to see every tab. Hold the tabs button for a new one.",
    "Find anything" to "Type the name of a setting or a feature in the address field, such as dark or translate.",
    "A page looks wrong" to "Tap the lock in the address bar, switch off Block ads here and see if it helps. Otherwise try Desktop site in the menu.",
    "Ads on YouTube" to "They come from YouTube itself, so the built-in blocker can't tell them apart. uBlock Origin, under Extensions, can.",
    "A film doesn't play" to "Some services only play in the browsers and apps they have approved, or in lower quality elsewhere. That can't be changed from here.",
    "Pages and memory" to "Only a few tabs stay loaded, so the phone stays quick. The others load again where you left them.",
    "Read without a connection" to "Choose Save or print in the menu, then Keep for offline. The page is under Offline pages.",
    "Guest mode" to "Under Profiles. Your own tabs and passwords are out of sight, and nothing the guest does is kept.",
)

fun MainActivity.openHelp() {
    screen("Help") {
        for ((title, text) in HELP) row(title, text)
        section("Something isn't working")
        row("Report a problem", "On this app's GitHub page", R.drawable.ic_external) { closeAllScreens(); Browser.tabs.open("https://github.com/$REPO/issues") }
    }
}

private const val REPO = "sreenat200/Rounder"

fun MainActivity.openAbout() {
    screen("About") {
        note("Version ${BuildConfig.VERSION_NAME}, on Firefox's engine ${org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION}.\nAndroid ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}.")
        button("Check for updates") { checkForUpdates() }
        note("The browser collects nothing about you and has no server of its own. It connects to the sites you open, to Mozilla and Google for lists of dangerous sites, to Mozilla for extensions and translation, and to DuckDuckGo for search suggestions if they are on. What you say while holding the microphone goes to your phone's own speech service, which is often Google's.")
        section("Made with")
        for ((name, about, url) in LICENCES) row(name, about) { closeAllScreens(); Browser.tabs.open(url) }
        note("Not made by or connected with Mozilla.")
    }
}

private val LICENCES = listOf(
    Triple("GeckoView", "The engine. Mozilla Public License 2.0", "https://www.mozilla.org/MPL/2.0/"),
    Triple("Readability", "The reader. Apache License 2.0", "https://github.com/mozilla/readability"),
    Triple("Eruda", "Developer tools. MIT License", "https://github.com/liriliri/eruda"),
    Triple("StevenBlack hosts", "The ad list. MIT License", "https://github.com/StevenBlack/hosts"),
    Triple("Geist, Hanken Grotesk, IBM Plex Sans, Onest, Figtree, Inter, JetBrains Mono and Instrument Serif", "The app's typefaces. SIL Open Font License 1.1", "https://openfontlicense.org/"),
    Triple("ZXing", "Reads QR codes. Apache License 2.0", "https://github.com/zxing/zxing"),
    Triple("Lucide", "The icons. ISC License", "https://lucide.dev/license"),
)

/** Looks at the project's releases for a browser newer than this one. */
private fun MainActivity.checkForUpdates() {
    val request = WebRequest.Builder("https://api.github.com/repos/$REPO/releases?per_page=30").addHeader("Accept", "application/vnd.github+json").build()
    GeckoWebExecutor(Engine.start(this)).fetch(request, GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS).whenDone({ say("Couldn't check. Look at your connection") }) { response ->
        val body = response?.body
        // A project without public releases answers with "not found".
        if (body == null || response.statusCode == 404) return@whenDone say("You have the latest version that was published")
        Icons.work.execute {
            val newest = runCatching { newestRelease(String(body.use { it.readUpTo(3_000_000) })) }
            Browser.main.post {
                val found = newest.getOrElse { return@post say("Couldn't check. Try again later") }
                if (found == null || !isNewer(found.first, BuildConfig.VERSION_NAME)) say("You have the latest version that was published")
                else ask("Version ${found.first} is out", "Download it and open the file to update. Your data stays.", "Download") { closeAllScreens(); Browser.tabs.open(found.second) }
            }
        }
    }
}

/** Browser releases are tagged "browser-1.2"; the version and page of the newest. */
fun newestRelease(json: String): Pair<String, String>? = org.json.JSONArray(json).items()
    .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") && it.getString("tag_name").startsWith("browser-") }
    .map { it.getString("tag_name").removePrefix("browser-") to it.getString("html_url") }
    .reduceOrNull { best, one -> if (isNewer(one.first, best.first)) one else best }

fun isNewer(one: String, than: String): Boolean {
    val a = one.split(".").map { it.toIntOrNull() ?: 0 }
    val b = than.split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) (a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
    return false
}
