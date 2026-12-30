package com.rounder.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Every open tab as a card with a picture of its page. */
@SuppressLint("ViewConstructor")
class TabsScreen(ui: MainActivity, private var isPrivate: Boolean) : Overlay(ui, Look.now) {
    private var tone = tone()
    private val header = LinearLayout(ui).apply { gravity = Gravity.CENTER_VERTICAL }
    private val scroll = ScrollView(ui).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
    private val list = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
    private val foot = FrameLayout(ui)
    private val pictures = mutableMapOf<Tab, PageImage>()

    init {
        scroll.addView(list)
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> loadPictures() }
        addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, MATCH_PARENT, dp(64))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(foot, MATCH_PARENT, WRAP_CONTENT)
        })
        show()
    }

    private fun tone() = if (isPrivate) Look.PRIVATE else Look.now

    fun show() {
        tone = tone()
        setBackgroundColor(tone.back)
        header.removeAllViews()
        header.setPadding(dp(16), dp(8), dp(4), dp(8))
        val guest = Browser.profile.isGuest
        val sides = LinearLayout(ui).apply { background = rounded(tone.card, dp(24f)); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        if (!guest) sides.addView(side("Tabs", false))
        sides.addView(side(if (guest) "Guest" else "Private", true))
        header.addView(sides)
        header.addView(View(ui), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(ui.iconButton(R.drawable.ic_more, "More", tone.ink, ::more))

        list.removeAllViews()
        pictures.clear()
        val tabs = Browser.tabs.visible(isPrivate)
        if (tabs.isEmpty()) list.addView(Body(ui, tone).apply {
            if (isPrivate) empty(R.drawable.ic_mask, "No private tabs", "Pages you open privately aren't added to your history.")
            else empty(R.drawable.ic_layers, "No open tabs", "Start with a new one.")
        })
        section(null, tabs.filter { it.pinned && it.group == null }, "Pinned")
        for (group in Browser.tabs.groups) section(group, tabs.filter { it.group == group.id }, group.name)
        val rest = tabs.filter { !it.pinned && it.group == null }
        section(null, rest, if (rest.size < tabs.size) "Other tabs" else null)
        list.setPadding(dp(10), 0, dp(10), dp(24))

        foot.removeAllViews()
        foot.setPadding(dp(16), dp(8), dp(16), ui.bottomInset + dp(12))
        foot.addView(ui.pillButton(if (isPrivate && !guest) "New private tab" else "New tab", tone, true) {
            Browser.tabs.open(null, isPrivate)
            ui.close(this)
        }, MATCH_PARENT, dp(52))
        post { loadPictures() }
    }

    private fun side(name: String, private: Boolean) = ui.label(name, 15f, if (private == isPrivate) tone.back else tone.ink, bold = true).apply {
        gravity = Gravity.CENTER
        minWidth = dp(84)
        minHeight = dp(40)
        isSelected = private == isPrivate
        background = pressable(if (private == isPrivate) rounded(tone.ink, dp(20f)) else null, tone.ink, dp(20f))
        isFocusable = true
        setOnClickListener { isPrivate = private; show(); scroll.scrollTo(0, 0) }
    }

    private fun section(group: Group?, tabs: List<Tab>, title: String?) {
        if (tabs.isEmpty()) return
        if (title != null) list.addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(4), dp(4))
            if (group != null) addView(View(ui).apply { background = rounded(GROUP_COLOURS[group.colour % GROUP_COLOURS.size], dp(6f)) }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(10) })
            addView(ui.label(title, 15f, if (group != null) tone.ink else tone.soft, bold = true, lines = 1), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (group != null) addView(ui.iconButton(R.drawable.ic_more, "Change the group ${group.name}", tone.soft) { groupMenu(group) })
            else minimumHeight = dp(40)
        })
        val columns = (resources.configuration.screenWidthDp / 190).coerceIn(2, 6)
        for (line in tabs.chunked(columns)) {
            val row = LinearLayout(ui)
            for (i in 0 until columns) row.addView(line.getOrNull(i)?.let { card(it, group) } ?: android.widget.Space(ui), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
            list.addView(row)
        }
    }

    private fun card(tab: Tab, group: Group?): View {
        val current = tab === Browser.tabs.current
        val ring = if (current) tone.ink else if (group != null) GROUP_COLOURS[group.colour % GROUP_COLOURS.size] else 0
        return LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            background = pressable(rounded(tone.card, dp(20f), if (ring != 0) dp(2) else 0, ring), tone.ink, dp(20f))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(20f))
            }
            isFocusable = true
            contentDescription = tab.name + (if (current) ", open now" else "") + if (tab.pinned) ", pinned" else ""
            addView(LinearLayout(ui).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(SiteIcon(ui, tone).apply { show(tab.url, tab.icon) }, dp(20), dp(20))
                addView(ui.label(tab.name, 13f, tone.ink, bold = true, lines = 1).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                if (tab.isPlaying || tab.muted) addView(small(if (tab.muted) R.drawable.ic_mute else R.drawable.ic_volume, if (tab.muted) "Turn sound on" else "Mute") { tab.mute(!tab.muted); show() })
                addView(if (tab.pinned) small(R.drawable.ic_pin, "Unpin") { tab.pinned = false; Browser.tabs.changed(); show() } else small(R.drawable.ic_close, "Close ${tab.name}") { closeTab(tab) })
            }, MATCH_PARENT, dp(44))
            val image = PageImage(ui)
            pictures[tab] = image
            addView(FrameLayout(ui).apply {
                setBackgroundColor(tone.raised.alpha(0.35f))
                addView(ui.iconView(if (tab.url.isEmpty()) R.drawable.ic_home else R.drawable.ic_globe, tone.soft), LayoutParams(dp(24), dp(24), Gravity.CENTER))
                addView(image, MATCH_PARENT, MATCH_PARENT)
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(190)).apply { val edge = if (ring != 0) dp(2) else 0; setMargins(edge, 0, edge, edge) })
            setOnClickListener { Browser.tabs.select(tab); ui.close(this@TabsScreen) }
            setOnLongClickListener { ui.tabMenu(tab) { show() }; true }
        }
    }

    private fun small(icon: Int, name: String, onClick: () -> Unit) = ui.iconButton(icon, name, tone.soft, onClick).apply {
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(44))
        setPadding(dp(11), dp(13), dp(11), dp(13))
    }

    private fun closeTab(tab: Tab) {
        val last = Browser.tabs.visible(isPrivate).size == 1
        Browser.tabs.close(tab)
        if (last && !isPrivate) return ui.close(this)
        show()
        if (!tab.isPrivate && tab.url.isNotEmpty()) ui.say("Closed " + tab.name, "Undo") { Browser.tabs.reopen(); show() }
    }

    /** Only the cards near the screen hold a picture; dozens at once would fill the phone's memory. */
    private fun loadPictures() {
        val seen = Rect(0, scroll.scrollY - scroll.height / 2, scroll.width, scroll.scrollY + scroll.height * 3 / 2)
        val place = Rect()
        for ((tab, image) in pictures) {
            if (!image.isAttachedToWindow) continue
            image.getDrawingRect(place)
            list.offsetDescendantRectToMyCoords(image, place)
            val near = Rect.intersects(seen, place)
            if (!near) image.show(null)
            else if (image.isEmpty && tab.url.isNotEmpty()) tab.loadPicture { if (pictures[tab] === image) image.show(it) }
        }
    }

    private fun more() = ui.sheet(null, tone) { close ->
        if (Browser.tabs.canReopen && !isPrivate) row("Reopen closed tab", icon = R.drawable.ic_undo) { close(); Browser.tabs.reopen(); ui.close(this@TabsScreen) }
        val others = SyncFile.takeIf { it.isOn }?.otherTabs().orEmpty()
        if (others.isNotEmpty() && !isPrivate) row("Tabs on your other devices", icon = R.drawable.ic_sync) { close(); ui.openOtherTabs() }
        row(if (isPrivate) "Close all private tabs" else "Close all tabs", if (Browser.tabs.visible(isPrivate).any { it.pinned }) "Pinned tabs stay" else null, R.drawable.ic_close) {
            close()
            Browser.tabs.closeAll(isPrivate)
            show()
        }
    }

    private fun groupMenu(group: Group) = ui.sheet(group.name, tone) { close ->
        row("Rename", icon = R.drawable.ic_edit) { close(); ui.askText("Rename group", "Name", group.name) { group.name = it; Browser.tabs.changed(); show() } }
        row("Change colour", icon = R.drawable.ic_sliders) { close(); group.colour = (group.colour + 1) % GROUP_COLOURS.size; Browser.tabs.changed(); show() }
        row("Ungroup", "The tabs stay open", R.drawable.ic_layers) {
            close()
            Browser.tabs.all.filter { it.group == group.id }.forEach { it.group = null }
            Browser.tabs.groups -= group
            Browser.tabs.changed()
            show()
        }
        row("Close the group", icon = R.drawable.ic_close) {
            close()
            Browser.tabs.all.filter { it.group == group.id }.forEach(Browser.tabs::close)
            show()
        }
    }

    override fun enter() {
        alpha = 0f
        scaleX = 1.04f
        scaleY = 1.04f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(SPRING)
        // The card of the tab in use should be in sight.
        post {
            val image = pictures[Browser.tabs.current] ?: return@post
            val place = Rect().also(image::getDrawingRect)
            list.offsetDescendantRectToMyCoords(image, place)
            scroll.scrollTo(0, (place.centerY() - scroll.height / 2).coerceAtLeast(0))
            loadPictures()
        }
    }

    override fun leave(done: () -> Unit) {
        animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(140).withEndAction(done)
    }
}

