package com.rounder.app

import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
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
    private lateinit var servicesPanel: ServicesPanel
    private lateinit var settingsPanel: SettingsPanel
    private lateinit var playerPanel: PlayerPanel
    private lateinit var lock: AppLock

    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        lock.onResult(it.resultCode == RESULT_OK)
    }

    private val services = mutableListOf<StreamApp>()

    /** Every service opened so far, the most recently used last. Some may be asleep. */
    private val running = LinkedHashMap<StreamApp, ServiceSession>()
    private var current: ServiceSession? = null
    private var coveredAt = 0L
    private val settings by lazy { Settings(this) }

    /** A slow connection should look slow, not like an empty black app. */
    private val admitSlow = Runnable { current?.let { if (!it.failed && !it.hasPainted) cover.slow(it.app) } }

    /** Some pages never report that they have drawn. Don't hold the launch screen forever. */
    private val giveUpWaiting = Runnable {
        Log.i(TAG, "${current?.app} never said it was ready")
        if (current?.failed == false) cover.reveal()
    }
    private val trimToLimit = Runnable { keepAwake(settings.openLimit) }
    private val trimToOne = Runnable { keepAwake(1) }
    private val showNowPlaying = { switcher.setNowPlaying(Player.track) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null) // sites are not saved in the instance state, so start clean
        Player.init(applicationContext)
        val bars = SystemBarStyle.dark(0)
        enableEdgeToEdge(bars, bars)

        web = GeckoView(this).apply { coverUntilFirstPaint(BG) }
        cover = LaunchCover(this) { retry() }
        switcher = EdgeSwitcher(this, onPick = ::pick, onLongPick = ::showMenu, onAdd = {
            switcher.hide()
            servicesPanel.open()
        }, onSettings = {
            switcher.hide()
            settingsPanel.open()
        }, onNowPlaying = {
            switcher.hide()
            playerPanel.open()
        })
        servicesPanel = ServicesPanel(this, settings, chosen = { services }, onToggle = ::toggle, onEdit = ::edit, onAddWebsite = ::addWebsite)
        settingsPanel = SettingsPanel(this, settings, SettingsActions())
        playerPanel = PlayerPanel(this) {
            playerPanel.close()
            pick(it)
        }
        lock = AppLock(this) { unlock.launch(it) }
        root = FrameLayout(this).apply {
            setBackgroundColor(BG)
            for (view in listOf(web, cover, switcher, settingsPanel, servicesPanel, playerPanel, lock)) {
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
                playerPanel.isOpen -> playerPanel.close()
                servicesPanel.isOpen -> servicesPanel.close()
                settingsPanel.isOpen -> settingsPanel.close()
                switcher.isOpen -> switcher.hide()
                current?.goBack() == true -> Unit
                else -> moveTaskToBack(true) // keeps every site alive for next time
            }
        }

        useRefreshRate()
        switcher.cueHidden = !settings.edgeLine
        Player.listen(showNowPlaying)

        services += settings.services
        switcher.setServices(services)
        open(requested(intent) ?: (settings.first ?: settings.last)?.takeIf { it in services } ?: services.first())
        switcher.show(forMs = 1300)
    }

    /** The notification opens the service that is playing. */
    private fun requested(intent: Intent) = settings.named(intent.getStringExtra(EXTRA_SERVICE))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requested(intent)?.let(::pick)
    }

    /** Many phones hold apps at 60 frames a second unless they ask for more. */
    private fun useRefreshRate() {
        @Suppress("DEPRECATION") // the replacement needs Android 11
        val display = windowManager.defaultDisplay
        val now = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (settings.fastScreen) best.modeId else 0 }
    }

    /** Puts services to sleep until at most [limit] are loaded, the longest unused first. Music is left playing. */
    private fun keepAwake(limit: Int) {
        val awake = running.values.count { !it.needsRestart }
        idle().take((awake - limit).coerceAtLeast(0)).forEach { it.sleep() }
    }

    private fun idle() = running.values.filter {
        it !== current && !it.needsRestart && !it.isBusy && Player.track?.takeIf { t -> t.isPlaying }?.owner !== it
    }

    private inner class SettingsActions : SettingsPanel.Actions {
        override fun chooseServices() = servicesPanel.open()
        override fun setLock(on: Boolean) = this@MainActivity.setLock(on)
        override fun openLimitChanged() = keepAwake(settings.openLimit)
        override fun freeMemory() = keepAwake(1)
        override fun idleServices() = idle().size
        override fun fastScreenChanged() = useRefreshRate()
        override fun edgeLineChanged() = applyCue()
        override fun textSizeChanged() = Engine.setTextSize(settings.textSize)
        override fun clearCache() = Engine.clearCache { say(getString(R.string.cache_cleared)) }
        override fun signOutEverywhere() = Engine.signOutEverywhere {
            running.values.forEach { it.close() }
            running.clear()
            current = null
            open(services.first())
            say(getString(R.string.signed_out))
        }
        override fun openEqualizer() {
            val panel = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            // Equalizers only open for an app that asks for a result.
            @Suppress("DEPRECATION") startActivityForResult(panel, 1)
        }
    }

    private fun say(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun toggle(app: StreamApp): Boolean {
        if (app !in services) {
            services += app
        } else if (services.size == 1) {
            say(getString(R.string.keep_one))
            return true
        } else {
            services -= app
            if (app == current?.app) open(services.first())
            running.remove(app)?.close()
            if (settings.first == app) settings.first = null
        }
        servicesChanged()
        return app in services
    }

    private fun servicesChanged() {
        settings.services = services
        settingsPanel.refresh()
        switcher.setServices(services)
    }

    private fun addWebsite() {
        askForSite(this, getString(R.string.add_website), address = "", name = "", other = null) { address, name ->
            val app = StreamApp.own("OWN${System.currentTimeMillis()}", name, address)
            settings.own += app
            services += app
            servicesChanged()
            servicesPanel.close()
            settingsPanel.close()
            pick(app)
        }
    }

    /** Changes where a service opens, and the name of a website the person added. */
    private fun edit(app: StreamApp) {
        val address = settings.address(app)
        val other = when {
            app.isOwn -> R.string.remove to { remove(app) }
            address != app.url -> R.string.usual_address to { save(app, app.url, app.label) }
            else -> null
        }
        askForSite(this, app.label, address, app.label.takeIf { app.isOwn }, other) { url, name -> save(app, url, name) }
    }

    private fun save(app: StreamApp, address: String, name: String) {
        val moved = address != settings.address(app)
        val updated = if (app.isOwn) StreamApp.own(app.name, name, address) else app
        if (app.isOwn) {
            settings.own = settings.own.map { if (it == app) updated else it }
            if (moved) SiteIcon.forget(this, app)
        } else {
            settings.setAddress(app, address)
        }
        services.replaceAll { if (it == app) updated else it }
        servicesChanged()
        servicesPanel.refresh()
        val wasInFront = current?.app == app
        running.remove(app)?.close()
        if (wasInFront) {
            current = null
            open(updated)
        }
    }

    private fun remove(app: StreamApp) {
        if (app in services && toggle(app)) return // the only one left
        settings.own -= app
        SiteIcon.forget(this, app)
        servicesPanel.refresh()
    }

    private fun setLock(on: Boolean): Boolean {
        val allowed = on && lock.isPossible
        if (on && !allowed) Toast.makeText(this, R.string.lock_needs_pin, Toast.LENGTH_LONG).show()
        settings.lock = allowed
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
            it.background(settings.backgroundMusic)
        }
        val site = running.remove(app) ?: ServiceSession(app, this, Engine.get(this), layoutFor(app), settings.address(app))
        running[app] = site // back at the end, as the most recently used
        current = site
        settings.last = app
        // After the switch has finished drawing, so freeing memory can't make it stutter.
        root.removeCallbacks(trimToLimit)
        root.postDelayed(trimToLimit, 1500)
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
        stopWaiting()
        cover.postDelayed(admitSlow, 12_000)
        cover.postDelayed(giveUpWaiting, 45_000)
    }

    private fun stopWaiting() {
        cover.removeCallbacks(admitSlow)
        cover.removeCallbacks(giveUpWaiting)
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
            menu.add(0, 4, 3, R.string.change_address)
            setOnMenuItemClickListener { item ->
                if (item.itemId == 4) {
                    edit(app)
                    return@setOnMenuItemClickListener true
                }
                if (item.itemId == 3) {
                    settings.setDesktopSite(app, !item.isChecked)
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
        settings.desktopSite(app, default = resources.configuration.smallestScreenWidthDp >= 600)

    private fun layoutFor(app: StreamApp) = when {
        wantsDesktop(app) -> ServiceSession.Layout.DESKTOP
        app.playsOnlyOnDesktop -> ServiceSession.Layout.FITTED
        else -> ServiceSession.Layout.PHONE
    }

    // Called by the running sites.

    fun onSiteReady(site: ServiceSession) {
        // A little later, once the site has said which icons it has.
        if (site.app.isOwn) root.postDelayed({ findIcon(site) }, 3000)
        if (site !== current) return
        stopWaiting()
        // Even a very fast site shows the logo long enough to read as an app opening, not a flicker.
        val shown = SystemClock.uptimeMillis() - coveredAt
        Log.i(TAG, "${site.app} ready after $shown ms")
        cover.postDelayed({ if (site === current && site.hasPainted) cover.reveal() }, (480 - shown).coerceAtLeast(0))
    }

    private fun findIcon(site: ServiceSession) {
        if (isDestroyed || running[site.app] !== site) return
        SiteIcon.find(applicationContext, Engine.get(this), site.app, settings.address(site.app), site.manifest) {
            if (!isDestroyed) switcher.setServices(services)
        }
    }

    fun onSiteFailed(site: ServiceSession) {
        if (site !== current) return
        stopWaiting()
        cover.fail(site.app)
    }

    fun onSiteLost(site: ServiceSession) {
        if (site === current) web.releaseSession()
        // If Rounder is in the background, the site restarts when it returns to the front.
        if (site === current && hasWindowFocus()) bringForward(site)
    }

    fun onLibraryOpening(site: ServiceSession) {
        if (site === current && !site.hasPainted) showLaunch(site.app)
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
        applyCue()
        ViewCompat.requestApplyInsets(root)
    }

    private fun applyCue() {
        switcher.cueHidden = !settings.edgeLine || current?.isFullscreen == true
    }

    override fun onStart() {
        super.onStart()
        root.removeCallbacks(trimToOne)
        val locks = settings.lock
        hideFromRecents(locks)
        lock.onEnter(locks)
        current?.let { if (it.needsRestart) bringForward(it) else it.resume() }
    }

    override fun onStop() {
        super.onStop()
        lock.onLeave()
        current?.background(settings.backgroundMusic)
        root.postDelayed(trimToOne, 5 * 60_000)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Android is short of memory. Giving some up now is what keeps Rounder from being closed.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) keepAwake(1)
    }

    override fun onDestroy() {
        super.onDestroy()
        root.removeCallbacks(trimToOne)
        Player.unlisten(showNowPlaying)
        playerPanel.close()
        running.values.forEach { it.close() }
    }

    companion object {
        const val EXTRA_SERVICE = "service"
        private const val TAG = "Rounder"
    }
}
