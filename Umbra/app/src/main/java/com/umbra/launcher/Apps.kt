package com.umbra.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.LruCache
import android.widget.ImageView
import java.text.Normalizer
import java.util.concurrent.Executors

class AppEntry(
    val label: String,
    val pkg: String,
    val cls: String,
    val user: UserHandle,
    val system: Boolean,
    val categoryGame: Boolean,
    val category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
) {
    val key = "$pkg/$cls"
    val norm = Apps.normalize(label)
    val words = norm.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
    val initials = words.joinToString("") { it.take(1) }
    val isGame: Boolean get() = Lists.isGame(this)
}

/**
 * The installed-app list. Loaded once in the background, refreshed when apps are added or removed.
 * Icons load only for rows on screen and are kept as small bitmaps in a tiny cache.
 */
object Apps {
    @Volatile var list: List<AppEntry> = emptyList(); private set
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    /** Icons are drawn once at one size and kept up to about 6 MB; the oldest drop out first. */
    private val iconCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    @Volatile private var iconLook = ""
    private val iconPx get() = (52 * App.ctx.resources.displayMetrics.density).toInt()
    private val counts get() = App.ctx.getSharedPreferences("counts", Context.MODE_PRIVATE)
    private val la get() = App.ctx.getSystemService(LauncherApps::class.java)
    private var watching = false

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun loadAsync(done: (() -> Unit)? = null) = io.execute { loadNow(); if (done != null) main.post(done) }

    fun ensureLoaded() { if (list.isEmpty()) loadNow() }

    @Synchronized
    private fun loadNow() {
        val out = ArrayList<AppEntry>()
        val self = App.ctx.packageName
        for (user in la.profiles) {
            // A locked Private Space stays invisible, like on the stock home screen.
            if (Profiles.isPrivate(user) && Profiles.isQuiet(user)) continue
            for (info in la.getActivityList(null, user)) {
                val ai = info.applicationInfo
                if (ai.packageName == self) continue
                out += AppEntry(
                    info.label.toString(), ai.packageName, info.componentName.className, user,
                    ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    ai.category == ApplicationInfo.CATEGORY_GAME,
                    ai.category,
                )
            }
        }
        out.sortBy { it.norm }
        list = out
        if (!watching) {
            watching = true
            main.post {
                la.registerCallback(object : LauncherApps.Callback() {
                    override fun onPackageRemoved(p: String, u: UserHandle) = refresh(p)
                    override fun onPackageAdded(p: String, u: UserHandle) = refresh(p)
                    override fun onPackageChanged(p: String, u: UserHandle) = refresh(p)
                    override fun onPackagesAvailable(p: Array<String>, u: UserHandle, r: Boolean) = refresh(null)
                    override fun onPackagesUnavailable(p: Array<String>, u: UserHandle, r: Boolean) = refresh(null)
                    override fun onPackagesSuspended(p: Array<String>, u: UserHandle) = refresh(null)
                    override fun onPackagesUnsuspended(p: Array<String>, u: UserHandle) = refresh(null)
                    override fun onShortcutsChanged(p: String, s: MutableList<android.content.pm.ShortcutInfo>, u: UserHandle) = Pins.invalidate()
                })
            }
        }
    }

    private fun refresh(pkg: String?) {
        if (pkg != null) iconCache.snapshot().keys.filter { it.startsWith("$pkg/") }.forEach { iconCache.remove(it) }
        Pins.invalidate()
        loadAsync()
    }

    /** Work profile or Private Space switched on or off. */
    fun reload() = refresh(null)

    /** Android is short on memory: drop the icon pictures (they reload when search opens). */
    /** The icons on Home right now. Kept when you leave Home (about 100 KB each), so Home comes back already drawn. */
    @Volatile var homeKeys: List<String> = emptyList()

    fun trimIcons(keepHome: Boolean = false) {
        val kept = if (keepHome) homeKeys.mapNotNull { k -> iconCache.get(k)?.let { k to it } } else emptyList()
        iconCache.evictAll(); Pins.invalidate()
        kept.forEach { (k, b) -> iconCache.put(k, b) }
    }

    fun count(e: AppEntry): Int = counts.getInt(e.key, 0)

