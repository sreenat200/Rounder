package com.rounder.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/**
 * What shows in front of a site while it isn't ready: the service's logo over a shimmering
 * outline of an app screen on first launch, or a message if the site can't be reached.
 */
@SuppressLint("ViewConstructor")
class LaunchCover(context: Context, private val onRetry: () -> Unit) : FrameLayout(context) {

    private val block = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E1E27.toInt() }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint()
    private val shineMatrix = Matrix()
    private var sweep = 0f
    private var accent = 0
    private var skeleton = false

    private val emblem = ImageView(context)
    private val message = TextView(context).apply {
        setTextColor(white(0.92f))
        textSize = 16f
        gravity = Gravity.CENTER
    }
    private val retry = Button(context).apply {
        text = context.getString(R.string.try_again)
        isAllCaps = false
        setTextColor(BG)
        typeface = Typeface.DEFAULT_BOLD
        stateListAnimator = null
        background = rounded(-1, dp(12f))
        setPadding(dp(24), 0, dp(24), 0)
        setOnClickListener { onRetry() }
    }
    private val problem = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(message, LinearLayout.LayoutParams(dp(280), LayoutParams.WRAP_CONTENT))
        addView(retry, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)).apply { topMargin = dp(20) })
    }

    private val sweeper = ValueAnimator.ofFloat(-1f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { sweep = it.animatedValue as Float; invalidate() }
    }
    private val pulse = ValueAnimator.ofFloat(0.92f, 1.06f).apply {
        duration = 520
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = SPRING
        addUpdateListener { val s = it.animatedValue as Float; emblem.scaleX = s; emblem.scaleY = s }
    }

    init {
        setWillNotDraw(false)
        setBackgroundColor(BG)
        isClickable = true // nothing behind the cover should react to touches
        addView(emblem, LayoutParams(dp(72), dp(72), Gravity.CENTER))
        addView(problem, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { topMargin = dp(112) })
        visibility = GONE
    }

    /** First launch: logo and shimmer until [reveal]. */
    fun launch(app: StreamApp) {
        prepare(app, isSkeleton = true)
        emblem.visibility = VISIBLE
        sweeper.start()
        pulse.start()
    }

    /** Returning to a running service: a plain dark frame that [reveal] fades straight out. */
    fun blink(app: StreamApp) {
        prepare(app, isSkeleton = false)
        emblem.visibility = GONE
    }

    /** The site is taking its time. Says so, and offers another try, while the shimmer goes on. */
    fun slow(app: StreamApp) {
        if (visibility != VISIBLE || !skeleton) return
        message.text = context.getString(R.string.still_opening, app.label)
        problem.visibility = VISIBLE
    }

    fun fail(app: StreamApp) {
        prepare(app, isSkeleton = false)
        emblem.visibility = VISIBLE
        emblem.scaleX = 1f
        emblem.scaleY = 1f
        message.text = context.getString(R.string.cant_reach, app.label)
        problem.visibility = VISIBLE
    }

    fun reveal() {
        if (visibility != VISIBLE) return
        animate().alpha(0f).setDuration(190).setInterpolator(SPRING).withEndAction {
            stop()
            visibility = GONE
        }
    }

    private fun prepare(app: StreamApp, isSkeleton: Boolean) {
        animate().cancel()
        stop()
        alpha = 1f
        visibility = VISIBLE
        problem.visibility = GONE
        emblem.setImageDrawable(app.icon(context))
        accent = app.accent
        skeleton = isSkeleton
        updateGlow()
        invalidate()
    }

    private fun stop() {
        sweeper.cancel()
        pulse.cancel()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shine.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(0, white(0.05f), 0), null, Shader.TileMode.CLAMP)
        updateGlow()
    }

    private fun updateGlow() {
        if (width == 0) return
        val near = (accent and 0xFFFFFF) or (0x4D shl 24)
        glow.shader = RadialGradient(
            width / 2f, height / 2f, max(width, height) * 0.6f,
            intArrayOf(near, 0xA6070709.toInt(), 0xB8070709.toInt()), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (skeleton) {
            drawBlocks(canvas, block)
            shineMatrix.setTranslate(sweep * width, 0f)
            shine.shader?.setLocalMatrix(shineMatrix)
            drawBlocks(canvas, shine)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
    }

    private fun drawBlocks(canvas: Canvas, paint: Paint) {
        val pad = dp(20f)
        val gap = dp(16f)
        val r = dp(16f)
        val heroBottom = pad + height * 0.44f
        canvas.drawRoundRect(pad, pad, width - pad, heroBottom, r, r, paint)
        val columns = max(2, ((width - 2 * pad + gap) / (dp(170f) + gap)).toInt())
        val card = (width - 2 * pad - gap * (columns - 1)) / columns
        var top = heroBottom + dp(28f)
        while (top < height) {
            for (i in 0 until columns) {
                val left = pad + i * (card + gap)
                canvas.drawRoundRect(left, top, left + card, top + card * 1.5f, r, r, paint)
            }
            top += card * 1.5f + gap
        }
    }
}
