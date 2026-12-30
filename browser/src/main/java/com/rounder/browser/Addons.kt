package com.rounder.browser

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtension.PermissionPromptResponse
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebExtensionController.EnableSource

/** Firefox add-ons: finding, adding, switching off and removing them, and their buttons and pop-ups. */
object Addons : WebExtensionController.PromptDelegate, WebExtension.ActionDelegate, WebExtension.TabDelegate {
    class Offer(val slug: String, val name: String, val about: String)

    /** Well-known add-ons that work on phones. More are on Mozilla's own site. */
    val OFFERS = listOf(
        Offer("ublock-origin", "uBlock Origin", "Stronger ad blocking, including video ads"),
        Offer("darkreader", "Dark Reader", "Careful dark colours for every site"),
        Offer("bitwarden-password-manager", "Bitwarden", "Passwords shared with your other devices"),
        Offer("privacy-badger17", "Privacy Badger", "Learns which companies follow you"),
        Offer("tampermonkey", "Tampermonkey", "Runs small scripts that change websites"),
        Offer("video-background-play-fix", "Video Background Play Fix", "Keeps video sound playing in the background"),
    )

    var installed: List<WebExtension> = emptyList()
        private set
    val actions = mutableMapOf<String, WebExtension.Action>()
    private val controller get() = Engine.runtime?.webExtensionController

    fun start(runtime: GeckoRuntime) {
        runtime.webExtensionController.promptDelegate = this
        refresh()
    }

    fun refresh(done: () -> Unit = {}) {
        controller?.list()?.whenDone({ done() }) { all ->
            installed = all.orEmpty().filterNot { it.isBuiltIn }.sortedBy { it.metaData.name }
            for (addon in installed) {
                addon.setActionDelegate(this)
                addon.tabDelegate = this
                Browser.tabs.all.forEach { tab -> tab.session?.let { attach(it, addon) } }
            }
            done()
        }
    }

    fun attach(session: GeckoSession) = installed.forEach { attach(session, it) }

    private fun attach(session: GeckoSession, addon: WebExtension) {
        session.webExtensionController.setTabDelegate(addon, object : WebExtension.SessionTabDelegate {
            override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
                val tab = Browser.tabs.all.firstOrNull { it.session === session } ?: return GeckoResult.fromValue(AllowOrDeny.DENY)
                Browser.tabs.close(tab)
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onUpdateTab(extension: WebExtension, session: GeckoSession, details: WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> {
                val tab = Browser.tabs.all.firstOrNull { it.session === session } ?: return GeckoResult.fromValue(AllowOrDeny.DENY)
                if (details.active == true) Browser.tabs.select(tab)
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        })
    }

    fun install(slug: String, done: (String?) -> Unit) {
        Engine.start(Browser.app)
        controller!!.install("https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi", WebExtensionController.INSTALLATION_METHOD_MANAGER).whenDone({ error ->
            val code = (error as? WebExtension.InstallException)?.code
            done(
                when (code) {
                    WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> null
                    WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "It couldn't be downloaded. Check your connection"
                    WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED -> "Mozilla has blocked this add-on because it isn't safe"
                    else -> "This add-on couldn't be added"
                },
            )
        }) { refresh { done(null) } }
    }

    fun switch(addon: WebExtension, on: Boolean, done: () -> Unit) {
        val change = if (on) controller?.enable(addon, EnableSource.USER) else controller?.disable(addon, EnableSource.USER)
        if (!on) actions.remove(addon.id)
        change?.whenDone({ done() }) { refresh(done) }
    }

    fun allowInPrivate(addon: WebExtension, on: Boolean, done: () -> Unit) {
        controller?.setAllowedInPrivateBrowsing(addon, on)?.whenDone({ done() }) { refresh(done) }
    }

    fun remove(addon: WebExtension, done: () -> Unit) {
        actions.remove(addon.id)
        controller?.uninstall(addon)?.whenDone({ done() }) { refresh(done) }
    }

    fun updateAll(done: (updated: Int) -> Unit) {
        val all = installed
        var left = all.size
        var updated = 0
        if (left == 0) return done(0)
        for (addon in all) {
            val finish = { new: WebExtension? ->
                if (new != null) updated++
                if (--left == 0) refresh { done(updated) }
            }
            controller!!.update(addon).whenDone({ finish(null) }) { finish(it) }
        }
    }

    // What an add-on may do

    override fun onInstallPromptRequest(extension: WebExtension, permissions: Array<out String>, origins: Array<out String>, data: Array<out String>): GeckoResult<PermissionPromptResponse> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(PermissionPromptResponse(false, false, false))
        val answer = GeckoResult<PermissionPromptResponse>()
        ui.ask("Add ${extension.metaData.name}?", explain(permissions, origins), "Add", "Cancel", { answer.complete(PermissionPromptResponse(false, false, false)) }) {
            answer.complete(PermissionPromptResponse(true, false, false))
        }
        return answer
    }

    override fun onUpdatePrompt(extension: WebExtension, permissions: Array<out String>, origins: Array<out String>, data: Array<out String>) =
        allow("${extension.metaData.name} was updated and asks for more", explain(permissions, origins))

    override fun onOptionalPrompt(extension: WebExtension, permissions: Array<out String>, origins: Array<out String>, data: Array<out String>) =
        allow("${extension.metaData.name} asks for more", explain(permissions, origins))

    private fun allow(title: String, about: String): GeckoResult<AllowOrDeny> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(AllowOrDeny.DENY)
        val answer = GeckoResult<AllowOrDeny>()
        ui.ask(title, about, "Allow", "No", { answer.complete(AllowOrDeny.DENY) }) { answer.complete(AllowOrDeny.ALLOW) }
        return answer
    }

