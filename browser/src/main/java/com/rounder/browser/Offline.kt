package com.rounder.browser

import java.io.File

/** Pages saved whole, to open without a connection. */
object Offline {
    val folder get() = File(Browser.folder, "offline").apply { mkdirs() }

    fun save(tab: Tab, done: (Boolean) -> Unit) {
        val url = tab.url
        val title = tab.title
        val store = Browser.store
        val file = File(folder, newId() + ".html")
        tab.tools.ask("save") { page ->
            if (page !is String) return@ask done(false)
            Icons.work.execute {
                val saved = runCatching { file.writeText(page) }.isSuccess
                Browser.main.post {
                    if (saved) store.addOffline(url, title, file.name) else file.delete()
                    done(saved)
                }
            }
        }
    }

    fun open(page: OfflinePage) {
        Browser.tabs.open("file://" + File(folder, page.file).path)
    }

    fun remove(page: OfflinePage) {
        File(folder, page.file).delete()
        Browser.store.removeOffline(page.id)
    }
}
