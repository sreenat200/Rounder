package com.rounder.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.min

/**
 * The auto-hiding sidebar on the left edge. It covers the whole screen but only takes touches that
 * start on the edge zone, or any touch while the sidebar is open; the rest go to the site below.
 */
@SuppressLint("ViewConstructor")
class EdgeSwitcher(
    context: Context,
    private val onPick: (StreamApp) -> Unit,
    private val onLongPick: (StreamApp, View) -> Unit,
) : FrameLayout(context) {

    var isOpen = false
        private set

    /** Hides the resting edge cue too, for fullscreen video. The edge itself still responds. */
    var cueHidden = false
        set(value) {
            field = value
            updateCue()
        }

    private val buttons = StreamApp.entries.associateWith { SwitchButton(it) }

    private val cue = View(context).apply {
        background = rounded(white(0.38f), dp(99f))
        contentDescription = context.getString(R.string.show_apps)
        setOnClickListener { show() }
    }

    private val sidebar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = rounded(0xF20E0E12.toInt(), dp(22f)).apply { setStroke(dp(1), white(0.08f)) }
        elevation = dp(16f)
        visibility = INVISIBLE
        alpha = 0f
        isClickable = true
    }

    private val autoHide = Runnable { hide() }
    private var tracking = false
    private var downX = 0f

    init {
        addView(cue, LayoutParams(dp(4), dp(56), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(5) })
        buttons.values.forEachIndexed { i, button ->
            sidebar.addView(button, LinearLayout.LayoutParams(dp(48), dp(48)).apply { if (i > 0) topMargin = dp(4) })
        }
        addView(sidebar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(12) })
    }

    fun setActive(app: StreamApp) = buttons.forEach { (key, button) -> button.isSelected = key == app }

    /** Opens the sidebar. It closes by itself after [forMs] without a touch. */
    fun show(forMs: Long = 4000) {
        removeCallbacks(autoHide)
        postDelayed(autoHide, forMs)
        if (isOpen) return
        isOpen = true
        updateCue()
        if (sidebar.visibility != VISIBLE) sidebar.translationX = hiddenX()
        sidebar.visibility = VISIBLE
        sidebar.animate().translationX(0f).alpha(1f).setDuration(280).setInterpolator(SPRING).withEndAction(null)
    }

    fun hide() {
        removeCallbacks(autoHide)
        if (!isOpen) return
        isOpen = false
        updateCue()
        sidebar.animate().translationX(hiddenX()).alpha(0f).setDuration(280).setInterpolator(SPRING)
            .withEndAction { sidebar.visibility = INVISIBLE }
    }

    /** Keeps the sidebar up while something it opened, such as a menu, is showing. */
    fun hold() = removeCallbacks(autoHide)

    private fun hiddenX() = -dp(80f)

    private fun updateCue() {
        cue.animate().alpha(if (isOpen || cueHidden) 0f else 1f).setDuration(220)
    }

    private fun inEdgeZone(x: Float, y: Float) = x < dp(24f) && abs(y - height / 2f) < dp(100f)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isOpen && event.actionMasked == MotionEvent.ACTION_DOWN) show() // restarts the countdown
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent) =
        !isOpen && event.actionMasked == MotionEvent.ACTION_DOWN && inEdgeZone(event.x, event.y)

    @SuppressLint("ClickableViewAccessibility") // the cue is the accessible control for this
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (isOpen) {
                    hide()
                    return true
                }
                tracking = inEdgeZone(event.x, event.y)
                downX = event.x
                return tracking
            }
            MotionEvent.ACTION_MOVE -> if (tracking && event.x - downX > dp(8f)) {
                tracking = false
                show()
            }
            MotionEvent.ACTION_UP -> {
                if (tracking) show()
                tracking = false
            }
            MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        // Seven 48dp buttons need 376dp; shrink them a little on short landscape screens.
        val room = MeasureSpec.getSize(heightSpec) - dp(16 + 16 + 6 * 4)
        val size = min(dp(48), room / buttons.size).coerceAtLeast(dp(32))
        buttons.values.forEach { it.layoutParams.height = size }
        super.onMeasure(widthSpec, heightSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // Android's back swipe starts on this edge too. The system lets an app keep up to 200dp of it.
        if (Build.VERSION.SDK_INT >= 29) {
            val mid = height / 2
            systemGestureExclusionRects = listOf(Rect(0, mid - dp(100), dp(24), mid + dp(100)))
        }
    }

    private inner class SwitchButton(app: StreamApp) : FrameLayout(context) {
        private val mark = View(context).apply { background = rounded(app.accent, dp(99f)) }

        init {
            contentDescription = app.label
            addView(ImageView(context).apply { setImageResource(app.icon) }, LayoutParams(dp(24), dp(24), Gravity.CENTER))
            addView(mark, LayoutParams(dp(3), dp(22), Gravity.START or Gravity.CENTER_VERTICAL))
            isSelected = false
            setOnClickListener { onPick(app) }
            setOnLongClickListener { onLongPick(app, this); true }
        }

        override fun setSelected(selected: Boolean) {
            super.setSelected(selected)
            mark.visibility = if (selected) VISIBLE else INVISIBLE
            val fill = if (selected) rounded(white(0.11f), dp(14f)) else null
            background = RippleDrawable(ColorStateList.valueOf(white(0.16f)), fill, rounded(-1, dp(14f)))
        }
    }
}
