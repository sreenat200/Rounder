package com.rounder.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.math.max

/** The full-screen list for choosing which services are in the sidebar, and for the app lock. */
@SuppressLint("ViewConstructor", "UseSwitchCompatOrMaterialCode")
class ServicesPanel(
    context: Context,
    /** Returns whether the service is in the sidebar afterwards. */
    private val onToggle: (StreamApp) -> Boolean,
    /** Returns whether the lock is on afterwards. */
    private val onLock: (Boolean) -> Boolean,
) : FrameLayout(context) {

    val isOpen get() = visibility == VISIBLE

    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(32))
    }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        addView(body)
    }
    private var shown = emptySet<StreamApp>()
    private var locked = false
    private var columns = 0

    init {
        setBackgroundColor(BG)
        isClickable = true
        visibility = GONE
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(12), dp(4))
            addView(text(context.getString(R.string.your_services), 24f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(context).apply {
                setText(R.string.done)
                isAllCaps = false
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(BG)
                stateListAnimator = null
                background = rounded(-1, dp(12f))
                minHeight = dp(44)
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)))
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }, MATCH_PARENT, MATCH_PARENT)
    }

    fun open(services: Collection<StreamApp>, isLocked: Boolean) {
        shown = services.toSet()
        locked = isLocked
        build()
        scroll.scrollTo(0, 0)
        visibility = VISIBLE
        alpha = 0f
        translationY = dp(24f)
        animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(SPRING).withEndAction(null)
    }

    fun close() {
        animate().alpha(0f).translationY(dp(24f)).setDuration(180).setInterpolator(SPRING).withEndAction { visibility = GONE }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // One column on a phone held upright, more when there is room.
        val fits = max(1, w / dp(320))
        if (fits != columns) {
            columns = fits
            if (isOpen) post { build() }
        }
    }

    private fun build() {
        body.removeAllViews()
        body.addView(text(context.getString(R.string.your_services_hint), 14f, white(0.72f)))
        body.addView(lockRow(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
        for (group in StreamApp.Group.entries) {
            body.addView(text(context.getString(group.title), 17f, bold = true).apply { setPadding(0, dp(28), 0, dp(10)) })
            val grid = GridLayout(context).apply { columnCount = max(1, columns) }
            StreamApp.entries.filter { it.group == group }.forEach { app ->
                grid.addView(serviceRow(app), GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                    width = 0
                    height = dp(60)
                    setMargins(0, 0, dp(8), dp(4))
                })
            }
            body.addView(grid, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun serviceRow(app: StreamApp) = LinearLayout(context).apply {
        val tick = CheckBox(context).apply {
            isChecked = app in shown
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            buttonTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(-1, white(0.45f)),
            )
        }
        fun paint() {
            background = RippleDrawable(
                ColorStateList.valueOf(white(0.12f)),
                rounded(white(if (tick.isChecked) 0.09f else 0f), dp(14f)), rounded(-1, dp(14f)),
            )
        }
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(8), 0)
        addView(ImageView(context).apply { setImageDrawable(app.drawable(context)) }, dp(30), dp(30))
        addView(text(app.label, 16f).apply { setPadding(dp(16), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(tick)
        paint()
        contentDescription = app.label
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = CheckBox::class.java.name
                info.isCheckable = true
                @Suppress("DEPRECATION")
                info.isChecked = tick.isChecked
            }
        }
        setOnClickListener {
            tick.isChecked = onToggle(app)
            shown = if (tick.isChecked) shown + app else shown - app
            paint()
        }
    }

    private fun lockRow() = LinearLayout(context).apply {
        val toggle = Switch(context).apply {
            isChecked = locked
            contentDescription = context.getString(R.string.lock_title)
            setOnClickListener {
                locked = onLock(isChecked)
                isChecked = locked
            }
        }
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(12), dp(14))
        background = rounded(white(0.06f), dp(16f))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(context.getString(R.string.lock_title), 16f, bold = true))
            addView(text(context.getString(R.string.lock_hint), 14f, white(0.72f)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(toggle, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { leftMargin = dp(12) })
    }

    private fun text(value: String, size: Float, color: Int = white(0.95f), bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
}
