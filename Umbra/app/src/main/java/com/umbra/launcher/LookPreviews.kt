package com.umbra.launcher

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings → Look: each choice is a small picture with its name under it, so you can see what you're picking.
 * The pictures are simple drawings (a few shapes each), except Icons and Halo, which use the real thing.
 */
fun Context.pictureChoice(labels: List<String>, selected: Int, heightDp: Int, content: (Int) -> View, onPick: (Int) -> Unit): LinearLayout {
    val row = hbox(Gravity.TOP)
    val frames = ArrayList<FrameLayout>(); val names = ArrayList<TextView>()
    fun paint(sel: Int) {
        frames.forEachIndexed { i, f ->
            f.background = GradientDrawable().apply {
                setColor(0xFF070708.toInt()); cornerRadius = dpf(14)
                setStroke(if (i == sel) dp(2) else dp(1), if (i == sel) Ui.TEXT else Ui.LINE)
            }
        }
        names.forEachIndexed { i, t -> t.setTextColor(if (i == sel) Ui.TEXT else Ui.DIM) }
    }
    labels.forEachIndexed { i, label ->
        val f = FrameLayout(this).apply { clipToOutline = true }
        f.addView(content(i), FrameLayout.LayoutParams(MATCH, MATCH))
        val t = text(label, 12f, Ui.DIM, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
        frames += f; names += t
        row.addView(vbox().apply {
            addView(f, lp(MATCH, dp(heightDp)))
            addView(t, lp().margins(t = dp(6)))
            pressable(0.97f) { paint(i); onPick(i) }
        }, lp(0, WRAP, 1f).margins(l = if (i == 0) 0 else dp(4), r = if (i == labels.lastIndex) 0 else dp(4)))
    }
    paint(selected)
    return row
}

/** A view that draws itself with [draw] (canvas, width, height, density). */
fun Context.sketch(draw: (Canvas, Float, Float, Float) -> Unit): View = object : View(this) {
    override fun onDraw(c: Canvas) = draw(c, width.toFloat(), height.toFloat(), resources.displayMetrics.density)
}

object LookPics {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG)
    private val modeColors get() = listOf(Mode.GAME_PERF, Mode.WATCH, Mode.STUDY, Mode.TRAVEL, Mode.SLEEP, Mode.SURVIVAL).map { it.color }

    private fun box(c: Canvas, l: Float, t: Float, w: Float, h: Float, r: Float, color: Int) {
        fill.color = color; c.drawRoundRect(RectF(l, t, l + w, t + h), r, r, fill)
    }

    private fun words(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, face: Typeface) {
        word.textSize = size; word.color = color; word.typeface = face; c.drawText(s, x, y, word)
    }

    /** Poster: big time low on the screen, a line, the mode name. Classic: time on top, the mode circle under it. */
    fun home(ctx: Context, poster: Boolean) = ctx.sketch { c, w, h, d ->
        val m = ModeEngine.current
        if (poster) {
            words(c, "9:41", 8 * d, h - 30 * d, 30 * d, Ui.TEXT, Typeface.create("sans-serif", Typeface.BOLD))
            fill.color = m.color; c.drawRect(8 * d, h - 25 * d, w - 8 * d, h - 24 * d, fill)
            words(c, if (m.isGame) "Game" else m.label, 8 * d, h - 9 * d, 13 * d, Ui.TEXT, Ui.SERIF)
        } else {
            word.textAlign = Paint.Align.CENTER
            words(c, "9:41", w / 2, 34 * d, 22 * d, Ui.TEXT, Ui.THIN)
            word.textAlign = Paint.Align.LEFT
            line.color = m.color; line.strokeWidth = 2 * d
            c.drawCircle(w / 2, h * 0.64f, 22 * d, line)
        }
    }

    /** Bubbles: round mode bubbles. Bento: mode boxes in a grid. */
    fun picker(ctx: Context, bubbles: Boolean) = ctx.sketch { c, w, h, d ->
        val cols = modeColors
        if (bubbles) {
            val spots = listOf(0.30f to 0.32f, 0.70f to 0.30f, 0.50f to 0.58f, 0.24f to 0.74f, 0.76f to 0.74f)
            val sizes = listOf(13f, 11f, 16f, 10f, 12f)
            spots.forEachIndexed { i, (x, y) -> fill.color = cols[i]; c.drawCircle(w * x, h * y, sizes[i] * d, fill) }
        } else {
            val gw = (w - 22 * d) / 2; val gh = (h - 26 * d) / 3
            for (i in 0 until 6) box(c, 8 * d + (i % 2) * (gw + 6 * d), 8 * d + (i / 2) * (gh + 5 * d), gw, gh, 6 * d, withAlpha(cols[i], 0xCC))
        }
    }

    /** All modes: a row of apps on Home. Games only: the row only in Game. Off: Home with no row. */
    fun homeApps(ctx: Context, which: Int) = ctx.sketch { c, w, h, d ->
        val game = which == 1
        val tint = if (game) Mode.GAME_PERF.color else ModeEngine.current.color
        if (which != 2) {
            val s = (w - 16 * d - 3 * 5 * d) / 4
            for (i in 0 until 4) box(c, 8 * d + i * (s + 5 * d), 10 * d, s, s, s * 0.26f, withAlpha(tint, 0x99))
        }
        val name = if (game) "Game" else ModeEngine.current.let { if (it.isGame) "Game" else it.label }
        fill.color = withAlpha(tint, 0xAA); c.drawRect(8 * d, h - 25 * d, w - 8 * d, h - 24 * d, fill)
        words(c, name, 8 * d, h - 9 * d, 13 * d, Ui.TEXT, Ui.SERIF)
    }

    /** Groups: folders with a few apps each. A to Z: one even grid. */
    fun pages(ctx: Context, groups: Boolean) = ctx.sketch { c, w, h, d ->
        val tint = withAlpha(ModeEngine.current.color, 0x8C)
        if (groups) {
            val fw = (w - 22 * d) / 2; val fh = (h - 22 * d) / 2
            for (i in 0 until 4) {
                val l = 8 * d + (i % 2) * (fw + 6 * d); val t = 8 * d + (i / 2) * (fh + 6 * d)
                box(c, l, t, fw, fh, 7 * d, 0xFF1A1A1D.toInt())
                val s = fw * 0.3f
                box(c, l + 5 * d, t + 5 * d, s, s, s * 0.26f, tint)
                box(c, l + fw - 5 * d - s, t + 5 * d, s, s, s * 0.26f, tint)
                box(c, l + 5 * d, t + fh - 5 * d - s, s, s, s * 0.26f, tint)
            }
        } else {
            val s = (w - 16 * d - 3 * 5 * d) / 4
            var y = 8 * d
            while (y + s < h - 4 * d) { for (i in 0 until 4) box(c, 8 * d + i * (s + 5 * d), y, s, s, s * 0.26f, tint); y += s + 6 * d }
        }
    }

    /** The real halo for the mode you're in, with the mode name, like Home. */
    fun halo(a: Activity, style: String): View = FrameLayout(a).apply {
        addView(HaloView(a).apply { set(ModeEngine.current, style) }, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(a.sketch { c, _, h, d ->
            val m = ModeEngine.current
            words(c, if (m.isGame) "Game" else m.label, 8 * d, h - 9 * d, 13 * d, Ui.TEXT, Ui.SERIF)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    /** Your own top apps, drawn in [shape] and [style] exactly as they'd appear. */
    fun icons(a: Activity, shape: String, style: String, count: Int): View {
        val row = a.hbox(Gravity.CENTER)
        val size = a.dp(if (count >= 3) 30 else 26)
        val views = List(count) { ImageView(a).also { row.addView(it, LinearLayout.LayoutParams(size, size).apply { setMargins(a.dp(3), 0, a.dp(3), 0) }) } }
        App.bg.execute {
            Apps.ensureLoaded()
            val bmps = Apps.top(count).mapNotNull { e -> Apps.rawIcon(e)?.let { IconLook.draw(it, size, shape, style) } }
            a.runOnUiThread { bmps.forEachIndexed { i, b -> views.getOrNull(i)?.setImageBitmap(b) } }
        }
        return row
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
}
