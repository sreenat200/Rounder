package com.rounder.browser

import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/** Talks to the built-in page tools inside one tab's page: reader, zoom, dark pages, saving and automations. */
class PageTools(private val tab: Tab) : WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private var port: WebExtension.Port? = null
    private var last = 0
    private val waiting = mutableMapOf<Int, (Any?) -> Unit>()
    private val parts = mutableMapOf<Int, Array<String?>>()

    val isConnected get() = port != null

    fun attach(session: GeckoSession) {
        Engine.pageTools?.let { session.webExtensionController.setMessageDelegate(it, this, "rounder") }
    }

    /** [done] gets the page's answer, or null if it couldn't do it. */
    fun ask(type: String, vararg with: Pair<String, Any?>, done: (Any?) -> Unit = {}) {
        val port = port ?: return done(null)
        val id = ++last
        waiting[id] = done
        port.postMessage(JSONObject().put("type", type).put("id", id).apply { with.forEach { (key, value) -> put(key, value) } })
    }

    /** Tells the page how it should look. Runs for each new page and after a settings change. */
    fun setUp() {
        val prefs = Browser.prefs
        ask("setup", "zoom" to prefs.siteZoom(tab.host), "dark" to prefs.darkPages, "ads" to (prefs.blockAds && tab.host !in prefs.adsAllowed))
    }

    override fun onConnect(port: WebExtension.Port) {
        disconnected()
        this.port = port
        port.setDelegate(this)
        setUp()
        if (Automations.isRecording(tab)) ask("record", "on" to true)
    }

    override fun onDisconnect(port: WebExtension.Port) {
        if (port === this.port) disconnected()
    }

    fun disconnected() {
        port = null
        parts.clear()
        waiting.values.toList().also { waiting.clear() }.forEach { it(null) }
    }

    override fun onPortMessage(message: Any, port: WebExtension.Port) {
        if (message !is JSONObject || port !== this.port) return
        when (message.optString("type")) {
            "done" -> waiting.remove(message.optInt("id"))?.invoke(message.opt("value"))
            "failed" -> waiting.remove(message.optInt("id"))?.invoke(null)
            "part" -> onPart(message)
            "icon" -> Icons.fetch(tab, message.optString("url"))
            "step" -> Automations.recorded(tab, message.getJSONObject("step"))
            "skipped-secret" -> Browser.ui?.say("Passwords and card numbers are never recorded")
        }
    }

    private fun onPart(message: JSONObject) {
        val id = message.getInt("id")
        val all = parts.getOrPut(id) { arrayOfNulls(message.getInt("total").coerceIn(1, 1000)) }
        val index = message.getInt("index")
        if (index in all.indices) all[index] = message.getString("text")
        if (all.any { it == null }) return
        parts.remove(id)
        waiting.remove(id)?.invoke(all.joinToString(""))
    }

    companion object {
        private var settings: WebExtension.Port? = null

        /** The page tools' own background part, which runs the ad blocker. */
        val background = object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                settings = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) { Shield.add((message as? JSONObject)?.optInt("stopped") ?: 0) }
                })
                sendAdSettings()
            }
        }

        fun sendAdSettings() {
            val prefs = Browser.prefs
            settings?.postMessage(JSONObject().put("type", "ads").put("on", prefs.blockAds).put("allowed", JSONArray(prefs.adsAllowed.toList())))
        }
    }
}
