package com.rounder.browser

import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.widget.TextView

/** The start page's colours, one set for each of its styles. */
class HomeStyle(
    val back: Int, val surface: Int, val elevated: Int, val hover: Int, val border: Int, val strong: Int,
    val ink: Int, val soft: Int, val faint: Int, val dock: Int, val accent: Int, private val glow: Glow, val isDark: Boolean = true,
    private val colours: IntArray? = null, private val across: Boolean = false,
    private val stops: FloatArray? = null, val field: Field? = null,
) {
    /** The search on a page without a panel, at home and while typing. */
    class Field(val back: Int, val ink: Int, val soft: Int, val radius: Float, val height: Int, val lifted: Boolean, val weight: Int = 400)

    /** A soft light behind everything. Sizes and places are parts of the screen. */
    class Glow(val colour: Int, val width: Float, val height: Float, val y: Float, val end: Float)

    val accentSoft = accent.alpha(if (accent == VIOLET) 0.16f else 0.14f)

    fun backdrop(): Drawable = object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private val fill = Paint(Paint.DITHER_FLAG).apply { color = back }
        private var shown = 255

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            if (bounds.isEmpty) return
            if (colours != null) fill.shader = LinearGradient(if (stops != null) bounds.exactCenterX() else bounds.left.toFloat(), bounds.top.toFloat(), if (stops != null) bounds.exactCenterX() - bounds.width() * 0.08f else bounds.right.toFloat(), (if (across) bounds.top else bounds.bottom).toFloat(), colours, stops, Shader.TileMode.CLAMP)
            paint.shader = RadialGradient(0f, 0f, 1f, intArrayOf(glow.colour, glow.colour and 0xFFFFFF), floatArrayOf(0f, glow.end), Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(glow.width * bounds.width(), glow.height * bounds.height())
                    postTranslate(bounds.exactCenterX(), bounds.top + glow.y * bounds.height())
                })
            }
        }

        override fun draw(canvas: Canvas) {
            fill.alpha = shown
            paint.alpha = shown
            canvas.drawRect(bounds, fill)
            canvas.drawRect(bounds, paint)
        }

        override fun setAlpha(alpha: Int) { shown = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    companion object {
        private const val VIOLET = 0xFFA78BFA.toInt()
        val STYLES = listOf("clock" to "Clock", "quiet" to "Quiet", "index" to "Index", "workspace" to "Workspace", "sky" to "Skylight", "search" to "Search Sheet", "obsidian" to "Obsidian Dock", "swiss" to "Swiss Paper", "arc" to "Thumb Arc", "zen" to "Pure Zen", "spaces" to "Colour Spaces")
        val ACCENTS = listOf("#E5E7EB" to "Monochrome Ice", "#6EE7B7" to "Mint Sage", "#60A5FA" to "Soft Cobalt", "#FBBF24" to "Warm Amber", "#F472B6" to "Rose Quartz")

        private fun white(part: Float) = (-1).alpha(part)

        /** The sky at the end of the day, or at its start in the light theme. */
        private fun sky(isPrivate: Boolean, light: Boolean): HomeStyle {
            val colours = when {
                isPrivate -> longArrayOf(0xFF0C0A1C, 0xFF1F1540, 0xFF3A2068, 0xFF5C3390)
                light -> longArrayOf(0xFFCBDDFB, 0xFFDFDCF8, 0xFFF6DCE8, 0xFFFFDCC2)
                else -> longArrayOf(0xFF171A45, 0xFF43307A, 0xFFA34A83, 0xFFE0805F)
            }.map { it.toInt() }.toIntArray()
            val ink = if (light) 0xFF2A2140.toInt() else -1
            return HomeStyle(
                colours[0], if (light) white(0.6f) else white(0.18f), white(0.3f), white(0.2f), ink.alpha(0f), ink.alpha(0.2f), ink, ink.alpha(if (light) 0.74f else 0.86f), ink.alpha(0.7f), -1,
                if (isPrivate) 0xFF6D42B8.toInt() else 0xFFA34A83.toInt(), Glow(0, 1f, 1f, 0f, 1f), !light, colours, stops = floatArrayOf(0f, 0.36f, 0.7f, 1f),
                field = Field(-1, SKY_INK, SKY_SOFT, 32f, 64, lifted = true, weight = 500),
            )
        }

        /** One flat colour, and the rest from the same few. */
        private fun plain(name: String, look: Look): HomeStyle {
            val accent = if (look === Look.PRIVATE) VIOLET else if (name == "index") (if (look.isDark) 0xFF8DB9F2 else 0xFF1E5AA8).toInt() else look.ink
            val (radius, height) = when (name) { "clock" -> 31f to 62; "quiet" -> 20f to 62; "index" -> 12f to 60; else -> 18f to 58 }
            return HomeStyle(
                look.back, if (look.isDark) look.card else look.raised, look.raised, look.raised, look.line, look.line, look.ink, look.soft, look.soft, look.card, accent, Glow(0, 1f, 1f, 0f, 1f), look.isDark,
                field = Field(look.card, look.ink, look.soft, radius, height, lifted = name == "quiet" && !look.isDark),
            )
        }

        /** One light from side to side, behind the search panel. */
        private fun search(isPrivate: Boolean, light: Boolean): HomeStyle {
            val colours = when {
                isPrivate -> if (light) longArrayOf(0xFFD9CBF5, 0xFFE6DCF9, 0xFFEBDDF3) else longArrayOf(0xFF1A1036, 0xFF2B1A4F, 0xFF3D2460)
                light -> longArrayOf(0xFFDCD9F2, 0xFFEBDDE9, 0xFFF6DEDC)
                else -> longArrayOf(0xFF1C182F, 0xFF2C1E2D, 0xFF3B242C)
            }.map { it.toInt() }.toIntArray()
            val ink = if (light) 0xFF1B1526.toInt() else -1
            return HomeStyle(colours[1], ink.alpha(0.06f), ink.alpha(0.1f), ink.alpha(0.1f), ink.alpha(0.1f), ink.alpha(0.16f), ink, ink.alpha(0.72f), ink.alpha(0.6f), ink.alpha(0.1f), ink, Glow(0, 1f, 1f, 0f, 1f), !light, colours, across = true)
        }

        /** Every space has colours of its own, so it is known at a glance which one is open. */
        private fun spaces(name: String, light: Boolean): HomeStyle {
            fun colours(vararg all: Long) = IntArray(all.size) { (0xFF000000 or all[it]).toInt() }
            val colours = when (name) {
                "Private" -> if (light) colours(0xE9E0FA, 0xCDBBF0, 0xB9A3E6) else colours(0x1B1033, 0x3C2470, 0x5A3A96)
                "Work" -> if (light) colours(0xDDF1F0, 0xBBDDF3, 0xB4C6F2) else colours(0x0C3B4A, 0x155A7D, 0x3A4FA3)
                Shortcuts.SAVED -> if (light) colours(0xF6EDC4, 0xD3E8C2, 0xB2DCCB) else colours(0x5A4A12, 0x2F5F3A, 0x0F4F4F)
                else -> if (light) colours(0xFCE0CF, 0xF7C2CC, 0xD8C0F0) else colours(0xA5482F, 0x8E2F5C, 0x43246F)
            }
            val ink = if (light) 0xFF1E1826.toInt() else -1
            return HomeStyle(
                colours[1], white(if (light) 0.42f else 0.13f), white(if (light) 0.85f else 0.24f), white(if (light) 0.5f else 0.16f), ink.alpha(if (light) 0.08f else 0.1f), ink.alpha(0.16f),
                ink, ink.alpha(0.8f), ink.alpha(0.68f), white(if (light) 0.62f else 0.17f), ink, Glow(white(if (light) 0.5f else 0.12f), 0.9f, 0.45f, 0.05f, 1f), !light, colours,
            )
        }

        fun of(prefs: Prefs, isPrivate: Boolean): HomeStyle {
            val accent = runCatching { android.graphics.Color.parseColor(prefs.accent) }.getOrDefault(0xFFE5E7EB.toInt())
            val paper = !Look.now.isDark
            if (prefs.homeStyle in Look.PLAIN) return plain(prefs.homeStyle, if (isPrivate) Look.PRIVATE else Look.now)
            if (prefs.homeStyle == "sky") return sky(isPrivate, paper && !isPrivate)
            if (prefs.homeStyle == "search") return search(isPrivate, paper && !isPrivate)
            if (prefs.homeStyle == "spaces") return spaces(if (isPrivate) "Private" else prefs.homeSpace, paper)
            return when {
                isPrivate && paper -> HomeStyle(0xFFEFEBF5.toInt(), 0xFFE5DFEE.toInt(), 0xFFFAF8FC.toInt(), 0xFFDAD2E8.toInt(), 0x295B21B6, 0x475B21B6, 0xFF1B1526.toInt(), 0xA81B1526.toInt(), 0x701B1526, 0xFFEFEBF5.toInt(), VIOLET, Glow(VIOLET.alpha(0.2f), 0.75f, 0.44f, 0f, 0.75f), false)
                isPrivate -> HomeStyle(0xFF0E0B14.toInt(), VIOLET.alpha(0.06f), 0xFF171222.toInt(), white(0.085f), VIOLET.alpha(0.14f), VIOLET.alpha(0.24f), 0xFFF5F3FF.toInt(), 0xFFF5F3FF.toInt().alpha(0.64f), 0xFFF5F3FF.toInt().alpha(0.38f), 0xC2161922.toInt(), VIOLET, Glow(VIOLET.alpha(0.2f), 0.75f, 0.44f, 0f, 0.75f))
                paper -> HomeStyle(0xFFF5F3EE.toInt(), 0xFFEDEAE2.toInt(), -1, 0xFFE5E1D8.toInt(), 0x1F141413, 0x3D141413, 0xFF141413.toInt(), 0xA3141413.toInt(), 0x70141413, 0xFFF5F3EE.toInt(), if (accent == 0xFFE5E7EB.toInt()) 0xFF141413.toInt() else accent, Glow(0x0A141413, 0.8f, 0.45f, -0.05f, 0.7f), false)
                prefs.homeStyle == "arc" -> 0xFFF0F5F6.toInt().let { HomeStyle(0xFF0A1114.toInt(), white(0.045f), 0xFF121D22.toInt(), white(0.09f), white(0.08f), white(0.15f), it, it.alpha(0.6f), it.alpha(0.36f), 0xCC0E171B.toInt(), accent, Glow(accent.alpha(0.14f), 0.75f, 0.48f, 0.62f, 0.72f)) }
                prefs.homeStyle == "zen" -> 0xFFFAFAFA.toInt().let { HomeStyle(0xFF000000.toInt(), white(0.03f), 0xFF0D0D0F.toInt(), white(0.07f), white(0.08f), white(0.16f), it, it.alpha(0.56f), it.alpha(0.34f), 0xE0000000.toInt(), accent, Glow(accent.alpha(0.07f), 0.5f, 0.35f, 0.42f, 0.7f)) }
                else -> 0xFFF5F7FA.toInt().let { HomeStyle(0xFF0C0E12.toInt(), white(0.04f), 0xFF161922.toInt(), white(0.085f), white(0.08f), white(0.14f), it, it.alpha(0.62f), it.alpha(0.38f), 0xC2161922.toInt(), accent, Glow(accent.alpha(0.14f), 0.75f, 0.42f, -0.04f, 0.75f)) }
            }
        }
    }
}

