package com.rounder.app

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.edit

/** What the person has chosen. Everything is kept on the phone. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("rounder", Context.MODE_PRIVATE)
    private val activityManager = context.getSystemService(ActivityManager::class.java)

    var services: List<StreamApp>
        get() = prefs.getString("services", null)?.split(",")?.mapNotNull(StreamApp::named)?.distinct().orEmpty().ifEmpty { StreamApp.STARTERS }
        set(value) = prefs.edit { putString("services", value.joinToString(",") { it.name }) }

    var last: StreamApp?
        get() = StreamApp.named(prefs.getString("last", null))
        set(value) = prefs.edit { putString("last", value?.name) }

    /** The service to open at launch, or null for the last one used. */
    var first: StreamApp?
        get() = StreamApp.named(prefs.getString("first", null))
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