    /** Most-used apps, for the row shown before typing. */
    fun top(n: Int): List<AppEntry> {
        val hidden = Lists.hidden()
        val l = list.filter { it.pkg !in hidden }
        val used = l.filter { count(it) > 0 }.sortedByDescending { count(it) }
        // Before anything has been used, start with your own apps, then the phone's built-in ones.
        return (used + l.filter { !it.system } + l).distinctBy { it.pkg }.take(n)
    }

    /**
     * Ranks matches: name starts with the text, then a word starts with it, then initials
     * ("gm" finds Google Maps), then anywhere in the name. Often-used apps get a small boost.
     */
    fun search(query: String, limit: Int = 8): List<AppEntry> {
        val q = normalize(query.trim())
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<AppEntry, Int>>()
        val hidden = Lists.hidden()
        for (e in list) {
            if (e.pkg in hidden) continue
            val base = when {
                e.norm.startsWith(q) -> 1000
                e.words.any { it.startsWith(q) } -> 800
                q.length >= 2 && e.initials.startsWith(q) -> 600
                e.norm.contains(q) -> 400
                e.pkg.contains(q) && q.length >= 3 -> 100
                else -> continue
            }
            scored += e to (base + minOf(count(e), 150))
        }
        return scored.sortedWith(compareByDescending<Pair<AppEntry, Int>> { it.second }.thenBy { it.first.norm })
            .take(limit).map { it.first }
    }

    /** Opens the app. A paused app (Study, Survival) only opens with [force] ("Open anyway"). Returns false if paused. */
    fun launch(ctx: Context, e: AppEntry, bounds: Rect? = null, force: Boolean = false): Boolean {
        if (!force && Lists.isPaused(e.pkg)) return false
        if (force && Shell.ready) Shell.run("cmd package unsuspend --user 0 ${e.pkg}")
        counts.edit().putInt(e.key, count(e) + 1).apply()
        if (e.isGame) ModeEngine.onGameLaunch(e.pkg)
        val opts = openOptions(ctx)
        try {
            la.startMainActivity(android.content.ComponentName(e.pkg, e.cls), e.user, bounds, opts)
        } catch (_: Exception) {
            ctx.packageManager.getLaunchIntentForPackage(e.pkg)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts) }
        }
        return true
    }

    /** Instant opening: a 120 ms fade instead of Android's slower zoom (Settings → Speed). */
    fun openOptions(ctx: Context): android.os.Bundle? = if (App.prefs.getBoolean("fast_open", true))
        android.app.ActivityOptions.makeCustomAnimation(ctx, R.anim.open_fast, R.anim.stay).toBundle() else null

    fun openInfo(ctx: Context, e: AppEntry) {
        la.startAppDetailsActivity(android.content.ComponentName(e.pkg, e.cls), e.user, null, null)
    }

    fun uninstall(ctx: Context, e: AppEntry) {
        ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Puts the app icon into [view], loading it off the main thread the first time. [sizePx] is unused: one size fits all views. */
    @Suppress("UNUSED_PARAMETER")
    fun bindIcon(view: ImageView, e: AppEntry, sizePx: Int = 0) {
        view.tag = e.key
        val look = IconLook.key() + "/" + iconPx // a new display size draws them again too
        if (look != iconLook) { iconCache.evictAll(); iconLook = look } // shape, style or tint changed: draw again
        val hit = iconCache.get(e.key)
        if (hit != null) { view.setImageBitmap(hit); return }
        view.setImageDrawable(null)
        io.execute {
            val bmp = runCatching {
                val info = la.resolveActivity(Intent(Intent.ACTION_MAIN).setClassName(e.pkg, e.cls), e.user)
                val styled = IconLook.draw(info.getIcon(0), iconPx)
                if (e.user == android.os.Process.myUserHandle()) styled
                else iconBitmap(App.ctx.packageManager.getUserBadgedIcon(BitmapDrawable(App.ctx.resources, styled), e.user), iconPx)
            }.getOrNull() ?: return@execute
            if (iconLook != look) return@execute // the look changed while drawing: the next bind draws it fresh
            iconCache.put(e.key, bmp)
            main.post { if (view.tag == e.key) view.setImageBitmap(bmp) }
        }
    }

    /** The app's own icon, unstyled (call off the main thread). */
    fun rawIcon(e: AppEntry): Drawable? = runCatching {
        la.resolveActivity(Intent(Intent.ACTION_MAIN).setClassName(e.pkg, e.cls), e.user).getIcon(0)
    }.getOrNull()

    fun iconBitmap(d: Drawable, size: Int): Bitmap {
        if (d is BitmapDrawable && d.bitmap.width == size) return d.bitmap
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        return b
    }
}

