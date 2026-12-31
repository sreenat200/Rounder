package com.rounder.browser

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * A tall rounded panel with one large field at its head and rows under it. The start page and the typing of an
 * address both use it, so the field stays in the same place when it is tapped. With a [style] that has a field of its
 * own there is no panel: that field and rows, straight on the page.
 */
@SuppressLint("ViewConstructor")
class SearchSheet(private val ui: MainActivity, private val look: Look, style: HomeStyle? = null) : LinearLayout(ui) {
    private val own = style?.field
    /** The field: what is typed or tapped goes first, and buttons after it. */
    val field = LinearLayout(ui).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(own?.back ?: look.raised, dp(own?.radius ?: 32f))
        setPadding(dp(24), 0, dp(if (own != null) 9 else 11), 0)
        if (own?.lifted == true) elevation = dp(8f)
        clipChildren = false
    }
    private val scroll = ScrollView(ui).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
    var scrolled: Int
        get() = scroll.scrollY
        set(y) { scroll.post { scroll.scrollTo(0, y) } }

    init {
        orientation = VERTICAL
        clipChildren = false
        isClickable = true
        if (own == null) background = rounded(look.card, 0f).apply { val r = context.dp(46f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        addView(field, LayoutParams(MATCH_PARENT, dp(own?.height ?: 56)).apply { setMargins(dp(18), dp(18), dp(18), 0) })
        addView(scroll, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    fun rows(build: Body.() -> Unit) {
        scroll.removeAllViews()
        scroll.addView(Body(ui, look, sides = if (own != null) 26 else 18).apply(build), MATCH_PARENT, WRAP_CONTENT)
        fit()
    }

    /** The rows can be scrolled clear of the gesture line. */
    fun fit() = scroll.setPadding(0, dp(20), 0, ui.bottomInset + dp(16))

    companion object {
        /** The light above the panel. It gives way when there is little height. */
        fun room(ui: MainActivity): Int = ui.resources.configuration.screenHeightDp.let { ui.dp(if (it < 560) 8 else it * 245 / 1000) }

        fun place(ui: MainActivity, room: Int = room(ui)) = FrameLayout.LayoutParams(if (ui.resources.configuration.screenWidthDp > 700) ui.dp(640) else MATCH_PARENT, MATCH_PARENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = room }
    }
}

/** How wide each of the three icons in the large field is. Together they leave room for the words. */
const val ICON = 42

/** What was read last. A page that is still open is gone back to. */
fun Body.history(open: (String) -> Unit) {
    for (visit in Browser.store.history(limit = 60).distinctBy { it.title.ifBlank { it.url } }.take(30)) {
        row(visit.title.ifBlank { siteOf(visit.url) }, site = visit.url, onHold = { ui.pageMenu(visit.url, visit.title) }) {
            val there = Browser.tabs.visible(false).firstOrNull { it.url == visit.url && it !== Browser.tabs.current }
            if (there == null) open(visit.url) else { ui.closeAllScreens(); Browser.tabs.select(there) }
        }
    }
}

/** Goes between ordinary and private tabs. An empty tab is used again instead of adding another. */
fun switchPrivate() {
    val tabs = Browser.tabs
    val from = tabs.current
    val isPrivate = from?.isPrivate != true
    tabs.visible(isPrivate).firstOrNull { it.url.isEmpty() }?.let(tabs::select) ?: tabs.open(null, isPrivate)
    if (from != null && from.isPrivate && from.url.isEmpty()) tabs.close(from)
}

/** The button for [switchPrivate]. A guest has private tabs only. */
fun MainActivity.privateButton(isPrivate: Boolean, colour: Int, then: () -> Unit = {}): View? =
    if (Browser.profile.isGuest) null else iconButton(R.drawable.ic_eyes, if (isPrivate) "Leave private" else "Go private", colour) { switchPrivate(); then() }

/** The microphone. A disc grows behind it with the voice, for as long as it is on. */
@SuppressLint("ViewConstructor")
class Mic(ui: MainActivity, size: Int, private val soft: Int, private val disc: Int, private val over: Int, private val faint: Int) : FrameLayout(ui) {
    private val icon = ui.iconView(R.drawable.home_mic, soft)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val least = dp(size * 0.5f + 7.5f)
    private var radius = 0f
    var cancelling = false
    var level: Float? = null
        set(value) {
            field = value
            icon.imageTintList = android.content.res.ColorStateList.valueOf(if (value == null) soft else over)
            invalidate()
        }

    init {
        setWillNotDraw(false)
        contentDescription = "Hold to talk"
        addView(icon, LayoutParams(dp(size), dp(size), Gravity.CENTER))
    }

    override fun onDraw(canvas: Canvas) {
        val target = level?.let { least + it * dp(6f) } ?: 0f
        radius += (target - radius) * 0.3f
        if (radius > 1f) {
            paint.color = if (cancelling) faint else disc
            canvas.drawCircle(width / 2f, height / 2f, radius, paint)
        }
        if (kotlin.math.abs(target - radius) > 0.5f) postInvalidateOnAnimation()
    }
}
