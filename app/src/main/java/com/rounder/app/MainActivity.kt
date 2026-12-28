package com.rounder.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupMenu
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoView

class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var web: GeckoView
    private lateinit var cover: LaunchCover
    private lateinit var switcher: EdgeSwitcher

    private val running = mutableMapOf<StreamApp, ServiceSession>()
    private var current: ServiceSession? = null
    private var coveredAt = 0L
    private val prefs by lazy { getSharedPreferences("rounder", MODE_PRIVATE) }

    /** Some pages never report that they have drawn. Don't hold the launch screen forever. */
    private val giveUpWaiting = Runnable { if (current?.failed == false) cover.reveal() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null) // sites are not saved in the instance state, so start clean
        val bars = SystemBarStyle.dark(0)
        enableEdgeToEdge(bars, bars)

        web = GeckoView(this).apply { coverUntilFirstPaint(BG) }
        cover = LaunchCover(this) { retry() }
        switcher = EdgeSwitcher(this, onPick = ::pick, onLongPick = ::showMenu)
        root = FrameLayout(this).apply {
            setBackgroundColor(BG)
            for (view in listOf(web, cover, switcher)) {
                addView(view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            }
        }
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val kinds = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            if (current?.isFullscreen == true) {
                view.setPadding(0, 0, 0, 0)
            } else {
                insets.getInsets(kinds).let { view.setPadding(it.left, it.top, it.right, it.bottom) }
            }
            WindowInsetsCompat.CONSUMED
        }

        onBackPressedDispatcher.addCallback(this) {
            when {
                switcher.isOpen -> switcher.hide()
                current?.goBack() == true -> Unit
                else -> moveTaskToBack(true) // keeps every site alive for next time
            }
        }

        val last = StreamApp.entries.find { it.name == prefs.getString(LAST, null) } ?: StreamApp.NETFLIX
        open(last)
        switcher.show(forMs = 1300)
    }

    private fun pick(app: StreamApp) {
        switcher.hide()
        if (app != current?.app) open(app)
    }

    private fun open(app: StreamApp) {
        current?.let {
            if (it.isFullscreen) it.goBack()
            it.background()
        }
        val site = running.getOrPut(app) { ServiceSession(app, this, runtime(), wantsDesktop(app)) }
        current = site
        prefs.edit { putString(LAST, app.name) }
        switcher.setActive(app)
        bringForward(site)
    }

    private fun bringForward(site: ServiceSession) {
        site.resume()
        attach(site)
        applyFullscreen(site.isFullscreen)
        when {
            site.failed -> cover.fail(site.app)
            site.hasPainted -> {
                cover.blink(site.app)
                cover.post { cover.reveal() }
            }
            else -> showLaunch(site.app)
        }
    }

    private fun attach(site: ServiceSession) {
        if (web.session === site.session) return
        web.releaseSession()
        web.setSession(site.session)
        site.session.setActive(true)
    }

    private fun showLaunch(app: StreamApp) {
        coveredAt = SystemClock.uptimeMillis()
        cover.launch(app)
        cover.removeCallbacks(giveUpWaiting)
        cover.postDelayed(giveUpWaiting, 15_000)
    }

    private fun retry() {
        val site = current ?: return
        site.goToStart()
        attach(site)
        showLaunch(site.app)
    }

    private fun showMenu(app: StreamApp, anchor: View) {
        switcher.hold()
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, R.string.reload)
            menu.add(0, 2, 1, R.string.start_page)
            menu.add(0, 3, 2, R.string.desktop_site).setCheckable(true).isChecked = wantsDesktop(app)
            setOnMenuItemClickListener { item ->
                if (item.itemId == 3) {
                    prefs.edit { putBoolean(DESKTOP + app.name, !item.isChecked) }
                    running[app]?.desktopSite = !item.isChecked
                }
                if (app != current?.app) open(app)
                val site = running.getValue(app)
                if (item.itemId == 1) site.reload() else site.goToStart()
                attach(site)
                showLaunch(app)
                true
            }
            setOnDismissListener { switcher.hide() }
            show()
        }
    }

    private fun wantsDesktop(app: StreamApp) = prefs.getBoolean(DESKTOP + app.name, app.desktopSite)

    // Called by the running sites.

    fun onSiteReady(site: ServiceSession) {
        if (site !== current) return
        cover.removeCallbacks(giveUpWaiting)
        // Even a very fast site shows the logo long enough to read as an app opening, not a flicker.
        val shown = SystemClock.uptimeMillis() - coveredAt
        cover.postDelayed({ if (site === current && site.hasPainted) cover.reveal() }, (480 - shown).coerceAtLeast(0))
    }

    fun onSiteFailed(site: ServiceSession) {
        if (site === current) cover.fail(site.app)
    }

    fun onSiteLost(site: ServiceSession) {
        if (site === current) web.releaseSession()
        // If Rounder is in the background, the site restarts when it returns to the front.
        if (site === current && hasWindowFocus()) bringForward(site)
    }

    fun onPageStackChanged(site: ServiceSession) {
        if (site === current) attach(site)
    }

    fun onFullscreenChanged(site: ServiceSession) {
        if (site === current) applyFullscreen(site.isFullscreen)
    }

    private fun applyFullscreen(on: Boolean) {
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) window.addFlags(keepOn) else window.clearFlags(keepOn)
        WindowCompat.getInsetsController(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        switcher.cueHidden = on
        ViewCompat.requestApplyInsets(root)
    }

    override fun onStart() {
        super.onStart()
        current?.let { if (it.needsRestart) bringForward(it) else it.resume() }
    }

    override fun onStop() {
        super.onStop()
        current?.background()
    }

    private fun runtime() = sharedRuntime ?: GeckoRuntime.create(applicationContext).also { sharedRuntime = it }

    private companion object {
        const val LAST = "last"
        const val DESKTOP = "desktop."

        /** GeckoView allows one runtime per process. */
        var sharedRuntime: GeckoRuntime? = null
    }
}
