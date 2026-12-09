package com.umbra.launcher

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextClock
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Home clock: a black disc with a thin glowing rim, like an eclipse (Umbra is the shadow's name).
 * The brightest point on the rim is where the sun is: bottom at midnight, left at 6 am, top at noon,
 * right at 6 pm. The rim takes the current mode's color.
 * It only redraws when the minute changes or the mode changes, so it costs nothing while you look at it.
 */
class EclipseClock(ctx: Context) : FrameLayout(ctx) {
    val time: TextClock = TextClock(ctx).apply {
        format12Hour = "h:mm"; format24Hour = "H:mm"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
        typeface = Ui.LIGHT
        letterSpacing = -0.02f
        setTextColor(Ui.TEXT)
        includeFontPadding = false
        gravity = Gravity.CENTER
    }

    private val glow = ctx.dpf(38)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bead = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(1.5f) }
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val turn = Matrix()
    private var color = Ui.TEXT
    private var strength = 1f
    private var fade: ValueAnimator? = null
    private var sunX = 0f
    private var sunY = 0f

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(time, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        // TextClock changes its text once a minute: move the sun then.
        time.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { rebuild(); invalidate() }
        })
    }

    /** Mode color for the rim. Sleep and Survival pass dim = true for a fainter glow. */
    fun setMode(c: Int, dim: Boolean, animate: Boolean) {
        strength = if (dim) 0.45f else 1f
        time.setTextColor(if (dim) 0xFF8A8A90.toInt() else Ui.TEXT)
        fade?.cancel()
        if (!animate || c == color) { color = c; rebuild(); invalidate(); return }
        fade = ValueAnimator.ofObject(ArgbEvaluator(), color, c).apply {
            duration = 450
            addUpdateListener { color = it.animatedValue as Int; rebuild(); invalidate() }
            start()
        }
    }

    /** Smaller clock when a mode shows its own panel (Study timer, Travel tiles) under it. */
    fun setCompact(compact: Boolean) {
        val side = context.dp(if (compact) 216 else 292)
        val lp = layoutParams ?: return
        if (lp.width == side) return
        lp.width = side; lp.height = side; layoutParams = lp
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 40f else 56f)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = rebuild()

    private fun a(alpha: Int) = withAlpha(color, (alpha * strength).toInt().coerceIn(0, 255))

    private fun rebuild() {
        if (width == 0) return
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f - glow
        val now = Calendar.getInstance()
        val dayPart = (now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) / 1440f
        val deg = 90f + dayPart * 360f            // canvas: 90° is straight down (midnight)
        val rad = Math.toRadians(deg.toDouble())
        sunX = cx + r * cos(rad).toFloat()
        sunY = cy + r * sin(rad).toFloat()

        halo.shader = RadialGradient(cx, cy, r + glow,
            intArrayOf(a(0x1C), a(0x1C), a(0)), floatArrayOf(0f, r / (r + glow), 1f), Shader.TileMode.CLAMP)
        bead.shader = RadialGradient(sunX, sunY, glow,
            intArrayOf(a(0x70), a(0x22), a(0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        rim.shader = SweepGradient(cx, cy,
            intArrayOf(a(0xF0), a(0x30), a(0x14), a(0x14), a(0x30), a(0xF0)),
            floatArrayOf(0f, 0.12f, 0.3f, 0.7f, 0.88f, 1f)).also { s ->
            turn.setRotate(deg, cx, cy); s.setLocalMatrix(turn)
        }
        spark.color = withAlpha(Color.WHITE, (0xFF * strength).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (halo.shader == null) rebuild()
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f - glow
        canvas.drawCircle(cx, cy, r + glow, halo)
        canvas.drawCircle(sunX, sunY, glow, bead)
        canvas.drawCircle(cx, cy, r, disc)          // the shadow covers the inner half of the glow
        canvas.drawCircle(cx, cy, r, rim)
        canvas.drawCircle(sunX, sunY, context.dpf(2), spark)
    }
}
