package com.umbra.launcher

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.AlarmClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which apps a mode puts on Home: your games in Game, video apps in Watch, and so on. Editable in Mode settings. */
object ModeApps {
    private val VIDEO = setOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "com.disney.disneyplus", "com.amazon.avod.thirdpartyclient",
        "tv.twitch.android.app", "com.wbd.stream", "com.hbo.hbonow", "com.vuclip.viu", "com.iqiyi.i18n", "com.tencent.qqlivei18n",
        "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.plexapp.android", "com.crunchyroll.crunchyroid",
        "com.google.android.apps.youtube.kids", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    )
    private val MUSIC = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music", "com.soundcloud.android", "com.apple.android.music",
        "deezer.android.app", "com.amazon.mp3", "com.audible.application", "com.calm.android", "com.getsomeheadspace.android",
    )

    /** The list key for modes you can edit, or null (Game uses the Games list, Daily shows your most used). */
    fun key(m: Mode): String? = when (m) {
        Mode.WATCH -> "home_watch"
        Mode.SLEEP -> "home_sleep"
        Mode.STUDY -> "home_study"
        else -> null
    }

    fun max(m: Mode) = if (m.isGame) 8 else 4

    /** Starting picks when you haven't chosen any. Only apps you have are used. */
    fun defaults(m: Mode): Set<String> {
        Apps.ensureLoaded()
        val l = Apps.list
        return when (m) {
            Mode.WATCH -> l.filter { it.pkg in VIDEO || it.category == ApplicationInfo.CATEGORY_VIDEO }.map { it.pkg }.toSet()
            Mode.SLEEP -> (listOfNotNull(clockPkg()) +
                l.filter { it.pkg in MUSIC || it.category == ApplicationInfo.CATEGORY_AUDIO }.map { it.pkg }).toSet()
            Mode.STUDY -> l.filter { it.category == ApplicationInfo.CATEGORY_PRODUCTIVITY && it.pkg !in Lists.study() }.map { it.pkg }.toSet()
            else -> emptySet()
        }
    }

    fun chosen(m: Mode): Set<String> = key(m)?.let { Lists.get(it) { defaults(m) } } ?: emptySet()

    /** The apps to show, most used first. */
    fun forMode(m: Mode): List<AppEntry> {
        val hidden = Lists.hidden()
        val l = Apps.list.filter { it.pkg !in hidden }
        val picked = when {
            m.isGame -> l.filter { it.isGame }
            m == Mode.DAILY -> return Apps.top(4)
            key(m) != null -> chosen(m).let { set -> l.filter { it.pkg in set } }
            else -> return emptyList()
        }
        return picked.distinctBy { it.pkg }.sortedByDescending { Apps.count(it) }.take(max(m))
    }

    private fun clockPkg(): String? = runCatching {
        App.ctx.packageManager.resolveActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0)?.activityInfo?.packageName
            ?.takeIf { it != "android" }
    }.getOrNull()

    fun isVideo(pkg: String) = pkg in VIDEO
    fun isMusic(pkg: String) = pkg in MUSIC
}

/** Sorts every app into groups, like the iPhone's App Library. Uses the type each app tells Android, plus a few known names. */
object Groups {
    private val SOCIAL = setOf(
        "com.whatsapp", "com.facebook.orca", "org.telegram.messenger", "com.viber.voip", "com.discord", "com.instagram.android",
        "com.instagram.lite", "com.facebook.katana", "com.facebook.lite", "com.twitter.android", "com.snapchat.android",
        "jp.naver.line.android", "org.thoughtcrime.securesms", "com.instagram.barcelona", "com.reddit.frontpage",
        "com.google.android.apps.messaging", "com.linkedin.android", "com.pinterest", "com.bereal.ft",
    )
    private val TRAVEL = setOf(
        "com.grabtaxi.passenger", "com.waze", "com.ubercab", "com.booking", "com.airbnb.android", "com.agoda.mobile.consumer",
        "com.google.android.apps.maps", "com.google.android.apps.translate", "com.tripadvisor.tripadvisor",
    )
    private val MONEY = listOf("bank", "gcash", "paymaya", "wallet", "coins.ph", "finance", ".pay", "pay.", "bdo", "bpi", "metrobank", "unionbank", "seabank", "gotyme")
    private val SHOP = listOf("shopee", "lazada", "amazon.mshop", "shein", "temu", "zalora", "ebay", "aliexpress", "foodpanda", "grab.food")

    fun of(e: AppEntry): String = when {
        e.isGame -> "Games"
        e.pkg in SOCIAL || e.category == ApplicationInfo.CATEGORY_SOCIAL -> "Social"
        ModeApps.isVideo(e.pkg) || e.category == ApplicationInfo.CATEGORY_VIDEO -> "Video"
        ModeApps.isMusic(e.pkg) || e.category == ApplicationInfo.CATEGORY_AUDIO -> "Music"
        e.category == ApplicationInfo.CATEGORY_IMAGE -> "Photos"
        e.pkg in TRAVEL || e.category == ApplicationInfo.CATEGORY_MAPS -> "Travel"
        e.category == ApplicationInfo.CATEGORY_NEWS -> "News"
        MONEY.any { e.pkg.contains(it) } -> "Money"
        SHOP.any { e.pkg.contains(it) } -> "Shopping"
        e.category == ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Work"
        e.system -> "Tools"
        else -> "Other"
    }

