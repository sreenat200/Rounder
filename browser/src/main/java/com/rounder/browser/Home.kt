package com.rounder.browser

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import java.time.LocalTime

/** The start page, with its own row of controls at its foot. It comes in many styles. */
@SuppressLint("ViewConstructor")
class Home(private val ui: MainActivity) : FrameLayout(ui), Dictation.Heard {
    private val prefs get() = Browser.prefs
    private var tab: Tab? = null
    private var style = HomeStyle.of(prefs, false)
    private var editing = false
    private var stale = false
    private var words: TextView? = null
    private var hint = ""
    private var mic: Mic? = null
    private var wave: Wave? = null
    private var dictation: Dictation? = null
    private var cards: HorizontalScrollView? = null
    private var sheet: SearchSheet? = null

    /** Whether the page itself goes on behind the gesture line. */
    val reachesFoot get() = sheet != null

    /** Whether its own foot is as tall as the bar, so messages need no more room than over a website. */
    val standsClear get() = style.field != null

    val isDark get() = style.isDark
    var backdrop: Drawable = style.backdrop()
        private set

    private val isPrivate get() = tab?.isPrivate == true
    private val space get() = prefs.homeSpace.takeIf { it in Shortcuts.SPACES } ?: Shortcuts.SPACES[0]

    fun show(tab: Tab?) {
        if (mic?.level != null) {
            if (tab === this.tab) { stale = true; return } // someone is speaking; what changed shows up afterwards
            stopListening()
        }
        stale = false
        if (tab !== this.tab) editing = false
        val scrolled = cards?.scrollX ?: 0
        this.tab = tab
        style = HomeStyle.of(prefs, isPrivate)
        backdrop = style.backdrop()
        removeAllViews()
        cards = null
        val before = sheet?.scrolled ?: 0
        sheet = null
        if (prefs.homeStyle == "search") return search().let { sheet?.scrolled = before }
        val column = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        val middle = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        val foot = when (prefs.homeStyle) {
            "clock" -> clock(column, middle)
            "quiet" -> quiet(column, middle)
            "index" -> index(column, middle)
            "workspace" -> workspace(column, middle)
            "sky" -> sky(column, middle)
            "swiss" -> swiss(column, middle)
            "arc" -> arc(column, middle)
            "zen" -> zen(column, middle)
            "spaces" -> spaces(column, middle)
            else -> obsidian(column, middle)
        }
        val scroll = ScrollView(ui).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(FrameLayout(ui).apply { addView(middle, LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (prefs.homeStyle == "clock" || prefs.homeStyle == "quiet") Gravity.CENTER else Gravity.BOTTOM)) })
        }.let { if (prefs.homeStyle == "spaces" && !isPrivate) SideSwipe(ui) { by -> turn(by) }.apply { addView(it) } else it }
        column.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        column.addView(foot, if (prefs.barOnTop && style.field == null) 0 else column.childCount, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(column, LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(600)), MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        cards?.let { row -> if (scrolled > 0) row.post { row.scrollX = scrolled } }
    }

    fun stopListening() = dictation?.stop()

    fun fit() = sheet?.fit()

    /** A large field on a panel, with what was read last under it. */
    private fun search() {
        val look = Look.of(tab)
        addView(row(0, 4, 0).apply {
            val pill = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
            sessionPill(pill, 0)
            addView(pill, WRAP_CONTENT, WRAP_CONTENT)
            addView(android.widget.Space(ui), LinearLayout.LayoutParams(0, 1, 1f))
            addView(plainTabs(), dp(48), dp(48))
            addView(plain(dots(), "Menu") { ui.openMenu() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(8) })
        }, MATCH_PARENT, WRAP_CONTENT)
        val panel = SearchSheet(ui, look)
        sheet = panel
        val mic = Mic(ui, 24, look.soft, look.ink, look.card, look.soft)
        panel.field.addView(searchField(if (isPrivate) "Search privately…" else "Search…", 16f, font = Fonts.app(ui), ink = look.soft, mic = mic, room = ICON, lens = 23, tint = look.soft), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        ui.privateButton(isPrivate, if (isPrivate) look.ink else look.soft)?.let { panel.field.addView(it, LinearLayout.LayoutParams(dp(ICON), dp(48))) }
        panel.rows {
            if (isPrivate) return@rows note(if (Browser.profile.isGuest) "Nothing you do as a guest is kept." else "Pages you open here aren't added to your history.")
            if (prefs.homeRecent) history(::open)
            // Something to start from on the first day.
            if (childCount == 0 && prefs.homeShortcuts) for (one in Shortcuts.of(space)) row(one.name, site = one.url, onHold = { tileMenu(one) }) { open(one.url) }
        }
        addView(panel, SearchSheet.place(ui))
    }

    /** The last pages, a white field in reach of the thumb, and the shortcuts under it, on an evening sky. */
    private fun sky(column: LinearLayout, middle: LinearLayout): View {
        column.clipChildren = false
        column.addView(row(26, 4, 0).apply {
            setPadding(paddingLeft, paddingTop, dp(8), 0)
            addView(clock(15f, "EEEE, d MMMM", font = Fonts.app(ui, 500)).apply { setTextColor(style.ink); letterSpacing = 0f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(plainTabs(), dp(48), dp(48))
            addView(plain(dots(), "Menu") { ui.openMenu() }, dp(48), dp(48))
        })
        sessionPill(column, 8)
        middle.setPadding(0, dp(20), 0, dp(22))
        val recent = if (isPrivate) emptyList() else recent()
        if (recent.isNotEmpty()) middle.addView(phrase("Pick up where you left off", 15f, style.soft, 500).apply { setPadding(dp(26), 0, dp(26), dp(8)) })
        for (visit in recent) middle.addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            setPadding(dp(26), dp(6), dp(26), dp(6))
            background = pressable(null, style.ink, dp(20f))
            addView(SiteIcon(ui, skyLook(style)).apply { show(visit.url) }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(15) })
            addView(LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                addView(phrase(titleOf(visit), 17.5f, style.ink, 600))
                addView(phrase(siteOf(visit.url), 14f, style.soft, 400))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            opens(this, visit)
        })
        if (isPrivate) middle.addView(phrase(if (Browser.profile.isGuest) "Nothing you do as a guest is kept" else "Pages you open here aren't kept", 15f, style.soft, 500).apply { gravity = Gravity.CENTER })
        return LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(field(style.field!!, 18), field(18, 26))
            if (prefs.homeShortcuts) addView(HorizontalScrollView(ui).apply {
                cards = this
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(17), 0, dp(17), 0)
                addView(LinearLayout(ui).apply {
                    // Part of the fifth one shows, so it is clear that the row goes on.
                    val all = Shortcuts.of(space)
                    val width = ((minOf(resources.displayMetrics.widthPixels, dp(600)) - dp(34)) / if (all.size < 4) 4f else 4.4f).toInt()
                    for (one in all) addView(spot(one.name, glyph(one), width) { open(one.url) }.apply { setOnLongClickListener { tileMenu(one); true } })
                    addView(spot("Add", glyph(R.drawable.home_add, 24), width, "Add a shortcut") { add() })
                })
            }, MATCH_PARENT, WRAP_CONTENT)
            // The search stays well clear of the foot of the screen, unless there is little room.
            val high = resources.configuration.screenHeightDp
            addView(View(ui), MATCH_PARENT, dp(if (high < 560) 12 else high * 10 / 100))
        }
    }

    /** The large search, in the look of this style. */
    private fun field(own: HomeStyle.Field, side: Int, back: Int = own.back) = LinearLayout(ui).apply {
        background = rounded(back, dp(own.radius))
        gravity = Gravity.CENTER_VERTICAL
        if (own.lifted) elevation = dp(8f)
        clipChildren = false
        setPadding(dp(24), 0, dp(9), 0)
        val mic = Mic(ui, 24, own.ink, style.accent, back, own.soft)
        val font = Fonts.app(ui, own.weight)
        val hint = if (isPrivate) "Search privately" else "Search or enter address"
        addView(searchField(hint, ui.fitting(hint, 18f, font, minOf(resources.displayMetrics.widthPixels, dp(600)) - dp(2 * side + 24 + 9 + 3 * ICON)), font = font, ink = own.soft, mic = mic, room = ICON, lens = 23, tint = own.ink), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        ui.privateButton(isPrivate, if (isPrivate) style.accent else own.ink)?.let { addView(it, LinearLayout.LayoutParams(dp(ICON), dp(48))) }
    }

    private fun field(side: Int, below: Int) = LinearLayout.LayoutParams(MATCH_PARENT, dp(style.field!!.height)).apply { setMargins(dp(side), 0, dp(side), dp(below)) }

    private fun phrase(text: CharSequence, size: Float, colour: Int, weight: Int = 400) = ui.label(text, size, colour, lines = 1).apply { typeface = Fonts.app(ui, weight) }

    // The four plain ones: one flat colour, and little on it.

    /** Whether there is little height, as when the phone lies on its side. */
    private val low get() = resources.configuration.screenHeightDp < 560

    private fun controls(column: LinearLayout, date: Boolean = false) {
        column.clipChildren = false
        column.addView(row(26, 4, 0).apply {
            setPadding(paddingLeft, paddingTop, dp(8), 0)
            addView(if (date) clock(16f, "EEEE, d MMMM", font = Fonts.app(ui, 500)).apply { setTextColor(style.ink); letterSpacing = 0f } else android.widget.Space(ui), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(plainTabs(), dp(48), dp(48))
            addView(plain(dots(), "Menu") { ui.openMenu() }, dp(48), dp(48))
        })
        sessionPill(column, 8)
    }

    private fun upright(build: LinearLayout.() -> Unit) = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; build() }

    /** The time and the date, and under them the search and a row of icons. */
    private fun clock(column: LinearLayout, middle: LinearLayout): View {
        controls(column)
        middle.gravity = Gravity.CENTER_HORIZONTAL
        middle.setPadding(dp(16), 0, dp(16), dp(if (low) 0 else 88))
        if (prefs.homeClock) middle.addView(clock(18f, "HH:mm", "h:mm", Fonts.app(ui, 300)).apply {
            // Its size is part of the drawing, so it doesn't follow the size of text.
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, if (low) 64f else 112f)
            setTextColor(style.ink)
            letterSpacing = -0.055f
            fontFeatureSettings = "tnum"
        }, WRAP_CONTENT, WRAP_CONTENT)
        if (prefs.homeClock) middle.addView(clock(18f, "EEEE, d MMMM", font = Fonts.app(ui)).apply { letterSpacing = 0f }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(if (low) 4 else 14) })
        return upright {
            addView(field(style.field!!, 22), field(22, 14))
            if (prefs.homeShortcuts) addView(icons(tiled = false), MATCH_PARENT, WRAP_CONTENT)
            addView(View(ui), MATCH_PARENT, dp(if (low) 6 else 46))
        }
    }

    /** The search in the middle of the page. */
    private fun quiet(column: LinearLayout, middle: LinearLayout): View {
        controls(column)
        middle.clipChildren = false
        middle.setPadding(0, dp(14), 0, dp(14))
        middle.addView(field(style.field!!, 24), field(24, if (low) 14 else 30))
        if (prefs.homeShortcuts) middle.addView(icons(tiled = true), MATCH_PARENT, WRAP_CONTENT)
        return upright {
            val visit = if (isPrivate) null else recent().firstOrNull()
            addView(if (visit == null) View(ui) else row(30, 0, 0).apply {
                addView(phrase("Continue ", 16f, style.soft))
                addView(phrase(titleOf(visit), 16f, style.ink, 600), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(ui.iconView(R.drawable.ic_forward, style.soft), LinearLayout.LayoutParams(dp(21), dp(21)).apply { marginStart = dp(12) })
                opens(this, visit)
            }, MATCH_PARENT, dp(56))
            addView(View(ui), MATCH_PARENT, dp(if (low) 0 else 26))
        }
    }

    /** The day, the last pages as a list, and the shortcuts as words. */
    private fun index(column: LinearLayout, middle: LinearLayout): View {
        controls(column)
        middle.setPadding(0, dp(16), 0, dp(18))
        val size = if (low) 26f else 40f
        middle.addView(upright {
            setPadding(dp(28), 0, dp(28), dp(14))
            addView(clock(size, "EEEE", font = Fonts.app(ui, 600)).apply { setTextColor(style.ink); letterSpacing = -0.03f })
            addView(clock(size, "d MMMM", font = Fonts.app(ui)).apply { letterSpacing = -0.03f; setPadding(0, dp(4), 0, 0) })
        })
        if (isPrivate) middle.addView(kept().apply { setPadding(dp(28), dp(8), dp(28), dp(8)) })
        else for (visit in recent()) middle.addView(row(28, 0, 0).apply {
            minimumHeight = dp(50)
            background = pressable(null, style.ink, dp(12f))
            addView(phrase(titleOf(visit), 18f, style.ink, 500), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(phrase(time(visit).replaceFirstChar(Char::uppercase), 15f, style.soft).apply { setPadding(dp(14), 0, 0, 0) })
            opens(this, visit)
        })
        return upright {
            addView(field(style.field!!, 20), field(20, 10))
            if (prefs.homeShortcuts) addView(HorizontalScrollView(ui).apply {
                cards = this
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(16), 0, dp(16), 0)
                fun link(name: String, spoken: String = name, action: () -> Unit) = phrase(name, 16f, style.accent, 500).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(48)
                    maxWidth = dp(180)
                    setPadding(dp(12), 0, dp(12), 0)
                    touchable(this, spoken, action)
                }
                addView(LinearLayout(ui).apply {
                    for (one in Shortcuts.of(space)) addView(link(one.name) { open(one.url) }.apply { setOnLongClickListener { tileMenu(one); true } })
                    addView(link("Add", "Add a shortcut") { add() })
                })
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(View(ui), MATCH_PARENT, dp(if (low) 4 else 40))
        }
    }

    /** The search and the shortcuts on one panel by the thumb, with the last pages above it. */
    private fun workspace(column: LinearLayout, middle: LinearLayout): View {
        controls(column, date = true)
        middle.setPadding(0, dp(16), 0, dp(24))
        val recent = if (isPrivate) emptyList() else recent()
        if (isPrivate) middle.addView(kept().apply { gravity = Gravity.CENTER })
        if (recent.isNotEmpty()) middle.addView(phrase("Recent", 15f, style.soft, 500).apply { setPadding(dp(26), 0, dp(26), dp(6)) })
        for (visit in recent) middle.addView(row(26, 0, 0).apply {
            minimumHeight = dp(52)
            background = pressable(null, style.ink, dp(16f))
            addView(SiteIcon(ui, Look.of(tab)).apply { show(visit.url) }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(14) })
            addView(phrase(titleOf(visit), 17f, style.ink, 500), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            opens(this, visit)
        })
        return upright {
            addView(upright {
                background = rounded(style.field!!.back, dp(30f))
                setPadding(0, dp(14), 0, dp(if (prefs.homeShortcuts) 12 else 14))
                addView(field(style.field!!, 28, style.elevated), field(14, 0))
                if (prefs.homeShortcuts) addView(grid(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (low) 4 else 14) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(14), 0, dp(14), dp(if (low) 4 else 34)) })
        }
    }

    private fun kept() = phrase(if (Browser.profile.isGuest) "Nothing you do as a guest is kept" else "Pages you open here aren't kept", 16f, style.soft)

    /** Two lines of shortcuts with their names. More than fit go on to the side; on its side the phone has room for one line. */
    private fun grid() = HorizontalScrollView(ui).apply {
        cards = this
        isHorizontalScrollBarEnabled = false
        val all = Shortcuts.of(space)
        val across = if (low) all.size + 1 else maxOf(4, (all.size + 2) / 2)
        val whole = minOf(resources.displayMetrics.widthPixels, dp(600)) - dp(28)
        val width = if (low) minOf(whole / 4, dp(92)) else if (across == 4) whole / 4 else (whole / 4.4f).toInt()
        fun tile(name: String, icon: View, spoken: String = name, action: () -> Unit) = upright {
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(width, WRAP_CONTENT)
            setPadding(dp(4), dp(10), dp(4), dp(10))
            addView(FrameLayout(ui).apply { addView(icon, LayoutParams(dp(26), dp(26), Gravity.CENTER)) }, dp(28), dp(28))
            addView(phrase(name, 14f, style.ink, 500).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0) })
            touchable(this, spoken, action)
        }
        val tiles = all.map { one -> tile(one.name, mark(one)) { open(one.url) }.apply { setOnLongClickListener { tileMenu(one); true } } } + tile("Add", glyph(R.drawable.home_add, 26), "Add a shortcut") { add() }
        addView(upright { for (line in tiles.chunked(across)) addView(LinearLayout(ui).apply { line.forEach(::addView) }) })
    }

    /** One line of shortcuts without their names. More than fit go on to the side. */
    private fun icons(tiled: Boolean) = HorizontalScrollView(ui).apply {
        cards = this
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        clipToPadding = false
        setPadding(dp(22), 0, dp(22), 0)
        val all = Shortcuts.of(space)
        val room = minOf(resources.displayMetrics.widthPixels, dp(600)) - dp(44)
        val width = if (all.size < 5) minOf(room / 5, dp(76)) else (room / 5.4f).toInt()
        fun one(name: String, icon: View, action: () -> Unit) = FrameLayout(ui).apply {
            addView(FrameLayout(ui).apply {
                if (tiled) background = rounded(style.surface, dp(18f))
                addView(icon, LayoutParams(dp(25), dp(25), Gravity.CENTER))
            }, LayoutParams(dp(56), dp(56), Gravity.CENTER))
            touchable(this, name, action)
            layoutParams = LinearLayout.LayoutParams(width, dp(56))
        }
        addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            for (shortcut in all) addView(one(shortcut.name, mark(shortcut)) { open(shortcut.url) }.apply { setOnLongClickListener { tileMenu(shortcut); true } })
            addView(one("Add a shortcut", glyph(R.drawable.home_add, 25)) { add() })
        })
    }

    /** What stands for a shortcut that is shown without its name: a globe on every one would say nothing. */
    private fun mark(one: Shortcut): View =
        if (one.icon.isEmpty() && Icons.saved(hostOf(one.url)) == null) text(one.name.take(1).uppercase(), 18f, style.ink, 600).apply { gravity = Gravity.CENTER; ellipsize = null; setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18f) } else glyph(one)

    private fun spot(name: String, icon: View, width: Int, spoken: String = name, action: () -> Unit) = LinearLayout(ui).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(width, WRAP_CONTENT)
        addView(FrameLayout(ui).apply {
            background = rounded(style.surface, dp(22f))
            addView(icon, LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }, dp(62), dp(62))
        addView(ui.label(name, 13.5f, style.ink, lines = 1).apply { typeface = Fonts.app(ui, 500); gravity = Gravity.CENTER; setPadding(dp(4), dp(8), dp(4), dp(4)) })
        touchable(this, spoken, action)
    }

    // The other styles. Each fills the top and the middle, and returns its foot.

    private fun obsidian(column: LinearLayout, middle: LinearLayout): View {
        column.addView(row(18, 12, 8).apply {
            addView(shield(Shield.blocked.let { if (it == 1) "1 tracker" else "$it trackers" }))
            addView(android.widget.Space(ui), LinearLayout.LayoutParams(0, 1, 1f))
            addView(clock(10f, "EEE, d MMM"))
        })
        sessionPill(column, 4)
        middle.setPadding(0, dp(24), 0, 0)
        val recent = recent()
        if (recent.isNotEmpty()) {
            middle.addView(row(20, 0, 8).apply {
                addView(text("Continue", 11f, style.soft, 500), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(mono("${recent.size} active", 10f, style.faint))
            })
            cards = HorizontalScrollView(ui).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(18), dp(2), dp(18), dp(6))
                addView(LinearLayout(ui).apply {
                    val width = ((minOf(resources.displayMetrics.widthPixels, dp(600)) - dp(36)) * 0.82f).toInt()
                    for ((i, visit) in recent.withIndex()) addView(card(visit), LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { if (i > 0) marginStart = dp(10) })
                    post { cards?.let { snap(it, width + dp(10)) } }
                })
            }
            middle.addView(cards, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(18) })
        }
        if (prefs.homeShortcuts) {
            middle.addView(row(18, 0, 10).apply {
                addView(spaces())
                addView(android.widget.Space(ui), LinearLayout.LayoutParams(0, 1, 1f))
                addView(text(if (editing) "Done" else "Edit", 11f, style.faint).apply {
                    setPadding(dp(14), dp(7), dp(6), dp(7))
                    touchable(this) { editing = !editing; show(tab) }
                })
            })
            middle.addView(Bento(ui, dp(9)).apply {
                setPadding(dp(18), 0, dp(18), 0)
                val tiles = Shortcuts.of(space)
                for ((i, one) in tiles.withIndex()) addView(tile(one, i, wide = i == 0), ViewGroup.LayoutParams(if (i == 0) 2 else 1, WRAP_CONTENT))
                addView(plus(), ViewGroup.LayoutParams(1, WRAP_CONTENT))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(14) })
        }
        return row(14, 10, 10).apply {
            addView(circle(48, tabCount()))
            addView(searchField("Search or go…", 13.5f, icon = 15).apply {
                background = rounded(style.dock, dp(24f), dp(1), style.strong)
                setPadding(dp(14), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
            addView(circle(48, dots()))
        }
    }

    private fun swiss(column: LinearLayout, middle: LinearLayout): View {
        column.addView(row(18, 12, 12).apply {
            addView(mono(Shield.blocked.let { if (it == 1) "1 TRACKER" else "$it TRACKERS" }, 10.5f, style.ink, 600).apply { touchable(this) { ui.openSettings("Privacy") } }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(clock(10.5f, "d MMM · HH:mm", "d MMM · h:mm").apply { isAllCaps = true })
        })
        column.addView(rule())
        sessionPill(column, 8)
        middle.setPadding(0, dp(24), 0, 0)
        middle.addView(mono("INDEX · " + if (Browser.profile.isGuest) "GUEST" else if (isPrivate) "PRIVATE" else "STANDARD", 10f, style.faint).apply { setPadding(dp(18), 0, dp(18), dp(6)) })
        val hour = LocalTime.now().hour
        middle.addView(ui.homeText(if (hour in 5..11) "Good morning." else if (hour in 12..16) "Good afternoon." else "Good evening.", 38f, style.ink, font = Fonts.serif(ui)).apply {
            setPadding(dp(18), 0, dp(18), dp(22))
            isAccessibilityHeading = true
        })
        val recent = recent()
        recent.firstOrNull()?.let { visit ->
            middle.addView(rule())
            middle.addView(LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(14))
                addView(row(0, 0, 6).apply {
                    addView(mono("RESUME · 01 / 0${recent.size}", 9.5f, style.faint).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    if (!isPrivate) addView(mono(time(visit), 10f, style.faint))
                })
                addView(text(titleOf(visit), 15f, style.ink, 600))
                addView(mono(if (isPrivate) "private://hidden" else siteOf(visit.url) + " →", 11f, style.soft).apply { setPadding(0, dp(3), 0, 0) })
                opens(this, visit)
            })
        }
        if (prefs.homeShortcuts) {
            middle.addView(rule())
            middle.addView(LinearLayout(ui).apply {
                val tiles = Shortcuts.of(space).take(4)
                for (i in 0 until 4) {
                    if (i > 0) addView(View(ui).apply { setBackgroundColor(style.border) }, dp(1), MATCH_PARENT)
                    val one = tiles.getOrNull(i)
                    addView(LinearLayout(ui).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        minimumHeight = dp(94)
                        if (one == null && i > tiles.size) return@apply
                        addView(mono(one?.name?.take(1)?.uppercase() ?: "+", 15f, style.ink, 600).apply { gravity = Gravity.CENTER })
                        addView(mono(one?.name ?: "Add", 9.5f, style.soft).apply { gravity = Gravity.CENTER; maxWidth = dp(72); setPadding(0, dp(7), 0, 0) })
                        touchable(this, one?.name ?: "Add a shortcut") { if (one == null) add() else open(one.url) }
                        if (one != null) setOnLongClickListener { tileMenu(one); true }
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                }
            })
            middle.addView(rule())
        } else middle.addView(rule())
        return row(16, 12, 12).apply {
            addView(mono(">", 14f, style.ink, 700))
            addView(searchField("Search or enter URL", 12.5f, font = Fonts.mono(ui)).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(bracketed())
            addView(plain(dots(), "Menu") { ui.openMenu() }, dp(40), dp(40))
        }
    }

    private fun arc(column: LinearLayout, middle: LinearLayout): View {
        column.addView(row(18, 12, 8).apply {
            addView(shield("${Shield.blocked}"))
            addView(android.widget.Space(ui), LinearLayout.LayoutParams(0, 1, 1f))
            addView(clock(10f, "d MMM").apply { isAllCaps = true })
        })
        sessionPill(column, 4)
        middle.gravity = Gravity.CENTER_HORIZONTAL
        middle.setPadding(dp(20), dp(24), dp(20), dp(24))
        if (prefs.homeShortcuts) middle.addView(Bento(ui, dp(10)).apply {
            val tiles = Shortcuts.of(space).take(6)
            for (one in tiles) addView(pin(one.name, glyph(one)) { open(one.url) }.apply { setOnLongClickListener { tileMenu(one); true } }, ViewGroup.LayoutParams(1, dp(54)))
            if (tiles.isEmpty()) addView(pin("Add", glyph(R.drawable.home_add, 16)) { add() }, ViewGroup.LayoutParams(1, dp(54)))
        }, LinearLayout.LayoutParams(dp(252), WRAP_CONTENT).apply { bottomMargin = dp(18) })
        middle.addView(searchField("Search or enter URL", 14f, icon = 16, ink = style.ink, centred = true).apply {
            // A line, a soft ring outside it, and the field itself.
            background = Ring(style.elevated, style.strong, style.accentSoft, dp(6f), dp(1f))
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }, LinearLayout.LayoutParams(dp(302), dp(66)))
        return row(20, 4, 8).apply {
            addView(circle(40, tabCount(), style.surface, style.border))
            addView(FrameLayout(ui).apply { addView(View(ui).apply { background = rounded(style.strong, dp(2f)) }, LayoutParams(dp(32), dp(3), Gravity.CENTER)) }, LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(circle(40, dots(), style.surface, style.border))
        }
    }

    private fun zen(column: LinearLayout, middle: LinearLayout): View {
        sessionPill(column, 8)
        middle.setPadding(dp(22), dp(24), dp(22), dp(18))
        recent().firstOrNull()?.let { visit ->
            middle.addView(row(0, 6, 6).apply {
                addView(badge(visit), dp(26), dp(26))
                addView(LinearLayout(ui).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(text(titleOf(visit), 13.5f, style.ink, 500))
                    addView(mono(if (isPrivate) "private" else siteOf(visit.url), 10.5f, style.faint).apply { setPadding(0, dp(3), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                opens(this, visit)
            })
        }
        return LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), 0, dp(22), dp(24))
            addView(row(0, 0, 0).apply {
                addView(searchField("Search or enter URL", 14f), LinearLayout.LayoutParams(0, dp(44), 1f))
                addView(bracketed())
                addView(plain(dots(), "Menu") { ui.openMenu() }.apply { translationX = dp(9f) }, dp(40), dp(44))
            })
            addView(View(ui).apply { setBackgroundColor(style.strong) }, MATCH_PARENT, dp(1))
        }
    }

    private fun spaces(column: LinearLayout, middle: LinearLayout): View {
        column.addView(row(20, 14, 8).apply {
            addView(clock(12.5f, "EEEE, d MMMM", font = Fonts.sans(ui)), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(shield(Shield.blocked.let { if (it == 1) "1 tracker" else "$it trackers" }))
        })
        sessionPill(column, 6)
        middle.setPadding(dp(16), dp(24), dp(16), dp(10))
        middle.addView(row(4, 0, 14).apply {
            addView(text(if (isPrivate && !Browser.profile.isGuest) "Private" else space, 26f, style.ink, 650).apply { letterSpacing = -0.03f; isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (prefs.homeShortcuts) addView(text(if (editing) "Done" else "Edit", 13f, style.soft, 500).apply {
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(14), 0, dp(4), 0)
                touchable(this) { editing = !editing; show(tab) }
            })
        })
        if (prefs.homeShortcuts) middle.addView(Bento(ui, dp(8), 4).apply {
            for ((i, one) in Shortcuts.of(space).take(11).withIndex()) addView(favourite(one, i), ViewGroup.LayoutParams(1, dp(56)))
            addView(FrameLayout(ui).apply {
                background = pressable(rounded(0, dp(15f)).apply { setStroke(dp(1), style.strong, dp(3f), dp(3f)) }, style.ink, dp(15f))
                addView(glyph(R.drawable.home_add, 18, style.soft))
                touchable(this, "Add a shortcut") { add() }
            }, ViewGroup.LayoutParams(1, dp(56)))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(16) })
        if (prefs.homeRecent) {
            // What is open comes first; without anything open, what was read last.
            val open = Browser.tabs.visible(isPrivate).filter { it.url.isNotEmpty() }
            val visits = if (open.isEmpty() && !isPrivate) Shortcuts.recent() else emptyList()
            if (open.isNotEmpty() || visits.isNotEmpty()) middle.addView(row(4, 0, 6).apply {
                addView(text(if (open.isEmpty()) "Recent" else "Open tabs", 12f, style.soft, 500))
                addView(View(ui).apply { setBackgroundColor(style.strong) }, LinearLayout.LayoutParams(0, dp(1), 1f).apply { marginStart = dp(10); marginEnd = dp(if (open.size > 4) 10 else 0) })
                if (open.size > 4) addView(text("All ${open.size}", 12f, style.soft, 500).apply { setPadding(0, dp(8), 0, dp(8)); touchable(this, "All ${open.size} tabs") { ui.openTabs() } })
            })
            for (one in open.takeLast(4).asReversed()) middle.addView(line(one.name, SiteIcon(ui, Look.of(tab)).apply { show(one.url, one.icon ?: Icons.saved(one.host)) }, "Close " + one.name, { Browser.tabs.close(one) }) { Browser.tabs.select(one) })
            for (visit in visits) middle.addView(line(titleOf(visit), badge(visit), "Dismiss", { Shortcuts.dismiss(visit); show(tab) }) { open(visit.url) })
        }
        return LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(6))
            addView(searchField("Search or go…", 15f, icon = 17, ink = style.soft).apply {
                background = rounded(style.dock, dp(18f), dp(1), style.border)
                setPadding(dp(16), 0, dp(4), 0)
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(54)))
            addView(row(0, 4, 0).apply {
                addView(plainTabs(), dp(48), dp(48))
                addView(row(0, 0, 0).apply {
                    gravity = Gravity.CENTER
                    if (!isPrivate) for (name in Shortcuts.SPACES) addView(FrameLayout(ui).apply {
                        val on = name == space
                        addView(View(ui).apply { background = rounded(style.ink.alpha(if (on) 1f else 0.34f), dp(4f)) }, LayoutParams(dp(if (on) 22 else 8), dp(8), Gravity.CENTER))
                        isSelected = on
                        touchable(this, name) { go(name) }
                    }, dp(if (name == space) 46 else 40), dp(48))
                }, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(plain(dots(), "Menu") { ui.openMenu() }, dp(48), dp(48))
            })
        }
    }

    private fun plainTabs() = FrameLayout(ui).apply {
        val inside = tabCount()
        addView(inside, MATCH_PARENT, MATCH_PARENT)
        val name = inside.contentDescription
        inside.contentDescription = null
        tabsButton(this, name)
    }

    private fun favourite(one: Shortcut, place: Int) = FrameLayout(ui).apply {
        background = pressable(rounded(style.surface, dp(15f), dp(1), style.border), style.ink, dp(15f))
        addView(mark(one), LayoutParams(dp(22), dp(22), Gravity.CENTER))
        tooltipText = one.name
        touchable(this, if (editing) "Remove " + one.name else one.name) { if (editing) remove(one, place) else open(one.url) }
        setOnLongClickListener { tileMenu(one); true }
        if (editing) addView(FrameLayout(ui).apply {
            background = rounded(style.ink, dp(9f))
            addView(glyph(R.drawable.ic_close, 10, style.back))
        }, LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END).apply { topMargin = dp(5); marginEnd = dp(5) })
    }

    private fun line(name: String, icon: View, ending: String, end: () -> Unit, action: () -> Unit) = row(0, 0, 0).apply {
        background = pressable(rounded(style.surface, dp(14f)), style.ink, dp(14f))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).apply { bottomMargin = dp(6) }
        addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(12); marginEnd = dp(11) })
        addView(text(name, 14f, style.ink, 500), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(FrameLayout(ui).apply { addView(glyph(R.drawable.ic_close, 14, style.soft)); touchable(this, ending, end) }, dp(44), dp(46))
        touchable(this, name, action)
    }

    /** Opens another space, and its colours. */
    private fun go(name: String) {
        if (name == space) return
        prefs.homeSpace = name
        editing = false
        fades = true
        ui.refreshAll()
        fades = false
    }

    private fun turn(by: Int) { Shortcuts.SPACES.getOrNull(Shortcuts.SPACES.indexOf(space) + by)?.let(::go) }

    /** Whether the light behind should change slowly, because another space was opened. */
    var fades = false
        private set

    // Pieces

    private fun text(words: CharSequence, size: Float, colour: Int, weight: Int = 400) = ui.homeText(words, size, colour, weight)
    private fun mono(words: CharSequence, size: Float, colour: Int, weight: Int = 400) = ui.homeText(words, size, colour, weight, Fonts.mono(ui))

    private fun row(side: Int, above: Int, below: Int) = LinearLayout(ui).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(side), dp(above), dp(side), dp(below))
    }

    private fun rule() = View(ui).apply { setBackgroundColor(style.border); layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)) }

    private fun glyph(icon: Int, size: Int, colour: Int = style.ink) = ui.iconView(icon, colour).apply { layoutParams = LayoutParams(dp(size), dp(size), Gravity.CENTER) }

    /** The drawing for a shortcut: its own, or the website's icon, or a globe. */
    private fun glyph(one: Shortcut): View {
        val icon = when (one.icon) {
            "map" -> R.drawable.home_map
            "book" -> R.drawable.home_book
            "mail" -> R.drawable.home_mail
            "code" -> R.drawable.home_code
            "bolt" -> R.drawable.home_bolt
            "globe" -> R.drawable.home_globe
            "video" -> R.drawable.home_video
            "music" -> R.drawable.home_music
            "news" -> R.drawable.home_news
            else -> 0
        }
        val own = if (icon == 0) Icons.saved(hostOf(one.url)) else null
        if (own == null) return glyph(if (icon == 0) R.drawable.home_globe else icon, 16)
        return ImageView(ui).apply { setImageBitmap(own); layoutParams = LayoutParams(dp(18), dp(18), Gravity.CENTER) }
    }

    private fun clock(size: Float, pattern: String, pattern12: String = pattern, font: Typeface = Fonts.mono(ui)) = TextClock(ui).apply {
        homeStyle(size, style.faint, 400, font)
        format24Hour = pattern
        format12Hour = pattern12
    }

    private fun shield(words: String) = row(11, 5, 5).apply {
        background = rounded(style.accentSoft, dp(99f), dp(1), style.border)
        minimumHeight = dp(25)
        addView(View(ui).apply { background = rounded(style.accent, dp(3f)) }, dp(6), dp(6))
        addView(mono(words, 10f, style.ink).apply { setPadding(dp(6), 0, 0, 0) })
        val count = Shield.blocked
        touchable(this, if (count == 1) "1 tracker blocked today" else "$count trackers blocked today") { ui.openSettings("Privacy") }
    }

    /** Says that nothing here is kept, and explains it when tapped. */
    private fun sessionPill(column: LinearLayout, above: Int) {
        val guest = Browser.profile.isGuest
        if (!guest && !isPrivate) return
        column.addView(text(if (guest) "Guest session active" else "Private session active", 10.5f, if (style.isDark) 0xFFDDD6FE.toInt() else 0xFF5B21B6.toInt(), 500).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = rounded(0x29A78BFA, dp(99f), dp(1), 0x4DA78BFA)
            if (style.field != null) { typeface = Fonts.app(ui, 600); textSize = 13f; letterSpacing = 0f }
            touchable(this) {
                ui.sheet(if (guest) "Guest" else "Private tab", Look.of(tab)) {
                    note(if (guest) "Nothing you do here is kept, and your own bookmarks and passwords are out of sight. Leaving guest mode clears everything."
                    else "The pages you open here aren't added to your history, and cookies are forgotten when you close your private tabs. Your internet provider and the websites can still see your visit.")
                }
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(above) })
    }

    private fun recent() = if (prefs.homeRecent) Shortcuts.recent() else emptyList()
    private fun titleOf(visit: Visit) = if (isPrivate) "Masked session" else visit.title.ifBlank { siteOf(visit.url) }

    private fun time(visit: Visit): String = when {
        DateUtils.isToday(visit.last) -> DateFormat.getTimeFormat(ui).format(visit.last)
        DateUtils.isToday(visit.last + DateUtils.DAY_IN_MILLIS) -> "yesterday"
        else -> DateFormat.format("d MMM", visit.last).toString()
    }

    private fun badge(visit: Visit): View = if (isPrivate) FrameLayout(ui).apply {
        background = rounded(style.hover, dp(8f))
        addView(glyph(R.drawable.ic_mask, 14, style.soft))
    } else SiteIcon(ui, Look.of(tab)).apply { show(visit.url) }

    /** What was open in ordinary tabs stays masked in a private one. */
    private fun opens(view: View, visit: Visit) = touchable(view, if (isPrivate) "Masked session" else "Continue " + titleOf(visit)) {
        if (isPrivate) return@touchable ui.say("Hidden here. Open an ordinary tab to see it")
        val there = Browser.tabs.visible(false).firstOrNull { it.url == visit.url }
        if (there != null) Browser.tabs.select(there) else open(visit.url)
    }.also { if (!isPrivate) view.setOnLongClickListener { ui.pageMenu(visit.url, visit.title); true } }

    private fun card(visit: Visit) = FrameLayout(ui).apply {
        background = pressable(rounded(style.surface, dp(20f), dp(1), style.border), style.ink, dp(20f))
        addView(row(0, 0, 0).apply {
            setPadding(dp(15), dp(14), dp(15), dp(14))
            addView(badge(visit), dp(26), dp(26))
            addView(LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(18), 0)
                addView(text(titleOf(visit), 13.5f, style.ink, 600))
                addView(mono(if (isPrivate) "hidden in private" else "${siteOf(visit.url)} · ${time(visit)}", 10.5f, style.faint).apply { setPadding(0, dp(4), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, MATCH_PARENT, WRAP_CONTENT)
        opens(this, visit)
        addView(FrameLayout(ui).apply {
            addView(FrameLayout(ui).apply {
                background = rounded(style.ink.alpha(0.06f), dp(11f))
                addView(glyph(R.drawable.ic_close, 11, style.faint))
            }, LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { topMargin = dp(10); marginEnd = dp(10) })
            touchable(this, "Dismiss") { Shortcuts.dismiss(visit); show(tab); ui.say("Card dismissed") }
        }, LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END))
    }

    /** Comes to rest with a whole card at the edge. */
    private fun snap(row: HorizontalScrollView, step: Int) {
        val settle = Runnable { row.smoothScrollTo((row.scrollX + step / 2) / step * step, 0) }
        row.setOnScrollChangeListener { _, _, _, _, _ -> row.removeCallbacks(settle); row.postDelayed(settle, 90) }
        @SuppressLint("ClickableViewAccessibility") // only watches, and leaves the touch to the row
        row.setOnTouchListener { _, event ->
            row.removeCallbacks(settle)
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) row.postDelayed(settle, 90)
            false
        }
    }

    private fun spaces() = LinearLayout(ui).apply {
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = rounded(style.surface, dp(99f), dp(1), style.border)
        for ((i, name) in Shortcuts.SPACES.withIndex()) addView(LinearLayout(ui).apply {
            val on = name == space
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(4), dp(11), dp(4))
            if (on) {
                background = rounded(style.elevated, dp(99f))
                addView(View(ui).apply { background = rounded(style.accent, dp(2f)) }, LinearLayout.LayoutParams(dp(4), dp(4)).apply { marginEnd = dp(5) })
            }
            addView(text(name, 11f, if (on) style.ink else style.soft, 500))
            touchable(this, name) { prefs.homeSpace = name; editing = false; show(tab) }
            isSelected = on
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) marginStart = dp(2) })
    }

    private fun tile(one: Shortcut, place: Int, wide: Boolean) = FrameLayout(ui).apply {
        background = pressable(rounded(style.surface, dp(18f), dp(1), style.border), style.ink, dp(18f))
        minimumHeight = dp(76)
        val box = FrameLayout(ui).apply { background = rounded(style.hover, dp(10f)); addView(glyph(one)) }
        addView(LinearLayout(ui).apply {
            setPadding(dp(13), dp(13), dp(13), dp(13))
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (wide) gravity = Gravity.CENTER_VERTICAL
            addView(box, dp(30), dp(30))
            if (wide) addView(LinearLayout(ui).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
                addView(text(one.name, 12f, style.ink, 500))
                addView(mono(siteOf(one.url), 9.5f, style.faint).apply { setPadding(0, dp(3), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            else addView(text(one.name, 12f, style.ink, 500).apply { setPadding(0, dp(8), 0, 0) })
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (wide) Gravity.CENTER_VERTICAL else Gravity.TOP))
        touchable(this, one.name) { if (!editing) open(one.url) }
        setOnLongClickListener { tileMenu(one); true }
        if (editing) addView(FrameLayout(ui).apply {
            addView(FrameLayout(ui).apply {
                background = rounded(style.elevated, dp(9f), dp(1), style.strong)
                addView(glyph(R.drawable.ic_close, 10))
            }, LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END).apply { topMargin = dp(6); marginEnd = dp(6) })
            touchable(this, "Remove " + one.name) { remove(one, place) }
        }, LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.END))
    }

    private fun plus() = FrameLayout(ui).apply {
        background = pressable(rounded(0, dp(18f)).apply { setStroke(dp(1), style.border, dp(3f), dp(3f)) }, style.ink, dp(18f))
        minimumHeight = dp(76)
        addView(glyph(R.drawable.home_add, 18, style.faint))
        touchable(this, "Add a shortcut") { add() }
    }

    private fun pin(name: String, icon: View, action: () -> Unit) = LinearLayout(ui).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = pressable(rounded(style.surface, dp(18f), dp(1), style.border), style.ink, dp(18f))
        addView(icon, LinearLayout.LayoutParams(dp(16), dp(16)))
        addView(text(name, 9.5f, style.soft).apply { gravity = Gravity.CENTER; setPadding(dp(6), dp(5), dp(6), 0) })
        touchable(this, name, action)
    }

    // The foot

    private fun open() = Browser.tabs.visible(isPrivate).size

    private fun tabCount() = FrameLayout(ui).apply {
        val open = open()
        addView(FrameLayout(ui).apply {
            background = rounded(0, dp(6f), dp(1.5f).toInt(), style.ink)
            addView(mono(if (open > 99) "∞" else "$open", if (open > 9) 9f else 10.5f, style.ink, 700).apply { letterSpacing = 0f }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }, LayoutParams(dp(20), dp(20), Gravity.CENTER))
        contentDescription = if (open == 1) "1 tab" else "$open tabs"
    }

    private fun dots() = FrameLayout(ui).apply { addView(glyph(R.drawable.home_dots, 18)); contentDescription = "Menu" }

    /** The round tabs or menu button, by what is [inside]. */
    private fun circle(size: Int, inside: View, back: Int = style.dock, line: Int = style.strong) = FrameLayout(ui).apply {
        background = pressable(rounded(back, dp(size / 2f), dp(1), line), style.ink, dp(size / 2f))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        addView(inside, MATCH_PARENT, MATCH_PARENT)
        val name = inside.contentDescription
        inside.contentDescription = null
        if (name == "Menu") touchable(this, name) { ui.openMenu() } else tabsButton(this, name)
    }

    private fun tabsButton(view: View, name: CharSequence) {
        touchable(view, name) { ui.openTabs() }
        view.setOnLongClickListener { Browser.tabs.open(null, isPrivate); true }
    }

    private fun plain(inside: View, name: String, action: () -> Unit) = FrameLayout(ui).apply {
        addView(inside, MATCH_PARENT, MATCH_PARENT)
        inside.contentDescription = null
        touchable(this, name, action)
    }

    private fun bracketed() = mono("[${open()}]", 12f, style.ink, 600).apply {
        gravity = Gravity.CENTER
        minWidth = dp(40)
        minHeight = dp(40)
        tabsButton(this, if (open() == 1) "1 tab" else "${open()} tabs")
    }

    /** The search, with the microphone at its end. Swipe it sideways for the next tab, or up for all of them. */
    private fun searchField(
        hint: String, size: Float, font: Typeface = Fonts.sans(ui), icon: Int = 0, ink: Int = style.faint, centred: Boolean = false,
        mic: Mic = Mic(ui, 15, style.soft, style.accent, style.back, style.faint), room: Int = 44, lens: Int = 17, tint: Int = style.soft,
    ) = SwipeArea(ui).apply {
        this@Home.hint = hint
        val label = ui.homeText(hint, size, ink, if (ink == style.ink) 500 else 400, font).apply { gravity = Gravity.CENTER_VERTICAL; if (style.field != null || font === Fonts.app(ui)) letterSpacing = 0f }
        words = label
        hintColour = ink
        this@Home.mic = mic
        val wave = Wave(ui, style.accent, style.faint, if (icon > 0 && !centred) 8 else 13)
        this@Home.wave = wave
        val beside = LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply { marginStart = dp(8); marginEnd = dp(8) }
        dictation = Dictation(ui, isPrivate, this@Home).apply { attach(mic) }
        clipChildren = false
        addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            val sign = if (icon > 0) ui.iconView(R.drawable.ic_search, style.accent) else null
            val place = LinearLayout.LayoutParams(dp(icon), dp(icon)).apply { marginEnd = dp(8) }
            val scan = FrameLayout(ui).apply { addView(glyph(R.drawable.home_lens, lens, tint)); touchable(this, "Scan a QR code") { ui.openScanner() } }
            if (centred) addView(scan, LinearLayout.LayoutParams(dp(room), MATCH_PARENT)) // across from the microphone
            if (centred) addView(LinearLayout(ui).apply {
                gravity = Gravity.CENTER
                addView(sign, place)
                addView(label, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT, 0f))
                addView(wave, beside)
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)) else {
                if (sign != null) addView(sign, place)
                addView(label, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(wave, beside)
            }
            addView(mic, LinearLayout.LayoutParams(dp(room), MATCH_PARENT))
            if (!centred) addView(scan, LinearLayout.LayoutParams(dp(room), MATCH_PARENT))
        }, MATCH_PARENT, MATCH_PARENT)
        touchable(this, hint) { ui.editAddress() }
        setOnLongClickListener { ui.addressMenu(); true }
    }

    private var hintColour = 0

    // Talking

    override fun onListening(words: String?, cancelling: Boolean) {
        val label = this.words ?: return
        mic?.level = if (words == null) null else mic?.level ?: 0f
        mic?.cancelling = cancelling
        wave?.level = mic?.level
        wave?.cancelling = cancelling
        wave?.short = cancelling || !words.isNullOrEmpty()
        label.text = when {
            words == null -> hint
            cancelling -> "Let go to cancel"
            words.isEmpty() -> "Listening…"
            else -> words
        }
        // The newest words stay in sight.
        label.ellipsize = if (words.isNullOrEmpty()) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START
        label.setTextColor(if (words == null) hintColour else style.field?.ink ?: style.ink)
        if (words == null && stale) post { if (stale) show(tab) }
    }

    override fun onLoudness(level: Float) { if (mic?.level != null) { mic?.level = level; wave?.level = level } }
    override fun onSaid(words: String) { Browser.tabs.current?.load(addressFor(words, searchEngine(prefs))) }

    // Shortcuts

    private fun open(url: String) { Browser.tabs.current?.load(url) }

    private fun remove(one: Shortcut, place: Int = Shortcuts.of(space).indexOfFirst { it.url == one.url }) {
        val from = space
        Shortcuts.remove(from, one)
        show(tab)
        ui.say("Shortcut removed", "Undo") { Shortcuts.restore(from, one, place); show(tab) }
    }

    private fun tileMenu(one: Shortcut) {
        ui.sheet(one.name, Look.of(tab)) { close ->
            row("Open in a new tab", icon = R.drawable.ic_plus) { close(); Browser.tabs.open(one.url, isPrivate) }
            if (!isPrivate) row("Open in a private tab", icon = R.drawable.ic_mask) { close(); Browser.tabs.open(one.url, true) }
            row("Remove from $space", icon = R.drawable.ic_trash) { close(); remove(one) }
            row("Add a shortcut", icon = R.drawable.home_add) { close(); add() }
            if (prefs.homeStyle != "obsidian") for (other in Shortcuts.SPACES - space) row("Show $other", icon = R.drawable.ic_layers) { close(); go(other) }
        }
    }

    private fun add() {
        val to = space
        ui.sheet("Add to $to", Look.of(tab)) { close ->
            var name = ""
            var url = ""
            input("Site name (e.g. Linear)", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) { name = it.trim() }.startTyping()
            input("URL (e.g. linear.app)", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { url = it.trim() }
            button("Add shortcut") {
                val address = if (url.isEmpty()) "" else addressFor(url, SEARCH_ENGINES.first())
                // Anything that isn't an address would have become a search.
                if (address.isEmpty() || !isWeb(address) || " " in url || "." !in url && ":" !in url) return@button ui.say("That address isn't complete")
                Shortcuts.add(to, Shortcut(name.ifEmpty { nameOf(siteOf(address)) }, address))
                close()
                show(tab)
            }
        }
    }

    // Touch

    private fun touchable(view: View, name: CharSequence? = null, action: () -> Unit) {
        view.isFocusable = true
        if (name != null) view.contentDescription = name
        view.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), scaled(view, 0.95f))
            addState(intArrayOf(), scaled(view, 1f))
        }
        view.setOnClickListener { action() }
    }

    private fun scaled(view: View, to: Float) = ObjectAnimator.ofPropertyValuesHolder(view, PropertyValuesHolder.ofFloat(SCALE_X, to), PropertyValuesHolder.ofFloat(SCALE_Y, to)).apply {
        duration = 180
        interpolator = SPRING
    }
}

