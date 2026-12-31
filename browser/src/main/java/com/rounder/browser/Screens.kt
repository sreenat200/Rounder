package com.rounder.browser

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** Something on top of the page that Back closes. */
abstract class Overlay(val ui: MainActivity, val look: Look) : FrameLayout(ui) {
    init {
        isClickable = true
    }

    abstract fun enter()
    abstract fun leave(done: () -> Unit)
}

/** A full page of the app: a back arrow, a large title that shrinks into the top row when scrolled, and rows. [build] runs again on [refresh]. */
@SuppressLint("ViewConstructor")
class Screen(ui: MainActivity, private val title: String, look: Look, private val actions: LinearLayout.(Screen) -> Unit, private val build: Body.(Screen) -> Unit) : Overlay(ui, look) {
    private val scroll = ScrollView(ui).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
    private val buttons = LinearLayout(ui)
    private val small = ui.label(title, 19f, look.ink, bold = true, lines = 1).apply { setPadding(dp(8), 0, dp(8), 0); alpha = 0f; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    init {
        setBackgroundColor(look.back)
        val header = LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(ui.iconButton(R.drawable.ic_back, "Back", look.ink) { ui.close(this@Screen) })
            addView(small, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(buttons)
        }
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> small.alpha = ((y - dp(48f)) / dp(24f)).coerceIn(0f, 1f) }
        refresh()
    }

    fun refresh() {
        val y = scroll.scrollY
        scroll.removeAllViews()
        // Lines of text the width of a tablet are hard to read.
        val width = if (resources.configuration.screenWidthDp > 700) dp(640) else MATCH_PARENT
        scroll.addView(FrameLayout(ui).apply { addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.label(title, 31f, look.ink, lines = 2).apply {
                typeface = Fonts.app(ui, 700)
                letterSpacing = -0.02f
                setPadding(dp(16), dp(34), dp(16), dp(18))
                isAccessibilityHeading = true
            })
            addView(Body(ui, look).apply { build(this@Screen); setPadding(0, 0, 0, ui.bottomInset + dp(32)) })
        }, LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)) })
        buttons.removeAllViews()
        buttons.actions(this)
        scroll.post { scroll.scrollTo(0, y) }
    }

    override fun enter() {
        alpha = 0f
        translationX = dp(36f)
        animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(SPRING)
    }

    override fun leave(done: () -> Unit) {
        animate().alpha(0f).translationX(dp(36f)).setDuration(150).withEndAction(done)
    }
}

/** A panel that rises from the bottom, and goes away with a swipe down or a tap beside it. */
@SuppressLint("ViewConstructor")
class Sheet(ui: MainActivity, title: String?, look: Look, build: Body.(close: () -> Unit) -> Unit) : Overlay(ui, look) {
    private val scroll = ScrollView(ui).apply { isVerticalScrollBarEnabled = false }
    private val panel = LinearLayout(ui).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        background = rounded(look.card, 0f).apply { val r = context.dp(40f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
    }
    private val shade = View(ui).apply { setBackgroundColor(0x99000000.toInt()); setOnClickListener { ui.close(this@Sheet) }; contentDescription = "Close" }
    private var downY = 0f
    private var pulling = false
    private var speed: VelocityTracker? = null

    init {
        addView(shade, MATCH_PARENT, MATCH_PARENT)
        panel.addView(View(ui).apply { background = rounded(look.line, dp(2f)) }, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10); bottomMargin = dp(8) })
        if (title != null) panel.addView(ui.label(title, 22f, look.ink, bold = true, lines = 2).apply {
            setPadding(dp(24), dp(14), dp(24), dp(12))
            isAccessibilityHeading = true
        })
        scroll.addView(Body(ui, look, sides = 24).apply { build { ui.close(this@Sheet) }; setPadding(0, 0, 0, ui.bottomInset + dp(16)) })
        panel.addView(scroll, MATCH_PARENT, WRAP_CONTENT)
        val width = if (resources.configuration.screenWidthDp > 700) dp(560) else MATCH_PARENT
        addView(panel, LayoutParams(width, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Some of the page stays visible above, so it is clear where a tap goes back to.
        val most = MeasureSpec.getSize(heightMeasureSpec) - dp(56)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (panel.measuredHeight > most) panel.measure(MeasureSpec.makeMeasureSpec(panel.measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(most, MeasureSpec.EXACTLY))
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = event.y; pulling = false }
            MotionEvent.ACTION_MOVE -> if (!pulling && event.y - downY > dp(14) && downY >= panel.top && !scroll.canScrollVertically(-1)) {
                pulling = true
                downY = event.y
                speed = VelocityTracker.obtain()
            }
        }
        return pulling
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!pulling) return super.onTouchEvent(event)
        speed?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> panel.translationY = (event.y - downY).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed?.computeCurrentVelocity(1000)
                val fast = (speed?.yVelocity ?: 0f) > dp(900)
                speed?.recycle()
                speed = null
                pulling = false
                if (event.actionMasked == MotionEvent.ACTION_UP && (fast || panel.translationY > panel.height / 3f)) ui.close(this)
                else panel.animate().translationY(0f).setDuration(200).setInterpolator(SPRING)
            }
        }
        return true
    }

    override fun enter() {
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(200)
        panel.translationY = dp(420f)
        panel.animate().translationY(0f).setDuration(320).setInterpolator(SPRING)
    }

    override fun leave(done: () -> Unit) {
        shade.animate().alpha(0f).setDuration(160)
        panel.animate().translationY(panel.height.toFloat()).setDuration(180).withEndAction(done)
    }
}