    /** Groups in the order you use them; "Other" goes last. */
    fun all(apps: List<AppEntry>): List<Pair<String, List<AppEntry>>> =
        apps.groupBy { of(it) }.map { (name, l) -> name to l.sortedByDescending { Apps.count(it) } }
            .sortedWith(compareBy<Pair<String, List<AppEntry>>> { it.first == "Other" }
                .thenByDescending { g -> g.second.sumOf { Apps.count(it) } }.thenByDescending { it.second.size })
}

/** One app: icon with its name under it. Tap opens, hold shows the app menu. */
fun Activity.appCell(e: AppEntry, iconDp: Int = 52, onChanged: () -> Unit): View = vbox(Gravity.CENTER_HORIZONTAL).apply {
    val ic = ImageView(context)
    addView(ic, LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)))
    Apps.bindIcon(ic, e)
    addView(text(e.label, 11f, 0xFFC9C9CE.toInt()).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
    }, lp().margins(t = dp(6)))
    if (Lists.isPaused(e.pkg) || Profiles.isQuiet(e.user)) alpha = 0.4f
    contentDescription = e.label
    setPadding(dp(4), dp(4), dp(4), dp(4))
    pressable(0.92f, onLong = { AppMenu.show(this@appCell, this, e, onChanged) }) { AppMenu.open(this@appCell, e) }
}

/** A grid of app cells, [cols] across. Empty spots keep the columns lined up. */
fun Activity.appGrid(apps: List<AppEntry>, cols: Int, rowGap: Int, iconDp: Int = 52, onChanged: () -> Unit): LinearLayout = vbox().apply {
    apps.chunked(cols).forEachIndexed { i, rowApps ->
        val row = hbox(Gravity.TOP)
        rowApps.forEach { row.addView(appCell(it, iconDp, onChanged), lp(0, WRAP, 1f)) }
        repeat(cols - rowApps.size) { row.addView(View(context), lp(0, 1, 1f)) }
        addView(row, lp().margins(t = if (i == 0) 0 else rowGap))
    }
}

/**
 * Pages side by side; swipe sideways to move between them (like the iPhone's home pages).
 * Pulling right on the first page calls [onPullPastStart]. Only sideways drags are taken; up and down still scroll a page.
 */
class Pager(ctx: Context, private val onPage: (Int) -> Unit, private val onPullPastStart: () -> Unit) : ViewGroup(ctx) {
    var page = 0; private set
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val flingMin = ctx.dpf(400)
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null
    private var snap: ValueAnimator? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (changed && snap == null) scrollTo(page * w, 0)
    }

    fun show(i: Int, animate: Boolean) {
        val target = i.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val changed = target != page
        page = target
        snap?.cancel()
        val to = target * width
        if (!animate || width == 0) { scrollTo(to, 0); snap = null }
        else snap = ValueAnimator.ofInt(scrollX, to).apply {
            duration = 260; interpolator = Ui.EASE
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { snap = null }
            })
            start()
        }
        if (changed) onPage(target)
    }

    private fun startsDrag(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        val dy = ev.y - downY
        return abs(dx) > slop && abs(dx) > abs(dy) * 1.2f
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x; dragging = false
                vt?.recycle(); vt = VelocityTracker.obtain()
                if (snap != null) { snap?.cancel(); snap = null; dragging = true }
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && startsDrag(ev)) {
                dragging = true; lastX = ev.x
                parent?.requestDisallowInterceptTouchEvent(true)
            }
        }
        vt?.addMovement(ev)
        return dragging
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        vt?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; lastX = ev.x; if (vt == null) vt = VelocityTracker.obtain() }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && startsDrag(ev)) { dragging = true; lastX = ev.x; parent?.requestDisallowInterceptTouchEvent(true) }
                if (dragging) {
                    var d = lastX - ev.x
                    val max = (childCount - 1) * width
                    if (scrollX + d < 0 || scrollX + d > max) d *= 0.45f // a soft pull at the ends
                    scrollTo((scrollX + d).roundToInt(), 0)
                    lastX = ev.x
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging && width > 0) {
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val pulledRight = scrollX < -width * 0.12f || (page == 0 && scrollX < 0 && vx > flingMin)
                    if (pulledRight) { onPullPastStart(); show(0, true) }
                    else {
                        val target = when {
                            vx < -flingMin -> page + 1
                            vx > flingMin -> page - 1
                            else -> (scrollX.toFloat() / width).roundToInt()
                        }
                        show(target, true)
                    }
                }
                dragging = false
                vt?.recycle(); vt = null
            }
        }
        return true
    }
}