/** Tells when a finger goes sideways across what is inside: 1 for the next, -1 for the one before. */
@SuppressLint("ViewConstructor")
private class SideSwipe(ui: MainActivity, private val turn: (Int) -> Unit) : FrameLayout(ui) {
    private var x = 0f
    private var y = 0f

    override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) { x = event.x; y = event.y }
        val dx = event.x - x
        return event.actionMasked == android.view.MotionEvent.ACTION_MOVE && kotlin.math.abs(dx) > dp(24) && kotlin.math.abs(dx) > 2 * kotlin.math.abs(event.y - y)
    }

    @SuppressLint("ClickableViewAccessibility") // the dots at the foot do the same
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        val dx = event.x - x
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP && kotlin.math.abs(dx) > dp(48)) turn(if (dx < 0) 1 else -1)
        return true
    }
}

/** Tiles in columns. A child's width is how many columns it takes; every tile in a line is as tall as the tallest. */
@SuppressLint("ViewConstructor")
private class Bento(ui: MainActivity, private val gap: Int, private val columns: Int = 3) : ViewGroup(ui) {
    private class Place(val column: Int, val line: Int, val span: Int)

    private fun places(): List<Place> {
        var column = 0
        var line = 0
        return (0 until childCount).map { i ->
            val span = getChildAt(i).layoutParams.width.coerceIn(1, columns)
            if (column + span > columns) { column = 0; line++ }
            Place(column, line, span).also { column += span }
        }
    }

