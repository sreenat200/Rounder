package com.rounder.browser

import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.ProgressDelegate.SecurityInformation
import org.mozilla.geckoview.StorageController.ClearFlags

/** About the site in the address bar: whether it is safe, what it may do, and what is stopped. */
fun MainActivity.openSiteSheet() {
    val tab = Browser.tabs.current ?: return
    if (!isWeb(tab.url)) return
    // Both answers come from the page, so the sheet waits a moment for them.
    tab.tools.ask("blocked") { ads ->
        val runtime = Engine.runtime ?: return@ask
        runtime.storageController.getPermissions(tab.url, tab.profile.context, tab.isPrivate).whenDone({ show(tab, ads, emptyList()) }) { show(tab, ads, it.orEmpty()) }
    }
}

private fun MainActivity.show(tab: Tab, ads: Any?, permissions: List<ContentPermission>) {
    val prefs = Browser.prefs
    val host = tab.host
    val security = tab.security
    sheet(siteOf(tab.url), Look.of(tab)) { close ->
        val broken = security != null && (security.isException || security.mixedModeActive == SecurityInformation.CONTENT_LOADED)
        when {
            security?.isSecure == true && !broken -> {
                val issuer = security.certificate?.issuerX500Principal?.name?.let { Regex("O=([^,]+)").find(it)?.groupValues?.get(1)?.trim('"') }
                row("The connection is secure", "Others can't read or change what you send" + if (issuer == null) "" else ". Checked by $issuer", R.drawable.ic_lock)
            }
            else -> row("The connection isn't secure", "Others may see what you type here", R.drawable.ic_warning, danger = true)
        }
        val adCount = (ads as? Number)?.toInt() ?: 0
        val blocking = prefs.blockAds && host !in prefs.adsAllowed
        toggle("Block ads here", if (blocking) "$adCount blocked on this page" else if (!prefs.blockAds) "Off for all sites, in Settings" else "Ads are allowed on this site", blocking, R.drawable.ic_shield) { on ->
            if (on) { prefs.blockAds = true; prefs.adsAllowed -= host } else prefs.adsAllowed += host
            PageTools.sendAdSettings()
            close()
            tab.reload()
        }
        if (prefs.tracking != "off") row(
            when (tab.trackersBlocked) { 0 -> "No trackers found"; 1 -> "1 tracker blocked"; else -> "${tab.trackersBlocked} trackers blocked" },
            "Companies that follow you from site to site", R.drawable.ic_eye_off,
        ) { close(); openSettings("Privacy") }
        toggle("JavaScript", "Most sites need it", tab.allowsScripts(tab.url), R.drawable.ic_braces) { on ->
            prefs.javascriptExceptions = if (on == prefs.javascript) prefs.javascriptExceptions - host else prefs.javascriptExceptions + host
            close()
            tab.reload()
        }

        val media = SiteChoices.all()[host].orEmpty()
        val known = permissions.filter { it.label != null && it.value != ContentPermission.VALUE_PROMPT }
        if (known.isNotEmpty() || media.isNotEmpty()) section("What this site may use")
        for (one in known) toggle(one.label!!, null, one.value == ContentPermission.VALUE_ALLOW) { on ->
            Engine.runtime?.storageController?.setPermission(one, if (on) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        }
        for ((what, allowed) in media) toggle(what.replaceFirstChar(Char::uppercase), null, allowed) { SiteChoices.set(host, what, it) }

        section("Data")
        row("Clear this site's data", "Signs you out here and forgets its cookies", R.drawable.ic_cookie) {
            close()
            ask("Clear data for ${siteOf(tab.url)}?", "You'll be signed out of this site.", "Clear") {
                val flags = ClearFlags.COOKIES or ClearFlags.DOM_STORAGES or ClearFlags.ALL_CACHES or ClearFlags.AUTH_SESSIONS or ClearFlags.PERMISSIONS
                SiteChoices.clear(host)
                Engine.runtime?.storageController?.clearDataFromHost(host, flags)?.whenDone({ say("The data couldn't be cleared") }) {
                    tab.reload(fresh = true)
                    say("Cleared")
                }
            }
        }
    }
}