    fun explain(permissions: Array<out String>, origins: Array<out String>): String {
        val everywhere = origins.any { it == "<all_urls>" || it.startsWith("*://*/") || it.startsWith("http://*/") || it.startsWith("https://*/") }
        val can = buildList {
            if (everywhere) add("Read and change everything on every website")
            else if (origins.isNotEmpty()) add("Read and change what is on " + origins.map { it.substringAfter("://").substringBefore("/").removePrefix("*.") }.distinct().take(4).joinToString(", "))
            for (permission in permissions) KNOWN[permission]?.let(::add)
        }
        return if (can.isEmpty()) "It doesn't ask for anything special." else "It will be able to:\n" + can.joinToString("\n") { "•  $it" }
    }

    private val KNOWN = mapOf(
        "tabs" to "See the addresses of your open tabs",
        "webNavigation" to "See which pages you go to",
        "history" to "See your history",
        "bookmarks" to "See and change your bookmarks",
        "downloads" to "Download files",
        "clipboardRead" to "Read what you copied",
        "clipboardWrite" to "Put text on the clipboard",
        "privacy" to "Change privacy settings",
        "proxy" to "Choose how you connect to the internet",
        "notifications" to "Show notifications",
        "browsingData" to "Clear browsing data",
        "nativeMessaging" to "Exchange messages with other programs",
    )

    // Buttons and pop-ups

    override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
        if (session == null) actions[extension.id] = action
    }

    override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = popup(extension)
    override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = popup(extension)

    private fun popup(addon: WebExtension): GeckoResult<GeckoSession>? {
        val ui = Browser.ui ?: return null
        val session = GeckoSession()
        ui.showAddonPopup(addon.metaData.name.orEmpty(), session)
        return GeckoResult.fromValue(session)
    }

    override fun onNewTab(source: WebExtension, details: WebExtension.CreateTabDetails): GeckoResult<GeckoSession> {
        val tab = Tab(Browser.profile, Browser.profile.isGuest).apply { url = details.url.orEmpty() }
        val session = tab.sessionForPopup()
        Browser.main.post { Browser.tabs.add(tab, select = details.active != false) }
        return GeckoResult.fromValue(session)
    }

    override fun onOpenOptionsPage(source: WebExtension) {
        source.metaData.optionsPageUrl?.let { Browser.tabs.open(it) }
    }
}
