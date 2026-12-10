package com.umbra.launcher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Mixes a color toward white (to = 255) or black (to = 0). */
fun mix(c: Int, to: Int, a: Float): Int {
    fun ch(v: Int) = (v + (to - v) * a).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch((c shr 16) and 255) shl 16) or (ch((c shr 8) and 255) shl 8) or ch(c and 255)
}

/**
 * One soft, glowing mode bubble. The glow is a painted gradient, not a blur, so it costs nothing to show.
 * Only taps inside the round body count; taps on the glow fall through to the bubble underneath.
 */
@SuppressLint("ViewConstructor")
class BubbleView(ctx: Context, val mode: Mode, private val label: String, val d: Float, big: Boolean) : View(ctx) {
    val pad = d * 0.24f
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF141416.toInt()
        typeface = Ui.SERIF
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, if (big) 30f else 22f, ctx.resources.displayMetrics)
    }
    var labelAlpha = 1f
        set(v) { field = v; invalidate() }

    init {
        isClickable = true
        contentDescription = "$label mode. Hold for its settings."
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val c = mode.color
        val cx = w / 2f; val cy = h / 2f; val r = d / 2f; val outer = r + pad
        glow.shader = RadialGradient(cx, cy, outer, intArrayOf(withAlpha(c, 0x48), withAlpha(c, 0x48), withAlpha(c, 0x14), 0),
            floatArrayOf(0f, r / outer * 0.92f, r / outer * 1.08f, 1f), Shader.TileMode.CLAMP)
        body.shader = RadialGradient(cx - d * 0.16f, cy - d * 0.22f, d * 0.8f,
            intArrayOf(mix(c, 255, 0.55f), c, mix(c, 0, 0.35f)), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        cv.drawCircle(cx, cy, d / 2f + pad, glow)
        cv.drawCircle(cx, cy, d / 2f, body)
        if (labelAlpha > 0f) {
            ink.alpha = (labelAlpha * 255).toInt()
            cv.drawText(label, cx, cy - (ink.ascent() + ink.descent()) / 2f, ink)
        }
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && hypot(e.x - width / 2f, e.y - height / 2f) > d / 2f) return false
        return super.dispatchTouchEvent(e)
    }
}

/**
 * Bubble mode picker: soft bubbles in each mode's color. Tap one: it grows to fill the screen, the mode's name
 * shows big for a moment, then Home appears in that mode. The bubbles only move while this screen is open.
 */
class BubbleLayer(private val a: Activity, private val onPick: (Mode) -> Unit, private val onDone: () -> Unit) {
    val view = FrameLayout(a)
    private val field = FrameLayout(a)
    private val head = a.vbox()
    private val small = a.text("", 13f, Ui.DIM)
    private val question = a.text("", 34f, Ui.TEXT, Ui.SERIF).apply { setLineSpacing(0f, 0.95f); letterSpacing = -0.01f }
    private val foot = a.text("", 12f, Ui.FAINT).apply { gravity = Gravity.CENTER }
    private val moment = a.vbox(Gravity.CENTER)
    private val momentName = a.text("", 104f, 0xFF0A0A0B.toInt(), Ui.SERIF_ITALIC).apply {
        gravity = Gravity.CENTER; maxLines = 1; letterSpacing = -0.02f
        setAutoSizeTextTypeUniformWithConfiguration(40, 104, 2, TypedValue.COMPLEX_UNIT_SP)
    }
    private val momentSub = a.text("", 15f, 0xFF0A0A0B.toInt(), Ui.MEDIUM).apply { letterSpacing = 0.2f; gravity = Gravity.CENTER }
    private val bubbles = ArrayList<BubbleView>()
    private var floater: ValueAnimator? = null
    private var gameStep = false
    private var busy = false
    private var picked: Mode? = null
    private var announcing: Boolean? = null
    private val momentRun = Runnable { picked?.let { showMoment(it) } }
    private val finishRun = Runnable { finish(fast = false) }
    var isOpen = false; private set

    private class Spot(val mode: Mode, val label: String, val x: Float, val y: Float, val d: Float)

    // Places in a 390-wide design, around the middle of the free space.
    private val main = listOf(
        Spot(Mode.DAILY, "Daily", 0f, -45f, 150f), Spot(Mode.GAME_PERF, "Game", -100f, -147f, 118f),
        Spot(Mode.WATCH, "Watch", 105f, -155f, 112f), Spot(Mode.STUDY, "Study", -115f, 27f, 120f),
        Spot(Mode.TRAVEL, "Travel", 115f, 32f, 122f), Spot(Mode.SLEEP, "Sleep", -55f, 135f, 112f),
        Spot(Mode.SURVIVAL, "Survival", 67f, 147f, 116f),
    )
    private val game = listOf(
        Spot(Mode.GAME_PERF, "Performance", -62f, -20f, 150f), Spot(Mode.GAME_CASUAL, "Casual", 82f, 30f, 124f),
    )

