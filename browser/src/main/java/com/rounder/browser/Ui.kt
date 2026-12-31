package com.rounder.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.animation.ValueAnimator

/** The one easing curve, shared with Rounder. */
val SPRING = PathInterpolator(0.22f, 1f, 0.36f, 1f)

fun Context.dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)
fun Context.dp(value: Float): Float = value * resources.displayMetrics.density
fun View.dp(value: Int) = context.dp(value)
fun View.dp(value: Float) = context.dp(value)

fun rounded(colour: Int, radius: Float, stroke: Int = 0, strokeColour: Int = 0) = GradientDrawable().apply {
    setColor(colour)
    cornerRadius = radius
    if (stroke > 0) setStroke(stroke, strokeColour)
}

/** [back] with a ripple that stays inside the same rounded shape. */
fun pressable(back: Drawable?, ink: Int, radius: Float) = RippleDrawable(ColorStateList.valueOf(ink and 0xFFFFFF or 0x24000000), back, rounded(-1, radius))

fun Context.label(text: CharSequence, size: Float, colour: Int, bold: Boolean = false, lines: Int = 0) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    setTextColor(colour)
    typeface = Fonts.app(context, if (bold) 600 else 400)
    if (lines > 0) {
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }
}

fun Context.iconView(icon: Int, colour: Int) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(colour)
}

/** [most], or less if [text] would not fit in [room] otherwise. */
fun Context.fitting(text: String, most: Float, font: android.graphics.Typeface, room: Int): Float {
    val wide = Paint().apply { typeface = font; textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, most, resources.displayMetrics) }.measureText(text)
    return if (wide <= room) most else maxOf(most * room / wide, most * 0.72f)
}

/** A round button with nothing but an icon. [name] is read aloud and shown when held. */
fun Context.iconButton(icon: Int, name: String, colour: Int, onClick: () -> Unit) = ImageButton(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(colour)
    contentDescription = name
    tooltipText = name
    background = pressable(null, colour, dp(24f))
    setPadding(dp(12), dp(12), dp(12), dp(12))
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    setOnClickListener { onClick() }
}

fun Context.pillButton(text: String, look: Look, strong: Boolean, onClick: () -> Unit) = label(text, 15f, if (strong) look.back else look.ink, bold = true, lines = 1).apply {
    gravity = Gravity.CENTER
    minHeight = dp(48)
    setPadding(dp(22), 0, dp(22), 0)
    background = pressable(rounded(if (strong) look.ink else look.raised, dp(28f)), if (strong) look.back else look.ink, dp(28f))
    isFocusable = true
    setOnClickListener { onClick() }
}

fun Context.field(hint: String, text: String, type: Int = InputType.TYPE_CLASS_TEXT, look: Look = Look.now) = EditText(this).apply {
    this.hint = hint
    contentDescription = hint.ifEmpty { null }
    inputType = type
    setText(text)
    typeface = Fonts.app(context, 500)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    setTextColor(look.ink)
    setHintTextColor(look.soft)
    blueCursor()
    // Nothing typed here should end up in a keyboard's own memory.
    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    background = rounded(look.raised, dp(28f))
    minHeight = dp(56)
    setPadding(dp(24), dp(14), dp(24), dp(14))
}

/** Takes the focus and brings up the keyboard. Android refuses until the field is on screen, so this asks again. */
fun EditText.startTyping(tries: Int = 12) {
    post {
        if (!isAttachedToWindow && tries < 12) return@post
        val shown = isLaidOut && (hasFocus() || requestFocus()) && context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
        if (!shown && tries > 0) postDelayed({ startTyping(tries - 1) }, 50)
    }
}

fun EditText.blueCursor() {
    if (android.os.Build.VERSION.SDK_INT >= 29) textCursorDrawable = rounded(0xFF3B6CFF.toInt(), dp(1f)).apply { setSize(dp(2), dp(22)) }
}

/** Room around the fields in a dialog. */
fun Context.framed(vararg views: View) = ScrollView(this).apply {
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(12), dp(24), 0)
        for (view in views) addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
    })
}

/** A website's icon, or its first letter on a quiet tile. In a list it is [round], and stands without a tile. */
class SiteIcon(context: Context, private val look: Look, private val round: Boolean = false) : View(context) {
    private var onWhite = false
    private var letter = ""
    private var image: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, view.width * if (round) 0.5f else 0.28f)
        }
    }

    fun show(url: String, icon: Bitmap? = Icons.saved(hostOf(url))) {
        image = icon
        onWhite = round && look.isDark && icon != null && isDim(icon)
        letter = nameOf(siteOf(url)).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·"
        invalidate()
    }

    /** A black drawing with nothing behind it would be lost on a dark page. */
    private fun isDim(icon: Bitmap): Boolean {
        val small = runCatching { Bitmap.createScaledBitmap(icon, 12, 12, true).copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return false
        val dots = IntArray(144).also { small.getPixels(it, 0, 12, 0, 0, 12, 12) }.filter { it ushr 24 > 100 }
        return dots.isNotEmpty() && dots.map(android.graphics.Color::luminance).average() < 0.06
    }

    override fun onDraw(canvas: Canvas) {
        val size = width.toFloat()
        val image = image
        if (round && image != null) {
            paint.color = -1
            if (onWhite) canvas.drawCircle(size / 2, size / 2, size / 2, paint)
            val inset = if (onWhite) size * 0.17f else 0f
            return canvas.drawBitmap(image, null, android.graphics.RectF(inset, inset, size - inset, size - inset), paint)
        }
        paint.color = look.raised
        val corner = size * if (round) 0.5f else 0.28f
        canvas.drawRoundRect(0f, 0f, size, height.toFloat(), corner, corner, paint)
        if (image != null) {
            // Small pictures get a border of tile rather than being blown up.
            val inset = if (image.width < width * 0.6f) size * 0.24f else 0f
            paint.color = -1
            canvas.drawBitmap(image, null, android.graphics.RectF(inset, inset, size - inset, size - inset), paint)
            return
        }
        paint.color = look.ink
        paint.typeface = Fonts.app(context, 700)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.44f
        canvas.drawText(letter, size / 2, size / 2 - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** The app's switch: flat, and quicker than Android's. */
class Toggle(context: Context, private val look: Look) : CompoundButton(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var place = 0f
    private var slide: ValueAnimator? = null

    init {
        buttonDrawable = null
        background = null
        isClickable = false
        isFocusable = false
    }

    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        val target = if (checked) 1f else 0f
        slide?.cancel()
        if (!changed || !isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
            place = target
            return invalidate()
        }
        slide = ValueAnimator.ofFloat(place, target).apply {
            duration = 180
            interpolator = SPRING
            addUpdateListener { place = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(46), dp(28))

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = if (place > 0.5f) look.ink else look.raised
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        paint.color = if (place > 0.5f) look.back else look.soft
        canvas.drawCircle(radius + (width - 2 * radius) * place, radius, radius - dp(4f), paint)
    }

    override fun getAccessibilityClassName(): CharSequence = Switch::class.java.name
}
