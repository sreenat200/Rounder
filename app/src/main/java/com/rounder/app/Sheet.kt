package com.rounder.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max

/** One of Rounder's own full-screen pages: a back arrow, a title and a scrolling body. */
@SuppressLint("ViewConstructor")
abstract class Sheet(context: Context, title: Int) : FrameLayout(context) {

    var isOpen = false
        private set

    protected val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(body)
    }
    private var group: LinearLayout? = null

    init {
        setBackgroundColor(BG)
        isClickable = true
        visibility = GONE
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(20), dp(8))
            addView(ImageButton(context).apply {
                setImageResource(R.drawable.ic_back)
                contentDescription = context.getString(R.string.back)
                background = RippleDrawable(ColorStateList.valueOf(white(0.16f)), null, rounded(-1, dp(24f)))
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(text(context.getString(title), 22f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }, MATCH_PARENT, MATCH_PARENT)
    }

    /** Lines don't stretch across a tablet. */
    protected open val widest get() = dp(640)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = max(dp(16), (MeasureSpec.getSize(widthMeasureSpec) - widest) / 2)
        if (body.paddingLeft != side) body.setPadding(side, dp(4), side, dp(32))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Fills [body] from scratch. */
    protected abstract fun build()

    /** Shows the current values, without losing the person's place. */
    fun refresh() {
        if (!isOpen) return
        val place = scroll.scrollY
        body.removeAllViews()
        group = null
        build()
        scroll.post { scroll.scrollTo(0, place) }
    }

    open fun open() {
        if (isOpen) return
        isOpen = true
        refresh()
        scroll.scrollTo(0, 0)
        visibility = VISIBLE
        alpha = 0f
        translationX = dp(48f)
        animate().alpha(1f).translationX(0f).setDuration(280).setInterpolator(SPRING).withEndAction(null)
    }

    open fun close() {
        if (!isOpen) return
        isOpen = false
        animate().alpha(0f).translationX(dp(48f)).setDuration(200).setInterpolator(SPRING).withEndAction {
            visibility = GONE
            body.removeAllViews()
        }
    }

    // Building blocks

    protected fun text(value: String, size: Float, color: Int = white(0.95f), bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    protected fun section(title: Int) {
        body.addView(text(context.getString(title), 14f, white(0.62f), bold = true).apply { setPadding(dp(16), dp(24), dp(16), dp(8)) })
    }

    /** Rows that belong together share one panel. */
    protected fun group(title: Int?, rows: () -> Unit) {
        if (title != null) section(title)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(white(0.06f), dp(20f))
            clipToOutline = true
        }
        body.addView(panel, MATCH_PARENT, WRAP_CONTENT)
        group = panel
        rows()
    }

    private fun row(title: String, value: String?, end: View?, isEnabled: Boolean = true) = LinearLayout(context).apply {
        val panel = checkNotNull(group)
        if (panel.childCount > 0) {
            panel.addView(View(context).apply { setBackgroundColor(white(0.07f)) }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply { leftMargin = dp(16) })
        }
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(if (value == null) 56 else 68)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = RippleDrawable(ColorStateList.valueOf(white(0.12f)), null, rounded(-1, 0f))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16f, white(if (isEnabled) 0.95f else 0.5f)))
            if (value != null) addView(text(value, 14f, white(if (isEnabled) 0.62f else 0.5f)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (end != null) addView(end, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(16) })
        panel.addView(this, MATCH_PARENT, WRAP_CONTENT)
    }

    /** [onChange] returns what the setting is afterwards, in case the change was refused. */
    protected fun switchRow(title: Int, hint: Int?, on: Boolean, onChange: (Boolean) -> Boolean) {
        val toggle = Toggle(context).apply {
            isChecked = on
            contentDescription = context.getString(title)
            setOnClickListener { isChecked = onChange(isChecked) }
        }
        row(context.getString(title), hint?.let(context::getString), toggle).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the switch speaks for the row
            setOnClickListener { toggle.performClick() }
        }
    }

    /** Shows the current choice under the name. Tapping lists the others. */
    protected fun <T> choiceRow(title: Int, choices: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
        val index = choices.indexOfFirst { it.first == chosen }.coerceAtLeast(0)
        row(context.getString(title), choices[index].second, null).setOnClickListener {
            AlertDialog.Builder(context)
                .setTitle(title)
                .setSingleChoiceItems(choices.map { it.second }.toTypedArray(), index) { dialog, which ->
                    dialog.dismiss()
                    onChoose(choices[which].first)
                    refresh()
                }
                .show()
        }
    }

    protected fun actionRow(title: Int, value: String? = null, opensPage: Boolean = false, isEnabled: Boolean = true, onClick: () -> Unit) {
        val chevron = if (opensPage) ImageView(context).apply { setImageResource(R.drawable.ic_chevron) } else null
        row(context.getString(title), value, chevron, isEnabled).apply {
            this.isEnabled = isEnabled
            if (isEnabled) setOnClickListener { onClick() }
        }
    }
}
