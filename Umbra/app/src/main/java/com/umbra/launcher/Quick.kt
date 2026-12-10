package com.umbra.launcher

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AlertDialog
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Toast
import kotlin.math.abs

/**
 * Pinned apps (the Quick apps page, swipe left on Home) and shortcuts: the ones apps offer on hold
 * (a Messenger chat, Maps "Home") and the ones other apps add with "Add to home screen".
 */
object Pins {
    private val p get() = App.prefs
    private val la get() = App.ctx.getSystemService(LauncherApps::class.java)
    private val um get() = App.ctx.getSystemService(UserManager::class.java)
    @Volatile private var pinnedShortcuts: List<ShortcutInfo>? = null

    fun id(e: AppEntry) = "${e.key}#${um.getSerialNumberForUser(e.user)}"
    private fun ids(): List<String> = p.getString("pinned", "").orEmpty().split(',').filter { it.isNotBlank() }
    private fun save(l: List<String>) = p.edit().putString("pinned", l.joinToString(",")).apply()

    fun isPinned(e: AppEntry) = id(e) in ids()
    fun toggle(e: AppEntry) { val l = ids().toMutableList(); val i = id(e); if (!l.remove(i)) l += i; save(l) }
    fun moveFirst(e: AppEntry) { val l = ids().toMutableList(); val i = id(e); l.remove(i); l.add(0, i); save(l) }

    /** Your pinned apps in your order. Apps that were removed simply drop out. */
    fun apps(): List<AppEntry> {
        val byId = Apps.list.associateBy { id(it) }
        return ids().mapNotNull { byId[it] }
    }

    private fun canUseShortcuts() = runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)

    /** What the app offers on hold: recent chats and contacts first, then its fixed shortcuts. */
    fun appShortcuts(e: AppEntry): List<ShortcutInfo> {
        if (!canUseShortcuts()) return emptyList()
        var flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
        if (Build.VERSION.SDK_INT >= 30) flags = flags or LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
        val q = LauncherApps.ShortcutQuery().setPackage(e.pkg).setActivity(ComponentName(e.pkg, e.cls)).setQueryFlags(flags)
        return runCatching { la.getShortcuts(q, e.user).orEmpty() }.getOrDefault(emptyList())
            .filter { it.isEnabled }
            .sortedWith(compareBy<ShortcutInfo> { it.isDeclaredInManifest }.thenBy { it.rank })
            .take(4)
    }

    /** Shortcuts other apps added with "Add to home screen" (Chrome pages, Maps places, contacts). Android keeps them. */
    fun pinnedShortcuts(): List<ShortcutInfo> {
        pinnedShortcuts?.let { return it }
        if (!canUseShortcuts()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        val out = la.profiles.flatMap { u -> runCatching { la.getShortcuts(q, u).orEmpty() }.getOrDefault(emptyList()) }
            .filter { it.isEnabled }
        pinnedShortcuts = out
        return out
    }

    fun invalidate() { pinnedShortcuts = null }

    fun searchShortcuts(query: String): List<ShortcutInfo> {
        val q = Apps.normalize(query.trim())
        if (q.isEmpty()) return emptyList()
        return pinnedShortcuts().filter { Apps.normalize(label(it)).let { l -> l.startsWith(q) || l.contains(" $q") } }
    }

    fun label(s: ShortcutInfo): String = (s.shortLabel ?: s.longLabel ?: "").toString()

    fun icon(ctx: Context, s: ShortcutInfo, px: Int): Bitmap? = runCatching {
        la.getShortcutIconDrawable(s, ctx.resources.displayMetrics.densityDpi)?.let { Apps.iconBitmap(it, px) }
    }.getOrNull()

    fun start(a: Activity, s: ShortcutInfo) {
        runCatching { la.startShortcut(s, null, Apps.openOptions(a)) }
            .onFailure { Toast.makeText(a, "That shortcut doesn't work any more.", Toast.LENGTH_SHORT).show() }
    }

    /** Removes one added shortcut (Android keeps the rest pinned). */
    fun unpin(s: ShortcutInfo) {
        val keep = pinnedShortcuts().filter { it.`package` == s.`package` && it.userHandle == s.userHandle && it.id != s.id }.map { it.id }
        runCatching { la.pinShortcuts(s.`package`, keep, s.userHandle) }
        invalidate()
    }
}

