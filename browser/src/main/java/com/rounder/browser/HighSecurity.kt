package com.rounder.browser

import org.json.JSONObject

/**
 * One switch for the strictest protection. The ordinary settings really move, so everyone can see what it does and
 * loosen one of them. Switching it off puts back what they were, except where something else was chosen since.
 */
object HighSecurity {
    private val prefs get() = Browser.prefs

    fun set(on: Boolean) {
        if (on == prefs.highSecurity) return
        if (on) {
            prefs.beforeHigh = JSONObject().put("tracking", prefs.tracking).put("cookies", prefs.cookies).put("httpsOnly", prefs.httpsOnly).put("dns", prefs.dns).put("webGpu", prefs.webGpu).toString()
            prefs.tracking = "strict"
            if (prefs.cookies == "all") prefs.cookies = "separate"
            prefs.httpsOnly = "always"
            prefs.dns = "only"
            prefs.webGpu = false
        } else {
            val old = JSONObject(prefs.beforeHigh)
            if (prefs.tracking == "strict") prefs.tracking = old.optString("tracking", "standard")
            if (prefs.cookies == "separate") prefs.cookies = old.optString("cookies", "separate")
            if (prefs.httpsOnly == "always") prefs.httpsOnly = old.optString("httpsOnly", "always")
            if (prefs.dns == "only") prefs.dns = old.optString("dns", "off")
            if (!prefs.webGpu) prefs.webGpu = old.optBoolean("webGpu")
        }
        prefs.highSecurity = on
    }
}
