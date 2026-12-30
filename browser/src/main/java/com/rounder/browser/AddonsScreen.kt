package com.rounder.browser

import org.mozilla.geckoview.WebExtension

fun MainActivity.openAddons() {
    Engine.start(this)
    val busy = mutableSetOf<String>()
    val screen = screen("Extensions") {
        for (addon in Addons.installed) {
            val meta = addon.metaData
            row(meta.name ?: addon.id, if (meta.enabled) meta.description else "Off", R.drawable.ic_puzzle) { addonMenu(addon) }
        }
        if (Addons.installed.isEmpty()) note("Extensions add things to the browser. These work well on phones, and there are more on Mozilla's site.")
        val offers = Addons.OFFERS.filter { offer -> Addons.installed.none { it.metaData.name.orEmpty().startsWith(offer.name) } }
        if (offers.isNotEmpty()) section("Good to have")
        for (offer in offers) row(offer.name, if (offer.slug in busy) "Adding" else offer.about, R.drawable.ic_puzzle, end = pillButton("Add", look, false) {
            if (!busy.add(offer.slug)) return@pillButton
            refreshAll()
            Addons.install(offer.slug) { problem ->
                busy -= offer.slug
                if (problem != null) say(problem)
                refreshAll()
            }
        })
        section("More")
        row("Browse all extensions", "addons.mozilla.org", R.drawable.ic_external) { closeAllScreens(); Browser.tabs.open("https://addons.mozilla.org/android/") }
        if (Addons.installed.isNotEmpty()) row("Update extensions", icon = R.drawable.ic_update) {
            say("Looking for updates")
            Addons.updateAll { say(when (it) { 0 -> "All extensions are up to date"; 1 -> "Updated 1 extension"; else -> "Updated $it extensions" }); refreshAll() }
        }
        note("Extensions come from Mozilla, which checks them. Some can read the pages you open, so add only what you trust.")
    }
    Addons.refresh { if (screen.isAttachedToWindow) screen.refresh() }
}

private fun MainActivity.addonMenu(addon: WebExtension) {
    val meta = addon.metaData
    sheet(meta.name) { close ->
        val action = Addons.actions[addon.id]
        if (action != null && meta.enabled) row("Open", action.badgeText?.ifEmpty { null }, R.drawable.ic_external) { closeAllScreens(); action.click() }
        meta.optionsPageUrl?.let { row("Its settings", icon = R.drawable.ic_settings) { closeAllScreens(); Browser.tabs.open(it) } }
        toggle("On", null, meta.enabled) { Addons.switch(addon, it) { close() } }
        toggle("Allow in private tabs", null, meta.allowedInPrivateBrowsing) { Addons.allowInPrivate(addon, it) {} }
        note(Addons.explain(meta.requiredPermissions, meta.requiredOrigins))
        note("Version ${meta.version}" + if (meta.creatorName.isNullOrEmpty()) "" else " by ${meta.creatorName}")
        row("Remove", icon = R.drawable.ic_trash, danger = true) { ask("Remove ${meta.name}?", null, "Remove") { Addons.remove(addon) { close() } } }
    }
}
