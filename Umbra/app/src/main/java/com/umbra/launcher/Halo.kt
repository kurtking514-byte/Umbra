package com.umbra.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

/**
 * The halo behind Poster Home: soft rings of the mode's colours, like light through fog.
 * Painted gradients only (no blur), drawn once; it drifts in for a moment, then sits still and costs nothing.
 * Strong (default) fills the screen; Soft is a faint glow behind the time; Off is plain black (Settings → Look).
 */
class HaloView(ctx: Context) : View(ctx) {
    private class Tone(val core: Int, val mid: Int, val outer: Int)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var tone: Tone? = null
    private var soft: Pair<Int, Int>? = null // color, alpha 0..255

    /** Paints [m] in the chosen style. Survival is always dark, to save battery. */
    fun set(m: Mode, style: String) {
        tone = null; soft = null
        when {
            m == Mode.SURVIVAL || style == "off" -> {}
            style == "soft" -> soft = m.color to when (m) { Mode.DAILY -> 0x1C; Mode.SLEEP -> 0x26; else -> 0x48 }
            else -> tone = toneOf(m)
        }
        invalidate()
    }

    private fun toneOf(m: Mode): Tone = when (m) {
        Mode.DAILY -> Tone(0xC8644C, 0xB9C46C, 0x5E2A20)
        Mode.GAME_PERF, Mode.GAME_CASUAL -> Tone(0xF4D6BC, 0xD9925C, 0x5A2414)
        Mode.WATCH -> Tone(0xF6D3D9, 0xD888A0, 0x4A1638)
        Mode.STUDY -> Tone(0xDDE7FA, 0x8EA5DC, 0x16224E)
        Mode.TRAVEL -> Tone(0xDEF4EB, 0x84C8AE, 0x0F3F38)
        Mode.SLEEP -> Tone(0xE3DBF7, 0x9C8CD6, 0x21164A)
        Mode.SURVIVAL -> Tone(0, 0, 0)
    }

    private fun c(rgb: Int, a: Float) = ((a * 255).toInt().coerceIn(0, 255) shl 24) or rgb

    /** One soft ellipse: [rx], [ry] and the centre are parts of the box; [colors] fade out at [stops]. */
    private fun Canvas.blob(l: Float, t: Float, w: Float, h: Float, cx: Float, cy: Float, rx: Float, ry: Float, colors: IntArray, stops: FloatArray) {
        paint.shader = RadialGradient(0f, 0f, 100f, colors, stops, Shader.TileMode.CLAMP)
        save()
        translate(l + w * cx, t + h * cy)
        scale(w * rx / 100f, h * ry / 100f)
        drawCircle(0f, 0f, 100f, paint)
        restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        tone?.let { k ->
            // The box reaches a little past the screen sides, so the edges fade instead of stopping.
            val l = -w * 0.18f; val t = -h * 0.03f; val bw = w * 1.36f; val bh = h * 1.06f
            canvas.blob(l, t, bw, bh, 0.5f, 0.50f, 0.85f, 0.62f, intArrayOf(c(k.outer, 0.48f), c(k.outer, 0.24f), c(k.outer, 0f)), floatArrayOf(0f, 0.55f, 1f))
            canvas.blob(l, t, bw, bh, 0.5f, 0.44f, 0.52f, 0.36f, intArrayOf(c(k.mid, 0.34f), c(k.mid, 0.16f), c(k.mid, 0f)), floatArrayOf(0f, 0.5f, 1f))
            canvas.blob(l, t, bw, bh, 0.5f, 0.42f, 0.30f, 0.17f, intArrayOf(c(k.core, 0.36f), c(k.core, 0f)), floatArrayOf(0f, 1f))
        }
        soft?.let { (col, a) ->
            // The old glow: a round light behind the time, near the bottom.
            val d = resources.displayMetrics.density
            val bw = w * 1.6f; val bh = 640 * d
            val rgb = col and 0xFFFFFF
            canvas.blob((w - bw) / 2f, h - bh + 56 * d, bw, bh, 0.5f, 0.5f, 320 * d / bw, 320 * d / bh, intArrayOf((a shl 24) or rgb, ((a / 3) shl 24) or rgb, rgb), floatArrayOf(0f, 0.45f, 1f))
        }
    }
}