/** App lists that modes use. Each can be edited in Mode settings; these are the starting picks. */
object Lists {
    /** Social and video apps most people find distracting. Only ones you have installed are used. */
    val DISTRACTING = setOf(
        "com.instagram.android", "com.instagram.lite", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically.go", "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
        "com.snapchat.android", "com.reddit.frontpage", "com.google.android.youtube", "com.netflix.mediaclient",
        "com.pinterest", "com.tumblr", "tv.twitch.android.app", "com.discord", "com.google.android.apps.youtube.music",
        "com.spotify.music", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus", "com.threads.android",
        "com.instagram.barcelona", "com.vkontakte.android", "com.linkedin.android", "com.bereal.ft",
    )

    private val p get() = App.prefs
    private fun installed(): Set<String> { Apps.ensureLoaded(); return Apps.list.map { it.pkg }.toSet() }

    fun get(key: String, default: () -> Set<String>): Set<String> = p.getStringSet(key, null) ?: default()
    fun set(key: String, v: Set<String>) { p.edit().putStringSet(key, HashSet(v)).apply(); invalidatePaused() }

    fun isGame(e: AppEntry): Boolean {
        val added = p.getStringSet("games_added", emptySet())!!
        val removed = p.getStringSet("games_removed", emptySet())!!
        return e.pkg in added || (e.categoryGame && e.pkg !in removed)
    }

    fun setGame(pkg: String, game: Boolean) {
        val added = HashSet(p.getStringSet("games_added", emptySet())!!)
        val removed = HashSet(p.getStringSet("games_removed", emptySet())!!)
        if (game) { added += pkg; removed -= pkg } else { added -= pkg; removed += pkg }
        p.edit().putStringSet("games_added", added).putStringSet("games_removed", removed).apply()
    }

    fun studyDefault(): Set<String> {
        Apps.ensureLoaded()
        return DISTRACTING.intersect(installed()) + Apps.list.filter { it.isGame }.map { it.pkg }
    }

    fun study(): Set<String> = get(KEY_STUDY) { studyDefault() }
    fun backgroundBlock(): Set<String> = get(KEY_BG_MODE) { DISTRACTING.intersect(installed()) }
    fun survivalAllow(): Set<String> = get(KEY_SURVIVAL_ALLOW) { emptySet() }
    fun hidden(): Set<String> = get(KEY_HIDDEN) { emptySet() }

    /** Apps that must keep working in Survival, whatever the user picked. */
    fun essentials(): Set<String> {
        val ctx = App.ctx
        val s = HashSet<String>()
        s += ctx.packageName
        s += Shell.SHIZUKU_PKG
        s += "com.google.android.apps.maps"
        runCatching { ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage?.let { s += it } }
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx)?.let { s += it } }
        runCatching {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { s += it }
        }
        return s
    }

    /** Survival pauses every app you installed except the basics and your allowed list. System apps are left alone. */
    fun survivalTargets(): Set<String> {
        Apps.ensureLoaded()
        val keep = essentials() + survivalAllow()
        return Apps.list.filter { !it.system && it.pkg !in keep }.map { it.pkg }.toSet()
    }

    @Volatile private var pausedCache: Pair<String, Set<String>>? = null

    /** Apps paused right now by Study or Survival. Umbra's search greys them out; with Extra power Android pauses them too. */
    fun paused(): Set<String> {
        val m = ModeEngine.current
        pausedCache?.let { if (it.first == m.key) return it.second }
        val set = when {
            m == Mode.STUDY && m.isOn(Tweak.PAUSE_DISTRACTING) -> study()
            m == Mode.SURVIVAL && m.isOn(Tweak.ONLY_ESSENTIALS) -> survivalTargets()
            else -> emptySet()
        }
        pausedCache = m.key to set
        return set
    }

    fun isPaused(pkg: String) = pkg in paused()
    fun invalidatePaused() { pausedCache = null }

    const val KEY_HIDDEN = "list_hidden"
    const val KEY_STUDY = "list_study"
    const val KEY_BG_MODE = "list_bg_mode"
    const val KEY_SURVIVAL_ALLOW = "list_survival_allow"
    const val KEY_BG_ALWAYS = "list_bg_always"
    const val KEY_FREEZE = "list_freeze"
}
