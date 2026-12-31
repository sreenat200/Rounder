package com.rounder.browser

import android.animation.ValueAnimator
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
    private var since = 0L
    private val moves = ValueAnimator.areAnimatorsEnabled()
    var cancelling = false
    var level: Float? = null
        set(value) {
            if (value != null && field == null) since = android.os.SystemClock.uptimeMillis()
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
        // Waves run outwards from under the finger, higher with the voice.
        val now = level
        if (now != null && !cancelling && moves) {
            paint.style = Paint.Style.STROKE
            paint.color = disc
            for (n in 0..2) {
                val way = (android.os.SystemClock.uptimeMillis() - since) / 1800f - n / 3f
                if (way < 0) continue
                val part = way % 1f
                paint.strokeWidth = dp(1.5f) + now * dp(2.5f)
                paint.alpha = ((1 - part) * (70 + 110 * now)).toInt()
                canvas.drawCircle(width / 2f, height / 2f, least + part * dp(46f), paint)
            }
            paint.style = Paint.Style.FILL
            postInvalidateOnAnimation()
        }
        if (radius > 1f) {
            paint.color = if (cancelling) faint else disc
            canvas.drawCircle(width / 2f, height / 2f, radius, paint)
        }
        if (kotlin.math.abs(target - radius) > 0.5f) postInvalidateOnAnimation()
    }
}

/** The voice as a row of bars, beside the words while the microphone is held. It takes no room otherwise. */
@SuppressLint("ViewConstructor")
class Wave(ui: MainActivity, private val colour: Int, private val faint: Int, private val most: Int = 13) : View(ui) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = dp(3f) }
    private val moves = ValueAnimator.areAnimatorsEnabled()
    private var shown = 0f
    /** Gives way to the words as soon as there are any. */
    var short = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    var cancelling = false
    var level: Float? = null
        set(value) {
            field = value
            visibility = if (value == null) GONE else VISIBLE
            if (value == null) shown = 0f
            invalidate()
        }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(dp(6.5f * bars).toInt(), MeasureSpec.getSize(height))

    private val bars get() = if (short) 5 else most

    override fun onDraw(canvas: Canvas) {
        val level = level ?: return
        val bars = bars
        shown += ((if (cancelling) 0f else level) - shown) * 0.25f
        val time = if (moves) android.os.SystemClock.uptimeMillis() / 1000f else 0f
        val tall = minOf(height.toFloat(), dp(34f))
        paint.color = if (cancelling) faint else colour
        for (n in 0 until bars) {
            val across = (n + 0.5f) / bars
            // Low and rolling in silence; every bar has a beat of its own when there is a voice. The ends stay lower.
            val calm = 0.5f + 0.5f * kotlin.math.sin(time * 5f - n * 0.75f)
            val beat = 0.5f + 0.5f * kotlin.math.sin(time * (9f + n * 7 % 5) + n * 2.4f)
            val high = (0.06f + 0.16f * calm + shown * (0.25f + 0.55f * beat)) * (0.45f + 0.55f * kotlin.math.sin(Math.PI.toFloat() * across))
            val half = tall * high.coerceAtMost(1f) / 2
            val x = dp(2f) + (width - dp(4f)) * across
            canvas.drawLine(x, height / 2f - half, x, height / 2f + half, paint)
        }
        if (moves || kotlin.math.abs(level - shown) > 0.01f) postInvalidateOnAnimation()
    }
}
