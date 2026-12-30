package com.rounder.browser

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Covers private tabs after the app was left, until the phone has checked who is there. */
@SuppressLint("ViewConstructor")
class PrivateLock(private val ui: MainActivity) : FrameLayout(ui) {
    var isAsking = false
    private var locked = false
    private var leftAt = 0L

    init {
        setBackgroundColor(Look.PRIVATE.back)
        isClickable = true
        visibility = GONE
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.iconView(R.drawable.ic_mask, Look.PRIVATE.ink), dp(36), dp(36))
            addView(ui.label("Private tabs are locked", 20f, Look.PRIVATE.ink, bold = true).apply { setPadding(0, dp(18), 0, dp(24)) })
            addView(ui.pillButton("Unlock", Look.PRIVATE, true) { ask() }, dp(200), dp(50))
            addView(ui.pillButton("Go to ordinary tabs", Look.PRIVATE, false) {
                Browser.tabs.run { visible(false).firstOrNull()?.let(::select) ?: open(null, false) }
            }, LinearLayout.LayoutParams(dp(200), dp(50)).apply { topMargin = dp(12) })
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun ask() = ui.checkOwner { if (it) { locked = false; onTab(Browser.tabs.current) } }

    fun onEnter() {
        if (!isAsking && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 5_000 && Browser.prefs.lockPrivate && Browser.tabs.visible(true).isNotEmpty()) locked = true
        onTab(Browser.tabs.current)
    }

    fun onLeave() {
        if (!isAsking) leftAt = SystemClock.elapsedRealtime()
    }

    fun onTab(tab: Tab?) {
        visibility = if (locked && Browser.prefs.lockPrivate && tab?.isPrivate == true) VISIBLE else GONE
    }
}
