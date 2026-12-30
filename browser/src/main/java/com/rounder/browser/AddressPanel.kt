package com.rounder.browser

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.graphics.Canvas
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import java.net.URLEncoder
import org.json.JSONArray
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/** Typing an address or a search, on the same panel as the start page, with the best answer right under the field. */
@SuppressLint("ViewConstructor")
class AddressPanel(ui: MainActivity, private val tab: Tab) : Overlay(ui, Look.of(tab)), Dictation.Heard {
    val style = HomeStyle.of(Browser.prefs, tab.isPrivate)
    private val light = style.backdrop()
    private val panel = SearchSheet(ui, look)
    private val address = if (tab.url.startsWith("file:")) "" else tab.url
    private val quiet = if (tab.isPrivate) "Search privately…" else "Search…"
    private val input = EditText(ui).apply {
        setText(address)
        hint = quiet
        contentDescription = "Search or type an address"
        textSize = 16f
        setTextColor(look.ink)
        setHintTextColor(look.soft)
        blueCursor()
        background = null
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or if (tab.isPrivate) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        setPadding(0, 0, dp(4), 0)
        setSelectAllOnFocus(true)
    }
    private val clear = ui.iconButton(R.drawable.ic_close, "Clear", look.soft) { input.setText("") }
    private val mic = Mic(ui, 24, look.soft, look.ink, look.card, look.soft)
    private val eyes = ui.privateButton(tab.isPrivate, if (tab.isPrivate) look.ink else look.soft) { ui.close(this); ui.editAddress() }
    private var asked = 0

    init {
        setWillNotDraw(false)
        Dictation(ui, tab.isPrivate, this).attach(mic)
        panel.field.addView(input, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        panel.field.addView(mic, dp(48), MATCH_PARENT)
        eyes?.let(panel.field::addView)
        panel.field.addView(clear)
        addView(panel, SearchSheet.place(ui))
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) = suggest(s.toString())
        })
        input.setOnEditorActionListener { _, action, key ->
            if (action == EditorInfo.IME_ACTION_SEARCH || key?.keyCode == KeyEvent.KEYCODE_ENTER && key.action == KeyEvent.ACTION_DOWN) go(input.text.toString())
            true
        }
        suggest(address)
    }

    /** The same light as behind the clock, without a seam between the two. */
    override fun onDraw(canvas: Canvas) {
        val whole = parent as? View ?: return
        light.setBounds(-left, -top, whole.width - left, whole.height - top)
        light.draw(canvas)
    }

    override fun onListening(words: String?, cancelling: Boolean) {
        mic.level = if (words == null) null else mic.level ?: 0f
        mic.cancelling = cancelling
        input.hint = if (words == null) quiet else if (cancelling) "Let go to cancel" else words.ifEmpty { "Listening…" }
    }

    override fun onLoudness(level: Float) { if (mic.level != null) mic.level = level }
    override fun onSaid(words: String) = go(words)

    private fun go(typed: String) {
        if (typed.isBlank()) return
        ui.close(this)
        tab.load(addressFor(typed, searchEngine(Browser.prefs)))
    }

    fun refresh() = suggest(input.text.toString())

    private fun suggest(typed: String) {
        clear.visibility = if (typed.isEmpty()) GONE else VISIBLE
        mic.visibility = if (typed.isEmpty()) VISIBLE else GONE
        eyes?.visibility = mic.visibility
        val turn = ++asked
        val untouched = typed == address
        val rows = mutableListOf<Body.() -> Unit>()
        if (untouched || typed.isBlank()) {
            if (address.isNotEmpty()) {
                rows += { row("Copy this address", icon = R.drawable.ic_copy) { ui.copy(address); ui.close(this@AddressPanel) } }
                rows += { row("Share this page", icon = R.drawable.ic_share) { ui.close(this@AddressPanel); ui.share(address, tab.title) } }
            }
            // Only looks at whether something is copied; Android tells people when an app reads it.
            if (address.isNotEmpty() && ui.getSystemService(ClipboardManager::class.java).hasPrimaryClip()) rows += { row("Paste and go", icon = R.drawable.ic_clipboard) { ui.pasted()?.let(::go) } }
            if (!tab.isPrivate && Browser.prefs.homeRecent) rows += { history(::go) }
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

    private fun show(rows: List<Body.() -> Unit>) = panel.rows { for (add in rows) add() }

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