/** A page's picture, as wide as its card and cut off at the foot. */
class PageImage(context: android.content.Context) : ImageView(context) {
    val isEmpty get() = drawable == null

    init {
        scaleType = ScaleType.MATRIX
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(picture: Bitmap?) {
        setImageBitmap(picture)
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

    private fun fit() {
        val wide = drawable?.intrinsicWidth ?: return
        if (wide > 0 && width > 0) imageMatrix = Matrix().apply { setScale(width / wide.toFloat(), width / wide.toFloat()) }
    }
}

fun MainActivity.tabMenu(tab: Tab, changed: () -> Unit) {
    val tabs = Browser.tabs
    sheet(tab.name, Look.of(tab)) { close ->
        fun act(action: () -> Unit) = { close(); action(); changed() }
        if (tab.url.isNotEmpty()) {
            row(if (tab.pinned) "Unpin" else "Pin", "Pinned tabs come first and stay when you close all", if (tab.pinned) R.drawable.ic_pin_off else R.drawable.ic_pin, onClick = act { tab.pinned = !tab.pinned; tabs.changed() })
            row("Duplicate", icon = R.drawable.ic_copy, onClick = act { tabs.duplicate(tab) })
            row(if (tab.muted) "Turn sound on" else "Mute", icon = if (tab.muted) R.drawable.ic_volume else R.drawable.ic_mute, onClick = act { tab.mute(!tab.muted) })
            if (tab !== tabs.current) row("Open beside this tab", "Splits the screen in two", R.drawable.ic_split) { close(); closeAllScreens(); tabs.split(tab) }
            row("Share", icon = R.drawable.ic_share) { close(); share(tab.url, tab.title) }
        }
        row(if (tab.group == null) "Add to a group" else "Move to another group", icon = R.drawable.ic_folder) { close(); chooseGroup(tab, changed) }
        if (tab.group != null) row("Take out of the group", icon = R.drawable.ic_layers, onClick = act {
            tab.group = null
            tabs.groups.removeAll { group -> tabs.all.none { it.group == group.id } }
            tabs.changed()
        })
        row("Close", icon = R.drawable.ic_close, onClick = act { tabs.close(tab) })
    }
}

private fun MainActivity.chooseGroup(tab: Tab, changed: () -> Unit) = sheet("Choose a group", Look.of(tab)) { close ->
    val tabs = Browser.tabs
    for (group in tabs.groups.filter { it.id != tab.group }) row(group.name, icon = R.drawable.ic_folder) {
        close()
        tab.group = group.id
        tabs.groups.removeAll { one -> tabs.all.none { it.group == one.id } }
        tabs.changed()
        changed()
    }
    row("New group", icon = R.drawable.ic_folder_add) { close(); askText("New group", "Name", siteOf(tab.url)) { tabs.group(tab, it); changed() } }
}

/** Picks the page for the other half of the screen. */
fun MainActivity.openSplit() {
    val tabs = Browser.tabs
    if (tabs.beside != null) return tabs.split(null)
    val current = tabs.current ?: return
    val others = tabs.visible(current.isPrivate).filter { it !== current && it.url.isNotEmpty() }
    sheet("Show beside this page", Look.of(current)) { close ->
        for (tab in others) row(tab.name, siteOf(tab.url), site = tab.url) { close(); tabs.split(tab) }
        row("Another copy of this page", icon = R.drawable.ic_copy) {
            close()
            val copy = Tab(current.profile, current.isPrivate).apply { copyFrom(current) }
            tabs.add(copy, after = current, select = false)
            tabs.split(copy)
        }
    }
}
