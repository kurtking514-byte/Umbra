package com.umbra.launcher

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Time spent in each app today, read from Android's own usage records ("Usage access", the same switch the
 * Cleaner uses). Read once when Home appears (at most once a minute), on a background thread. Nothing runs
 * in the background otherwise.
 */
object AppTime {
    class Use(val pkg: String, val label: String, val ms: Long)
    class Day(val apps: List<Use>, val total: Long, val yesterday: Long)

    private const val DAY = 86_400_000L
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var cached: Day? = null
    @Volatile private var cachedAt = 0L

    fun enabled() = App.prefs.getBoolean("apptime_on", true)
    fun limit(pkg: String): Int = App.prefs.getInt("limit_$pkg", 0)
    fun setLimit(pkg: String, minutes: Int) =
        App.prefs.edit().apply { if (minutes > 0) putInt("limit_$pkg", minutes) else remove("limit_$pkg") }.apply()

    fun load(force: Boolean, done: (Day?) -> Unit) {
        if (!SlowScan.allowed()) { done(null); return }
        val now = System.currentTimeMillis()
        val c = cached
        if (c != null && !force && now - cachedAt < 60_000 && startOfDay(now) == startOfDay(cachedAt)) { done(c); return }
        io.execute {
            val d = runCatching { compute(now) }.getOrNull()
            if (d != null) { cached = d; cachedAt = now }
            main.post { done(d) }
        }
    }

    private fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun compute(now: Long): Day {
        Apps.ensureLoaded()
        val me = Process.myUserHandle()
        val labels = HashMap<String, String>()
        for (e in Apps.list) if (e.user == me) labels.putIfAbsent(e.pkg, e.label)
        val start = startOfDay(now)
        val today = foreground(start, now).filterKeys { it in labels }
        val yesterday = foreground(start - DAY, now - DAY).filterKeys { it in labels }.values.sum()
        val apps = today.filter { it.value >= 60_000 }.entries.sortedByDescending { it.value }
            .map { Use(it.key, labels[it.key]!!, it.value) }
        return Day(apps, today.values.sum(), yesterday)
    }

    /** Adds up how long each app was on screen between two times. */
    private fun foreground(from: Long, to: Long): Map<String, Long> {
        val usm = App.ctx.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(from, to) ?: return emptyMap()
        val e = UsageEvents.Event()
        val open = HashMap<String, Long>()
        val seen = HashSet<String>()
        val out = HashMap<String, Long>()
        val self = App.ctx.packageName
        fun add(key: String, ms: Long) {
            val pkg = key.substringBefore('/')
            if (pkg != self && ms > 0) out[pkg] = (out[pkg] ?: 0L) + ms
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val key = e.packageName + "/" + e.className
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open[key] = e.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    // A pause with nothing before it: the app was already open when the day started.
                    val s = open.remove(key) ?: if (key !in seen) from else null
                    if (s != null) add(key, e.timeStamp - s)
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    for ((k, s) in open) add(k, e.timeStamp - s)
                    open.clear()
                }
            }
            seen += key
        }
        // Still open at the end (ignore leftovers older than 4 hours: a missed record, not real use).
        for ((k, s) in open) if (to - s < 4 * 3_600_000L) add(k, to - s)
        return out
    }

    fun fmt(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }
}

/** The ring itself: a track, then colored arcs. Drawn once per change; it only animates when the numbers change. */
class AppRing(ctx: Context) : View(ctx) {
    private val stroke = ctx.dpf(6)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; color = 0xFF1C1C1F.toInt() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
    private val box = RectF()
    private var parts: List<Pair<Float, Int>> = emptyList()
    private var grow = 1f
    private var anim: ValueAnimator? = null

    /** [p] = (share of the circle, color). Shares above one are drawn as a full circle. */
    fun set(p: List<Pair<Float, Int>>, animate: Boolean) {
        if (p == parts) return
        parts = p
        anim?.cancel()
        if (!animate) { grow = 1f; invalidate(); return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700; interpolator = Ui.EASE
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val h = stroke / 2
        box.set(h, h, width - h, height - h)
        c.drawOval(box, track)
        val gaps = parts.size > 1
        arc.strokeCap = if (gaps) Paint.Cap.BUTT else Paint.Cap.ROUND
        var at = -90f
        for ((share, color) in parts) {
            val sweep = (share.coerceIn(0f, 1f) * 360f) * grow
            arc.color = color
            val draw = if (gaps) (sweep - 3f).coerceAtLeast(0f) else sweep
            if (draw > 0f) c.drawArc(box, at, draw, false, arc)
            at += sweep
        }
    }
}

/**
 * Home's app-time circle. Tap: next app (your top three, then all apps today). Hold: set a daily limit for that app.
 * A limit is a reminder only: the circle turns warm as you get close. It doesn't block the app.
 */
class AppTimeCard(private val a: Activity) {
    val view: LinearLayout = a.hbox()
    private val ring = AppRing(a)
    private val big = a.text("", 28f, Ui.TEXT, Ui.LIGHT).apply { letterSpacing = -0.03f; gravity = Gravity.CENTER }
    private val small = a.text("", 11f, Ui.DIM).apply { gravity = Gravity.CENTER }
    private val title = a.text("", 26f, Ui.TEXT, Ui.SERIF).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val note = a.text("", 12f, Ui.DIM).apply { setLineSpacing(0f, 1.3f) }
    private val dots = a.hbox()
    private var day: AppTime.Day? = null
    private var loaded = false
    private val shades = intArrayOf(0xFFE0AEB4.toInt(), 0xFFAEBEE0.toInt(), 0xFFE0BBA3.toInt())
    private val warm = 0xFFE0BBA3.toInt()
    private val others = 0xFF4A4A50.toInt()

