package com.rounder.browser

import android.content.Context
import android.net.ConnectivityManager
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController.ClearFlags
import org.mozilla.geckoview.WebExtension

fun <T> GeckoResult<T>.whenDone(bad: (Throwable?) -> Unit = {}, good: (T?) -> Unit) = accept({ good(it) }, { bad(it) })

/** The one browser engine that every tab runs in, set up from [Prefs]. */
object Engine {
    private const val TOOLS = "resource://android/assets/page-tools/"
    private const val TOOLS_ID = "page-tools@rounder.browser"

    var runtime: GeckoRuntime? = null
        private set
    var pageTools: WebExtension? = null
        private set
    private var ready = false
    private val waiting = mutableListOf<() -> Unit>()

    fun start(context: Context): GeckoRuntime = runtime ?: create(context.applicationContext).also { runtime = it }

    /** Runs [action] once pages can load: the ad blocker and page tools have to be in place first. */
    fun whenReady(action: () -> Unit) {
        if (ready) action() else waiting += action
    }

    private fun create(context: Context): GeckoRuntime {
        val prefs = Browser.prefs
        val settings = GeckoRuntimeSettings.Builder()
            .contentBlocking(ContentBlocking.Settings.Builder().safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT).cookiePurging(true).build())
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .loginAutofillEnabled(true)
            .extensionsWebAPIEnabled(true) // lets the add-ons site's own Add button work
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(prefs.textSize / 100f)
            .remoteDebuggingEnabled(prefs.usbDebugging)
            .isolatedProcessEnabled(prefs.highSecurity) // pages in a process that Android lets do almost nothing
            .build()
        val runtime = GeckoRuntime.create(context, settings)
        this.runtime = runtime
        runtime.autocompleteStorageDelegate = Autofill
        runtime.setWebNotificationDelegate(SiteNotifications)
        apply()
        val done = { tools: WebExtension? ->
            pageTools = tools
            ready = true
            Addons.start(runtime)
            waiting.toList().also { waiting.clear() }.forEach { it() }
        }
        if (prefs.clearOnExit) runtime.storageController.clearData(LEAVING)
        // Without the page tools the browser should still open pages.
        runtime.webExtensionController.ensureBuiltIn(TOOLS, TOOLS_ID).whenDone({ done(null) }) { tools ->
            if (tools == null) return@whenDone done(null)
            tools.setMessageDelegate(PageTools.background, "rounder")
            runtime.webExtensionController.setAllowedInPrivateBrowsing(tools, true).whenDone({ done(tools) }) { done(it ?: tools) }
        }
        return runtime
    }

    /** Passes every setting on. Safe to call after any change; the engine ignores what stayed the same. */
    fun apply() {
        val runtime = runtime ?: return
        val prefs = Browser.prefs
        val saving = isSavingData(runtime)
        runtime.settings.apply {
            setFontSizeFactor(prefs.textSize / 100f)
            setWebFontsEnabled(prefs.siteFonts && !saving)
            setRemoteDebuggingEnabled(prefs.usbDebugging)
            setGlobalPrivacyControl(prefs.doNotSell)
            setForceUserScalableEnabled(prefs.zoomAnywhere)
            setPreferredColorScheme(if (Look.now.isDark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT)
            setAllowInsecureConnections(
                when (prefs.httpsOnly) {
                    "always" -> GeckoRuntimeSettings.HTTPS_ONLY
                    "private" -> GeckoRuntimeSettings.HTTPS_ONLY_PRIVATE
                    else -> GeckoRuntimeSettings.ALLOW_ALL
                },
            )
            setTrustedRecursiveResolverUri(prefs.dnsServer)
            setTrustedRecursiveResolverMode(
                when (prefs.dns) {
                    "prefer" -> GeckoRuntimeSettings.TRR_MODE_FIRST
                    "only" -> GeckoRuntimeSettings.TRR_MODE_ONLY
                    else -> GeckoRuntimeSettings.TRR_MODE_DISABLED
                },
            )
            contentBlocking.setEnhancedTrackingProtectionLevel(
                when (prefs.tracking) {
                    "strict" -> ContentBlocking.EtpLevel.STRICT
                    "off" -> ContentBlocking.EtpLevel.NONE
                    else -> ContentBlocking.EtpLevel.DEFAULT
                },
            )
            contentBlocking.setStrictSocialTrackingProtection(prefs.tracking == "strict")
            contentBlocking.setQueryParameterStrippingEnabled(prefs.tracking == "strict")
            contentBlocking.setCookieBehavior(
                when (prefs.cookies) {
                    "own" -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
                    "none" -> ContentBlocking.CookieBehavior.ACCEPT_NONE
                    "all" -> ContentBlocking.CookieBehavior.ACCEPT_ALL
                    else -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
                },
            )
        }
        pref("permissions.default.image", if (saving) 2 else null)
        pref("network.prefetch-next", if (saving) false else null)
        pref("network.http.speculative-parallel-limit", if (saving) 0 else null)
        pref("ui.prefersReducedMotion", if (prefs.lessMotion) 1 else null)
        pref("browser.display.document_color_use", if (prefs.highContrast) 2 else null)
        pref("layout.css.always_underline_links", if (prefs.underlineLinks) true else null)
        for (script in listOf("x-western", "x-unicode", "x-devanagari", "x-tamil", "x-kannada", "x-telugu", "x-malayalam", "x-bengali", "ar", "zh-CN", "ja", "ko")) {
            pref("font.minimum-size.$script", prefs.smallestText.takeIf { it > 0 })
        }
        // Mozilla keeps this off on Android for now, so it takes both. The engine reads them only as it starts.
        pref("dom.webgpu.enabled", if (prefs.webGpu) true else null)
        pref("gfx.webgpu.ignore-blocklist", if (prefs.webGpu) true else null)
        // The engine's own checks are good; these also refuse what is allowed for the sake of old servers.
        val high = prefs.highSecurity
        for (old in listOf("aes_128_sha", "aes_256_sha", "aes_128_gcm_sha256", "aes_256_gcm_sha384")) pref("security.ssl3.rsa_$old", if (high) false else null) // no forward secrecy
        pref("security.ssl.require_safe_negotiation", if (high) true else null)
        pref("security.tls.enable_0rtt_data", if (high) false else null) // could be sent again by someone listening
        pref("security.cert_pinning.enforcement_level", if (high) 2 else null)
        pref("media.peerconnection.ice.default_address_only", if (high) true else null) // calls don't give other addresses away
        runtime.settings.setFingerprintingProtection(high)
        applyProxy(prefs)
        PageTools.sendAdSettings()
    }

    private fun applyProxy(prefs: Prefs) {
        val on = prefs.proxy != "off" && prefs.proxyHost.isNotBlank() && prefs.proxyPort in 1..65535
        val web = on && prefs.proxy == "http"
        val socks = on && prefs.proxy == "socks"
        pref("network.proxy.http", prefs.proxyHost.takeIf { web })
        pref("network.proxy.http_port", prefs.proxyPort.takeIf { web })
        pref("network.proxy.ssl", prefs.proxyHost.takeIf { web })
        pref("network.proxy.ssl_port", prefs.proxyPort.takeIf { web })
        pref("network.proxy.socks", prefs.proxyHost.takeIf { socks })
        pref("network.proxy.socks_port", prefs.proxyPort.takeIf { socks })
        pref("network.proxy.socks_version", if (socks) 5 else null)
        pref("network.proxy.socks_remote_dns", if (socks) true else null)
        // If the proxy stops answering, pages fail instead of quietly going around it.
        pref("network.proxy.failover_direct", if (on) false else null)
        pref("network.proxy.type", if (on) 1 else null)
    }

    private fun pref(name: String, value: Any?) {
        val user = GeckoPreferenceController.PREF_BRANCH_USER
        val result = when (value) {
            null -> GeckoPreferenceController.clearGeckoUserPref(name)
            is Boolean -> GeckoPreferenceController.setGeckoPref(name, value, user)
            is Int -> GeckoPreferenceController.setGeckoPref(name, value, user)
            else -> GeckoPreferenceController.setGeckoPref(name, value.toString(), user)
        }
        result.whenDone {}
    }

    private fun isSavingData(runtime: GeckoRuntime): Boolean = when (Browser.prefs.dataSaver) {
        "always" -> true
        "mobile" -> Browser.app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        else -> false
    }

    class Clearing(val name: String, val about: String, val flags: Long)

    val CLEARING = listOf(
        Clearing("Cookies and site data", "Signs you out of websites", ClearFlags.COOKIES or ClearFlags.DOM_STORAGES or ClearFlags.AUTH_SESSIONS),
        Clearing("Saved images and files", "Pages load a little slower at first", ClearFlags.ALL_CACHES),
        Clearing("Site permissions", "Camera, location and other choices", ClearFlags.PERMISSIONS or ClearFlags.SITE_SETTINGS),
    )

    /** What goes when someone has chosen to clear data on leaving. */
    val LEAVING = CLEARING[0].flags or CLEARING[1].flags

    fun clear(flags: Long, done: () -> Unit = {}) {
        if (flags == 0L) return done()
        if (flags and ClearFlags.PERMISSIONS != 0L) SiteChoices.clear()
        val runtime = start(Browser.app)
        runtime.storageController.clearData(flags).whenDone({ done() }) { done() }
    }
}