    init {
        view.visibility = View.GONE
        view.setBackgroundColor(Ui.BG)
        view.isClickable = true
        view.addView(field, FrameLayout.LayoutParams(MATCH, MATCH))
        head.addView(small)
        head.addView(question, lp().margins(t = a.dp(10)))
        view.addView(head, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply { setMargins(a.dp(24), a.dp(56), a.dp(24), 0) })
        foot.setPadding(0, a.dp(12), 0, a.dp(12))
        foot.setOnClickListener { if (gameStep && !busy) show(main, animate = true) }
        view.addView(foot, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { bottomMargin = a.dp(20) })
        moment.addView(momentName, lp(MATCH, a.dp(132)).margins(l = a.dp(20), r = a.dp(20)))
        moment.addView(momentSub, lp().margins(t = a.dp(4)))
        moment.visibility = View.GONE
        moment.setOnClickListener { finish(fast = true) }
        view.addView(moment, FrameLayout.LayoutParams(MATCH, MATCH))
        // Keep the question below the status bar and the hint above the navigation bar.
        @Suppress("DEPRECATION")
        view.setOnApplyWindowInsetsListener { _, ins ->
            val (t, b) = if (android.os.Build.VERSION.SDK_INT >= 30)
                ins.getInsets(android.view.WindowInsets.Type.systemBars()).let { it.top to it.bottom }
            else ins.systemWindowInsetTop to ins.systemWindowInsetBottom
            (head.layoutParams as FrameLayout.LayoutParams).topMargin = t + a.dp(28)
            (foot.layoutParams as FrameLayout.LayoutParams).bottomMargin = b + a.dp(6)
            head.requestLayout(); foot.requestLayout()
            ins
        }
    }

