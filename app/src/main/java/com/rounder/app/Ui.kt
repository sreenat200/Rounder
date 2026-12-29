package com.rounder.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.PathInterpolator

const val BG = 0xFF070709.toInt()

/** The design's one easing curve: cubic-bezier(0.22, 1, 0.36, 1). */
val SPRING = PathInterpolator(0.22f, 1f, 0.36f, 1f)

fun View.dp(value: Float): Float = value * resources.displayMetrics.density
fun View.dp(value: Int): Int = Math.round(dp(value.toFloat()))
fun Context.dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

fun white(alpha: Float): Int = Color.argb(Math.round(alpha * 255), 255, 255, 255)

fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
}
