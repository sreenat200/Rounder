package com.rounder.app

import android.content.Context
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.StorageController.ClearFlags

/** The one browser engine that every service runs in, and its safety settings. */
object Engine {
    private const val ADDON = "resource://android/assets/no-app-prompts/"
    private const val ADDON_ID = "no-app-prompts@rounder.app"

    private var runtime: GeckoRuntime? = null
    private var ready = false
    private val waiting = mutableListOf<() -> Unit>()

    fun get(context: Context): GeckoRuntime = runtime ?: create(context.applicationContext).also { runtime = it }

    /** Runs [action] once pages can load. The install-prompt blocker has to be in place first. */
    fun whenReady(action: () -> Unit) {
        if (ready) action() else waiting += action
    }

    /** Starts the connection to a service the person may be about to open. */
    fun connectAhead(app: StreamApp) {
        runtime?.let { GeckoWebExecutor(it).speculativeConnect(app.url) }
    }

    /** Percent of the size each site chose. */
    fun setTextSize(percent: Int) {
        runtime?.settings?.setFontSizeFactor(percent / 100f)
    }

    fun clearCache(done: () -> Unit) = clear(ClearFlags.ALL_CACHES, done)

    fun signOutEverywhere(done: () -> Unit) = clear(ClearFlags.ALL, done)

    private fun clear(what: Long, done: () -> Unit) {
        runtime?.storageController?.clearData(what)?.accept({ done() }, { done() })
    }

    private fun create(context: Context): GeckoRuntime {
        val blocking = ContentBlocking.Settings.Builder()
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookiePurging(true)
            .build()
        val settings = GeckoRuntimeSettings.Builder()
            .contentBlocking(blocking)
            .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
            .globalPrivacyControlEnabled(true)
            .remoteDebuggingEnabled(false)
            .aboutConfigEnabled(false)
            // Taps answer at once and the page never zooms by accident, as in an ordinary app.
            .doubleTapZoomingEnabled(false)
            .inputAutoZoomEnabled(false)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(Settings(context).textSize / 100f)
            .build()
        val runtime = GeckoRuntime.create(context, settings)
        val done = {
            ready = true
            waiting.toList().also { waiting.clear() }.forEach { it() }
        }
        // If the blocker can't be added, the services should still open.
        runtime.webExtensionController.ensureBuiltIn(ADDON, ADDON_ID).accept({ done() }, { done() })
        return runtime
    }
}