    private var heights = IntArray(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val all = MeasureSpec.getSize(widthMeasureSpec)
        val one = (all - paddingLeft - paddingRight - (columns - 1) * gap) / columns
        val places = places()
        heights = IntArray((places.lastOrNull()?.line ?: -1) + 1)
        fun width(place: Place) = MeasureSpec.makeMeasureSpec(one * place.span + gap * (place.span - 1), MeasureSpec.EXACTLY)
        for ((i, place) in places.withIndex()) {
            val child = getChildAt(i)
            child.measure(width(place), getChildMeasureSpec(MeasureSpec.UNSPECIFIED, 0, child.layoutParams.height))
            heights[place.line] = maxOf(heights[place.line], child.measuredHeight)
        }
        for ((i, place) in places.withIndex()) getChildAt(i).measure(width(place), MeasureSpec.makeMeasureSpec(heights[place.line], MeasureSpec.EXACTLY))
        setMeasuredDimension(all, heights.sum() + gap * maxOf(0, heights.size - 1) + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val one = (width - paddingLeft - paddingRight - (columns - 1) * gap) / columns
        for ((i, place) in places().withIndex()) {
            val child = getChildAt(i)
            val offset = place.column * (one + gap)
            val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - paddingRight - offset - child.measuredWidth else paddingLeft + offset
            val y = paddingTop + heights.take(place.line).sum() + gap * place.line
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }
}

/** A rounded field with a soft ring around it. */
private class Ring(private val fill: Int, private val line: Int, private val ring: Int, private val wide: Float, private val thin: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        fun band(inset: Float, colour: Int, stroke: Float) {
            paint.color = colour
            paint.style = if (stroke > 0) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = stroke
            val half = inset + stroke / 2
            val radius = bounds.height() / 2f - half
            canvas.drawRoundRect(bounds.left + half, bounds.top + half, bounds.right - half, bounds.bottom - half, radius, radius, paint)
        }
        band(0f, ring, wide)
        band(wide, fill, 0f)
        band(wide - thin, line, thin)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
