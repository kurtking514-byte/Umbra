package com.umbra.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Colors and shared look. One place, so a style choice is a one-line swap. */
object Ui {
    const val BG = Color.BLACK
    const val TEXT = 0xFFEDEDED.toInt()
    const val DIM = 0xFF9C9CA3.toInt()
    const val FAINT = 0xFF6E6E75.toInt()
    const val CARD_TOP = 0xFF1A1A1D.toInt()
    const val CARD_BOTTOM = 0xFF0F0F10.toInt()
    const val LINE = 0x14FFFFFF
    const val SAFE = 0xFFAED6C8.toInt()
    const val CAREFUL = 0xFFE0D0A6.toInt()
    const val RISKY = 0xFFE0AEB4.toInt()

    /** Ease-out curve used by every movement: quick start, soft landing. */
    val EASE = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)

    val THIN: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** Instrument Serif (free font, licence in Umbra/licenses): mode names and big headings in the Poster look. */
    val SERIF: Typeface by lazy { App.ctx.resources.getFont(R.font.instrument_serif_regular) }
    val SERIF_ITALIC: Typeface by lazy { App.ctx.resources.getFont(R.font.instrument_serif_italic) }
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Number): Float = v.toFloat() * resources.displayMetrics.density

fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

/** Charcoal card: soft light from the top, thin hairline border. A plain painted shape (no blur). */
fun Context.card(radiusDp: Int = 20, border: Int = Ui.LINE, top: Int = Ui.CARD_TOP, bottom: Int = Ui.CARD_BOTTOM): Drawable =
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
        cornerRadius = dpf(radiusDp)
        setStroke(dp(1).coerceAtLeast(1), border)
    }

fun Context.pill(color: Int, radiusDp: Int = 100, stroke: Int = 0): Drawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dpf(radiusDp)
    if (stroke != 0) setStroke(dp(1), stroke)
}

fun Context.text(s: CharSequence = "", sizeSp: Float = 15f, color: Int = Ui.TEXT, face: Typeface = Ui.REGULAR): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = face
        includeFontPadding = false
    }

fun Context.icon(res: Int, tint: Int = Ui.TEXT, sizeDp: Int = 24): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun Context.vbox(gravity: Int = Gravity.NO_GRAVITY): LinearLayout =
    LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; this.gravity = gravity }

fun Context.hbox(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
    LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; this.gravity = gravity }

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply { setMargins(l, t, r, b) }

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Shrinks a little while pressed (no ripple redraws), then runs [onClick]. */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(scale: Float = 0.96f, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    isClickable = true
    setOnClickListener { onClick() }
    if (onLong != null) setOnLongClickListener { onLong(); true }
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(120).setInterpolator(Ui.EASE).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Ui.EASE).start()
        }
        false
    }
}

/** Fade in and rise a little. Only alpha and translation change, which the GPU does almost for free. */
fun View.rise(delayMs: Long = 0, distanceDp: Int = 14, durationMs: Long = 420) {
    alpha = 0f
    translationY = context.dpf(distanceDp)
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(durationMs).setInterpolator(Ui.EASE).start()
}

/** Draw under the status and navigation bars, then pad content so nothing hides behind them. */
@Suppress("DEPRECATION")
fun Activity.edgeToEdge(root: View, extraTop: Int = 0, extraBottom: Int = 0, imeAware: Boolean = false) {
    if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    else {
        root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }
    root.setOnApplyWindowInsetsListener { v, insets ->
        val top: Int
        val bottom: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val ime = if (imeAware) insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            top = bars.top; bottom = maxOf(bars.bottom, ime)
        } else {
            top = insets.systemWindowInsetTop; bottom = insets.systemWindowInsetBottom
        }
        v.setPadding(v.paddingLeft, top + extraTop, v.paddingRight, bottom + extraBottom)
        insets
    }
}

/** Standard page for the settings-type screens: back arrow, big light title, scrolling column. */
class Page(val activity: Activity, title: String, subtitle: String? = null) {
    val ctx: Context = activity
    val column: LinearLayout = ctx.vbox()
    val root: FrameLayout = FrameLayout(ctx)

