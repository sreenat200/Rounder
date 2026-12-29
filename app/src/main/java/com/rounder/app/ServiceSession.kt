package com.rounder.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebRequestError

/**
 * One running streaming site. It stays alive in the background, so coming back to it is instant
 * and it is where you left it. Sign-in pop-ups stack on top of the main page.
 */
class ServiceSession(
    val app: StreamApp,
    private val activity: MainActivity,
    private val runtime: GeckoRuntime,
    layout: Layout,
    private val address: String,
) {
    /** Which version of a site to ask for, and how wide to lay it out. */
    enum class Layout(val userAgent: Int, val viewport: Int) {
        PHONE(GeckoSessionSettings.USER_AGENT_MODE_MOBILE, GeckoSessionSettings.VIEWPORT_MODE_MOBILE),

        /** The full site, laid out for the phone's own width. */
        FITTED(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP, GeckoSessionSettings.VIEWPORT_MODE_MOBILE),
        DESKTOP(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP, GeckoSessionSettings.VIEWPORT_MODE_DESKTOP),
    }

    private class Page(val session: GeckoSession) {
        var canGoBack = false

        /** False while only the empty page every session starts with is showing. */
        var isSite = false

        /** Spotify's full site showing only the library, over its player. See spotify.js. */
        var isLibrary = false
        var media: MediaSession? = null
        var state: GeckoSession.SessionState? = null
    }

    /** What the site says about itself as an app, its icons included. */
    var manifest: JSONObject? = null
        private set

    /** Where the person was when the site was put to sleep. */
    private var saved: GeckoSession.SessionState? = null

    private val pages = ArrayDeque<Page>()

    /** The page has drawn something at least once, so it needs no launch screen. */
    var hasPainted = false
        private set
    var failed = false
        private set
    var isFullscreen = false
        private set

    var layout = layout
        set(value) {
            field = value
            pages.forEach { it.session.settings.apply(value) }
        }

    val session: GeckoSession get() = pages.last().session

    /** The site isn't loaded: Rounder put it to sleep, or Android reclaimed its memory. */
    val needsRestart: Boolean get() = pages.isEmpty() || !session.isOpen

    init {
        start()
    }

    private fun start() {
        hasPainted = false
        failed = false
        val page = newPage()
        page.session.open(runtime)
        val state = saved
        saved = null
        Engine.whenReady {
            if (!page.session.isOpen) Unit
            else if (state != null) page.session.restoreState(state)
            else page.session.loadUri(address)
        }
    }

    /** Frees the memory a site in the background is using. It comes back to the same page. */
    fun sleep() {
        if (needsRestart) return
        saved = pages.first().state
        close()
        hasPainted = false
        failed = false
        isFullscreen = false
    }

    /** A sign-in window is open, and would be lost if the site went to sleep. */
    val isBusy: Boolean get() = pages.size > 1

    /** Brings the site to life in front, restarting it if it isn't loaded. */
    fun resume() {
        if (needsRestart) {
            pages.clear()
            start()
        }
        session.setActive(true)
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    }

    fun background(keepMusic: Boolean) {
        if (pages.isEmpty()) return
        if (!app.keepsPlaying || !keepMusic) pages.forEach { it.media?.pause() }
        if (!session.isOpen) return
        // Hidden pages stop drawing and slow their timers, which is what saves battery.
        session.setActive(false)
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
    }

    fun close() {
        Player.forget(this)
        pages.forEach { it.session.close() }
        pages.clear()
    }

    fun reload() {
        failed = false
        hasPainted = false
        session.reload()
    }

    fun goToStart() {
        while (pages.size > 1) pages.removeLast().session.close()
        failed = false
        hasPainted = false
        session.loadUri(address)
    }

    /** Returns false when there is nothing left to go back to. */
    fun goBack(): Boolean {
        val page = pages.lastOrNull() ?: return false
        when {
            isFullscreen -> page.session.exitFullScreen()
            page.canGoBack -> page.session.goBack()
            pages.size > 1 -> closePopup(page)
            else -> return false
        }
        return true
    }

    private fun closePopup(page: Page) {
        if (pages.size < 2 || !pages.remove(page)) return
        activity.onPageStackChanged(this)
        if (page.isLibrary && !hasPainted) painted(pages.first())
        page.session.close()
    }

    private fun GeckoSessionSettings.apply(layout: Layout) {
        userAgentMode = layout.userAgent
        viewportMode = layout.viewport
    }

    private fun newPage(): Page {
        val session = GeckoSession()
        val page = Page(session)
        session.settings.apply(layout)
        // Sites then know they are running as an app, and leave out their "install me" offers.
        session.settings.displayMode = GeckoSessionSettings.DISPLAY_MODE_STANDALONE
        session.promptDelegate = SitePrompts(activity)
        session.navigationDelegate = Navigation(page)
        session.contentDelegate = Content(page)
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                page.isSite = url != "about:blank"
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (success) painted(page)
            }

            override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {
                page.state = state
            }
        }
        session.permissionDelegate = Permissions
        session.setMediaSessionDelegate(Player.delegateFor(this, app) { page.media = it })
        pages.addLast(page)
        return page
    }

    private fun painted(page: Page) {
        if (failed || hasPainted || !page.isSite || page !== pages.lastOrNull()) return
        hasPainted = true
        activity.onSiteReady(this)
    }

    private inner class Navigation(private val page: Page) : GeckoSession.NavigationDelegate {
        override fun onLocationChange(session: GeckoSession, url: String?, perms: List<ContentPermission>, hasUserGesture: Boolean) {
            if (!page.isLibrary || url == null || !leavesLibrary(url)) return
            // A moment for the player to hear what was chosen.
            activity.window.decorView.postDelayed({ closePopup(page) }, if (url.endsWith(CLOSE_LIBRARY)) 0 else 400)
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            page.canGoBack = canGoBack
        }

        override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
            if (isWebPage(request.uri)) return null
            if (request.hasUserGesture) {
                if (request.uri == OPEN_APP) openOwnApp(activity, app) else handOver(request.uri)
            }
            return GeckoResult.fromValue(AllowOrDeny.DENY)
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            if (!isWebPage(uri)) return null
            val popup = newPage() // GeckoView opens it once it has been returned
            if (uri.endsWith(LIBRARY)) {
                popup.isLibrary = true
                popup.session.settings.apply(Layout.FITTED)
                hasPainted = false
            }
            activity.window.decorView.post {
                activity.onPageStackChanged(this@ServiceSession)
                if (popup.isLibrary) activity.onLibraryOpening(this@ServiceSession)
            }
            return GeckoResult.fromValue(popup.session)
        }

        override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
            if (page.isLibrary) closePopup(page)
            // A failure inside a pop-up, or after the site is up, is not the whole service being down.
            if (page === pages.firstOrNull() && !hasPainted) {
                failed = true
                activity.onSiteFailed(this@ServiceSession)
            }
            return null
        }
    }

    private inner class Content(private val page: Page) : GeckoSession.ContentDelegate {
        override fun onFirstContentfulPaint(session: GeckoSession) = painted(page)

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            isFullscreen = fullScreen
            activity.onFullscreenChanged(this@ServiceSession)
        }

        override fun onWebAppManifest(session: GeckoSession, manifest: JSONObject) {
            if (page === pages.firstOrNull()) this@ServiceSession.manifest = manifest
        }

        override fun onCloseRequest(session: GeckoSession) = closePopup(page)

        override fun onCrash(session: GeckoSession) = lost()

        override fun onKill(session: GeckoSession) {
            // Android needed the memory. Nothing was wrong with the page, so return to it later.
            saved = pages.firstOrNull()?.state
            lost()
        }

        private fun lost() {
            if (page !in pages) return
            close()
            hasPainted = false
            isFullscreen = false
            activity.onSiteLost(this@ServiceSession)
        }
    }

    /** False for links into other apps and for app stores, which services use to push their own app. */
    private fun isWebPage(uri: String): Boolean {
        val parsed = Uri.parse(uri)
        val host = parsed.host.orEmpty().lowercase()
        return parsed.scheme?.lowercase() in WEB_SCHEMES && STORE_HOSTS.none { host == it || host.endsWith(".$it") }
    }

    /** Paying for a plan can need a UPI app, so payment, phone and mail links still leave Rounder. */
    private fun handOver(uri: String) {
        try {
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            if (intent.data?.scheme?.lowercase() !in HAND_OVER_SCHEMES) return
            // A web page must not be able to aim at an app's private screens.
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: java.net.URISyntaxException) {
        } catch (_: SecurityException) {
        }
    }

    private object Permissions : GeckoSession.PermissionDelegate {
        private val allowed = setOf(
            GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS, // protected video
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
            GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
        )

        override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> =
            GeckoResult.fromValue(if (perm.permission in allowed) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
    }

    companion object {
        /** The address of the button hotstar.js adds. It can only open the service's own app. */
        private const val OPEN_APP = "rounder:open-app"

        // spotify.js uses these too.
        private const val LIBRARY = "#rounder-library"
        private const val CLOSE_LIBRARY = "#rounder-close"

        /** Something was chosen in the library, or its back button was tapped. Folders open in place. */
        fun leavesLibrary(url: String): Boolean {
            val address = Uri.parse(url)
            val path = address.path.orEmpty()
            return address.host == "open.spotify.com" && (url.endsWith(CLOSE_LIBRARY) || path.length > 1 && !path.startsWith("/folder"))
        }

        private val WEB_SCHEMES = setOf("http", "https", "about", "blob", "data", "javascript")
        private val STORE_HOSTS = setOf("play.google.com", "apps.apple.com", "itunes.apple.com", "app.link", "onelink.me", "spotify.link")
        private val HAND_OVER_SCHEMES = setOf("upi", "tez", "gpay", "phonepe", "paytmmp", "credpay", "tel", "mailto")
    }
}
