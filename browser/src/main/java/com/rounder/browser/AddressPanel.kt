package com.rounder.browser

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.graphics.Canvas
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import java.net.URLEncoder
import org.json.JSONArray
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

const val SKY_INK = 0xFF2A2140.toInt()
const val SKY_SOFT = 0xFF6A6080.toInt()

/** How wide the button for the search engine is. */
private const val SWITCH = 60

/** In its own colours, or a magnifying glass for one that has no logo here. */
fun ImageView.showEngine(one: SearchEngine, ink: Int) {
    setImageResource(if (one.logo != 0) one.logo else R.drawable.ic_search)
    imageTintList = if (one.logo != 0) null else android.content.res.ColorStateList.valueOf(ink)
}

private fun LinearLayout.icon() = getChildAt(0) as? ImageView

/** Rows that lie straight on the start page. */
fun skyLook(style: HomeStyle) = Look(style.back, style.surface, style.elevated, style.ink, style.soft, style.strong, style.isDark)

/** Typing an address or a search, on the same panel as the start page, with the best answer right under the field. */
@SuppressLint("ViewConstructor")
class AddressPanel(ui: MainActivity, private val tab: Tab) : Overlay(ui, Look.of(tab)), Dictation.Heard {
    val style = HomeStyle.of(Browser.prefs, tab.isPrivate)
    private val light = style.backdrop()
    private val own = style.field
    private val rowLook = if (own != null) skyLook(style) else look
    private val panel = SearchSheet(ui, rowLook, style)
    private val ink = own?.ink ?: look.ink
    private val soft = own?.soft ?: look.soft
    private val address = if (tab.url.startsWith("file:")) "" else tab.url
    private val quiet get() = if (tab.isPrivate) "Search privately" + (if (own != null) "" else "…") else "Search " + searchEngine(Browser.prefs).name
    private val input = EditText(ui).apply {
        setText(address)
        hint = quiet
        contentDescription = "Search or type an address"
        typeface = Fonts.app(ui, own?.weight ?: 500)
        textSize = if (own != null) ui.fitting("Search DuckDuckGo", 18f, typeface, minOf(resources.displayMetrics.widthPixels, dp(640)) - dp(2 * 18 + 10 + SWITCH + 9 + 4 + 3 * ICON)) else 16f
        setTextColor(ink)
        setHintTextColor(soft)
        blueCursor()
        background = null
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or if (tab.isPrivate) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        setPadding(0, 0, dp(4), 0)
        setSelectAllOnFocus(true)
    }
    private val clear = ui.iconButton(R.drawable.ic_close, "Clear", ink) { input.setText("") }
    private val mic = if (own != null) Mic(ui, 24, ink, style.accent, own.back, soft) else Mic(ui, 24, look.soft, look.ink, look.card, look.soft)
    private val wave = Wave(ui, if (own != null) style.accent else look.ink, soft)
    private val eyes = ui.privateButton(tab.isPrivate, if (own != null && tab.isPrivate) style.accent else if (own != null || tab.isPrivate) ink else soft) { ui.close(this); ui.editAddress() }
    private val lens = ui.iconButton(R.drawable.home_lens, "Scan a QR code", if (own != null) ink else soft) { ui.close(this); ui.openScanner() }.apply { setPadding(0, 0, 0, 0); scaleType = android.widget.ImageView.ScaleType.CENTER }
    private var asked = 0
    private var choosing = false

    /** Which search engine is asked. A tap lists the others. */
    private val logo = ImageView(ui)
    private val turn = ui.iconView(R.drawable.ic_chevron, soft).apply { rotation = 90f }
    private val engine = LinearLayout(ui).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = pressable(null, ink, dp(20f))
        isFocusable = true
        setPadding(dp(8), 0, 0, 0)
        addView(logo, dp(22), dp(22))
        addView(turn, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(3) })
        setOnClickListener { choosing = !choosing; suggest(input.text.toString()) }
    }

    init {
        setWillNotDraw(false)
        Dictation(ui, tab.isPrivate, this).attach(mic)
        panel.field.setPadding(dp(10), 0, panel.field.paddingRight, 0)
        panel.field.addView(engine, LinearLayout.LayoutParams(dp(SWITCH - 6), dp(40)).apply { marginEnd = dp(6) })
        panel.field.addView(input, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        panel.field.addView(wave, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply { marginEnd = dp(8) })
        panel.field.addView(mic, dp(ICON), MATCH_PARENT)
        panel.field.addView(lens, dp(ICON), dp(48))
        eyes?.let { panel.field.addView(it, dp(ICON), dp(48)) }
        panel.field.addView(clear)
        addView(panel, if (own != null) SearchSheet.place(ui, dp(24)) else SearchSheet.place(ui))
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) { choosing = false; suggest(s.toString()) }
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
        wave.level = mic.level
        wave.cancelling = cancelling
        wave.short = cancelling || !words.isNullOrEmpty()
        input.hint = if (words == null) quiet else if (cancelling) "Let go to cancel" else words.ifEmpty { "Listening…" }
    }

    override fun onLoudness(level: Float) { if (mic.level != null) { mic.level = level; wave.level = level } }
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
        lens.visibility = mic.visibility
        eyes?.visibility = mic.visibility
        val turn = ++asked
        showEngine()
        if (choosing) return show(engines())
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
            if (turn == asked) searches(typed) { words -> if (turn == asked) show(words.take(5).map { found(it, typed) } + rows) }
        }, 160)
    }

    private fun showEngine() {
        val now = searchEngine(Browser.prefs)
        logo.showEngine(now, ink)
        engine.contentDescription = "Search engine: ${now.name}. Change"
        if (mic.level == null) input.hint = quiet
        turn.animate().rotation(if (choosing) 270f else 90f).setDuration(150)
    }

    private fun engines(): List<Body.() -> Unit> = listOf {
        val prefs = Browser.prefs
        val now = searchEngine(prefs)
        fun use(id: String) { prefs.search = id; choosing = false; suggest(input.text.toString()) }
        for (one in SEARCH_ENGINES) row(one.name, icon = one.logo, chosen = one.id == now.id) { use(one.id) }.icon()?.showEngine(one, look.ink)
        val own = prefs.customSearch.takeIf { "%s" in it }
        row("Your own", own?.let(::siteOf) ?: "Add any other search engine", R.drawable.ic_search, chosen = now.id == "custom") {
            if (own != null && now.id != "custom") use("custom") else ui.askOwnEngine { if ("%s" in prefs.customSearch) use("custom") }
        }
    }

    /** What was typed stays light, so the eye goes to what differs. */
    private fun found(words: String, typed: String): Body.() -> Unit = {
        val shown = android.text.SpannableString(words)
        val from = if (words.startsWith(typed, ignoreCase = true)) typed.length else words.length
        val bold = if (android.os.Build.VERSION.SDK_INT >= 28) android.text.style.TypefaceSpan(Fonts.app(ui, 700)) else android.text.style.StyleSpan(android.graphics.Typeface.BOLD)
        shown.setSpan(bold, from, words.length, 0)
        row(shown, icon = R.drawable.ic_search) { go(words) }
    }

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
        input.startTyping()
    }

    override fun leave(done: () -> Unit) {
        ui.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        animate().alpha(0f).setDuration(100).withEndAction(done)
    }
}
