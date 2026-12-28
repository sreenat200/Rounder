package com.rounder.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/** A short name on a coloured tile, for services without a logo in the app. */
class MarkDrawable(private val mark: String, private val fill: Int) : Drawable() {
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (Color.luminance(fill) > 0.36f) BG else Color.WHITE
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = b.width().toFloat()
        canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), size * 0.28f, size * 0.28f, tile)
        text.textSize = size * 0.5f
        val widest = size * 0.78f
        val width = text.measureText(mark)
        if (width > widest) text.textSize *= widest / width
        canvas.drawText(mark, b.exactCenterX(), b.exactCenterY() - (text.ascent() + text.descent()) / 2, text)
    }

    override fun setAlpha(alpha: Int) {
        tile.alpha = alpha
        text.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        tile.colorFilter = filter
        text.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
