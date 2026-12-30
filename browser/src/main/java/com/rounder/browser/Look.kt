package com.rounder.browser

import android.content.Context
import android.content.res.Configuration

/** The colours of the whole app. Pages keep their own. */
class Look(val back: Int, val card: Int, val raised: Int, val ink: Int, val soft: Int, val line: Int, val isDark: Boolean) {
    companion object {
        private val DARK = Look(0xFF0C0E12.toInt(), 0xFF161922.toInt(), 0xFF242834.toInt(), 0xFFF5F7FA.toInt(), 0xFFA3A8B3.toInt(), 0x1FFFFFFF, true)
        private val LIGHT = Look(0xFFF5F5F7.toInt(), 0xFFFFFFFF.toInt(), 0xFFE8E8EC.toInt(), 0xFF111114.toInt(), 0xFF61616A.toInt(), 0x17000000, false)
        /** Private tabs always look like this, so nobody mistakes one for an ordinary tab. */
        val PRIVATE = Look(0xFF0E0B14.toInt(), 0xFF1B1528.toInt(), 0xFF2C2240.toInt(), 0xFFF5F3FF.toInt(), 0xFFAFA4C4.toInt(), 0x24FFFFFF, true)
        const val DANGER_DARK = 0xFFFF8A80.toInt()
        const val DANGER_LIGHT = 0xFFB3261E.toInt()

        var now = DARK
            private set

        fun choose(context: Context, prefs: Prefs) {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            // Swiss Paper is a light page, and the rest of the app goes with it.
            now = if (prefs.homeStyle != "swiss" && (prefs.theme == "dark" || prefs.theme == "system" && night)) DARK else LIGHT
        }

        fun of(tab: Tab?) = if (tab?.isPrivate == true) PRIVATE else now
    }
}

/** Names for groups of tabs are set apart by these. */
val GROUP_COLOURS = listOf(0xFF5B9DF5, 0xFFE8795A, 0xFF57B586, 0xFFC58AF0, 0xFFE0A93B, 0xFFE56A97).map { it.toInt() }
