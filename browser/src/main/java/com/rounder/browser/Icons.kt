package com.rounder.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/** Websites' own small icons, kept by host so shortcuts and lists have them without a connection. */
object Icons {
    /** For small reading and writing jobs that mustn't hold up the screen. */
    val work = Executors.newFixedThreadPool(2)
    private val recent = LruCache<String, Bitmap>(200)
    private val folder get() = File(Browser.app.filesDir, "icons").apply { mkdirs() }

    fun saved(host: String): Bitmap? {
        if (host.isEmpty()) return null
        return recent[host] ?: runCatching { Safe.read(File(folder, Safe.nameFor(host)))?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()?.also { recent.put(host, it) }
    }

    fun fetch(tab: Tab, url: String) {
        val host = tab.host
        if (!isWeb(url) || host.isEmpty() || tab.icon != null) return
        val flags = if (tab.isPrivate) GeckoWebExecutor.FETCH_FLAGS_PRIVATE or GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS else GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS
        GeckoWebExecutor(Engine.start(Browser.app)).fetch(WebRequest.Builder(url).build(), flags).whenDone { response ->
            val body = response?.body ?: return@whenDone
            if (response.statusCode != 200) return@whenDone body.close()
            work.execute {
                val image = runCatching { body.use { decode(it.readUpTo(500_000)) } }.getOrNull() ?: return@execute
                if (!tab.isPrivate) runCatching { Safe.write(File(folder, Safe.nameFor(host)), java.io.ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()) }
                Browser.main.post {
                    if (!tab.isPrivate) recent.put(host, image)
                    if (tab.host == host) {
                        tab.icon = image
                        Browser.ui?.onTabUpdated(tab)
                    }
                }
            }
        }
    }

    fun clear() {
        recent.evictAll()
        folder.deleteRecursively()
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth <= 0 || size.outHeight <= 0) return null
        val shrink = BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 144).coerceAtLeast(1) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, shrink)
    }
}

/** Reads at most [limit] bytes, and gives nothing back if there were more. */
fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > limit) return ByteArray(0)
    }
}