/** Work profile and Private Space (Android 15+). Umbra is the home app, so Android lets it pause and wake them. */
object Profiles {
    private val um get() = App.ctx.getSystemService(UserManager::class.java)
    private val la get() = App.ctx.getSystemService(LauncherApps::class.java)

    fun isQuiet(u: UserHandle) = u != Process.myUserHandle() && runCatching { um.isQuietModeEnabled(u) }.getOrDefault(false)

    fun isPrivate(u: UserHandle): Boolean = Build.VERSION.SDK_INT >= 35 && u != Process.myUserHandle() &&
        runCatching { la.getLauncherUserInfo(u)?.userType == UserManager.USER_TYPE_PROFILE_PRIVATE }.getOrDefault(false)

    /** " · work" or " · private" after an app's name, so two copies of one app can be told apart. */
    fun tag(u: UserHandle): String = when {
        u == Process.myUserHandle() -> ""
        isPrivate(u) -> " · private"
        else -> " · work"
    }

    fun others(): List<UserHandle> = runCatching { la.profiles.filter { it != Process.myUserHandle() } }.getOrDefault(emptyList())
    fun privateUser(): UserHandle? = others().firstOrNull { isPrivate(it) }
    fun workUser(): UserHandle? = others().firstOrNull { !isPrivate(it) }

    /** Unlocking Private Space shows Android's own lock screen first. */
    fun setQuiet(u: UserHandle, quiet: Boolean) = runCatching { um.requestQuietModeEnabled(quiet, u) }.getOrDefault(false)
}

