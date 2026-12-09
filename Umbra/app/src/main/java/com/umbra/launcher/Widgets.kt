package com.umbra.launcher

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The round mode button: soft glow in the mode color, a dashed orbit with a dot, an inner ring, the button.
 * Everything is painted once per frame from cached paints; the orbit only turns for about a second when the
 * mode changes or Home appears, so the screen stays still (and the GPU idle) the rest of the time.
 */
class ModeButton(ctx: Context) : View(ctx) {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = ctx.dpf(1); color = 0x26FFFFFF
        pathEffect = DashPathEffect(floatArrayOf(ctx.dpf(3), ctx.dpf(5)), 0f)
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0B0C.toInt() }
    private val ringLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(1); color = 0x10FFFFFF }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val faceLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(1); color = 0x26FFFFFF }
    private var iconDrawable: Drawable? = null
    private var color = Ui.TEXT
    private var angle = -90f
    private var spin: ValueAnimator? = null
    private var fade: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
    }

    fun setMode(m: Mode, animate: Boolean) {
        contentDescription = "Mode: ${m.label}. Tap to change, hold for settings."
        iconDrawable = context.getDrawable(m.icon)?.mutate()
        if (!animate || color == m.color) { applyColor(m.color); if (animate) turn(); return }
        fade?.cancel()
        fade = ValueAnimator.ofObject(ArgbEvaluator(), color, m.color).apply {
            duration = 450
            addUpdateListener { applyColor(it.animatedValue as Int) }
            start()
        }
        turn()
    }

    /** One soft turn of the orbit dot, then stop. */
    fun turn() {
        spin?.cancel()
        val from = angle
        spin = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            interpolator = Ui.EASE
            addUpdateListener { angle = from + 360f * (it.animatedValue as Float); invalidate() }
            start()
        }
    }

    private fun applyColor(c: Int) {
        color = c
        dot.color = c
        iconDrawable?.setTint(c)
        rebuildShaders()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = rebuildShaders()

    private fun rebuildShaders() {
        if (width == 0) return
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f
        glow.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(color, 0x30), withAlpha(color, 0x0C), 0), floatArrayOf(0f, 0.45f, 0.75f), Shader.TileMode.CLAMP)
        dotGlow.shader = null
        dotGlow.color = withAlpha(color, 0x40)
        val fr = r * 0.45f
        face.shader = LinearGradient(cx, cy - fr, cx, cy + fr, 0xFF2C2C30.toInt(), 0xFF121214.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f
        c.drawCircle(cx, cy, r, glow)
        val orbitR = r * 0.88f
        c.drawCircle(cx, cy, orbitR, orbit)
        val a = Math.toRadians(angle.toDouble())
        val dx = cx + orbitR * cos(a).toFloat(); val dy = cy + orbitR * sin(a).toFloat()
        c.drawCircle(dx, dy, context.dpf(7), dotGlow)
        c.drawCircle(dx, dy, context.dpf(3.5f), dot)
        val ringR = r * 0.64f
        c.drawCircle(cx, cy, ringR, ringFill)
        c.drawCircle(cx, cy, ringR, ringLine)
        val faceR = r * 0.45f
        c.drawCircle(cx, cy, faceR, face)
        c.drawCircle(cx, cy, faceR, faceLine)
        val s = context.dp(28) / 2
        iconDrawable?.apply { setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt()); draw(c) }
    }

    override fun onDetachedFromWindow() { spin?.cancel(); fade?.cancel(); super.onDetachedFromWindow() }
}

/** Battery outline with a fill that matches the level. Drawn, not an image. */
class BatteryDrawable(private val ctx: Context) : Drawable() {
    var percent = 100; set(v) { field = v; invalidateSelf() }
    var charging = false; set(v) { field = v; invalidateSelf() }
    var color = Ui.DIM; set(v) { field = v; line.color = v; fill.color = v; invalidateSelf() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(1.3f); color = Ui.DIM }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.DIM }
    private val box = RectF()

    override fun getIntrinsicWidth() = ctx.dp(22)
    override fun getIntrinsicHeight() = ctx.dp(12)

    override fun draw(c: Canvas) {
        val b = bounds
        val sw = line.strokeWidth
        box.set(b.left + sw, b.top + sw, b.right - ctx.dpf(3), b.bottom - sw)
        c.drawRoundRect(box, ctx.dpf(2.5f), ctx.dpf(2.5f), line)
        c.drawRect(b.right - ctx.dpf(2.2f), b.exactCenterY() - ctx.dpf(2), b.right.toFloat(), b.exactCenterY() + ctx.dpf(2), fill)
        val pad = ctx.dpf(2.2f)
        val inner = RectF(box.left + pad, box.top + pad, box.right - pad, box.bottom - pad)
        inner.right = inner.left + inner.width() * (percent.coerceIn(0, 100) / 100f)
        fill.color = if (percent <= 15 && !charging) Ui.RISKY else color
        c.drawRoundRect(inner, ctx.dpf(1), ctx.dpf(1), fill)
        fill.color = color
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Study focus timer ring: track plus a progress arc, time in the middle. */
class TimerRing(ctx: Context, private val accent: Int) : View(ctx) {
    var progress = 0f; set(v) { field = v; invalidate() }
    var label = "25:00"; set(v) { field = v; invalidate() }
    var sub = "Tap to start"; set(v) { field = v; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(4); color = 0xFF17171A.toInt() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(4); strokeCap = Paint.Cap.ROUND; color = accent }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT; textSize = ctx.dpf(40); typeface = Ui.THIN; textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.DIM; textSize = ctx.dpf(13); typeface = Ui.REGULAR; textAlign = Paint.Align.CENTER }
    private val oval = RectF()

    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f - track.strokeWidth
        val cx = width / 2f; val cy = height / 2f
        oval.set(cx - r, cy - r, cx + r, cy + r)
        c.drawCircle(cx, cy, r, track)
        if (progress > 0f) c.drawArc(oval, -90f, 360f * progress, false, arc)
        c.drawText(label, cx, cy + big.textSize * 0.3f, big)
        c.drawText(sub, cx, cy + big.textSize * 0.3f + context.dpf(26), small)
    }
}