    fun open() {
        if (isOpen) return
        isOpen = true; busy = false; announcing = null
        view.setBackgroundColor(Ui.BG)
        view.alpha = 1f
        view.visibility = View.VISIBLE
        moment.visibility = View.GONE
        val now = java.util.Calendar.getInstance()
        small.text = android.text.format.DateFormat.getTimeFormat(a).format(now.time) + " · " +
            android.text.format.DateFormat.format("EEEE", now)
        head.rise(0, 10, 360)
        if (foot.top > 0 && field.width > 0) show(main, animate = true)
        else view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (foot.top <= 0) return
                v.removeOnLayoutChangeListener(this)
                v.post { show(main, animate = true) }
            }
        })
    }

    /** Back or Home pressed: closes without changing anything (unless a mode was already picked). */
    fun close(animate: Boolean = true) {
        if (!isOpen) return
        if (busy) { finish(fast = true); return }
        isOpen = false
        stopFloat()
        if (!animate) { view.visibility = View.GONE; return }
        view.animate().alpha(0f).setDuration(200).withEndAction { view.visibility = View.GONE; view.alpha = 1f }.start()
    }

    /** Back inside the Game step goes to all modes first. */
    fun back(): Boolean {
        if (gameStep && !busy) { show(main, animate = true); return true }
        return false
    }

    private fun show(spots: List<Spot>, animate: Boolean) {
        gameStep = spots === game
        question.text = if (gameStep) "Performance or casual?" else "Which mode?"
        foot.text = if (gameStep) "‹  All modes" else "Tap a bubble · hold one for its settings"
        foot.setTextColor(if (gameStep) Ui.DIM else Ui.FAINT)
        stopFloat()
        field.removeAllViews(); bubbles.clear()
        val headBottom = head.bottom + a.dp(12)
        val footTop = foot.top - a.dp(4)
        val s = min(min(field.width / a.dpf(390), (footTop - headBottom) / a.dpf(440)), 1.25f).coerceAtLeast(0.6f)
        val cx = field.width / 2f
        val cy = (headBottom + footTop) / 2f
        val cur = ModeEngine.current
        spots.forEachIndexed { i, sp ->
            val d = a.dpf(sp.d) * s
            val b = BubbleView(a, sp.mode, sp.label, d, sp.mode == Mode.DAILY || spots === game && i == 0)
            val size = (d + 2 * b.pad).toInt()
            val active = if (sp.mode.isGame && !gameStep) cur.isGame else cur == sp.mode
            if (active) b.contentDescription = "${sp.label} mode, on now. Hold for its settings."
            b.pressable(0.94f, onLong = { openSettings(sp.mode) }) {
                if (busy) return@pressable
                if (sp.mode.isGame && !gameStep) show(game, animate = true) else pick(b)
            }
            field.addView(b, FrameLayout.LayoutParams(size, size).apply {
                leftMargin = (cx + a.dpf(sp.x) * s - size / 2f).toInt()
                topMargin = (cy + a.dpf(sp.y) * s - size / 2f).toInt()
            })
            bubbles.add(b)
            if (animate) {
                b.alpha = 0f; b.scaleX = 0.6f; b.scaleY = 0.6f
                b.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(40L * i).setDuration(520)
                    .setInterpolator(OvershootInterpolator(1.1f)).start()
            }
        }
        if (gameStep) head.rise(0, 8, 300)
        startFloat()
    }

    /** Gentle bobbing while the picker is open. Moves views only (no redraw), and stops when it closes. */
    private fun startFloat() {
        floater = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 5200; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            val amp = a.dpf(4)
            addUpdateListener { v ->
                val t = v.animatedValue as Float
                bubbles.forEachIndexed { i, b -> b.translationY = sin(t + i * 0.9f) * amp }
            }
            start()
        }
    }

    private fun stopFloat() { floater?.cancel(); floater = null }

    private fun pick(b: BubbleView) {
        busy = true
        stopFloat()
        head.animate().alpha(0f).setDuration(200).start()
        foot.animate().alpha(0f).setDuration(200).start()
        for (o in bubbles) if (o !== b) o.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(320).start()
        b.bringToFront()
        ValueAnimator.ofFloat(1f, 0f).apply { duration = 160; addUpdateListener { b.labelAlpha = it.animatedValue as Float }; start() }
        grow(b, b.x + b.width / 2f, b.y + b.height / 2f, delay = 0)
        picked = b.mode
        view.postDelayed(momentRun, 640)
    }

    /**
     * Umbra switched mode by itself (a game closed, Sleep began or ended, low battery, "back to" pill):
     * the same bubble rises from the mode name, fills the screen and shows the name, then Home.
     */
    fun announce(m: Mode, back: Boolean, cx: Float, cy: Float) {
        if (isOpen) return
        isOpen = true; busy = true; announcing = back
        stopFloat()
        view.alpha = 1f
        view.visibility = View.VISIBLE
        moment.visibility = View.GONE
        head.alpha = 0f; foot.alpha = 0f
        field.removeAllViews(); bubbles.clear()
        view.setBackgroundColor(0)
        val d = a.dpf(120)
        val b = BubbleView(a, m, "", d, false)
        val size = (d + 2 * b.pad).toInt()
        field.addView(b, FrameLayout.LayoutParams(size, size).apply {
            leftMargin = (cx - size / 2f).toInt(); topMargin = (cy - size / 2f).toInt()
        })
        b.alpha = 0f; b.scaleX = 0.2f; b.scaleY = 0.2f
        b.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(1.2f)).withEndAction {
            grow(b, cx, cy, delay = 60)
        }.start()
        picked = m
        view.postDelayed(momentRun, 320 + 60 + 640)
    }

    private fun grow(b: BubbleView, bx: Float, by: Float, delay: Long) {
        val far = max(hypot(bx, by), max(hypot(view.width - bx, by), max(hypot(bx, view.height - by), hypot(view.width - bx, view.height - by))))
        val scale = far * 2.1f / b.d
        b.animate().scaleX(scale).scaleY(scale).setStartDelay(delay).setDuration(720)
            .setInterpolator(PathInterpolator(0.7f, 0f, 0.2f, 1f)).start()
    }

    private fun showMoment(m: Mode) {
        if (!isOpen) return
        moment.setBackgroundColor(m.color)
        momentName.text = if (m.isGame) "Game" else m.label
        val back = announcing == true
        momentSub.text = when {
            back -> "BACK ON"
            m.isGame -> "${m.short.uppercase()} · ON"
            else -> "MODE ON"
        }
        moment.alpha = 0f
        moment.visibility = View.VISIBLE
        moment.animate().alpha(1f).setDuration(160).start()
        momentName.alpha = 0f; momentName.scaleX = 0.92f; momentName.scaleY = 0.92f
        momentName.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(500).setInterpolator(Ui.EASE).start()
        momentSub.rise(150, 14, 600)
        if (announcing == null) onPick(m)
        view.postDelayed(finishRun, 1150)
    }

    /** Fades the picker away to show Home, already in the new mode. */
    private fun finish(fast: Boolean) {
        if (!isOpen) return
        isOpen = false; busy = false
        view.removeCallbacks(momentRun); view.removeCallbacks(finishRun)
        stopFloat()
        view.animate().alpha(0f).setDuration(if (fast) 180L else 380L).withEndAction {
            view.visibility = View.GONE; view.alpha = 1f
            moment.visibility = View.GONE
            head.alpha = 1f; foot.alpha = 1f
            field.removeAllViews(); bubbles.clear()
            view.setBackgroundColor(Ui.BG)
        }.start()
        announcing = null
        onDone()
    }

    private fun openSettings(m: Mode) {
        if (busy) return
        if (m == Mode.DAILY) a.startActivity(Intent(a, SettingsActivity::class.java))
        else a.startActivity(Intent(a, ModeSettingsActivity::class.java).putExtra("mode", m.key))
    }
}
