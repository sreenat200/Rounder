package com.rounder.browser

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** The start page. Everything sits low, next to the address and the thumb. */
@SuppressLint("ViewConstructor")
class Home(private val ui: MainActivity) : FrameLayout(ui) {

    fun show(tab: Tab?) {
        removeAllViews()
        val look = Look.of(tab)
        setBackgroundColor(look.back)
        val content = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(ui).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(FrameLayout(ui).apply {
                addView(content, LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(600)), WRAP_CONTENT, (if (Browser.prefs.barOnTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL))
            })
        }
        addView(scroll, MATCH_PARENT, MATCH_PARENT)
        when {
            Browser.profile.isGuest -> explain(content, look, R.drawable.ic_user, "Guest", "Nothing you do here is kept, and your own bookmarks and passwords are out of sight. Leaving guest mode clears everything.")
            tab?.isPrivate == true -> explain(content, look, R.drawable.ic_mask, "Private tab", "The pages you open here aren't added to your history, and cookies are forgotten when you close your private tabs. Your internet provider and the websites can still see your visit.")
            else -> ordinary(content, look)
        }
        content.setPadding(0, dp(24), 0, dp(20))
    }

    private fun explain(content: LinearLayout, look: Look, icon: Int, title: String, about: String) {
        content.setPadding(0, 0, 0, 0)
        content.addView(LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), 0, dp(28), 0)
            addView(ui.iconView(icon, look.ink), dp(36), dp(36))
            addView(ui.label(title, 30f, look.ink, bold = true).apply { setPadding(0, dp(18), 0, dp(8)); isAccessibilityHeading = true })
            addView(ui.label(about, 16f, look.soft).apply { setLineSpacing(0f, 1.2f) })
        })
    }

    private fun ordinary(content: LinearLayout, look: Look) {
        val store = Browser.store
        val bookmarks = store.bookmarks().sortedByDescending { it.changed }.take(8)
        val recent = store.history(limit = 30).distinctBy { hostOf(it.url) }.filter { visit -> bookmarks.none { it.url == visit.url } }.take(4)
        content.addView(ImageView(ui).apply {
            setImageResource(R.drawable.ic_mark)
            imageTintList = android.content.res.ColorStateList.valueOf(look.ink)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(116), dp(116)).apply { marginStart = dp(-10); topMargin = dp(8); bottomMargin = dp(if (recent.isEmpty()) 0 else 12) })

        val body = Body(ui, look)
        if (recent.isNotEmpty()) {
            body.section("Recent")
            for (visit in recent) body.row(visit.title.ifBlank { siteOf(visit.url) }, siteOf(visit.url), site = visit.url, onHold = { ui.pageMenu(visit.url, visit.title) }) { Browser.tabs.current?.load(visit.url) }
        }
        if (bookmarks.isNotEmpty()) {
            body.section("Bookmarks")
            for (line in bookmarks.chunked(4)) {
                val row = LinearLayout(ui).apply { setPadding(dp(12), 0, dp(12), 0) }
                for (i in 0 until 4) row.addView(line.getOrNull(i)?.let { shortcut(it, look) } ?: android.widget.Space(ui), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                body.addView(row)
            }
        }
        if (recent.isEmpty() && bookmarks.isEmpty()) {
            body.row("Make this your browser", "Links from other apps will open here", R.drawable.ic_star) { ui.askToBeDefault() }
            body.row("Bring your bookmarks", "From a file saved by another browser", R.drawable.ic_upload) { ui.importBookmarks() }
            body.row("Choose how it looks", "Light or dark, and where the address goes", R.drawable.ic_sliders) { ui.openSettings("Appearance") }
        }
        content.addView(body)
    }

    private fun shortcut(bookmark: Bookmark, look: Look) = LinearLayout(ui).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
        background = pressable(null, look.ink, dp(18f))
        isFocusable = true
        addView(SiteIcon(ui, look).apply { show(bookmark.url) }, dp(54), dp(54))
        addView(ui.label(bookmark.title, 12.5f, look.ink, lines = 1).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        setOnClickListener { Browser.tabs.current?.load(bookmark.url) }
        setOnLongClickListener { ui.pageMenu(bookmark.url, bookmark.title); true }
    }
}
