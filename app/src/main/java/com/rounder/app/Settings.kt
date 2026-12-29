package com.rounder.app

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** What the person has chosen. Everything is kept on the phone. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("rounder", Context.MODE_PRIVATE)
    private val activityManager = context.getSystemService(ActivityManager::class.java)

    /** Websites the person added. */
    var own: List<StreamApp>
        get() {
            val saved = JSONArray(prefs.getString("own", null) ?: return emptyList())
            return List(saved.length()) { saved.getJSONObject(it) }.map { StreamApp.own(it.getString("name"), it.getString("label"), it.getString("url")) }
        }
        set(value) = prefs.edit {
            putString("own", JSONArray(value.map { JSONObject().put("name", it.name).put("label", it.label).put("url", it.url) }).toString())
        }

    fun named(name: String?) = StreamApp.named(name) ?: own.find { it.name == name }

    /** Where a service opens: its usual address, unless the person gave another. */
    fun address(app: StreamApp) = prefs.getString("address.${app.name}", null) ?: app.url

    /** Null goes back to the usual address. */
    fun setAddress(app: StreamApp, url: String?) = prefs.edit { putString("address.${app.name}", url?.takeIf { it != app.url }) }

    var services: List<StreamApp>
        get() = prefs.getString("services", null)?.split(",")?.mapNotNull(::named)?.distinct().orEmpty().ifEmpty { StreamApp.STARTERS }
        set(value) = prefs.edit { putString("services", value.joinToString(",") { it.name }) }

    var last: StreamApp?
        get() = named(prefs.getString("last", null))
        set(value) = prefs.edit { putString("last", value?.name) }

    /** The service to open at launch, or null for the last one used. */
    var first: StreamApp?
        get() = named(prefs.getString("first", null))
        set(value) = prefs.edit { putString("first", value?.name) }

    /** How many services stay loaded, counting the one in front. [AUTOMATIC] goes by the phone's memory. */
    var keepOpen: Int
        get() = prefs.getInt("keepOpen", AUTOMATIC)
        set(value) = prefs.edit { putInt("keepOpen", value) }

    val automaticKeepOpen: Int by lazy {
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo).totalMem / 1e9
        when {
            activityManager.isLowRamDevice || memory < 4.5 -> 1
            memory < 7 -> 2
            else -> 3
        }
    }
    val openLimit: Int get() = if (keepOpen == AUTOMATIC) automaticKeepOpen else keepOpen

    var backgroundMusic: Boolean
        get() = prefs.getBoolean("backgroundMusic", true)
        set(value) = prefs.edit { putBoolean("backgroundMusic", value) }

    var fastScreen: Boolean
        get() = prefs.getBoolean("fastScreen", true)
        set(value) = prefs.edit { putBoolean("fastScreen", value) }

    var edgeLine: Boolean
        get() = prefs.getBoolean("edgeLine", true)
        set(value) = prefs.edit { putBoolean("edgeLine", value) }

    /** Percent. */
    var textSize: Int
        get() = prefs.getInt("textSize", 100)
        set(value) = prefs.edit { putInt("textSize", value) }

    var lock: Boolean
        get() = prefs.getBoolean("lock", false)
        set(value) = prefs.edit { putBoolean("lock", value) }

    fun desktopSite(app: StreamApp, default: Boolean) = prefs.getBoolean("desktop.${app.name}", default)

    fun setDesktopSite(app: StreamApp, on: Boolean) = prefs.edit { putBoolean("desktop.${app.name}", on) }

    companion object {
        const val AUTOMATIC = 0
    }
}
