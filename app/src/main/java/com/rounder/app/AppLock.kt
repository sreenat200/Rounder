package com.rounder.app

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout

/** Covers the app until the phone's own fingerprint, face or PIN check has passed. */
@SuppressLint("ViewConstructor")
class AppLock(context: Context, private val ask: (Intent) -> Unit) : FrameLayout(context) {

    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private var asking = false
    private var leftAt: Long? = null

    /** The phone has a fingerprint, PIN or pattern to check against. */
    val isPossible: Boolean get() = keyguard.isDeviceSecure

    init {
        setBackgroundColor(BG)
        isClickable = true
        visibility = GONE
        addView(Button(context).apply {
            setText(R.string.unlock)
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(BG)
            stateListAnimator = null
            background = rounded(-1, dp(12f))
            setOnClickListener { check() }
        }, LayoutParams(dp(140), dp(48), Gravity.CENTER))
    }

    /** Call when the app comes to the front. Coming straight back doesn't ask again. */
    fun onEnter(isOn: Boolean) {
        val away = leftAt?.let { SystemClock.elapsedRealtime() - it }
        // Removing the phone's screen lock leaves nothing to check against, so don't lock people out.
        if (!isOn || !isPossible) visibility = GONE
        else if (away == null || away > GRACE_MS) visibility = VISIBLE
        if (visibility == VISIBLE && !asking) check()
    }

    fun onLeave() {
        // The check itself is a separate screen; going to it isn't leaving, and neither is
        // leaving while still locked.
        if (!asking && visibility != VISIBLE) leftAt = SystemClock.elapsedRealtime()
    }

    fun onResult(passed: Boolean) {
        asking = false
        if (passed) {
            visibility = GONE
            leftAt = SystemClock.elapsedRealtime()
        }
    }

    private fun check() {
        @Suppress("DEPRECATION") // the replacement needs Android 11
        val intent = keyguard.createConfirmDeviceCredentialIntent(context.getString(R.string.app_name), null) ?: return
        asking = true
        ask(intent)
    }

    private companion object {
        const val GRACE_MS = 30_000L
    }
}