/** Opening apps and the hold menu, shared by search and the Quick apps page. */
object AppMenu {
    fun open(a: Activity, e: AppEntry, force: Boolean = false): Boolean {
        if (Profiles.isQuiet(e.user)) {
            val private = Profiles.isPrivate(e.user)
            AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(if (private) "Private space is locked" else "Work apps are paused")
                .setPositiveButton(if (private) "Unlock" else "Turn on") { _, _ -> Profiles.setQuiet(e.user, false) }
                .setNegativeButton("Cancel", null).show()
            return false
        }
        if (!Apps.launch(a, e, force = force)) {
            Toast.makeText(a, "Paused until ${ModeEngine.current.short} ends", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    fun show(a: Activity, anchor: View, e: AppEntry, onChanged: () -> Unit) {
        val shortcuts = Pins.appShortcuts(e)
        val px = a.dp(24)
        PopupMenu(a, anchor).apply {
            if (Build.VERSION.SDK_INT >= 29) setForceShowIcon(true)
            shortcuts.forEachIndexed { i, s ->
                menu.add(0, 100 + i, i, Pins.label(s)).apply {
                    Pins.icon(a, s, px)?.let { icon = BitmapDrawable(a.resources, it) }
                }
            }
            val o = 10
            menu.add(1, 1, o, if (Pins.isPinned(e)) "Unpin from Quick apps" else "Pin to Quick apps")
            if (Lists.isPaused(e.pkg)) menu.add(1, 4, o + 1, "Open anyway")
            menu.add(1, 2, o + 2, "App info")
            menu.add(1, 3, o + 3, if (e.isGame) "Don't treat as a game" else "Treat as a game (auto Game mode)")
            menu.add(1, 5, o + 4, "Hide from search")
            menu.add(1, 6, o + 5, "Uninstall")
            setOnMenuItemClickListener {
                when (val id = it.itemId) {
                    1 -> { Pins.toggle(e); onChanged() }
                    2 -> Apps.openInfo(a, e)
                    3 -> Lists.setGame(e.pkg, !e.isGame)
                    4 -> open(a, e, force = true)
                    5 -> {
                        Lists.set(Lists.KEY_HIDDEN, Lists.hidden() + e.pkg); onChanged()
                        Toast.makeText(a, "Hidden. Bring it back in Settings → Hidden apps.", Toast.LENGTH_SHORT).show()
                    }
                    6 -> Apps.uninstall(a, e)
                    else -> shortcuts.getOrNull(id - 100)?.let { s -> Pins.start(a, s) }
                }
                true
            }
            show()
        }
    }

    fun webSearch(a: Activity, q: String) {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!a.startSafe(i)) a.startSafe(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Swipe left on Home: pages you swipe through sideways. The first is Quick apps (your pinned apps and added shortcuts),
 * then every app, sorted into groups like the iPhone's App Library, or A to Z (Settings → Look).
 * Only the page you see and its neighbours hold icons, so memory stays small however many apps you have.
 */
class PinnedLayer(private val a: Activity, private val onClose: () -> Unit) {
    val view = FrameLayout(a)
    private val pager = Pager(a, onPage = { onPage(it) }, onPullPastStart = { onClose() })
    private val dots = a.hbox(Gravity.CENTER)
    private val col = a.vbox()
    private val quick = ScrollView(a).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
    private val holders = ArrayList<FrameLayout>()
    private val makers = ArrayList<() -> View>()
    private var group: View? = null
    var isOpen = false; private set
    private val iconPx = a.dp(52)

    init {
        view.setBackgroundColor(Ui.BG)
        view.visibility = View.GONE
        view.isClickable = true
        col.setPadding(a.dp(16), a.dp(24), a.dp(16), a.dp(24))
        quick.addView(col)
        view.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH).apply { bottomMargin = a.dp(30) })
        view.addView(dots, FrameLayout.LayoutParams(MATCH, a.dp(30), Gravity.BOTTOM))
    }

    fun open() {
        isOpen = true
        build()
        pager.show(0, false)
        onPage(0)
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.translationX = a.dpf(60)
        view.animate().alpha(1f).translationX(0f).setDuration(200).setInterpolator(Ui.EASE).start()
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        isOpen = false
        closeGroup(false)
        val done = { view.visibility = View.GONE; holders.forEach { it.removeAllViews() } } // let go of the icons
        if (!animate) { done(); return }
        view.animate().alpha(0f).translationX(a.dpf(60)).setDuration(160).withEndAction(done).start()
    }

    /** Back: closes an open group first. Returns false when there was nothing to close here. */
    fun back(): Boolean { if (group == null) return false; closeGroup(true); return true }

    fun refresh() { if (isOpen) { val at = pager.page; build(); pager.show(at, false); onPage(pager.page) } }

    private fun build() {
        buildQuick()
        pager.removeAllViews()
        holders.clear(); makers.clear()
        pager.addView(quick)
        holders += FrameLayout(a); makers += { quick } // page 0 is always built
        Apps.ensureLoaded()
        val hidden = Lists.hidden()
        val apps = Apps.list.filter { it.pkg !in hidden }
        val usable = (if (view.height > 0) view.height - view.paddingTop - view.paddingBottom else a.resources.displayMetrics.heightPixels - a.dp(90)) - a.dp(30 + 24)
        if (App.prefs.getString("pages_sort", "groups") == "az") {
            val rows = maxOf(4, usable / a.dp(104))
            apps.chunked(4 * rows).forEach { slice -> addPage { a.appGrid(slice, 4, a.dp(20)) { refresh() } } }
        } else {
            val rows = maxOf(2, usable / a.dp(210))
            Groups.all(apps).chunked(2 * rows).forEach { slice -> addPage { groupsPage(slice) } }
        }
    }

    private fun addPage(make: () -> View) {
        val h = FrameLayout(a)
        pager.addView(h)
        holders += h; makers += make
    }

    /** Fill the page you're on and its neighbours; empty the rest. */
    private fun onPage(i: Int) {
        for (k in 1 until holders.size) {
            val h = holders[k]
            val near = abs(k - i) <= 1
            if (near && h.childCount == 0) h.addView(makers[k]().apply { setPadding(a.dp(12), a.dp(24), a.dp(12), 0) },
                FrameLayout.LayoutParams(MATCH, WRAP))
            if (!near && h.childCount > 0) h.removeAllViews()
        }
        dots.removeAllViews()
        if (holders.size > 1) holders.indices.forEach { k ->
            dots.addView(View(a).apply { background = a.pill(if (k == i) Ui.TEXT else 0x40FFFFFF) },
                LinearLayout.LayoutParams(a.dp(6), a.dp(6)).apply { setMargins(a.dp(4), 0, a.dp(4), 0) })
        }
    }

    // ---- groups (App Library style) ----

    private fun groupsPage(groups: List<Pair<String, List<AppEntry>>>): View = a.vbox().apply {
        groups.chunked(2).forEachIndexed { i, pair ->
            val row = a.hbox(Gravity.TOP)
            pair.forEach { (name, l) -> row.addView(groupCard(name, l), lp(0, WRAP, 1f).margins(l = a.dp(6), r = a.dp(6))) }
            if (pair.size == 1) row.addView(View(a), lp(0, 1, 1f).margins(l = a.dp(6), r = a.dp(6)))
            addView(row, lp().margins(t = if (i == 0) 0 else a.dp(18)))
        }
    }

    /** A card of four: three apps you can open right away, and the fourth spot opens the whole group when there are more. */
    private fun groupCard(name: String, l: List<AppEntry>): View = a.vbox(Gravity.CENTER_HORIZONTAL).apply {
        val card = a.vbox().apply { background = a.card(26); setPadding(a.dp(10), a.dp(12), a.dp(10), a.dp(12)) }
        val more = l.size > 4
        val shown: List<Any> = if (more) l.take(3) + listOf(l.drop(3)) else l.take(4)
        shown.chunked(2).forEach { pair ->
            val row = a.hbox(Gravity.CENTER)
            pair.forEach { item ->
                @Suppress("UNCHECKED_CAST")
                val cell = if (item is AppEntry) bigIcon(item) else cluster(name, l, item as List<AppEntry>)
                row.addView(cell, lp(0, a.dp(68), 1f))
            }
            if (pair.size == 1) row.addView(View(a), lp(0, a.dp(68), 1f))
            card.addView(row, lp())
        }
        if (shown.size <= 2) card.addView(View(a), lp(MATCH, a.dp(68))) // every card is two rows tall
        addView(card, lp())
        addView(a.text(name, 12f, Ui.DIM).apply { gravity = Gravity.CENTER; pressable { openGroup(name, l) } }, lp().margins(t = a.dp(8)))
    }

    private fun bigIcon(e: AppEntry): View = ImageView(a).apply {
        setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6))
        Apps.bindIcon(this, e)
        contentDescription = e.label
        if (Lists.isPaused(e.pkg) || Profiles.isQuiet(e.user)) alpha = 0.4f
        pressable(0.9f, onLong = { AppMenu.show(a, this, e) { refresh() } }) { AppMenu.open(a, e) }
    }

    /** Four tiny icons in one spot, like the iPhone. Tap for the whole group. */
    private fun cluster(name: String, all: List<AppEntry>, rest: List<AppEntry>): View = a.vbox(Gravity.CENTER).apply {
        rest.take(4).chunked(2).forEach { pair ->
            val r = a.hbox(Gravity.CENTER)
            pair.forEach { e -> r.addView(ImageView(a).apply { Apps.bindIcon(this, e) }, LinearLayout.LayoutParams(a.dp(24), a.dp(24)).apply { setMargins(a.dp(2), a.dp(2), a.dp(2), a.dp(2)) }) }
            addView(r)
        }
        contentDescription = "$name, ${all.size} apps"
        pressable(0.9f) { openGroup(name, all) }
    }

    private fun openGroup(name: String, l: List<AppEntry>) {
        closeGroup(false)
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; setBackgroundColor(Ui.BG); isClickable = true }
        val c = a.vbox().apply { setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(24)) }
        val head = a.hbox()
        head.addView(a.icon(R.drawable.ic_back, Ui.TEXT, 22).apply {
            layoutParams = LinearLayout.LayoutParams(a.dp(44), a.dp(44))
            setPadding(a.dp(11), a.dp(11), a.dp(11), a.dp(11))
            contentDescription = "Back"
            pressable { closeGroup(true) }
        })
        head.addView(a.text(name, 30f, Ui.TEXT, Ui.LIGHT).apply { letterSpacing = -0.02f }, lp(WRAP, WRAP).margins(l = a.dp(4)))
        c.addView(head, lp().margins(b = a.dp(18)))
        c.addView(a.appGrid(l, 4, a.dp(20)) { closeGroup(false); refresh() }, lp())
        scroll.addView(c)
        view.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        group = scroll
        scroll.alpha = 0f; scroll.scaleX = 0.94f; scroll.scaleY = 0.94f
        scroll.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(Ui.EASE).start()
    }

    private fun closeGroup(animate: Boolean) {
        val g = group ?: return
        group = null
        if (!animate) { view.removeView(g); return }
        g.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(150).withEndAction { view.removeView(g) }.start()
    }

    // ---- page 1: Quick apps ----

    private fun buildQuick() {
        col.removeAllViews()
        col.addView(a.text("Quick apps", 30f, Ui.TEXT, Ui.LIGHT).apply { letterSpacing = -0.02f }, lp().margins(l = a.dp(8), b = a.dp(18)))
        val pins = Pins.apps()
        val showing = if (pins.isEmpty()) Apps.top(8) else pins

        showing.chunked(4).forEach { rowApps ->
            val row = a.hbox()
            rowApps.forEach { e -> row.addView(tile(e), lp(0, a.dp(112), 1f).margins(l = a.dp(4), r = a.dp(4))) }
            repeat(4 - rowApps.size) { row.addView(View(a), lp(0, a.dp(112), 1f).margins(l = a.dp(4), r = a.dp(4))) }
            col.addView(row, lp().margins(b = a.dp(8)))
        }

        val added = Pins.pinnedShortcuts()
        if (added.isNotEmpty()) {
            col.addView(a.text("ADDED FROM OTHER APPS", 12f, Ui.FAINT, Ui.MEDIUM).apply { letterSpacing = 0.08f },
                lp().margins(t = a.dp(18), b = a.dp(10), l = a.dp(8)))
            val g = a.vbox().apply { background = a.card(20) }
            added.forEachIndexed { i, s ->
                if (i > 0) g.addView(a.divider())
                val r = a.hbox().apply { setPadding(a.dp(16), 0, a.dp(16), 0); minimumHeight = a.dp(58) }
                val ic = ImageView(a)
                Pins.icon(a, s, a.dp(32))?.let { ic.setImageBitmap(it) }
                r.addView(ic, LinearLayout.LayoutParams(a.dp(32), a.dp(32)))
                r.addView(a.text(Pins.label(s), 16f), lp(0, WRAP, 1f).margins(l = a.dp(14)))
                r.pressable(0.98f, onLong = {
                    PopupMenu(a, r).apply {
                        menu.add(0, 1, 0, "Remove")
                        setOnMenuItemClickListener { Pins.unpin(s); refresh(); true }
                        show()
                    }
                }) { Pins.start(a, s) }
                g.addView(r, lp())
            }
            col.addView(g, lp())
        }
    }

    private fun tile(e: AppEntry): View = a.vbox(Gravity.CENTER).apply {
        background = a.card(22)
        val ic = ImageView(a)
        addView(ic, LinearLayout.LayoutParams(iconPx, iconPx))
        Apps.bindIcon(ic, e, iconPx)
        addView(a.text(e.label, 12f, 0xFFC9C9CE.toInt()).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(a.dp(6), 0, a.dp(6), 0)
        }, lp(WRAP, WRAP).margins(t = a.dp(8)))
        if (Lists.isPaused(e.pkg) || Profiles.isQuiet(e.user)) alpha = 0.4f
        contentDescription = e.label
        pressable(onLong = { AppMenu.show(a, this, e) { refresh() } }) { AppMenu.open(a, e) }
    }
}

