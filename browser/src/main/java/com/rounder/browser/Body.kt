package com.rounder.browser

import android.annotation.SuppressLint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout

/** The rows that every page and sheet of the app is made of. */
@SuppressLint("ViewConstructor")
class Body(val ui: MainActivity, val look: Look, val sides: Int = 16) : LinearLayout(ui) {
    private val edge = dp(sides)

    init {
        orientation = VERTICAL
    }

    fun section(title: String) {
        addView(ui.label(title, 14.5f, look.soft).apply { typeface = Fonts.app(ui, 500) }.apply {
            setPadding(edge, dp(if (this@Body.childCount == 0) 8 else 28), edge, dp(8))
            isAccessibilityHeading = true
        }, MATCH_PARENT, WRAP_CONTENT)
    }

    fun note(text: String) {
        addView(ui.label(text, 14f, look.soft).apply {
            setLineSpacing(0f, 1.15f)
            setPadding(edge, dp(8), edge, dp(12))
        }, MATCH_PARENT, WRAP_CONTENT)
    }

    /** What a page says when there is nothing on it yet. */
    fun empty(icon: Int, title: String, about: String) {
        addView(LinearLayout(ui).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(40), dp(88), dp(40), dp(40))
            addView(ui.iconView(icon, look.soft), dp(36), dp(36))
            addView(ui.label(title, 21f, look.ink, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(6)) })
            addView(ui.label(about, 15f, look.soft).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) })
        }, MATCH_PARENT, WRAP_CONTENT)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun row(
        title: CharSequence, about: String? = null, icon: Int = 0, site: String? = null, danger: Boolean = false, chosen: Boolean? = null,
        end: View? = null, onHold: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val ink = if (danger) if (look.isDark) Look.DANGER_DARK else Look.DANGER_LIGHT else look.ink
        val row = LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(edge, dp(8), if (end is Toggle || end == null) edge else dp(6), dp(8))
            if (icon != 0) addView(ui.iconView(icon, if (danger) ink else ink.alpha(0.82f)), LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
            if (site != null) addView(SiteIcon(ui, look, round = true).apply { show(site) }, LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
            addView(LinearLayout(ui).apply {
                orientation = VERTICAL
                addView(ui.label(title, 16.5f, ink, lines = if (site != null) 1 else 2).apply { typeface = Fonts.app(ui, 500) })
                if (!about.isNullOrEmpty()) addView(ui.label(about, 14f, look.soft, lines = if (site != null) 1 else 6).apply { setPadding(0, dp(2), 0, 0) })
            }, LayoutParams(0, WRAP_CONTENT, 1f))
            if (chosen != null) {
                addView(ui.iconView(R.drawable.ic_check, look.ink).apply { visibility = if (chosen) VISIBLE else INVISIBLE }, LayoutParams(dp(22), dp(22)).apply { marginStart = dp(12) })
                isSelected = chosen
            }
            if (end != null) addView(end, (end.layoutParams as? LayoutParams ?: LayoutParams(WRAP_CONTENT, WRAP_CONTENT)).apply { marginStart = dp(12) })
            if (onClick != null) {
                background = pressable(null, look.ink, 0f)
                isFocusable = true
                setOnClickListener { onClick() }
            }
            if (onHold != null) setOnLongClickListener { onHold(); true }
        }
        addView(row, MATCH_PARENT, WRAP_CONTENT)
        return row
    }

    fun toggle(title: String, about: String? = null, on: Boolean, icon: Int = 0, onChange: (Boolean) -> Unit) {
        val switch = Toggle(ui, look).apply { isChecked = on }
        val row = row(title, about, icon, end = switch) {
            switch.isChecked = !switch.isChecked
            onChange(switch.isChecked)
        }
        // Read aloud as one switch instead of a row with a switch in it.
        switch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                @Suppress("DEPRECATION") // the replacement is newer than most phones
                info.isChecked = switch.isChecked
            }
        }
    }

    /** One of a few. The current choice is on the row, and the rest open from it. */
    fun <T> pick(title: String, options: List<Pair<T, String>>, current: T, icon: Int = 0, about: String? = null, explain: Map<T, String> = emptyMap(), onPick: (T) -> Unit) {
        row(title, options.firstOrNull { it.first == current }?.second ?: about, icon) {
            ui.sheet(title) { close ->
                if (about != null) note(about)
                for ((value, name) in options) row(name, explain[value], chosen = value == current) { close(); onPick(value) }
            }
        }
    }

    /** A number between a minus and a plus, with the way back to 100 on the number itself. */
    fun percentage(range: IntRange, step: Int, current: Int, onChange: (Int) -> Unit) {
        var value = current
        val number = ui.label("", 26f, look.ink, bold = true).apply { gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun set(new: Int) {
            value = new.coerceIn(range)
            number.text = "$value%"
            onChange(value)
        }
        number.text = "$value%"
        number.setOnClickListener { set(100) }
        addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(edge, dp(8), edge, dp(8))
            addView(ui.pillButton("−", look, false) { set(value - step) }.apply { textSize = 24f; contentDescription = "Smaller" }, LayoutParams(dp(72), dp(56)))
            addView(number, LayoutParams(0, dp(56), 1f))
            addView(ui.pillButton("+", look, false) { set(value + step) }.apply { textSize = 24f; contentDescription = "Larger" }, LayoutParams(dp(72), dp(56)))
        }, MATCH_PARENT, WRAP_CONTENT)
    }

    fun input(hint: String, text: String, type: Int = InputType.TYPE_CLASS_TEXT, onChange: (String) -> Unit = {}): EditText {
        val field = ui.field(hint, text, type, look)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) = onChange(s.toString())
        })
        addView(field, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(edge, dp(6), edge, dp(6)) })
        return field
    }

    /** A search field with rows under it that follow what is typed. [words] outlives a refresh of the page. */
    fun search(hint: String, words: Words, rows: Body.(String) -> Unit): EditText {
        val results = Body(ui, look, sides)
        val field = input(hint, words.text) {
            words.text = it
            results.removeAllViews()
            results.rows(it.trim())
        }
        field.isSingleLine = true
        results.rows(words.text.trim())
        addView(results, MATCH_PARENT, WRAP_CONTENT)
        return field
    }

    class Words(var text: String = "")

    fun button(text: String, strong: Boolean = true, onClick: () -> Unit) {
        addView(ui.pillButton(text, look, strong, onClick), LayoutParams(MATCH_PARENT, dp(56)).apply { setMargins(edge, dp(10), edge, dp(6)) })
    }

    class Tile(val icon: Int, val name: String, val on: Boolean = false, val enabled: Boolean = true, val action: () -> Unit)

    /** A grid of icons with a word under each. */
    fun tiles(all: List<Tile>, columns: Int = 4) {
        for (line in all.chunked(columns)) {
            val row = LinearLayout(ui).apply { setPadding(dp(12), 0, dp(12), 0) }
            for (i in 0 until columns) row.addView(line.getOrNull(i)?.let(::tile) ?: android.widget.Space(ui), LayoutParams(0, MATCH_PARENT, 1f))
            addView(row, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun tile(tile: Tile) = LinearLayout(ui).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(8), dp(2), dp(8))
        minimumHeight = dp(88)
        background = pressable(null, look.ink, dp(18f))
        alpha = if (tile.enabled) 1f else 0.38f
        isEnabled = tile.enabled
        isFocusable = true
        isSelected = tile.on
        addView(FrameLayout(ui).apply {
            background = rounded(if (tile.on) look.ink else look.raised, dp(22f))
            addView(ui.iconView(tile.icon, if (tile.on) look.back else look.ink), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
        }, LayoutParams(dp(44), dp(44)))
        addView(ui.label(tile.name, 12f, look.ink, lines = 2).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0) })
        if (tile.enabled) setOnClickListener { tile.action() }
    }

    fun view(view: View, height: Int = WRAP_CONTENT, margin: Int = 24) {
        addView(view, LayoutParams(MATCH_PARENT, height).apply { setMargins(dp(margin), 0, dp(margin), 0) })
    }
}

fun MainActivity.endButton(icon: Int, name: String, look: Look = Look.now, onClick: () -> Unit) = iconButton(icon, name, look.soft, onClick)
