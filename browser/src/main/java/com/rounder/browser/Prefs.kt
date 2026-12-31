package com.rounder.browser

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.json.JSONObject

/** Everything that can be set. Each value has its default here, so a reset is just forgetting them all. */
class Prefs(context: Context) {
    private val saved: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // General
    var home by text("home", "") // empty is the app's own start page
    var search by text("search", "duckduckgo")
    var customSearch by text("customSearch", "")
    var suggestions by flag("suggestions", true)
    var keepTabs by flag("keepTabs", true)
    var otherApps by text("otherApps", "ask") // ask, always, never
    var askDownload by flag("askDownload", true)

    // Appearance
    var theme by text("theme", "dark") // system, light, dark
    var homeStyle by text("homeDesign", "clock") // clock, quiet, index, workspace, sky, search, obsidian, swiss, arc, zen, spaces
    var accent by text("accent", "#E5E7EB")
    var homeClock by flag("homeClock", true)
    var homeRecent by flag("homeRecent", true)
    var homeShortcuts by flag("homeShortcuts", true)
    var homeSpace by text("homeSpace", "Personal")
    var barOnTop by flag("barOnTop", false)
    var hideBar by flag("hideBar", true)
    var textSize by number("textSize", 100)
    var smallestText by number("smallestText", 0)
    var siteFonts by flag("siteFonts", true)
    var zoom by number("zoom", 100)
    var darkPages by flag("darkPages", false)
    var desktop by flag("desktop", false)

    // Privacy
    var tracking by text("tracking", "standard") // standard, strict, off
    var blockAds by flag("blockAds", true)
    var adsAllowed by hosts("adsAllowed")
    var cookies by text("cookies", "separate") // separate, own, none, all
    var httpsOnly by text("httpsOnly", "always") // always, private, off
    var doNotSell by flag("doNotSell", true)
    var lockPrivate by flag("lockPrivate", false)
    var clearOnExit by flag("clearOnExit", false)

    // Security
    var highSecurity by flag("highSecurity", false)
    var beforeHigh by text("beforeHigh", "{}")
    var lockAll by flag("lockAll", false)
    val encrypt get() = saved.getBoolean("encrypt", false)
    /** Only [Browser.encrypt] calls this: what is kept has to change with it. */
    fun setEncrypt(on: Boolean) = saved.edit(commit = true) { putBoolean("encrypt", on) }

    // Sites
    var javascript by flag("javascript", true)
    var javascriptExceptions by hosts("javascriptExceptions")
    var webGpu by flag("webGpu", false)
    var popups by text("popups", "ask") // ask, block, allow
    var location by flag("location", true)
    var camera by flag("camera", true)
    var microphone by flag("microphone", true)
    var notifications by flag("notifications", true)
    var autoplay by text("autoplay", "silent") // silent, all, none

    // Autofill
    var savePasswords by flag("savePasswords", true)
    var saveCards by flag("saveCards", true)
    var saveAddresses by flag("saveAddresses", true)

    // Connection
    var dns by text("dns", "off") // off, prefer, only
    var dnsServer by text("dnsServer", "https://mozilla.cloudflare-dns.com/dns-query")
    var proxy by text("proxy", "off") // off, http, socks
    var proxyHost by text("proxyHost", "")
    var proxyPort by number("proxyPort", 0)
    var dataSaver by text("dataSaver", "off") // off, mobile, always

    // Accessibility
    var zoomAnywhere by flag("zoomAnywhere", false)
    var lessMotion by flag("lessMotion", false)
    var highContrast by flag("highContrast", false)
    var underlineLinks by flag("underlineLinks", false)

    // Tools
    var usbDebugging by flag("usbDebugging", false)
    var cloudBrowser by text("cloudBrowser", "")
    var translateTo by text("translateTo", "")
    var profile by text("profile", "")
    var profiles by text("profiles", "[]")

    fun siteZoom(host: String): Int = JSONObject(saved.getString(SITE_ZOOM, "{}")!!).optInt(host, zoom)

    fun setSiteZoom(host: String, percent: Int) {
        val all = JSONObject(saved.getString(SITE_ZOOM, "{}")!!)
        if (percent == zoom) all.remove(host) else all.put(host, percent)
        saved.edit { putString(SITE_ZOOM, all.toString()) }
    }

    /** Back to how the app came. Profiles aren't a preference, so they stay, and so does how files are kept. */
    fun reset() {
        val keep = profiles to profile
        val locked = encrypt
        saved.edit(commit = true) { clear() }
        profiles = keep.first
        profile = keep.second
        setEncrypt(locked)
    }

    private fun flag(key: String, default: Boolean) = value({ getBoolean(key, default) }, { putBoolean(key, it) })
    private fun text(key: String, default: String) = value({ getString(key, default)!! }, { putString(key, it) })
    private fun number(key: String, default: Int) = value({ getInt(key, default) }, { putInt(key, it) })
    private fun hosts(key: String) = value({ getStringSet(key, emptySet())!!.toSet() }, { putStringSet(key, it) })

    private fun <T> value(read: SharedPreferences.() -> T, write: SharedPreferences.Editor.(T) -> Unit) = object : ReadWriteProperty<Any, T> {
        override fun getValue(thisRef: Any, property: KProperty<*>): T = saved.read()
        override fun setValue(thisRef: Any, property: KProperty<*>, value: T) = saved.edit { write(value) }
    }

    private companion object {
        const val SITE_ZOOM = "siteZoom"
    }
}
