package com.rounder.browser

import android.content.Intent
import android.net.Uri
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.SlowScriptResponse
import org.mozilla.geckoview.TranslationsController.SessionTranslation
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

/** Listens to one tab's page and keeps the [Tab], the history and the screen up to date. */
class TabEvents(private val tab: Tab) :
    GeckoSession.NavigationDelegate, GeckoSession.ProgressDelegate, GeckoSession.ContentDelegate,
    GeckoSession.HistoryDelegate, GeckoSession.ScrollDelegate, GeckoSession.PrintDelegate, ContentBlocking.Delegate, MediaSession.Delegate, SessionTranslation.Delegate {

    private val ui get() = Browser.ui

    fun attach(session: GeckoSession) {
        session.navigationDelegate = this
        session.progressDelegate = this
        session.contentDelegate = this
        session.historyDelegate = this
        session.scrollDelegate = this
        session.printDelegate = this
        session.contentBlockingDelegate = this
        session.setMediaSessionDelegate(this)
        session.translationsSessionDelegate = this
        session.promptDelegate = Prompts(tab)
        session.permissionDelegate = Permissions(tab)
        tab.tools.attach(session)
        Addons.attach(session)
    }

    private fun changed() {
        ui?.onTabUpdated(tab)
    }

    // Moving between pages

    override fun onLocationChange(session: GeckoSession, url: String?, perms: List<ContentPermission>, hasUserGesture: Boolean) {
        if (url == null || url == "about:blank" && tab.url.isNotEmpty()) return
        tab.url = url
        changed()
        Browser.tabs.changed()
    }

    override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
        tab.canBack = canGoBack
        changed()
    }

    override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
        tab.canForward = canGoForward
        changed()
    }

    override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
        val scheme = request.uri.substringBefore(":").lowercase()
        if (scheme in INSIDE) {
            if (isWeb(request.uri)) tab.applyScripts(request.uri)
            return null
        }
        if (scheme == "file") return GeckoResult.fromValue(if (request.uri.startsWith("file://${Offline.folder.path}/") && ".." !in request.uri) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        if (request.hasUserGesture || request.isDirectNavigation) ui?.let { OtherApps.offer(it, tab, request.uri) }
        return GeckoResult.fromValue(AllowOrDeny.DENY)
    }

    override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
        val scheme = uri.substringBefore(":")
        if (scheme !in INSIDE) {
            ui?.let { OtherApps.offer(it, tab, uri) }
            return null
        }
        val new = Tab(tab.profile, tab.isPrivate).apply { url = uri; opener = tab }
        val opened = new.sessionForPopup()
        // The engine opens the session once it has been returned, so it is shown a moment later.
        Browser.main.post { Browser.tabs.add(new, after = tab) }
        return GeckoResult.fromValue(opened)
    }

    override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
        tab.error = true
        tab.progress = -1
        changed()
        return GeckoResult.fromValue(ErrorPage.make(uri.orEmpty(), error))
    }

    // Loading

    override fun onPageStart(session: GeckoSession, url: String) {
        tab.progress = 5
        tab.trackersBlocked = 0
        tab.error = false
        tab.reading = false
        tab.translated = false
        tab.language = null
        changed()
        ui?.onPageStarted(tab)
    }

    override fun onProgressChange(session: GeckoSession, progress: Int) {
        tab.progress = progress
        changed()
    }

    override fun onPageStop(session: GeckoSession, success: Boolean) {
        tab.progress = -1
        changed()
        if (success) Automations.pageLoaded(tab)
    }

    override fun onSecurityChange(session: GeckoSession, security: GeckoSession.ProgressDelegate.SecurityInformation) {
        tab.security = security
        changed()
    }

    override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {
        tab.state = state
        Browser.tabs.changed()
    }

    // The page

    override fun onTitleChange(session: GeckoSession, title: String?) {
        tab.title = title.orEmpty()
        if (remembers(tab.url)) Browser.store.titled(tab.url, tab.title)
        changed()
        Browser.tabs.changed()
    }

    override fun onCloseRequest(session: GeckoSession) = Browser.tabs.close(tab)

    override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
        ui?.onPageFullscreen(tab, fullScreen)
    }

    override fun onContextMenu(session: GeckoSession, x: Int, y: Int, element: GeckoSession.ContentDelegate.ContextElement) {
        ui?.let { showLinkMenu(it, tab, element) }
    }

    override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
        Downloads.offer(tab, response)
    }

    override fun onCrash(session: GeckoSession) = stopped()
    override fun onKill(session: GeckoSession) = stopped()

    /** Android took the page's memory back, or it crashed. It loads again when it is next looked at. */
    private fun stopped() {
        tab.sleep()
        if (tab === Browser.tabs.current || tab === Browser.tabs.beside) ui?.onTabChosen()
        changed()
    }

    override fun onSlowScript(session: GeckoSession, script: String): GeckoResult<SlowScriptResponse> {
        val ui = ui ?: return GeckoResult.fromValue(SlowScriptResponse.CONTINUE)
        val answer = GeckoResult<SlowScriptResponse>()
        ui.ask("This page isn't responding", "It may answer if you wait.", "Stop it", "Wait", { answer.complete(SlowScriptResponse.CONTINUE) }) { answer.complete(SlowScriptResponse.STOP) }
        return answer
    }

    override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
        ui?.onPageScrolled(tab, scrollY)
    }

    override fun onShowDynamicToolbar(session: GeckoSession) {
        ui?.showBar()
    }

    override fun onPrintWithStatus(pdf: java.io.InputStream): GeckoResult<Boolean> {
        val ui = ui ?: return GeckoResult.fromValue(false)
        return Printing.print(ui, tab.name, pdf)
    }

    // History

    override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
        val top = flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL != 0
        val failed = flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR != 0
        val redirect = flags and (GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE or GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT) != 0
        if (!top || failed || redirect || url == lastVisitedURL || !remembers(url)) return GeckoResult.fromValue(false)
        Browser.store.visited(url)
        if (tab.title.isNotEmpty() && tab.url == url) Browser.store.titled(url, tab.title)
        return GeckoResult.fromValue(true)
    }

    private fun remembers(url: String) = !tab.isPrivate && isWeb(url) && tab.profile.id == Browser.profile.id

    // Trackers

    override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
        if (event.antiTrackingCategory != 0) { tab.trackersBlocked++; Shield.add() }
    }

    // Sound

    override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
        tab.media = mediaSession
    }

    override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
        tab.media = null
        playing(false)
    }

    override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
        tab.mediaTitle = meta.title.orEmpty()
        tab.mediaArtist = meta.artist.orEmpty()
        SoundService.changed(tab)
    }

    override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) {
        tab.mediaFeatures = features
        SoundService.changed(tab)
    }

    override fun onPlay(session: GeckoSession, mediaSession: MediaSession) = playing(true)
    override fun onPause(session: GeckoSession, mediaSession: MediaSession) = playing(false)
    override fun onStop(session: GeckoSession, mediaSession: MediaSession) = playing(false)

    private fun playing(on: Boolean) {
        tab.isPlaying = on
        SoundService.changed(tab)
        ui?.onTabsChanged()
    }

    // Translation

    override fun onExpectedTranslate(session: GeckoSession) {
        ui?.onTranslationOffered(tab)
    }

    override fun onTranslationStateChange(session: GeckoSession, state: SessionTranslation.TranslationState?) {
        state?.detectedLanguages?.docLangTag?.let { tab.language = it }
        if (state?.error != null) ui?.say("This page couldn't be translated")
    }

    private companion object {
        val INSIDE = setOf("http", "https", "about", "view-source", "moz-extension", "data", "blob", "javascript", "resource")
    }
}

