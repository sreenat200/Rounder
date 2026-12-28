package com.rounder.app

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.GeckoView

class MainActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private lateinit var web: GeckoView
    private lateinit var cover: LaunchCover
    private lateinit var switcher: EdgeSwitcher
    private lateinit var panel: ServicesPanel
    private lateinit var lock: AppLock

    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        lock.onResult(it.resultCode == RESULT_OK)
    }

    private val services = mutableListOf<StreamApp>()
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
        switcher = EdgeSwitcher(this, onPick = ::pick, onLongPick = ::showMenu, onAdd = ::showPanel)
        panel = ServicesPanel(this, onToggle = ::toggle, onLock = ::setLock)
        lock = AppLock(this) { unlock.launch(it) }
        root = FrameLayout(this).apply {
            setBackgroundColor(BG)
            for (view in listOf(web, cover, switcher, panel, lock)) {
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
                lock.visibility == View.VISIBLE -> moveTaskToBack(true)
                panel.isOpen -> panel.close()
                switcher.isOpen -> switcher.hide()
                current?.goBack() == true -> Unit
                else -> moveTaskToBack(true) // keeps every site alive for next time
            }
        }

        useFastestRefreshRate()

        val saved = prefs.getString(SERVICES, null)?.split(",")?.mapNotNull(::service).orEmpty()
        services += saved.ifEmpty { StreamApp.STARTERS }
        switcher.setServices(services)
        open(prefs.getString(LAST, null)?.let(::service)?.takeIf { it in services } ?: services.first())
        switcher.show(forMs = 1300)
    }

    private fun service(name: String) = StreamApp.entries.find { it.name == name }

    /** Many phones hold apps at 60 frames a second unless they ask for more. */
    private fun useFastestRefreshRate() {
        @Suppress("DEPRECATION") // the replacement needs Android 11
        val display = windowManager.defaultDisplay
        val now = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    private fun showPanel() {
        switcher.hide()
        panel.open(services, prefs.getBoolean(LOCK, false))
    }

    private fun toggle(app: StreamApp): Boolean {
        if (app !in services) {
            services += app
        } else if (services.size == 1) {
            Toast.makeText(this, R.string.keep_one, Toast.LENGTH_SHORT).show()
            return true
        } else {
            services -= app
            if (app == current?.app) open(services.first())
            running.remove(app)?.close()
        }
        prefs.edit { putString(SERVICES, services.joinToString(",") { it.name }) }
        switcher.setServices(services)
        return app in services
    }

    private fun setLock(on: Boolean): Boolean {
        val allowed = on && lock.isPossible
        if (on && !allowed) Toast.makeText(this, R.string.lock_needs_pin, Toast.LENGTH_LONG).show()
        prefs.edit { putBoolean(LOCK, allowed) }
        hideFromRecents(allowed)
        return allowed
    }

    private fun hideFromRecents(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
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
        val site = running.getOrPut(app) { ServiceSession(app, this, Engine.get(this), layoutFor(app)) }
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
                    running[app]?.layout = layoutFor(app)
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

    /** Tablets get full sites, phones get phone layouts, unless the person chose for this service. */
    private fun wantsDesktop(app: StreamApp) =
        prefs.getBoolean(DESKTOP + app.name, resources.configuration.smallestScreenWidthDp >= 600)

    private fun layoutFor(app: StreamApp) = when {
        wantsDesktop(app) -> ServiceSession.Layout.DESKTOP
        app.playsOnlyOnDesktop -> ServiceSession.Layout.FITTED
        else -> ServiceSession.Layout.PHONE
    }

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
        val locks = prefs.getBoolean(LOCK, false)
        hideFromRecents(locks)
        lock.onEnter(locks)
        current?.let { if (it.needsRestart) bringForward(it) else it.resume() }
    }

    override fun onStop() {
        super.onStop()
        lock.onLeave()
        current?.background()
    }

    private companion object {
        const val LAST = "last"
        const val DESKTOP = "desktop."
        const val SERVICES = "services"
        const val LOCK = "lock"
    }
}
