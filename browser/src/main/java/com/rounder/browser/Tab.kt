package com.rounder.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.lang.ref.SoftReference
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ProgressDelegate.SecurityInformation
import org.mozilla.geckoview.GeckoSession.SessionState
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.ScreenLength

/** One tab. While asleep it is only an address, a title and where it was scrolled to. */
class Tab(val profile: Profile, val isPrivate: Boolean) {
    var id = newId()
        private set
    var url = ""
    var title = ""
    var pinned = false
    var group: String? = null
    var desktop = Browser.prefs.desktop
        private set
    var muted = false
        private set
    var lastSeen = System.currentTimeMillis()
    /** The tab whose page opened this one; Back returns to it. */
    var opener: Tab? = null

    var session: GeckoSession? = null
        private set
    var state: SessionState? = null
    var media: MediaSession? = null
        set(value) {
            field = value
            if (muted) value?.muteAudio(true)
        }
    var mediaTitle = ""
    var mediaArtist = ""
    /** What the page's player can do, as the engine's own flags. */
    var mediaFeatures = 0L
    val tools = PageTools(this)

    var canBack = false
    var canForward = false
    /** 0 to 100, or -1 when nothing is loading. */
    var progress = -1
    var security: SecurityInformation? = null
    var trackersBlocked = 0
    var isPlaying = false
    /** An automation is using the page, so it has to stay loaded. */
    var isBusy = false
    var reading = false
    var translated = false
    var language: String? = null
    var error = false

    val isAwake get() = session != null
    val host get() = hostOf(url)
    val name get() = title.ifBlank { if (url.isEmpty()) "New tab" else siteOf(url) }

    /** The page's engine session, started if the tab was asleep. */
    fun wake(): GeckoSession = session ?: newSession().also { session ->
        this.session = session
        session.open(Engine.start(Browser.app))
        val state = state
        if (state != null) session.restoreState(state)
        else if (url.isNotEmpty()) session.loadUri(url)
    }

    /** For a page another page opens: the engine opens the session itself. */
    fun sessionForPopup(): GeckoSession = newSession().also { session = it }

    private fun newSession(): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .contextId(profile.context)
            .allowJavascript(allowsScripts(url))
            .useTrackingProtection(Browser.prefs.tracking != "off")
            .suspendMediaWhenInactive(false)
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build()
        return GeckoSession(settings).also { TabEvents(this).attach(it) }
    }

    fun load(address: String) {
        error = false
        val old = session
        url = address
        if (old == null) {
            state = null
            Engine.whenReady { if (session == null && url == address) { wake(); Browser.ui?.onTabChosen() } }
        } else {
            applyScripts(address)
            old.loadUri(address)
        }
        Browser.ui?.onTabUpdated(this)
    }

    fun reload(fresh: Boolean = false) {
        val session = session ?: return load(url)
        applyScripts(url)
        session.reload(if (fresh) GeckoSession.LOAD_FLAGS_BYPASS_CACHE else GeckoSession.LOAD_FLAGS_NONE)
    }

    /** Moves the page by [screens], down or up. */
    fun scroll(screens: Double) {
        session?.panZoomController?.scrollBy(ScreenLength.zero(), ScreenLength.fromVisualViewportHeight(screens))
    }

    fun allowsScripts(address: String) = Browser.prefs.javascript != (hostOf(address) in Browser.prefs.javascriptExceptions)

    fun applyScripts(address: String) {
        val allow = allowsScripts(address)
        session?.settings?.let { if (it.allowJavascript != allow) it.allowJavascript = allow }
    }

    fun showDesktop(on: Boolean) {
        desktop = on
        session?.settings?.run {
            userAgentMode = if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            viewportMode = if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
        reload()
    }

    fun mute(on: Boolean) {
        muted = on
        media?.muteAudio(on)
        Browser.tabs.changed()
    }

    /** Another tab is coming to the front. Sound carries on; everything else in the page slows right down. */
    fun leave() {
        session?.setActive(false)
    }

    fun sleep() {
        val session = session ?: return
        this.session = null
        tools.disconnected()
        media = null
        isPlaying = false
        SoundService.changed(this)
        progress = -1
        reading = false
        translated = false
        session.close()
    }

    // Pictures

    var icon: Bitmap? = null
        get() = field ?: if (isPrivate) null else Icons.saved(host)?.also { field = it }
    /** Held weakly: a picture can always be read again, or taken again. Private ones exist nowhere else. */
    private var picture = SoftReference<Bitmap>(null)
    private var privatePicture: Bitmap? = null
    private val pictureFile get() = File(Browser.app.cacheDir, "tab-$id.webp")

    fun loadPicture(done: (Bitmap) -> Unit) {
        (picture.get() ?: privatePicture)?.let { return done(it) }
        if (isPrivate) return
        val file = pictureFile
        Icons.work.execute {
            val saved = runCatching { Safe.read(file)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull() ?: return@execute
            Browser.main.post { if (picture.get() == null) picture = SoftReference(saved); done(saved) }
        }
    }

    fun setPicture(new: Bitmap) {
        // A private page is never written down.
        if (isPrivate) { privatePicture = new; return }
        picture = SoftReference(new)
        val file = pictureFile
        Icons.work.execute {
            @Suppress("DEPRECATION") // the replacement needs Android 11
            runCatching { Safe.write(file, java.io.ByteArrayOutputStream().also { new.compress(Bitmap.CompressFormat.WEBP, 70, it) }.toByteArray()) }
        }
    }

    fun forgetPicture() {
        picture.clear()
        privatePicture = null
        pictureFile.delete()
    }

    fun copyFrom(other: Tab) {
        url = other.url
        title = other.title
        group = other.group
        desktop = other.desktop
        state = other.state?.let { SessionState(it) }
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("pinned", pinned).put("group", group ?: "")
        .put("desktop", desktop).put("muted", muted).put("seen", lastSeen).put("state", state?.toString() ?: "")

    fun fromJson(json: JSONObject) {
        id = json.getString("id")
        url = json.getString("url")
        title = json.getString("title")
        pinned = json.getBoolean("pinned")
        group = json.getString("group").ifEmpty { null }
        desktop = json.getBoolean("desktop")
        muted = json.getBoolean("muted")
        lastSeen = json.getLong("seen")
        state = json.getString("state").takeIf { it.isNotEmpty() }?.let { SessionState.fromString(it) }
    }
}
