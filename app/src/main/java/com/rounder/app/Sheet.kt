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
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** One of Rounder's own full-screen pages: a title, a Done button and a scrolling body. */
@SuppressLint("ViewConstructor")
abstract class Sheet(context: Context, title: Int) : FrameLayout(context) {

    var isOpen = false
        private set

    protected val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(32))
    }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(body)
    }

    init {
        setBackgroundColor(BG)
        isClickable = true
        visibility = GONE
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(12), dp(4))
            addView(text(context.getString(title), 24f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(context).apply {
                setText(R.string.done)
                isAllCaps = false
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(BG)
                stateListAnimator = null
                background = rounded(-1, dp(12f))
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)))
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }, MATCH_PARENT, MATCH_PARENT)
    }

    /** Fills [body] from scratch. */
    protected abstract fun build()

    protected fun rebuild() {
        body.removeAllViews()
        build()
    }

    open fun open() {
        if (isOpen) return
        isOpen = true
        rebuild()
        scroll.scrollTo(0, 0)
        visibility = VISIBLE
        alpha = 0f
        translationY = dp(24f)
        animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(SPRING).withEndAction(null)
    }

    open fun close() {
        if (!isOpen) return
        isOpen = false
        animate().alpha(0f).translationY(dp(24f)).setDuration(180).setInterpolator(SPRING).withEndAction {
            visibility = GONE
            body.removeAllViews()
        }
    }

    // Building blocks

    protected fun text(value: String, size: Float, color: Int = white(0.95f), bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    protected fun section(title: Int) {
        body.addView(text(context.getString(title), 17f, bold = true).apply { setPadding(0, dp(28), 0, dp(10)) })
    }

    private fun row(title: String, hint: String?, end: View?) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPadding(dp(16), dp(12), dp(14), dp(12))
        background = RippleDrawable(ColorStateList.valueOf(white(0.12f)), rounded(white(0.06f), dp(16f)), rounded(-1, dp(16f)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16f))
            if (hint != null) addView(text(hint, 14f, white(0.72f)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (end != null) addView(end, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(12) })
        body.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
    }

    /** [onChange] returns what the setting is afterwards, in case the change was refused. */
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    protected fun switchRow(title: Int, hint: Int, on: Boolean, onChange: (Boolean) -> Boolean) {
        val toggle = Switch(context).apply {
            isChecked = on
            contentDescription = context.getString(title)
            setOnClickListener { isChecked = onChange(isChecked) }
        }
        row(context.getString(title), context.getString(hint), toggle).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the switch speaks for the row
            setOnClickListener { toggle.performClick() }
        }
    }

    protected fun <T> choiceRow(title: Int, hint: Int?, choices: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
        val index = choices.indexOfFirst { it.first == chosen }.coerceAtLeast(0)
        val value = text(choices[index].second, 15f, white(0.72f)).apply {
            gravity = Gravity.END
            maxWidth = dp(150)
        }
        row(context.getString(title), hint?.let(context::getString), value).setOnClickListener {
            AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title)
                .setSingleChoiceItems(choices.map { it.second }.toTypedArray(), index) { dialog, which ->
                    dialog.dismiss()
                    onChoose(choices[which].first)
                    if (isOpen) rebuild()
                }
                .show()
        }
    }

    protected fun actionRow(title: Int, hint: String?, onClick: () -> Unit) {
        row(context.getString(title), hint, null).setOnClickListener { onClick() }
    }
}
