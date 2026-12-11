package com.umbra.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/**
 * How app icons look (Settings → Look): shape Box or Circle, style Default, Dark, Clear or Tinted.
 * Each icon is drawn once into a small bitmap off the main thread, so the style costs nothing while you scroll.
 */
object IconLook {
    fun shape(): String = App.prefs.getString("icon_shape", "box") ?: "box"
    fun style(): String = App.prefs.getString("icon_style", "tinted") ?: "tinted"

    /** Tinted icons take the mode's colour; Daily's white is warmed a little so it isn't flat grey. */
    fun tint(): Int = ModeEngine.current.let { if (it == Mode.DAILY) 0xFFE9DCCB.toInt() else it.color }

    /** Changes whenever drawn icons would look different, so the icon cache knows to start over. */
    fun key(): String = shape() + "/" + style() + if (style() == "tinted") "/" + tint() else ""

    /** [shape] and [style] default to the saved choice; Settings passes others to draw its little previews. */
    fun draw(d: Drawable, size: Int, shape: String = shape(), style: String = style()): Bitmap {
        val s = size.toFloat()
        val content = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(content)
        val ad = d as? AdaptiveIconDrawable
        val tint = tint()

        // 1. the tile behind the sign
        when (style) {
            "dark" -> c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, s, 0xFF26262A.toInt(), 0xFF161618.toInt(), Shader.TileMode.CLAMP) })
            "clear" -> c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, s, s, 0x33FFFFFF, 0x0FFFFFFF, Shader.TileMode.CLAMP) })
            "tinted" -> c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, s, withAlpha(tint, 0x33), withAlpha(tint, 0x14), Shader.TileMode.CLAMP) })
            else -> if (ad != null) layer(c, ad.background, size) else c.drawColor(0xFFFFFFFF.toInt())
        }

        // 2. the sign itself
        val mono = if (Build.VERSION.SDK_INT >= 33) ad?.monochrome else null
        when (style) {
            "default" -> if (ad != null) layer(c, ad.foreground, size) else legacy(c, d, size, null)
            "dark" -> if (ad != null) layer(c, ad.foreground, size) else legacy(c, d, size, null)
            else -> {
                val ink = if (style == "clear") 0xEBFFFFFF.toInt() else tint
                when {
                    mono != null -> { mono.mutate().colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN); layer(c, mono, size) }
                    ad != null -> { ad.foreground.mutate().colorFilter = recolour(ink); layer(c, ad.foreground, size) }
                    else -> legacy(c, d, size, recolour(ink))
                }
            }
        }

        // 3. cut to the shape with smooth edges, plus a hairline for the see-through styles
        val path = Path().apply {
            if (shape == "circle") addCircle(s / 2, s / 2, s / 2, Path.Direction.CW)
            else addRoundRect(0f, 0f, s, s, s * 0.26f, s * 0.26f, Path.Direction.CW)
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        oc.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(content, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) })
        content.recycle()
        val edge = when (style) { "clear" -> 0x38FFFFFF; "tinted" -> withAlpha(tint, 0x38); "dark" -> 0x0FFFFFFF; else -> 0 }
        if (edge != 0) {
            val w = s / 52f
            val inner = Path().apply {
                if (shape == "circle") addCircle(s / 2, s / 2, s / 2 - w / 2, Path.Direction.CW)
                else addRoundRect(w / 2, w / 2, s - w / 2, s - w / 2, s * 0.26f, s * 0.26f, Path.Direction.CW)
            }
            oc.drawPath(inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = w; color = edge })
        }
        return out
    }

    /** Adaptive icon layers are 108 units for 72 shown: draw them a quarter larger on every side. */
    private fun layer(c: Canvas, d: Drawable?, size: Int) {
        d ?: return
        val pad = size / 4
        d.setBounds(-pad, -pad, size + pad, size + pad)
        d.draw(c)
    }

    /** Old-style icons (not adaptive) sit smaller in the middle of the tile. */
    private fun legacy(c: Canvas, d: Drawable, size: Int, filter: ColorMatrixColorFilter?) {
        val inset = (size * 0.14f).toInt()
        val old = d.colorFilter
        d.mutate().colorFilter = filter
        d.setBounds(inset, inset, size - inset, size - inset)
        d.draw(c)
        d.colorFilter = old
    }

    /** No one-colour version from the app: turn its picture into shades of [ink] (light parts full, dark parts at 45%). */
    private fun recolour(ink: Int): ColorMatrixColorFilter {
        val r = (ink shr 16 and 255) / 255f; val g = (ink shr 8 and 255) / 255f; val b = (ink and 255) / 255f
        fun row(k: Float) = floatArrayOf(0.3f * 0.55f * k, 0.59f * 0.55f * k, 0.11f * 0.55f * k, 0f, 0.45f * 255f * k)
        return ColorMatrixColorFilter(ColorMatrix(row(r) + row(g) + row(b) + floatArrayOf(0f, 0f, 0f, (ink ushr 24) / 255f, 0f)))
    }
}