    init {
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val inner = ctx.vbox().apply { setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(32)) }
        val back = ctx.icon(R.drawable.ic_back, Ui.TEXT, 24).apply {
            layoutParams = LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44)).margins(l = -ctx.dp(12))
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
            contentDescription = "Back"
            pressable { activity.finish() }
        }
        inner.addView(back)
        inner.addView(ctx.text(title, 30f, Ui.TEXT, Ui.LIGHT).apply { letterSpacing = -0.02f }, lp().margins(t = ctx.dp(8)))
        if (subtitle != null) inner.addView(ctx.text(subtitle, 14f, Ui.DIM).apply { setLineSpacing(0f, 1.35f) }, lp().margins(t = ctx.dp(8)))
        inner.addView(column, lp().margins(t = ctx.dp(20)))
        scroll.addView(inner)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        root.setBackgroundColor(Ui.BG)
        activity.setContentView(root)
        activity.edgeToEdge(root)
        inner.rise(distanceDp = 10, durationMs = 360)
    }

    /** Progress bar at the top of a setup page. */
    fun progress(done: Int, of: Int) {
        val c = ctx
        val bar = LinearLayout(c).apply { background = c.pill(0xFF17171A.toInt()) }
        bar.addView(View(c).apply { background = c.pill(Ui.TEXT) }, LinearLayout.LayoutParams(0, c.dp(4), done.toFloat()))
        bar.addView(View(c), LinearLayout.LayoutParams(0, c.dp(4), (of - done).toFloat()))
        column.addView(bar, lp(MATCH, c.dp(4)))
        column.addView(c.text("$done of $of done", 12f, Ui.FAINT), lp().margins(t = c.dp(8), b = c.dp(14)))
    }

    /** One numbered setup step that ticks itself off. */
    fun step(n: Int, title: String, detail: String?, ok: Boolean, action: String, onClick: () -> Unit) {
        val c = ctx
        val badge: View = if (ok) c.icon(R.drawable.ic_check, 0xFF000000.toInt(), 16).apply {
            background = c.pill(Mode.TRAVEL.color)
            setPadding(c.dp(5), c.dp(5), c.dp(5), c.dp(5))
            layoutParams = LinearLayout.LayoutParams(c.dp(26), c.dp(26))
        } else c.text("$n", 13f, Ui.DIM, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            background = c.pill(0, 100, 0x33FFFFFF)
            layoutParams = LinearLayout.LayoutParams(c.dp(26), c.dp(26))
        }
        val r = c.hbox().apply {
            background = c.card(20)
            setPadding(c.dp(16), c.dp(16), c.dp(14), c.dp(16))
            addView(badge)
            val col = c.vbox()
            col.addView(c.text(title, 16f, if (ok) Ui.DIM else Ui.TEXT))
            if (detail != null) col.addView(c.text(detail, 13f, Ui.FAINT).apply { setLineSpacing(0f, 1.3f) }, lp().margins(t = c.dp(4)))
            addView(col, lp(0, WRAP, 1f).margins(l = c.dp(14)))
            if (!ok) addView(c.text(action, 13f, 0xFF000000.toInt(), Ui.MEDIUM).apply {
                background = c.pill(Ui.TEXT)
                setPadding(c.dp(14), c.dp(8), c.dp(14), c.dp(8))
                pressable { onClick() }
            })
        }
        column.addView(r, lp().margins(b = c.dp(8)))
    }

    fun section(label: String) {
        column.addView(ctx.text(label.uppercase(), 12f, Ui.FAINT, Ui.MEDIUM).apply { letterSpacing = 0.08f },
            lp().margins(t = ctx.dp(22), b = ctx.dp(10), l = ctx.dp(4)))
    }

    /** A card holding rows; returns the inner column to add rows to. */
    fun group(): LinearLayout {
        val g = ctx.vbox().apply { background = ctx.card(20) }
        column.addView(g, lp().margins(b = ctx.dp(10)))
        return g
    }
}

/** One settings row: title, optional detail, optional right-side view. */
fun Context.row(title: String, detail: String? = null, right: View? = null, onClick: (() -> Unit)? = null): LinearLayout {
    val r = hbox().apply { setPadding(dp(18), dp(14), dp(14), dp(14)); minimumHeight = dp(60) }
    val texts = vbox()
    texts.addView(text(title, 16f))
    val d = if (detail != null) text(detail, 13f, Ui.DIM).apply { setLineSpacing(0f, 1.3f) } else null
    if (d != null) texts.addView(d, lp().margins(t = dp(4)))
    r.addView(texts, lp(0, WRAP, 1f))
    if (right != null) r.addView(right, LinearLayout.LayoutParams(WRAP, WRAP).margins(l = dp(12)))
    if (onClick != null) r.pressable(0.98f) { onClick() }
    r.tag = d
    return r
}

fun Context.toggle(on: Boolean, accent: Int = Ui.TEXT, onChange: (Boolean) -> Unit): Switch = Switch(this).apply {
    isChecked = on
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    // On: bright knob in the mode color over a soft track of the same color. Off: grey knob, dark track.
    thumbTintList = ColorStateList(states, intArrayOf(accent, 0xFF6E6E75.toInt()))
    trackTintList = ColorStateList(states, intArrayOf(withAlpha(accent, 0x80), 0xFF3A3A3F.toInt()))
    setOnCheckedChangeListener { _, b -> onChange(b) }
}

fun Context.divider(): View = View(this).apply {
    setBackgroundColor(0x0FFFFFFF)
    layoutParams = lp(MATCH, 1).margins(l = dp(18))
}

/** Small segmented control: a row of pills, one selected. */
fun Context.segmented(options: List<String>, selected: Int, accent: Int = Ui.TEXT, onPick: (Int) -> Unit): LinearLayout {
    val bar = hbox().apply { background = pill(0xFF141416.toInt(), 100, Ui.LINE); setPadding(dp(4), dp(4), dp(4), dp(4)) }
    val views = ArrayList<TextView>()
    fun paint(sel: Int) = views.forEachIndexed { i, t ->
        t.background = if (i == sel) pill(accent) else null
        t.setTextColor(if (i == sel) Color.BLACK else Ui.DIM)
    }
    options.forEachIndexed { i, s ->
        val t = text(s, 14f, Ui.DIM, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            pressable(0.97f) { paint(i); onPick(i) }
        }
        views.add(t)
        bar.addView(t, lp(0, WRAP, 1f))
    }
    paint(selected)
    return bar
}

/** Opens a page; returns false instead of crashing if this phone doesn't have it. */
fun Context.startSafe(i: android.content.Intent): Boolean = try {
    startActivity(i); true
} catch (_: Exception) { false }

/** A column that asks [fit] for a smaller version (0 = full size, up to 5) until everything fits the height it has. */
@SuppressLint("ViewConstructor")
class FitColumn(ctx: Context, private val fit: (Int) -> Unit) : LinearLayout(ctx) {
    init { orientation = VERTICAL }

    override fun onMeasure(w: Int, h: Int) {
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) for (step in 0..5) {
            fit(step)
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (measuredHeight <= MeasureSpec.getSize(h)) break
        }
        super.onMeasure(w, h)
    }
}
