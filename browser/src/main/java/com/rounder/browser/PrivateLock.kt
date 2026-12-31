package com.rounder.browser

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Covers private tabs, or the whole browser, after the app was left, until the phone has checked who is there. */
@SuppressLint("ViewConstructor")
class PrivateLock(private val ui: MainActivity) : FrameLayout(ui) {
    var isAsking = false
    private val whole get() = Browser.prefs.lockAll
    /** What the page is drawn for: the lock can be switched on while the browser is open. */
    private var drawnFor: Boolean? = null

    /** Nothing behind it can be used or read aloud. */
    val covers get() = visibility == VISIBLE && whole

    init {
        isClickable = true
        visibility = GONE
        translationZ = dp(100f) // also above pages of settings and sheets, which open later
    }

    private fun draw() {
        if (drawnFor == whole) return
        drawnFor = whole
        val look = if (whole) Look.now else Look.PRIVATE
        setBackgroundColor(look.back)
        removeAllViews()
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.iconView(if (whole) R.drawable.ic_lock else R.drawable.ic_mask, look.ink), dp(36), dp(36))
            addView(ui.label(if (whole) "The browser is locked" else "Private tabs are locked", 20f, look.ink, bold = true).apply { setPadding(0, dp(18), 0, dp(24)) }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(ui.pillButton("Unlock", look, true) { ask() }, dp(200), dp(50))
            if (!whole) addView(ui.pillButton("Go to ordinary tabs", look, false) {
                Browser.tabs.run { visible(false).firstOrNull()?.let(::select) ?: open(null, false) }
            }, LinearLayout.LayoutParams(dp(200), dp(50)).apply { topMargin = dp(12) })
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun ask() = ui.checkOwner { if (it) { locked = false; onTab(Browser.tabs.current) } }

    fun onEnter() {
        val away = leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 5_000
        if (!isAsking && (whole && (fresh || away) || away && Browser.prefs.lockPrivate && Browser.tabs.visible(true).isNotEmpty())) locked = true
        val asks = locked && whole && !isAsking
        fresh = false
        onTab(Browser.tabs.current)
        if (asks) post { if (locked && !isAsking) ask() }
    }

    fun onLeave() {
        if (!isAsking) leftAt = SystemClock.elapsedRealtime()
    }

    fun onTab(tab: Tab?) {
        val shut = locked && (whole || Browser.prefs.lockPrivate && tab?.isPrivate == true)
        val was = covers
        if (shut) draw()
        visibility = if (shut) VISIBLE else GONE
        if (was != covers) ui.behindLock(covers)
    }

    /** What outlives the screen: it is made anew when the look changes, and nobody has left then. */
    companion object {
        private var fresh = true
        private var locked = false
        private var leftAt = 0L

        /** The person who switches a lock on is the one who may be here. */
        fun justChecked() { fresh = false; locked = false }

        internal fun startAgain() { fresh = true; locked = false; leftAt = 0 }
    }
}