    init {
        val circle = FrameLayout(a)
        circle.addView(ring, FrameLayout.LayoutParams(MATCH, MATCH))
        val mid = a.vbox(Gravity.CENTER)
        mid.addView(big, lp(WRAP, WRAP))
        mid.addView(small, lp(WRAP, WRAP).margins(t = a.dp(3)))
        circle.addView(mid, FrameLayout.LayoutParams(MATCH, MATCH))
        view.addView(circle, lp(a.dp(132), a.dp(132)))
        val col = a.vbox()
        col.addView(title, lp())
        col.addView(note, lp().margins(t = a.dp(6)))
        col.addView(dots, lp(WRAP, WRAP).margins(t = a.dp(10)))
        view.addView(col, lp(0, WRAP, 1f).margins(l = a.dp(20)))
        view.pressable(0.98f, onLong = { hold() }) { tap() }
        render(false)
    }

    fun refresh(force: Boolean = false) = AppTime.load(force) { d -> day = d; loaded = true; render(true) }

    private class Item(val use: AppTime.Use?)

    private fun items(): List<Item> {
        val d = day ?: return emptyList()
        return d.apps.take(3).map { Item(it) } + Item(null)
    }

    private var index: Int
        get() = App.prefs.getInt("apptime_idx", 0)
        set(v) = App.prefs.edit().putInt("apptime_idx", v).apply()

    private fun tap() {
        if (!SlowScan.allowed()) { SlowScan.openAccess(a); return }
        val n = items().size
        if (n > 1) { index = (index + 1) % n; render(true) }
    }

    private fun hold() {
        val u = items().getOrNull(index % items().size.coerceAtLeast(1))?.use ?: return
        val choices = listOf(15, 30, 60, 120, 180, 0)
        val names = choices.map { m -> if (m == 0) "No limit" else AppTime.fmt(m * 60_000L).replace(" 0m", "") }.toTypedArray()
        AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Daily limit for ${u.label}")
            .setItems(names) { _, w -> AppTime.setLimit(u.pkg, choices[w]); render(true) }
            .show()
    }

    private fun render(animate: Boolean) {
        dots.removeAllViews()
        if (!SlowScan.allowed()) {
            ring.set(emptyList(), false)
            big.text = "?"; small.text = ""
            title.text = "App time"
            note.text = "See how long you spend in each app. Tap to allow Usage access."
            note.setTextColor(Ui.DIM)
            return
        }
        val d = day
        if (d == null) {
            ring.set(emptyList(), false); big.text = ""; small.text = ""
            title.text = "App time"; note.text = if (loaded) "Couldn't read app time." else "Counting…"; note.setTextColor(Ui.DIM)
            return
        }
        val list = items()
        val i = index % list.size
        val cur = list[i].use
        note.setTextColor(Ui.DIM)
        if (cur == null) {
            val top = d.apps.take(3)
            val total = d.total.coerceAtLeast(1)
            val parts = top.mapIndexed { k, u -> u.ms.toFloat() / total to shades[k] } +
                listOf((total - top.sumOf { u -> u.ms }).toFloat() / total to others)
            ring.set(if (d.total < 60_000) emptyList() else parts.filter { p -> p.first > 0.005f }, animate)
            big.text = AppTime.fmt(d.total); small.text = "on your phone"
            title.text = "All apps today"
            val diff = d.total - d.yesterday
            note.text = when {
                d.yesterday == 0L -> top.joinToString(" · ") { u -> u.label }.ifEmpty { "Nothing opened yet today" }
                kotlin.math.abs(diff) < 5 * 60_000 -> "About the same as yesterday"
                diff < 0 -> "Less than yesterday by ${AppTime.fmt(-diff)}"
                else -> "More than yesterday by ${AppTime.fmt(diff)}"
            }
        } else {
            val color = shades[i.coerceAtMost(2)]
            val lim = AppTime.limit(cur.pkg) * 60_000L
            big.text = AppTime.fmt(cur.ms)
            title.text = cur.label
            if (lim > 0) {
                val p = cur.ms.toFloat() / lim
                val hot = p >= 0.8f
                ring.set(listOf(p to if (hot) warm else color), animate)
                small.text = "of ${AppTime.fmt(lim).replace(" 0m", "")}"
                val left = (lim - cur.ms) / 60_000
                note.text = when {
                    left < 0 -> "Over your limit by ${AppTime.fmt(cur.ms - lim)}"
                    hot -> "Almost at your limit · $left min left"
                    else -> "${AppTime.fmt(lim - cur.ms)} left today"
                }
                if (hot) note.setTextColor(warm)
            } else {
                ring.set(listOf(1f to color), animate)
                small.text = "today"
                note.text = "No limit · hold to set one"
            }
        }
        if (list.size > 1) for (k in list.indices) dots.addView(View(a).apply {
            background = a.pill(if (k == i) Ui.TEXT else 0xFF3A3A3F.toInt())
        }, lp(a.dp(5), a.dp(5)).margins(r = a.dp(5)))
        view.contentDescription = "${title.text}: ${big.text} ${small.text}. ${note.text}. Tap for the next app, hold to set a limit."
    }
}
