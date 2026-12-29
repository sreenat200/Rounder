package com.rounder.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.File
import java.io.InputStream
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

/** Icons for the websites people add: the site's own once it has been opened, its first letter until then. */
object SiteIcon {
    private const val SIZE = 192
    private const val MOST_BYTES = 2_000_000
    private val loaded = HashMap<String, Bitmap>()

    fun of(context: Context, app: StreamApp): Drawable {
        val icon = loaded[app.name] ?: BitmapFactory.decodeFile(file(context, app).path)?.also { loaded[app.name] = it }
        if (icon == null) return Letter(app)
        return RoundedBitmapDrawableFactory.create(context.resources, icon).apply { cornerRadius = icon.width * 0.22f }
    }

    fun forget(context: Context, app: StreamApp) {
        loaded -= app.name
        file(context, app).delete()
    }

    /** Fetches the site's icon if there is none yet. [done] is only called when one was found. */
    fun find(context: Context, runtime: GeckoRuntime, app: StreamApp, address: String, manifest: JSONObject?, done: () -> Unit) {
        val file = file(context, app)
        if (file.exists()) return
        val start = Uri.parse(address).buildUpon().query(null).fragment(null)
        val places = listOfNotNull(
            manifest?.let(::largestIcon),
            start.path("/apple-touch-icon.png").build().toString(),
            start.path("/favicon.ico").build().toString(),
        )
        val main = Handler(Looper.getMainLooper())
        val web = GeckoWebExecutor(runtime)
        fun tryNext(at: Int) {
            val place = places.getOrNull(at) ?: return
            web.fetch(WebRequest(place), GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS).accept({ answer ->
                thread {
                    val icon = answer?.body?.use { if (answer.statusCode == 200) read(it) else null }
                    if (icon != null) {
                        file.parentFile?.mkdirs()
                        file.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                    main.post { if (icon != null) done() else tryNext(at + 1) }
                }
            }, { tryNext(at + 1) })
        }
        tryNext(0)
    }

    /** The biggest one that isn't cut to a shape or needlessly huge. */
    fun largestIcon(manifest: JSONObject): String? {
        val icons = manifest.optJSONArray("icons") ?: return null
        return (0 until icons.length()).mapNotNull(icons::optJSONObject)
            .filter { it.optString("src").startsWith("http") && "svg" !in it.optString("type") && it.optString("purpose") != "maskable" }
            .map { it.getString("src") to (Regex("""\d+""").find(it.optString("sizes"))?.value?.toIntOrNull() ?: 0) }
            .filter { it.second <= 512 }
            .maxByOrNull { it.second }?.first
    }

    /** Null for anything that isn't a picture of a sensible size. */
    private fun read(from: InputStream): Bitmap? = try {
        val bytes = from.readUpTo(MOST_BYTES)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val side = max(options.outWidth, options.outHeight)
        if (min(options.outWidth, options.outHeight) < 32 || side > 4096) null
        else {
            options.inJustDecodeBounds = false
            options.inSampleSize = Integer.highestOneBit(max(1, side / SIZE))
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    } catch (_: java.io.IOException) {
        null
    }

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val all = java.io.ByteArrayOutputStream()
        val part = ByteArray(16_384)
        while (all.size() < limit) {
            val count = read(part)
            if (count < 0) break
            all.write(part, 0, count)
        }
        return all.toByteArray()
    }

    private fun file(context: Context, app: StreamApp) = File(context.filesDir, "icons/${app.name}.png")

    private class Letter(app: StreamApp) : Drawable() {
        private val letter = app.label.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "•"
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = app.accent }
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        override fun draw(canvas: Canvas) {
            val side = min(bounds.width(), bounds.height()).toFloat()
            canvas.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), side * 0.22f, side * 0.22f, fill)
            ink.textSize = side * 0.56f
            canvas.drawText(letter, bounds.exactCenterX(), bounds.exactCenterY() - (ink.ascent() + ink.descent()) / 2, ink)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit

        @Deprecated("Android no longer uses it")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
