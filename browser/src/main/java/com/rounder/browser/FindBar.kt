package com.rounder.browser

import android.annotation.SuppressLint
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoSession

/** Looks for words in the page. */
@SuppressLint("ViewConstructor")
class FindBar(private val ui: MainActivity) : LinearLayout(ui) {
    private var session: GeckoSession? = null
    private var input: EditText? = null
    private var count: TextView? = null
    val isOpen get() = session != null

    init {
        visibility = GONE
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
    }

    fun open(session: GeckoSession, look: Look) {
        removeAllViews()
        setBackgroundColor(look.back)
        this.session = session
        session.finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        val input = ui.field("Find in page", "", look = look).apply {
            isSingleLine = true
            background = rounded(look.raised, dp(24f))
            minHeight = dp(44)
            setPadding(dp(18), 0, dp(12), 0)
            imeOptions = imeOptions or EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, _, _ -> find(0); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    // The keyboard changes the text several times a word, and the engine counts one search at a time.
                    if (s.toString() == searched) return
                    removeCallbacks(search)
                    postDelayed(search, 180)
                }
            })
        }
        this.input = input
        count = ui.label("", 13f, look.soft)
        addView(input, LayoutParams(0, dp(44), 1f).apply { setMargins(dp(12), dp(8), dp(8), dp(8)) })
        addView(count)
        addView(ui.iconButton(R.drawable.ic_chevron, "Previous", look.ink) { find(GeckoSession.FINDER_FIND_BACKWARDS) }.apply { rotation = -90f })
        addView(ui.iconButton(R.drawable.ic_chevron, "Next", look.ink) { find(0) }.apply { rotation = 90f })
        addView(ui.iconButton(R.drawable.ic_close, "Close", look.ink) { close() })
        visibility = VISIBLE
        input.requestFocus()
        input.post { ui.getSystemService(InputMethodManager::class.java).showSoftInput(input, 0) }
    }

    private val search = Runnable { find(0) }
    private var searched = ""

    private fun find(flags: Int) {
        removeCallbacks(search)
        val session = session ?: return
        val words = input?.text.toString()
        searched = words
        if (words.isEmpty()) {
            session.finder.clear()
            count?.text = ""
            return
        }
        session.finder.find(words, flags).whenDone { result ->
            if (session === this.session && result != null) count?.text = when {
                !result.found -> "None"
                result.total <= 0 -> "" // too many to count, or not counted yet
                else -> "${result.current} of ${result.total}"
            }
        }
    }

    fun close() {
        val session = session ?: return
        this.session = null
        removeCallbacks(search)
        searched = ""
        session.finder.clear()
        input?.let { ui.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        visibility = GONE
        removeAllViews()
        ui.onFindClosed()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setPadding(0, 0, 0, ui.bottomInset)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
