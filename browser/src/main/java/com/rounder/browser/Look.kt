package com.rounder.browser

import android.content.Context
import android.content.res.Configuration

/** The colours of the whole app. Pages keep their own. */
class Look(val back: Int, val card: Int, val raised: Int, val ink: Int, val soft: Int, val line: Int, val isDark: Boolean) {
    companion object {
        private val DARK = Look(0xFF1B1C20.toInt(), 0xFF2D2E32.toInt(), 0xFF4F5054.toInt(), 0xFFF6F6F8.toInt(), 0xFFBCBDC2.toInt(), 0x1FFFFFFF, true)
        private val LIGHT = Look(0xFFF5F5F7.toInt(), 0xFFFFFFFF.toInt(), 0xFFE8E8EC.toInt(), 0xFF111114.toInt(), 0xFF61616A.toInt(), 0x17000000, false)
        /** Skylight carries its evening colours through the whole app. */
        private val EVENING = Look(0xFF17153A.toInt(), 0xFF26215A.toInt(), 0xFF3C357A.toInt(), -1, 0xFFC3BDE0.toInt(), 0x24FFFFFF, true)
        private val MORNING = Look(0xFFF6F3FB.toInt(), 0xFFFFFFFF.toInt(), 0xFFE7E1F4.toInt(), 0xFF2A2140.toInt(), 0xFF665C80.toInt(), 0x1A2A2140, false)
        /** Private tabs always look like this, so nobody mistakes one for an ordinary tab. */
        val PRIVATE = Look(0xFF0E0B14.toInt(), 0xFF1B1528.toInt(), 0xFF2C2240.toInt(), 0xFFF5F3FF.toInt(), 0xFFAFA4C4.toInt(), 0x24FFFFFF, true)
        const val DANGER_DARK = 0xFFFF8A80.toInt()
        const val DANGER_LIGHT = 0xFFB3261E.toInt()

        var now = DARK
            private set

        fun choose(context: Context, prefs: Prefs) {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val dark = prefs.theme == "dark" || prefs.theme == "system" && night
            if (prefs.homeStyle == "sky") { now = if (dark) EVENING else MORNING; return }
            // Swiss Paper is a light page, and the rest of the app goes with it.
            now = if (prefs.homeStyle != "swiss" && dark) DARK else LIGHT
        }

        fun of(tab: Tab?) = if (tab?.isPrivate == true) PRIVATE else now
    }
}

/** Names for groups of tabs are set apart by these. */
val GROUP_COLOURS = listOf(0xFF5B9DF5, 0xFFE8795A, 0xFF57B586, 0xFFC58AF0, 0xFFE0A93B, 0xFFE56A97).map { it.toInt() }