fun Int.alpha(part: Float) = this and 0xFFFFFF or (Math.round(part * 255) shl 24)

/** The app's own typeface, and those that some start pages bring. */
object Fonts {
    private val loaded = HashMap<Int, Typeface>()
    private fun get(context: Context, id: Int): Typeface = loaded.getOrPut(id) {
        try { context.resources.getFont(id) } catch (_: Resources.NotFoundException) { Typeface.DEFAULT }
    }

    /** The typeface of the whole app: the one that goes with the start page. */
    fun app(context: Context, weight: Int = 400): Typeface {
        val id = when (Browser.prefs.homeStyle) {
            "clock" -> R.font.app_clock
            "quiet" -> R.font.app_quiet
            "index" -> R.font.app_index
            "workspace" -> R.font.app_workspace
            else -> R.font.app
        }
        return weights.getOrPut(id to weight) { of(get(context, id), weight) }
    }

    private fun of(family: Typeface, weight: Int) =
        if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(family, weight, false) else Typeface.create(family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)

    private val weights = HashMap<Pair<Int, Int>, Typeface>()

    fun sans(context: Context) = get(context, R.font.inter)
    fun mono(context: Context) = get(context, R.font.jetbrains_mono)
    fun serif(context: Context) = get(context, R.font.instrument_serif)
}

/** Text on the start page: [weight] as on the web, one line. */
fun Context.homeText(text: CharSequence, size: Float, colour: Int, weight: Int = 400, font: Typeface = Fonts.sans(this)) = TextView(this).apply {
    this.text = text
    homeStyle(size, colour, weight, font)
}

fun TextView.homeStyle(size: Float, colour: Int, weight: Int, font: Typeface) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    setTextColor(colour)
    typeface = font
    if (weight != 400) fontVariationSettings = "'wght' $weight"
    letterSpacing = -0.02f
    includeFontPadding = false
    maxLines = 1
    ellipsize = android.text.TextUtils.TruncateAt.END
}
