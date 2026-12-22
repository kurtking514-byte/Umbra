package com.umbra.launcher

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextClock

/**
 * The Home clock ("Bold and thin"): heavy hours above light minutes, on the left,
 * a short line in the mode's color, then the day and date. Plain text that changes once a minute.
 */
class SplitClock(ctx: Context) : LinearLayout(ctx) {
    private val heavy = Typeface.create(Typeface.DEFAULT, 600, false)
    private val light = Typeface.create(Typeface.DEFAULT, 200, false)

    private val hours = TextClock(ctx).apply {
        format12Hour = "hh"; format24Hour = "HH"
        typeface = heavy; letterSpacing = -0.04f
        setTextColor(Ui.TEXT); includeFontPadding = false
    }
    private val minutes = TextClock(ctx).apply {
        format12Hour = "mm"; format24Hour = "mm"
        typeface = light; letterSpacing = -0.04f
        setTextColor(Ui.DIM); includeFontPadding = false
    }
    private val line = View(ctx)
    private val day = TextClock(ctx).apply {
        format12Hour = "EEEE"; format24Hour = "EEEE"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); typeface = Ui.MEDIUM; setTextColor(Ui.TEXT)
    }
    private val date = TextClock(ctx).apply {
        format12Hour = "d MMMM"; format24Hour = "d MMMM"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = Ui.REGULAR; setTextColor(Ui.DIM)
    }
    private var color = Ui.TEXT
    private var base = 132f
    private var scale = 1f
    private var fade: ValueAnimator? = null

    init {
        orientation = VERTICAL
        addView(hours, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(minutes, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(line, LayoutParams(ctx.dp(28), ctx.dp(2)).apply { topMargin = ctx.dp(18) })
        line.background = ctx.pill(Ui.TEXT)
        addView(day, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(16) })
        addView(date, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        setCompact(false)
    }

    /** Mode color for the short line. Sleep and Survival pass dim = true: grey hours. */
    fun setMode(c: Int, dim: Boolean, animate: Boolean) {
        hours.setTextColor(if (dim) 0xFF8A8A90.toInt() else Ui.TEXT)
        fade?.cancel()
        if (!animate || c == color) { paint(c); return }
        fade = ValueAnimator.ofObject(ArgbEvaluator(), color, c).apply {
            duration = 450
            addUpdateListener { paint(it.animatedValue as Int) }
            start()
        }
    }

    private fun paint(c: Int) { color = c; line.background = context.pill(c) }

    /** Smaller numbers when a mode shows its own panel (Study timer, Travel tiles) under the clock. */
    fun setCompact(compact: Boolean) { base = if (compact) 92f else 132f; resize() }

    /** Small screens: Home asks for a smaller clock when not everything fits. */
    fun setScale(s: Float) { if (s != scale) { scale = s; resize() } }

    fun showDate(on: Boolean) { val v = if (on) VISIBLE else GONE; line.visibility = v; day.visibility = v; date.visibility = v }

    private fun resize() {
        val size = base * scale
        hours.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        minutes.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        // Pull the minutes up under the hours, like stacked type.
        (minutes.layoutParams as LayoutParams).topMargin = -(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics) * 0.24f).toInt()
        minutes.requestLayout()
    }
}
