package com.rounder.browser

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import android.content.res.ColorStateList

/** Swiped sideways it goes to the next tab, and swiped away from its edge it shows all of them. */
@SuppressLint("ViewConstructor")
open class SwipeArea(private val ui: MainActivity) : FrameLayout(ui) {
    private var downX = 0f
    private var downY = 0f
    private var swiped = false
    private val slop = ViewConfiguration.get(ui).scaledTouchSlop

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; swiped = false }
            MotionEvent.ACTION_MOVE -> return abs(event.x - downX) > slop || downY - event.y > slop
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y; swiped = false }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !swiped) {
            val dx = event.x - downX
            val dy = event.y - downY
            if (abs(dx) > dp(56) && abs(dx) > abs(dy)) {
                swiped = true
                Browser.tabs.neighbour(if (dx < 0) 1 else -1)?.let {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    Browser.tabs.select(it)
                }
            } else if (abs(dy) > dp(36) && abs(dy) > abs(dx) && dy < 0 != Browser.prefs.barOnTop) {
                swiped = true
                ui.openTabs()
            }
            if (swiped || abs(dx) > slop || abs(dy) > slop) {
                isPressed = false
                cancelLongPress()
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(cancel)
                cancel.recycle()
                return true
            }
        }
        return if (swiped) true else super.onTouchEvent(event)
    }
}

/** The whole of the browser's controls: back, the address, tabs and the menu. */
@SuppressLint("ViewConstructor")
class Bar(private val ui: MainActivity) : LinearLayout(ui) {
    private var look = Look.now
    private val back = button(R.drawable.ic_back, "Back") { ui.goBack() }
    private val home = button(R.drawable.ic_home, "Home") { ui.goHome() }
    private val capsule = Capsule()
    private val tabs = button(0, "Tabs") { ui.openTabs() }
    private val count = TabCount(ui)
    private val menu = button(R.drawable.ic_more, "Menu") { ui.openMenu() }

    init {
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true // taps between the buttons don't reach the page underneath
        addView(back)
        addView(home)
        addView(capsule, LayoutParams(0, dp(48), 1f))
        addView(FrameLayout(ui).apply {
            addView(count, FrameLayout.LayoutParams(dp(48), dp(48)))
            addView(tabs)
        })
        addView(menu)
        tabs.setOnLongClickListener { Browser.tabs.open(null, Browser.tabs.current?.isPrivate == true); true }
    }

    private fun button(icon: Int, name: String, onClick: () -> Unit): ImageButton = ui.iconButton(icon, name, look.ink, onClick)

    fun show(tab: Tab?) {
        look = Look.of(tab)
        setBackgroundColor(look.back)
        val canBack = tab?.canBack == true || tab?.opener != null || tab?.reading == true
        back.visibility = if (canBack) VISIBLE else GONE
        home.visibility = if (canBack || tab?.url.isNullOrEmpty()) GONE else VISIBLE
        for (button in listOf(back, home, menu)) button.imageTintList = ColorStateList.valueOf(look.ink)
        val open = Browser.tabs.visible(tab?.isPrivate == true).size
        count.show(open, look)
        tabs.contentDescription = if (open == 1) "1 tab" else "$open tabs"
        // Without the back or home button the address would touch the edge.
        setPadding(if (tab?.url.isNullOrEmpty() && !canBack) dp(16) else dp(4), paddingTop, dp(4), paddingBottom)
        capsule.show(tab)
    }

    /** The address, with the loading line along its foot. Swipe it sideways for the next tab, or up for all of them. */
    private inner class Capsule : SwipeArea(ui) {
        private val lock = ImageView(ui).apply { setPadding(dp(16), dp(15), dp(10), dp(15)) }
        private val text = TextView(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            textSize = 16f
            ellipsize = TextUtils.TruncateAt.END
        }
        private val reload = ui.iconButton(R.drawable.ic_reload, "Reload", look.soft) {
            val tab = Browser.tabs.current ?: return@iconButton
            if (tab.progress >= 0) tab.session?.stop() else tab.reload()
        }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var progress = 0f
        private var target = -1

        init {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f)
            }
            isFocusable = true
            addView(LinearLayout(ui).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(lock, LayoutParams(dp(44), dp(48)))
                addView(text, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(reload, LayoutParams(dp(48), dp(48)))
            }, MATCH_PARENT, MATCH_PARENT)
            reload.setPadding(dp(15), dp(15), dp(15), dp(15))
            setOnClickListener { ui.editAddress() }
            lock.setOnClickListener { if (Browser.tabs.current?.url.isNullOrEmpty()) ui.editAddress() else ui.openSiteSheet() }
            setOnLongClickListener { ui.addressMenu(); true }
        }

        fun show(tab: Tab?) {
            background = rounded(look.raised, dp(24f))
            val url = tab?.url.orEmpty()
            val blank = url.isEmpty()
            text.setTextColor(if (blank) look.soft else look.ink)
            text.text = when {
                blank -> if (tab?.isPrivate == true) "Search privately" else "Search or type an address"
                url.startsWith("file:") -> tab!!.title
                url.startsWith("view-source:") -> "Source of " + siteOf(url)
                else -> siteOf(url)
            }
            text.contentDescription = if (blank) null else "Address: " + siteOf(url)
            val unsafe = !blank && isWeb(url) && tab?.progress == -1 && tab.security?.isSecure == false
            lock.setImageResource(
                when {
                    blank -> if (tab?.isPrivate == true) R.drawable.ic_mask else R.drawable.ic_search
                    url.startsWith("file:") -> R.drawable.ic_offline
                    tab?.error == true || unsafe -> R.drawable.ic_warning
                    else -> R.drawable.ic_lock
                },
            )
            lock.contentDescription = if (blank) null else if (unsafe) "Not secure. About this site" else "About this site"
            lock.imageTintList = ColorStateList.valueOf(if (unsafe) if (look.isDark) Look.DANGER_DARK else Look.DANGER_LIGHT else look.soft)
            val loading = (tab?.progress ?: -1) >= 0
            reload.visibility = if (blank) GONE else VISIBLE
            reload.setImageResource(if (loading) R.drawable.ic_close else R.drawable.ic_reload)
            reload.contentDescription = if (loading) "Stop loading" else "Reload"
            reload.imageTintList = ColorStateList.valueOf(look.soft)
            val new = tab?.progress ?: -1
            // A new page starts from nothing instead of sliding back.
            if (new < target || target < 0) progress = 0f
            target = new
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (target < 0) return
            val end = target / 100f
            progress += (end - progress) * 0.12f
            paint.color = look.ink
            canvas.drawRect(0f, height - dp(2f), width * progress, height.toFloat(), paint)
            if (abs(end - progress) > 0.002f) postInvalidateOnAnimation()
        }
    }

    /** The number of open tabs in a small rounded square. */
    private class TabCount(ui: MainActivity) : View(ui) {
        private var text = "1"
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun show(count: Int, look: Look) {
            text = if (count > 99) "∞" else count.toString()
            paint.color = look.ink
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val half = dp(9.5f)
            val x = width / 2f
            val y = height / 2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.75f)
            canvas.drawRoundRect(x - half, y - half, x + half, y + half, dp(5.5f), dp(5.5f), paint)
            paint.style = Paint.Style.FILL
            paint.typeface = MEDIUM
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = dp(if (text.length > 1) 10f else 11.5f)
            canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}
