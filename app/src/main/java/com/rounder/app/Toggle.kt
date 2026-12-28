package com.rounder.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.CompoundButton
import android.widget.Switch

/** An on/off switch in Rounder's own black and white. */
class Toggle(context: Context) : CompoundButton(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 0 is off, 1 is on, and in between while it slides. */
    private var place = 0f
    private var slide: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        buttonDrawable = null
        background = null
    }

    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        val target = if (checked) 1f else 0f
        slide?.cancel()
        if (!changed || !isLaidOut) {
            place = target
            invalidate()
            return
        }
        slide = ValueAnimator.ofFloat(place, target).apply {
            duration = 180
            interpolator = SPRING
            addUpdateListener {
                place = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dp(46), dp(28))

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = white(0.16f + 0.84f * place)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        paint.color = if (place > 0.5f) BG else white(0.8f)
        canvas.drawCircle(radius + (width - 2 * radius) * place, radius, radius - dp(if (place > 0.5f) 4f else 6f), paint)
    }

    override fun getAccessibilityClassName(): CharSequence = Switch::class.java.name
}