/** Accepts "Add to home screen" from other apps. Umbra has no icon grid, so they go to the Quick apps page and search. */
class PinRequestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val la = getSystemService(LauncherApps::class.java)
        val req = runCatching { la.getPinItemRequest(intent) }.getOrNull()
        if (req != null && req.isValid && req.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            if (runCatching { req.accept() }.getOrDefault(false)) {
                Pins.invalidate()
                Toast.makeText(this, "Added to Quick apps", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}

/** Double-tap Home to lock. Extra power if it's on; otherwise a tiny accessibility switch that only presses "lock". */
object Lock {
    fun enabled() = App.prefs.getBoolean("dtap_lock", true)
    fun ready() = Shell.ready || LockService.instance != null

    fun lock(a: Activity) {
        if (!enabled()) return
        if (Shell.ready) { App.bg.execute { Shell.run("input keyevent 223") }; return }
        val s = LockService.instance
        if (s != null) { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN); return }
        setup(a)
    }

    fun setup(a: Activity) {
        AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Double-tap to lock")
            .setMessage("Umbra needs one switch: Accessibility → Umbra → On. It doesn't read anything on your screen; it only presses the lock button for you.\n\n" +
                "On Realme, if the switch is greyed out: Settings → Apps → Umbra → ⋮ (top right) → Allow restricted settings, then try again.")
            .setPositiveButton("Open settings") { _, _ -> a.startSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNegativeButton("Turn off double-tap") { _, _ -> App.prefs.edit().putBoolean("dtap_lock", false).apply() }
            .show()
    }
}

/** Listens to nothing (no event types); exists only so Umbra may press "lock screen". */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object { @Volatile var instance: LockService? = null }
}
