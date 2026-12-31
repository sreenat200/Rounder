package com.rounder.browser

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.graphics.scale
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** The one window: the page, the bar, and whatever is open on top of them. */
class MainActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var panes: LinearLayout
    private lateinit var home: Home
    lateinit var bar: Bar
        private set
    private lateinit var foot: LinearLayout
    private lateinit var find: FindBar
    private lateinit var lock: PrivateLock
    private val views = mutableListOf<GeckoView>()
    private val shown = arrayOfNulls<Tab>(2)
    private val overlays = mutableListOf<Overlay>()

    private var top = 0
    var bottomInset = 0
        private set
    private var keyboard = false
    private var fullscreen = false
    private var pageFullscreen: Tab? = null
    private val tabs get() = Browser.tabs
    private val current get() = Browser.tabs.current

    override fun onCreate(state: Bundle?) {
        Look.choose(this, Browser.prefs)
        setTheme(if (Look.now.isDark) R.style.Theme_Browser else R.style.Theme_Browser_Light)
        when (Browser.prefs.homeStyle) {
            "clock" -> R.style.Design_Clock
            "quiet" -> R.style.Design_Quiet
            "index" -> R.style.Design_Index
            "workspace" -> R.style.Design_Workspace
            else -> null
        }?.let { theme.applyStyle(it, true) }
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.auto(clear, clear) { true }, SystemBarStyle.auto(clear, clear) { true })
        super.onCreate(null) // tabs keep themselves
        Browser.ui = this

        stage = FrameLayout(this)
        panes = LinearLayout(this)
        home = Home(this)
        bar = Bar(this)
        find = FindBar(this)
        lock = PrivateLock(this)
        foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stage.addView(panes)
        stage.addView(home)
        root = FrameLayout(this).apply {
            addView(stage)
            addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (Browser.prefs.barOnTop) Gravity.TOP else Gravity.BOTTOM))
            addView(find, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            addView(lock, MATCH_PARENT, MATCH_PARENT)
            addView(foot, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        }
        root.foreground = clockShade
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(Type.systemBars() or Type.displayCutout())
            val typing = insets.getInsets(Type.ime()).bottom
            keyboard = typing > 0
            top = bars.top
            bottomInset = if (keyboard) 0 else bars.bottom
            root.setPadding(bars.left, if (hidesSystemBars) 0 else top, bars.right, typing)
            arrange()
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })

        if (tabs.current == null) tabs.open(null)
        onTabChosen()
        // The start page is on screen before the engine starts, so opening the app never waits for it.
        root.post { Engine.start(this) }
        if (state == null) root.post { handle(intent) }
        returnTo?.let { returnTo = null; openSettings(); openSettings(it) }
        Icons.work.execute { java.io.File(cacheDir, "uploads").deleteRecursively() }
        if (SyncFile.isOn) SyncFile.sync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val data = intent?.dataString
        when {
            intent == null -> Unit
            intent.action == Intent.ACTION_VIEW && data != null && isWeb(data) -> { closeAllScreens(); tabs.open(data, false) }
            intent.action == Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                closeAllScreens()
                tabs.open(Regex("https?://\\S+").find(text)?.value ?: addressFor(text, searchEngine(Browser.prefs)), false)
            }
            intent.action == Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")?.let { tabs.open(addressFor(it, searchEngine(Browser.prefs)), false) }
            else -> when (intent.getStringExtra("screen")) {
                "downloads" -> openDownloads()
                "task" -> intent.getStringExtra("task")?.let(Schedule::run)
                "notification" -> intent.getStringExtra("tag")?.let(SiteNotifications::tapped)
                "sound" -> SoundService.show()
                "private" -> tabs.open(null, true)
                "new" -> { closeAllScreens(); tabs.open(null, false) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lock.onEnter()
        for (tab in shown) tab?.session?.setActive(true)
    }

    override fun onPause() {
        super.onPause()
        lock.onLeave() // onStop can come ten seconds later, when the next app is slow to show
    }

    override fun onStop() {
        super.onStop()
        home.stopListening()
        tabs.save()
        Browser.store.flush()
        Shield.save()
        if (!isChangingConfigurations) {
            for (tab in shown) tab?.session?.setActive(false)
            if (SyncFile.isOn) SyncFile.sync()
        }
    }

    override fun onDestroy() {
        for (view in views) view.releaseSession()
        if (Browser.ui === this) Browser.ui = null
        if (isFinishing) {
            RemoteActions.remote.stop()
            Browser.leaving()
        }
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION") // still sent by the Android versions this runs on
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) tabs.rest(1)
    }

    override fun onConfigurationChanged(new: Configuration) {
        super.onConfigurationChanged(new)
        Engine.runtime?.configurationChanged(new)
        val was = Look.now
        Look.choose(this, Browser.prefs)
        if (Look.now !== was) return restyle()
        showHome()
        arrange()
    }

    /** Draws the app again after a change to how it looks, and goes [back] to the page of settings it was made on. */
    fun restyle(back: String? = null) {
        returnTo = back
        Look.choose(this, Browser.prefs)
        Engine.apply()
        recreate()
    }

    // Tabs

    /** The chosen tab, or the split, changed: shows the right pages. */
    fun onTabChosen() {
        pageFullscreen = null
        find.close()
        val first = current
        val second = tabs.beside
        // Each half keeps its place when the other becomes the one in use.
        val order = when {
            second == null -> listOf(first, null)
            shown[0] === second || shown[1] === first -> listOf(second, first)
            else -> listOf(first, second)
        }
        for (i in 0..1) show(i, order[i])
        home.visibility = if (first?.url.isNullOrEmpty()) View.VISIBLE else View.GONE
        if (onHome) showHome() else home.stopListening()
        // Private pages stay out of screenshots and the list of recent apps.
        keepFromScreenshots()
        lock.onTab(first)
        updateBar()
        showBar()
        arrange()
    }

    private fun show(place: Int, tab: Tab?) {
        val usable = tab?.takeIf { it.url.isNotEmpty() }
        shown[place] = usable
        if (place == 1 && usable == null) {
            views.getOrNull(1)?.let { view ->
                view.releaseSession()
                panes.removeView(view.parent as View)
                views.removeAt(1)
            }
            return
        }
        val view = views.getOrNull(place) ?: newPane()
        if (usable == null) {
            view.releaseSession()
            view.visibility = View.INVISIBLE
            return
        }
        view.visibility = View.VISIBLE
        // Only a page that is still to come is covered: one already in view would never be uncovered.
        if (view.session == null || view.session !== usable.session) view.coverUntilFirstPaint(Look.of(usable).back)
        Engine.start(this)
        Engine.whenReady {
            if (isDestroyed || shown[place] !== usable || view !in views) return@whenReady
            val session = usable.wake()
            if (view.session !== session) {
                view.releaseSession()
                // The page may still be in the other half, if the two were swapped.
                views.firstOrNull { it !== view && it.session === session }?.releaseSession()
                if (session.isOpen) view.setSession(session)
                session.selectionActionDelegate = BasicSelectionActionDelegate(this)
            }
            session.setActive(true)
        }
    }

    private fun newPane(): GeckoView {
        val view = GeckoView(this)
        view.setActivityContextDelegate { this }
        val frame = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                // Touching a half makes it the one the bar is for.
                if (event.actionMasked == MotionEvent.ACTION_DOWN && tabs.beside != null && views.indexOf(view) == shown.indexOf(tabs.beside)) tabs.focusBeside()
                return false
            }
        }
        frame.addView(view)
        views += view
        panes.addView(frame, LinearLayout.LayoutParams(0, 0, 1f))
        return view
    }

    fun onTabUpdated(tab: Tab) {
        if (tab === current) updateBar()
        if (tab === current && tab.url.isNotEmpty() && home.visibility == View.VISIBLE) onTabChosen()
    }

    fun onTabsChanged() {
        updateBar()
        if (overlays.isEmpty()) showHome()
    }

    private var barUpdate = false
    private fun updateBar() {
        // Pages report several changes at once; one redraw is enough.
        if (barUpdate) return
        barUpdate = true
        root.post {
            barUpdate = false
            val look = Look.of(current)
            panes.setBackgroundColor(look.back)
            paintBehind()
            bar.show(current)
        }
    }

    private var behind: Drawable? = null

    /** The shade of a sheet stops under the clock, so the strip there gets a shade of its own. */
    private val clockShade = object : Drawable() {
        var shade = 0f
            set(value) { field = value; invalidateSelf() }
        private val paint = android.graphics.Paint()
        override fun draw(canvas: android.graphics.Canvas) {
            if (shade <= 0f) return
            paint.color = 0xFF000000.toInt().alpha(shade)
            canvas.drawRect(0f, 0f, bounds.width().toFloat(), root.paddingTop.toFloat(), paint)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun shadeClock() {
        val target = if (overlays.lastOrNull() is Sheet) 0.6f else 0f
        if (clockShade.shade != target) ValueAnimator.ofFloat(clockShade.shade, target).apply { duration = 200; addUpdateListener { clockShade.shade = it.animatedValue as Float } }.start()
    }

    private val onHome get() = home.visibility == View.VISIBLE

    /** The start page's own light reaches under the clock and the gesture line; everything else is flat. */
    private fun paintBehind() {
        val look = Look.of(current)
        val homeInSight = onHome && overlays.all { it is Sheet }
        val typing = overlays.lastOrNull { it !is Sheet } as? AddressPanel
        val scanning = overlays.lastOrNull { it !is Sheet } as? Scanner
        when {
            scanning != null -> { behind = null; root.setBackgroundColor(scanning.look.back) }
            typing != null -> { behind = null; root.background = typing.style.backdrop() }
            !homeInSight -> { behind = null; root.setBackgroundColor(look.back) }
            behind === home.backdrop -> Unit
            else -> {
                val old = behind
                behind = home.backdrop
                root.background = if (old != null && home.fades && ValueAnimator.areAnimatorsEnabled()) TransitionDrawable(arrayOf(old, home.backdrop)).apply { startTransition(320) } else home.backdrop
            }
        }
        panes.visibility = if (onHome) View.INVISIBLE else View.VISIBLE
        val dark = overlays.lastOrNull() is Sheet || scanning != null || if (typing != null) typing.style.isDark else if (homeInSight) home.isDark else look.isDark
        shadeClock()
        WindowInsetsControllerCompat(window, root).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    private fun showHome() {
        if (!onHome) return
        home.show(current)
        paintBehind()
    }

    // The bar, which steps aside while reading

    private var hidden = 0f
    private var sliding: ValueAnimator? = null
    private var barShown = true
    private var lastY = 0
    private var travelled = 0
    private val barHeight get() = dp(Bar.HEIGHT) + if (Browser.prefs.barOnTop) -dp(8) else bottomInset
    private val hidesSystemBars get() = fullscreen || pageFullscreen != null
    // The start page brings its own controls.
    private val barGone get() = onHome || hidesSystemBars || keyboard && overlays.isEmpty() || find.isOpen
    private val barFloats get() = Browser.prefs.hideBar && tabs.beside == null && current?.url?.isNotEmpty() == true

    /** Puts everything in its place after anything that changes the room there is. */
    private fun arrange() {
        val onTop = Browser.prefs.barOnTop
        root.setPadding(root.paddingLeft, if (hidesSystemBars) 0 else top, root.paddingRight, root.paddingBottom)
        bar.visibility = if (barGone) View.GONE else View.VISIBLE
        bar.layoutParams = (bar.layoutParams as FrameLayout.LayoutParams).apply { height = barHeight }
        val room = if (barGone) 0 else barHeight
        val floats = barFloats && room > 0
        stage.layoutParams = (stage.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = if (onTop && !floats) room else 0
            bottomMargin = if (find.isOpen) dp(60) + bottomInset else if (!onTop && !floats) room else if (onTop && !hidesSystemBars && !floats && !onHome) bottomInset else 0
        }
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        panes.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        for ((i, view) in views.withIndex()) {
            val frame = view.parent as FrameLayout
            frame.layoutParams = LinearLayout.LayoutParams(if (wide) 0 else MATCH_PARENT, if (wide) MATCH_PARENT else 0, 1f).apply { if (i == 1) if (wide) marginStart = dp(3) else topMargin = dp(3) }
            val inUse = tabs.beside != null && shown[i] === current
            frame.foreground = if (inUse) rounded(0, 0f, dp(2), Look.of(current).ink) else null
            view.setDynamicToolbarMaxHeight(if (floats) room else 0)
        }
        home.setPadding(0, 0, 0, if (hidesSystemBars || home.reachesFoot) 0 else bottomInset)
        home.fit()
        foot.setPadding(0, 0, 0, if (onHome && !onTop && !home.reachesFoot && !home.standsClear) bottomInset + dp(72) else if (onTop || barGone) bottomInset + dp(8) else barHeight + dp(4))
        slideTo(if (floats && !barShown) room.toFloat() else 0f, now = true)
    }

    fun onPageScrolled(tab: Tab, y: Int) {
        if (tab !== current || !barFloats) return
        val moved = y - lastY
        lastY = y
        if (moved > 0 != travelled > 0) travelled = 0
        travelled += moved
        if (y <= dp(8) || travelled < -dp(24)) showBar()
        else if (travelled > dp(24) && y > barHeight) {
            barShown = false
            slideTo(barHeight.toFloat())
        }
    }

    fun onPageStarted(tab: Tab) {
        if (tab !== current) return
        lastY = 0
        showBar()
    }

    fun showBar() {
        travelled = 0
        barShown = true
        slideTo(0f)
    }

    private fun slideTo(target: Float, now: Boolean = false) {
        if (!now && (sliding?.isRunning == true && slideTarget == target || hidden == target)) return
        sliding?.cancel()
        slideTarget = target
        if (now || !ValueAnimator.areAnimatorsEnabled()) return place(target)
        sliding = ValueAnimator.ofFloat(hidden, target).apply {
            duration = 220
            interpolator = SPRING
            addUpdateListener { place(it.animatedValue as Float) }
            start()
        }
    }

    private var slideTarget = 0f

    private fun place(offset: Float) {
        hidden = offset
        val onTop = Browser.prefs.barOnTop
        val floats = barFloats && !barGone
        bar.translationY = if (onTop) -offset else offset
        if (!onTop) foot.translationY = offset
        stage.translationY = if (onTop && floats) barHeight - offset else 0f
        // Tells the page how much more room it has, so things fixed to its foot follow the bar.
        if (floats) views.firstOrNull()?.setVerticalClipping(-offset.toInt())
    }

    // Moving around

    fun goBack() {
        if (lock.covers) { moveTaskToBack(true); return }
        val tab = current
        val over = overlays.lastOrNull()
        when {
            over != null -> close(over)
            find.isOpen -> find.close()
            pageFullscreen != null -> pageFullscreen?.session?.exitFullScreen()
            fullscreen -> setFullscreen(false)
            tab == null -> moveTaskToBack(true)
            tab.reading -> { tab.tools.ask("reader-close"); tab.reading = false; updateBar() }
            tab.canBack -> tab.session?.goBack()
            tab.opener != null -> tabs.close(tab)
            tab.isPrivate && tab.url.isEmpty() -> tabs.close(tab)
            else -> moveTaskToBack(true)
        }
    }

    fun goHome() {
        val page = Browser.prefs.home
        val tab = current ?: return
        if (page.isNotEmpty()) return tab.load(page)
        // The start page isn't a website, so it gets its own tab and the page stays where it was.
        val blank = tabs.visible(tab.isPrivate).firstOrNull { it.url.isEmpty() }
        if (blank != null) tabs.select(blank) else tabs.open(null, tab.isPrivate)
    }

    fun editAddress() {
        val tab = current ?: return
        open(AddressPanel(this, tab))
    }

    fun addressMenu() {
        val tab = current ?: return
        sheet(null, Look.of(tab)) { close ->
            if (tab.url.isNotEmpty()) row("Copy this address", icon = R.drawable.ic_copy) { close(); copy(tab.url) }
            row("Paste and go", icon = R.drawable.ic_clipboard) { close(); pasted()?.let { tab.load(addressFor(it, searchEngine(Browser.prefs))) } }
            row(if (Browser.prefs.barOnTop) "Move the bar to the bottom" else "Move the bar to the top", icon = R.drawable.ic_scroll) {
                close()
                Browser.prefs.barOnTop = !Browser.prefs.barOnTop
                recreate()
            }
        }
    }

    fun setFullscreen(on: Boolean) {
        fullscreen = on
        systemBars(!hidesSystemBars)
        if (on) say("Press back to leave full screen")
    }

    fun onPageFullscreen(tab: Tab, on: Boolean) {
        if (on && tab !== current) tabs.focusBeside()
        pageFullscreen = tab.takeIf { on }
        systemBars(!hidesSystemBars)
        window.run { if (on) addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        // The other half of a split screen makes way.
        for ((i, view) in views.withIndex()) (view.parent as View).visibility = if (on && shown[i] !== tab) View.GONE else View.VISIBLE
    }

    private fun systemBars(visible: Boolean) {
        WindowInsetsControllerCompat(window, root).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (visible) show(Type.systemBars()) else hide(Type.systemBars())
        }
        arrange()
    }

    fun findInPage() = current?.session?.let { find.open(it, Look.of(current)); arrange() } ?: Unit
    fun onFindClosed() {
        barShown = true // finding scrolls the page, which hides the bar
        travelled = 0
        arrange()
    }

    // Things on top

    fun open(overlay: Overlay) {
        home.stopListening()
        if (overlay is Sheet) endMessage.run() // it would lie over the buttons
        root.addView(overlay, root.indexOfChild(foot), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        overlays += overlay
        overlay.enter()
        paintBehind()
        views.forEach { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    }

    fun close(overlay: Overlay) {
        if (!overlays.remove(overlay)) return
        overlay.leave { root.removeView(overlay) }
        if (overlays.isEmpty()) views.forEach { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO }
        (overlays.lastOrNull() as? Screen)?.refresh()
        (overlays.lastOrNull() as? AddressPanel)?.refresh()
        if (overlays.isEmpty()) showHome() else paintBehind()
        arrange()
    }

    fun closeAllScreens() = overlays.toList().asReversed().forEach(::close)

    fun screen(title: String, actions: LinearLayout.(Screen) -> Unit = {}, look: Look = Look.now, build: Body.(Screen) -> Unit) =
        Screen(this, title, look, actions, build).also(::open)

    fun sheet(title: String?, look: Look = Look.now, build: Body.(close: () -> Unit) -> Unit) = Sheet(this, title, look, build).also(::open)

    /** Draws every open screen, and the start page behind them, again. */
    fun refreshAll() {
        overlays.forEach { (it as? Screen)?.refresh() }
        showHome()
    }

    fun onDownloadsChanged() = refreshAll()

    fun showAddonPopup(name: String, session: GeckoSession) {
        session.open(Engine.start(this))
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) = closeAllScreens()
        }
        val view = GeckoView(this).apply { setSession(session); coverUntilFirstPaint(-1) }
        view.setOnTouchListener { touched, _ -> touched.parent.requestDisallowInterceptTouchEvent(true); false }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                view.releaseSession()
                session.close()
            }
        })
        sheet(name) { view(view, (resources.displayMetrics.heightPixels * 0.62f).toInt(), margin = 0) }
    }

    fun onTranslationOffered(tab: Tab) {
        if (tab !== current || tab.translated) return
        say("Translate this page?", "Translate") { openTranslate() }
    }

    /** Starts the whole app again, for what the engine only reads as it starts. */
    fun restart() {
        tabs.save()
        Browser.store.flush()
        // The engine writes its own settings down within a second.
        root.postDelayed({
            startActivity(Intent.makeRestartActivityTask(componentName))
            Runtime.getRuntime().exit(0)
        }, 1500)
    }

    // Messages

    private var message: View? = null
    private val endMessage = Runnable { message?.let { (it.parent as? ViewGroup)?.removeView(it) }; message = null }

    /** A short line at the foot of the screen, or at its head while a sheet has its buttons at the foot, with at most one thing to do about it. */
    fun say(words: String, action: String? = null, onAction: () -> Unit = {}) {
        root.removeCallbacks(endMessage)
        endMessage.run()
        val look = Look.now
        val strip = strip(words, action, look.ink, look.back) { endMessage.run(); onAction() }
        strip.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (overlays.lastOrNull() is Sheet) root.addView(LinearLayout(this).apply { addView(strip); message = this }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply { topMargin = top + dp(8) })
        else { foot.addView(strip, 0); message = strip }
        root.postDelayed(endMessage, if (action == null) 3500 else 6500)
    }

    private var task: View? = null

    /** Something that is still going on, such as a recording, and how to end it. */
    fun showTask(words: String, action: String, onAction: () -> Unit) {
        hideTask()
        val look = Look.now
        task = strip(words, action, look.raised, look.ink, onAction).also { foot.addView(it) }
    }

    fun hideTask() {
        task?.let { foot.removeView(it) }
        task = null
    }

    private fun strip(words: String, action: String?, back: Int, ink: Int, onAction: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(back, dp(18f))
        elevation = dp(6f)
        isClickable = true
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) }
        addView(label(words, 15f, ink, lines = 3).apply { setPadding(dp(18), dp(14), dp(12), dp(14)) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (action != null) addView(label(action, 15f, ink, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(64)
            minHeight = dp(48)
            setPadding(dp(16), 0, dp(18), 0)
            background = pressable(null, ink, dp(18f))
            setOnClickListener { onAction() }
        })
    }

    fun ask(title: String, about: String?, yes: String, no: String = "Cancel", onNo: () -> Unit = {}, onYes: () -> Unit) {
        if (isFinishing || isDestroyed) return onNo()
        var agreed = false
        AlertDialog.Builder(this).setTitle(title).setMessage(about)
            .setPositiveButton(yes) { _, _ -> agreed = true }
            .setNegativeButton(no, null)
            .setOnDismissListener { if (agreed) onYes() else onNo() }
            .show()
    }

    fun askText(title: String, hint: String, text: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, onText: (String) -> Unit) {
        val input = field(hint, text, type).apply { setSelectAllOnFocus(true) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(framed(input))
            .setPositiveButton("Save") { _, _ -> input.text.toString().trim().let { if (it.isNotEmpty()) onText(it) } }
            .setNegativeButton("Cancel", null).show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
    }

    // Working with Android

    private var onResult: ((Intent?) -> Unit)? = null
    private val results = registerForActivityResult(StartActivityForResult()) { result ->
        onResult.also { onResult = null }?.invoke(if (result.resultCode == Activity.RESULT_OK) result.data ?: Intent() else null)
    }

    /** Opens another app's screen and hands back what it returns, or null if it was left. */
    fun forResult(intent: Intent, done: (Intent?) -> Unit) {
        onResult?.invoke(null)
        onResult = done
        runCatching { results.launch(intent) }.onFailure {
            onResult = null
            say("No app on this phone can do that")
            done(null)
        }
    }

    private var onPermissions: ((Boolean) -> Unit)? = null
    private val permissions = registerForActivityResult(RequestMultiplePermissions()) { answers ->
        onPermissions.also { onPermissions = null }?.invoke(answers.values.any { it })
    }

    fun askAndroid(names: List<String>, done: (Boolean) -> Unit) {
        val missing = names.filter { (it != "android.permission.POST_NOTIFICATIONS" || Build.VERSION.SDK_INT >= 33) && checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) return done(true)
        onPermissions?.invoke(false)
        onPermissions = done
        permissions.launch(missing.toTypedArray())
    }

    fun keepFromScreenshots() {
        val locks = Browser.prefs.lockAll
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!locks)
        if (current?.isPrivate == true || tabs.beside?.isPrivate == true || locks && Build.VERSION.SDK_INT < 33) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** While the browser is locked nothing under the lock takes keys or is read aloud. */
    fun behindLock(shut: Boolean) {
        for (i in 0 until root.childCount) root.getChildAt(i).let { view ->
            if (view === lock) return@let
            view.importantForAccessibility = if (shut) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            (view as? ViewGroup)?.descendantFocusability = if (shut) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        if (shut) currentFocus?.let { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0); it.clearFocus() }
    }

    val hasScreenLock get() = getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** Fingerprint, face or PIN. A phone without any of them has nothing to check, so it passes. */
    fun checkOwner(done: (Boolean) -> Unit) {
        val guard = getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION") // the replacement needs Android 11
        val check = if (guard.isDeviceSecure) guard.createConfirmDeviceCredentialIntent("Confirm it's you", null) else null
        if (check == null) done(true) else { lock.isAsking = true; forResult(check) { lock.isAsking = false; done(it != null) } }
    }

    fun askToBeDefault() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleHeld(RoleManager.ROLE_BROWSER)) return say("This is already your browser")
            return forResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) { if (it != null) say("Links now open here") }
        }
        startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    fun share(text: String, title: String? = null) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title), null))
    }

    fun copy(text: String, secret: Boolean = false) {
        val clip = ClipData.newPlainText("", text)
        // Keeps a password out of the preview Android shows.
        if (secret && Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) say("Copied") // newer phones say so themselves
    }

    fun pasted(): String? = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()?.ifEmpty { null }

    /** A picture of the page in use, [width] pixels across. */
    fun capture(width: Int, done: (Bitmap?) -> Unit) {
        val view = views.getOrNull(shown.indexOf(current).coerceAtLeast(0))
        if (view?.session?.isOpen != true || view.width == 0 || current?.url.isNullOrEmpty()) return done(null)
        runCatching {
            view.capturePixels().whenDone({ done(null) }) { full -> done(full?.let { it.scale(width, (it.height.toLong() * width / it.width).toInt().coerceAtLeast(1)) }) }
        }.onFailure { done(null) }
    }

    fun openUri(uri: Uri) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }

    private companion object {
        var returnTo: String? = null
    }
}
