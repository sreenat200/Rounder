package com.rounder.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.max

/** The list for choosing which services are in the sidebar. */
@SuppressLint("ViewConstructor")
class ServicesPanel(
    context: Context,
    private val settings: Settings,
    private val chosen: () -> Collection<StreamApp>,
    /** Returns whether the service is in the sidebar afterwards. */
    private val onToggle: (StreamApp) -> Boolean,
    private val onEdit: (StreamApp) -> Unit,
    private val onAddWebsite: () -> Unit,
) : Sheet(context, R.string.your_services) {

    private var columns = 1
    override val widest get() = dp(1000)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // One column on a phone held upright, more when there is room.
        val fits = max(1, w / dp(320))
        if (fits == columns) return
        columns = fits
        if (isOpen) post { refresh() }
    }

    override fun build() {
        body.addView(text(context.getString(R.string.your_services_hint), 14f, white(0.62f)).apply { setPadding(dp(16), 0, dp(16), 0) })
        section(R.string.your_websites)
        grid(settings.own.map(::serviceRow) + addRow())
        for (group in StreamApp.Group.entries) {
            section(group.title)
            grid(StreamApp.entries.filter { it.group == group }.map(::serviceRow))
        }
    }

    private fun grid(rows: List<View>) {
        val grid = GridLayout(context).apply { columnCount = columns }
        for (row in rows) {
            grid.addView(row, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0
                height = dp(60)
                setMargins(0, 0, if (columns > 1) dp(8) else 0, dp(4))
            })
        }
        body.addView(grid, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun addRow() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(8), 0)
        background = RippleDrawable(ColorStateList.valueOf(white(0.12f)), null, rounded(-1, dp(14f)))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_add)
            scaleType = ImageView.ScaleType.CENTER
        }, dp(30), dp(30))
        addView(text(context.getString(R.string.add_website), 16f).apply { setPadding(dp(16), 0, 0, 0) })
        setOnClickListener { onAddWebsite() }
    }

    private fun serviceRow(app: StreamApp) = LinearLayout(context).apply {
        val address = settings.address(app)
        val tick = CheckBox(context).apply {
            isChecked = app in chosen()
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
        addView(ImageView(context).apply { setImageDrawable(app.icon(context)) }, dp(30), dp(30))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(8), 0)
            addView(text(app.label, 16f).apply { isSingleLine = true })
            if (address != StreamApp.named(app.name)?.url && siteName(address) != app.label) {
                addView(text(siteName(address), 13f, white(0.62f)).apply { isSingleLine = true })
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(tick)
        paint()
        contentDescription = app.label
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = CheckBox::class.java.name
                info.isCheckable = true
                @Suppress("DEPRECATION")
                info.isChecked = tick.isChecked
            }
        }
        setOnClickListener {
            tick.isChecked = onToggle(app)
            paint()
        }
        setOnLongClickListener { onEdit(app); true }
    }
}