/** Links that belong to another app, such as a payment, a phone number or a store page. */
object OtherApps {
    fun offer(ui: MainActivity, tab: Tab, address: String) {
        val intent = intentFor(address) ?: return
        val fallback = intent.getStringExtra("browser_fallback_url")?.takeIf(::isWeb)
        fun open() = runCatching { ui.startActivity(intent) }.onFailure {
            if (fallback != null) tab.load(fallback) else ui.say("No app on this phone opens this link")
        }
        when (Browser.prefs.otherApps) {
            "always" -> open()
            "never" -> if (fallback != null) tab.load(fallback) else ui.say("This link needs another app. You can allow that in Settings")
            else -> ui.ask("Leave the browser?", siteOf(tab.url) + " wants to open another app.", "Open", "Stay", { fallback?.let(tab::load) }) { open() }
        }
    }

    private fun intentFor(address: String): Intent? = runCatching {
        val intent = if (address.startsWith("intent:")) Intent.parseUri(address, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(address))
        // A page may only open what an app offers to browsers, never a particular private screen.
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        intent.takeUnless { it.data?.scheme in setOf("file", "content") }
    }.getOrNull()
}

object ErrorPage {
    fun make(url: String, error: WebRequestError): String {
        val site = hostOf(url).ifEmpty { "this address" }
        val (title, about) = when (error.code) {
            WebRequestError.ERROR_UNKNOWN_HOST -> "Can't find $site" to "Check the address for typing mistakes. If it is right, the site may be down."
            WebRequestError.ERROR_OFFLINE, WebRequestError.ERROR_NET_INTERRUPT -> "You're offline" to "Connect to the internet and try again. Pages you saved are under Menu, Offline."
            WebRequestError.ERROR_CONNECTION_REFUSED, WebRequestError.ERROR_NET_TIMEOUT, WebRequestError.ERROR_NET_RESET -> "$site didn't answer" to "The site may be busy or down. Try again in a little while."
            WebRequestError.ERROR_PROXY_CONNECTION_REFUSED, WebRequestError.ERROR_UNKNOWN_PROXY_HOST -> "The proxy didn't answer" to "Check it in Settings, Connection, or turn it off."
            WebRequestError.ERROR_SECURITY_BAD_CERT, WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_BAD_HSTS_CERT -> "This connection isn't private" to "Someone could be pretending to be $site, so the page wasn't opened. Don't enter anything you want kept safe."
            WebRequestError.ERROR_HTTPS_ONLY -> "No secure version" to "$site only offers an unprotected connection. To open it anyway, change Secure connections in Settings, Privacy."
            WebRequestError.ERROR_SAFEBROWSING_PHISHING_URI, WebRequestError.ERROR_SAFEBROWSING_MALWARE_URI, WebRequestError.ERROR_SAFEBROWSING_UNWANTED_URI, WebRequestError.ERROR_SAFEBROWSING_HARMFUL_URI ->
                "This site is dangerous" to "$site is on a list of sites that steal information or install harmful software."
            else -> "This page didn't open" to "Try again in a moment."
        }
        val colours = Look.now
        fun css(colour: Int) = "#%06x".format(colour and 0xFFFFFF)
        val page = """<!DOCTYPE html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>${escape(title)}</title>
            <style>body{background:${css(colours.back)};color:${css(colours.ink)};font:17px/1.5 system-ui,sans-serif;margin:0;min-height:90vh;display:flex;align-items:center}
            main{padding:0 28px;max-width:30rem;margin:auto}h1{font-size:26px;line-height:1.2;margin:0 0 10px}p{color:${css(colours.soft)};margin:0}</style>
            <main><h1>${escape(title)}</h1><p>${escape(about)}</p></main>"""
        return "data:text/html;charset=utf-8;base64," + android.util.Base64.encodeToString(page.toByteArray(), android.util.Base64.NO_WRAP)
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
