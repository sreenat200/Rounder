package com.rounder.browser

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.net.URLEncoder
import org.json.JSONArray
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/** Typing an address or a search. The field stays where the address bar is, with suggestions next to it. */
@SuppressLint("ViewConstructor")
class AddressPanel(ui: MainActivity, private val tab: Tab) : Overlay(ui, Look.of(tab)) {
    private val onTop = Browser.prefs.barOnTop
    private val list = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(ui).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(FrameLayout(ui).apply { addView(list, LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (onTop) Gravity.TOP else Gravity.BOTTOM)) })
    }
    private val address = if (tab.url.startsWith("file:")) "" else tab.url
    private val input = EditText(ui).apply {
        setText(address)
        hint = if (tab.isPrivate) "Search privately" else "Search or type an address"
        textSize = 16f
        setTextColor(look.ink)
        setHintTextColor(look.soft)
        background = null
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or if (tab.isPrivate) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        setPadding(dp(18), 0, dp(4), 0)
        setSelectAllOnFocus(true)
    }
    private val clear = ui.iconButton(R.drawable.ic_close, "Clear", look.soft) { input.setText("") }
    private var asked = 0

    init {
        setBackgroundColor(look.back)
        val field = LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(look.card, dp(24f), dp(1), look.line)
            addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(clear)
        }
        val frame = FrameLayout(ui).apply { setPadding(dp(12), dp(8), dp(12), dp(8)); addView(field) }
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            if (onTop) addView(frame, MATCH_PARENT, WRAP_CONTENT)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            if (!onTop) addView(frame, MATCH_PARENT, WRAP_CONTENT)
        })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) = suggest(s.toString())
        })
        input.setOnEditorActionListener { _, action, key ->
            if (action == EditorInfo.IME_ACTION_GO || key?.keyCode == KeyEvent.KEYCODE_ENTER && key.action == KeyEvent.ACTION_DOWN) go(input.text.toString())
            true
        }
        suggest(address)
    }

    private fun go(typed: String) {
        if (typed.isBlank()) return
        ui.close(this)
        tab.load(addressFor(typed, searchEngine(Browser.prefs)))
    }

    private fun suggest(typed: String) {
        clear.visibility = if (typed.isEmpty()) INVISIBLE else VISIBLE
        val turn = ++asked
        val untouched = typed == address
        val rows = mutableListOf<Body.() -> Unit>()
        if (untouched || typed.isBlank()) {
            if (address.isNotEmpty()) {
                rows += { row("Copy this address", icon = R.drawable.ic_copy) { ui.copy(address); ui.close(this@AddressPanel) } }
                rows += { row("Share this page", icon = R.drawable.ic_share) { ui.close(this@AddressPanel); ui.share(address, tab.title) } }
            }
            // Only looks at whether something is copied; Android tells people when an app reads it.
            if (ui.getSystemService(ClipboardManager::class.java).hasPrimaryClip()) rows += { row("Paste and go", icon = R.drawable.ic_clipboard) { ui.pasted()?.let(::go) } }
            if (address.isEmpty() && !tab.isPrivate) for (visit in Browser.store.history(limit = 40).distinctBy { hostOf(it.url) }.take(5)) {
                rows += { row(visit.title.ifBlank { siteOf(visit.url) }, siteOf(visit.url), site = visit.url) { go(visit.url) } }
            }
            return show(rows)
        }
        val open = Browser.tabs.visible(tab.isPrivate).filter { it !== tab && it.url.isNotEmpty() && (typed.lowercase() in it.title.lowercase() || typed.lowercase() in it.url.lowercase()) }.take(2)
        for (other in open) rows += { row(other.name, "Open tab", site = other.url) { ui.close(this@AddressPanel); Browser.tabs.select(other) } }
        val pages = Browser.store.run { bookmarks(search = typed).take(3).map { it.url to it.title } + suggest(typed, 5).map { it.url to it.title } }
            .distinctBy { it.first }.filter { (url, _) -> open.none { it.url == url } }.take(5)
        for ((url, title) in pages) rows += { row(title.ifBlank { siteOf(url) }, siteOf(url), site = url) { go(url) } }
        val actions = ui.actionsMatching(typed).take(2)
        for (action in actions) rows += { row(action.name, "In this app", action.icon) { ui.close(this@AddressPanel); action.action() } }
        show(rows)
        if (Browser.prefs.suggestions && !tab.isPrivate && typed.length in 2..80 && "://" !in typed) postDelayed({
            if (turn == asked) searches(typed) { words -> if (turn == asked) show(words.take(5).map(::found) + rows) }
        }, 160)
    }

    private fun found(words: String): Body.() -> Unit = { row(words, icon = R.drawable.ic_search) { go(words) } }

    private fun show(rows: List<Body.() -> Unit>) {
        val body = Body(ui, look)
        // The best answer goes closest to the field.
        for (add in if (onTop) rows else rows.asReversed()) body.add()
        list.removeAllViews()
        list.addView(body)
        if (!onTop) scroll.post { scroll.fullScroll(FOCUS_DOWN); input.requestFocus() }
    }

    /** What others search for, from DuckDuckGo, without cookies. */
    private fun searches(typed: String, done: (List<String>) -> Unit) {
        val runtime = Engine.runtime ?: return
        val request = WebRequest.Builder("https://duckduckgo.com/ac/?type=list&q=" + URLEncoder.encode(typed, "UTF-8")).build()
        GeckoWebExecutor(runtime).fetch(request, GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS).whenDone { response ->
            val body = response?.body ?: return@whenDone
            Icons.work.execute {
                val words = runCatching { JSONArray(String(body.use { it.readUpTo(60_000) })).getJSONArray(1) }.getOrNull() ?: return@execute
                val list = (0 until words.length()).map { words.getString(it) }
                Browser.main.post { done(list) }
            }
        }
    }

    override fun enter() {
        alpha = 0f
        animate().alpha(1f).setDuration(120)
        input.requestFocus()
        input.post { ui.getSystemService(InputMethodManager::class.java).showSoftInput(input, 0) }
    }

    override fun leave(done: () -> Unit) {
        ui.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        animate().alpha(0f).setDuration(100).withEndAction(done)
    }
}
