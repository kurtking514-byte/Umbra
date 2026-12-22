package com.umbra.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextClock
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs

/**
 * Home: time, date and the mode circle. Search and the mode picker are layers inside this same
 * screen, so opening them never starts a new window (that's what makes them instant).
 */
class HomeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private var clock: SplitClock? = null
    private lateinit var backPill: TextView
    private lateinit var extras: FrameLayout
    private lateinit var todoBox: LinearLayout
    private var circle: ModeButton? = null
    private var modeLabel: TextView? = null
    private lateinit var search: SearchLayer
    private lateinit var picker: PickerLayer
    private lateinit var bubbles: BubbleLayer
    // Poster look
    private var poster = true
    private var look = ""
    private var glow: HaloView? = null
    private var bigTime: TextClock? = null
    private var bigTimePx = 0f
    private var line: View? = null
    private var lineColor = Ui.TEXT
    private var lineFade: android.animation.ValueAnimator? = null
    private var modeRow: View? = null
    private var modeName: TextView? = null
    private var modeBlurb: TextView? = null
    private var appTime: AppTimeCard? = null
    private lateinit var pinned: PinnedLayer
    private lateinit var widgets: WidgetLayer
    private lateinit var hint: View
    private lateinit var gestures: GestureDetector
    private var shownMode: Mode? = null
    private var charging = false
    private var live = false // in front, with its receivers on
    private val onModeChange: () -> Unit = { val before = shownMode; renderMode(animate = true); announce(before) }
    private var pickedMode: Mode? = null
    private var appsSlot: FrameLayout? = null
    private var appsShown: List<String>? = null
    private var todosShown: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        look = lookKey()
        poster = App.prefs.getString("home_style", "poster") == "poster"
        if (poster) buildPoster() else buildHome()
        search = SearchLayer(this) { closeLayers() }
        picker = PickerLayer(this, onPick = { m -> closeLayers(); ModeEngine.switchTo(m) }, onClose = { closeLayers() })
        pinned = PinnedLayer(this) { closeLayers() }
        widgets = WidgetLayer(this) { closeLayers() }
        bubbles = BubbleLayer(this, onPick = { m -> pickedMode = m; ModeEngine.switchTo(m) }, onDone = {})
        glow?.let { g ->
            root.addView(g, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        root.addView(home, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(pinned.view, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(widgets.view, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(search.view, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(picker.view, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(bubbles.view, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        edgeToEdge(home, extraTop = dp(14), extraBottom = dp(18))
        edgeToEdge(pinned.view, extraTop = dp(8))
        edgeToEdge(widgets.view, extraTop = dp(8))
        edgeToEdge(search.view, extraTop = dp(8), imeAware = true)
        edgeToEdge(picker.view, extraBottom = dp(12))

        watchBack()
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val sideways = abs(vx) > abs(vy) && abs(vx) > dpf(500)
                if (pinned.isOpen) {
                    if (sideways && vx > 0) { closeLayers(); return true }
                    return false
                }
                if (widgets.isOpen) {
                    if (sideways && vx < 0) { closeLayers(); return true }
                    return false
                }
                if (sideways) {
                    if (vx < 0) openPinned() else openWidgets()
                    return true
                }
                if (abs(vy) < dpf(500)) return false
                if (vy < 0) openSearch() else expandNotifications()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (pinned.isOpen || widgets.isOpen || !onEmptySpace(e)) return false
                Lock.lock(this@HomeActivity)
                return true
            }
        })

        renderMode(animate = false)
        home.rise(distanceDp = 10, durationMs = 380)
        Apps.loadAsync { shownMode?.let { buildPanel(it, animate = false) } }
    }

    private fun buildHome() {
        home = FitColumn(this) { fitClassic(it) }.apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(24), 0, dp(24), 0) }

        val top = hbox().apply { minimumHeight = dp(38) }
        backPill = makeBackPill()
        top.addView(backPill)
        home.addView(top, lp())

        home.addView(View(this), lp(1, 0, 0.5f))
        clock = SplitClock(this).also { home.addView(it, lp().margins(l = dp(8))) }
        extras = FrameLayout(this)
        home.addView(extras, lp().margins(t = dp(24)))
        home.addView(View(this), lp(1, 0, 1f))

        todoBox = vbox(Gravity.CENTER_HORIZONTAL)
        home.addView(todoBox, lp().margins(b = dp(6)))

        circle = ModeButton(this).also { c ->
            c.defaultFocusHighlightEnabled = false
            c.pressable(0.94f, onLong = { openSettings() }) { openPicker() }
            home.addView(c, lp(dp(168), dp(168)))
        }
        modeLabel = text("", 13f, Ui.DIM).also { home.addView(it, lp(WRAP, WRAP).margins(t = dp(2))) }

        hint = vbox(Gravity.CENTER_HORIZONTAL).apply {
            minimumHeight = dp(44)
            gravity = Gravity.CENTER
            addView(icon(R.drawable.ic_up, Ui.FAINT, 0).apply { layoutParams = LinearLayout.LayoutParams(dp(22), dp(12)) })
            addView(text("Swipe up to search · left for apps · right for widgets", 12f, Ui.FAINT), lp(WRAP, WRAP).margins(t = dp(4)))
            contentDescription = "Search apps"
            pressable { openSearch() }
        }
        home.addView(hint, lp(WRAP, WRAP).margins(t = dp(8)))
    }

    /** Small screens: a smaller clock first, then a smaller button, so the mode button is always whole. */
    private fun fitClassic(step: Int) {
        clock?.let {
            it.setScale(when (step) { 0 -> 1f; 1 -> 0.82f; 2 -> 0.68f; 3 -> 0.55f; else -> 0.42f })
            it.showDate(step < 4)
            it.visibility = if (step < 5) View.VISIBLE else View.GONE
        }
        (extras.layoutParams as LinearLayout.LayoutParams).topMargin = dp(if (step == 0) 24 else 12)
        hint.visibility = if (step < 3) View.VISIBLE else View.GONE
        circle?.layoutParams?.let { it.width = dp(if (step < 4) 168 else 128); it.height = it.width }
    }

    private fun makeBackPill() = text("", 13f, Ui.TEXT, Ui.MEDIUM).apply {
        background = pill(0xFF161618.toInt(), 100, Ui.LINE)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        visibility = View.GONE
        pressable { ModeEngine.endAuto() }
    }

    /** What the Home look depends on: if it changes in Settings, Home rebuilds itself. */
    private fun lookKey() = App.prefs.getString("home_style", "poster") + "/" + AppTime.enabled() + "/" + App.prefs.getString("halo", "strong") +
        "/" + App.prefs.getString("home_apps", "all") + "/" + IconLook.shape() + IconLook.style() + "/" + screenKey()

    /** Sizes are worked out once, so Home also rebuilds when the screen changes: display size, fold, tablet turn. */
    private fun screenKey() = resources.configuration.let { "${it.densityDpi}x${it.screenWidthDp}x${it.screenHeightDp}" }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Only while Home is in front. Behind a sideways game nothing is rebuilt; onResume checks again.
        if (live && lookKey() != look) root.post { if (live && lookKey() != look) recreate() }
    }

    /**
     * Poster look: day and date at the top, the app-time circle (or the mode's own panel), then at the bottom
     * a big time, a line in the mode's color and the mode's name. Tap the name for the bubble picker.
     */
    private fun buildPoster() {
        home = FitColumn(this) { fitPoster(it) }.apply { setPadding(dp(24), 0, dp(24), 0) }
        val top = hbox()
        top.addView(TextClock(this).apply {
            format12Hour = "EEEE"; format24Hour = "EEEE"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(Ui.DIM); typeface = Ui.REGULAR
        }, lp(0, WRAP, 1f))
        top.addView(TextClock(this).apply {
            format12Hour = "d MMMM"; format24Hour = "d MMMM"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(Ui.DIM); typeface = Ui.REGULAR
        }, lp(WRAP, WRAP))
        home.addView(top, lp().margins(t = dp(6)))
        backPill = makeBackPill()
        home.addView(backPill, lp(WRAP, WRAP).margins(t = dp(14)))
        extras = FrameLayout(this)
        home.addView(extras, lp().margins(t = dp(44)))
        home.addView(View(this), lp(1, 0, 1f))
        todoBox = vbox(Gravity.CENTER_HORIZONTAL)
        home.addView(todoBox, lp().margins(b = dp(18)))

        bigTimePx = minOf(dpf(150), (resources.displayMetrics.widthPixels - dp(48)) / 2.35f)
        bigTime = TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            letterSpacing = -0.05f; includeFontPadding = false; maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_PX, bigTimePx)
            setTextColor(Ui.TEXT)
        }
        home.addView(bigTime, lp(WRAP, WRAP).margins(l = -dp(4)))
        line = View(this).apply { background = pill(Ui.TEXT, 2) }
        home.addView(line, lp(MATCH, dp(2)).margins(t = dp(20)))

        modeName = text("", 52f, Ui.TEXT, Ui.SERIF).apply { maxLines = 1; letterSpacing = -0.01f }
        modeRow = hbox(Gravity.NO_GRAVITY).apply {
            isBaselineAligned = true
            addView(modeName, lp(0, WRAP, 1f))
            addView(text("change ↺", 13f, Ui.DIM).apply { setPadding(dp(16), dp(12), 0, dp(12)) }, lp(WRAP, WRAP))
            pressable(0.98f, onLong = { openSettings() }) { openPicker() }
        }
        home.addView(modeRow, lp().margins(t = dp(6)))
        modeBlurb = text("", 12f, Ui.DIM)
        home.addView(modeBlurb, lp())
        hint = text("Swipe up to search · left for apps · right for widgets", 11f, Ui.FAINT).apply {
            minHeight = dp(40); gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Search apps"
            pressable { openSearch() }
        }
        home.addView(hint, lp().margins(t = dp(10)))
        glow = HaloView(this)
    }

    /** Small screens: gives up space step by step, so the mode's name (the way to switch) is always on screen. */
    private fun fitPoster(step: Int) {
        (extras.layoutParams as LinearLayout.LayoutParams).topMargin = dp(if (step == 0) 44 else 16)
        hint.visibility = if (step < 2) View.VISIBLE else View.GONE
        val clock = bigTime ?: return
        clock.visibility = if (step < 4) View.VISIBLE else View.GONE
        val px = bigTimePx * when (step) { 0 -> 1f; 1 -> 0.82f; 2 -> 0.68f; else -> 0.5f }
        if (clock.textSize != px) clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
    }

    /** The halo in the mode's colours (Settings → Look → Halo). It drifts in once, then sits still. */
    private fun paintGlow(m: Mode, animate: Boolean) {
        val g = glow ?: return
        g.set(m, App.prefs.getString("halo", "strong") ?: "strong")
        if (!animate) return
        g.setLayerType(View.LAYER_TYPE_HARDWARE, null) // drawn once, then only moved while it drifts
        g.alpha = 0f; g.translationX = -dpf(30); g.translationY = dpf(40); g.scaleX = 0.85f; g.scaleY = 0.85f
        g.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(2600).setInterpolator(Ui.EASE)
            .withEndAction { g.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
    }

    private fun paintLine(c: Int, animate: Boolean) {
        val v = line ?: return
        lineFade?.cancel()
        if (!animate || c == lineColor) { lineColor = c; v.background = pill(c, 2); return }
        lineFade = android.animation.ValueAnimator.ofObject(android.animation.ArgbEvaluator(), lineColor, c).apply {
            duration = 450
            addUpdateListener { lineColor = it.animatedValue as Int; v.background = pill(lineColor, 2) }
            start()
        }
    }

    // ---- mode look ----

    private fun renderMode(animate: Boolean) {
        val m = ModeEngine.current
        val label = when {
            ModeEngine.reason != Reason.MANUAL && m != Mode.DAILY -> "${m.label} · auto"
            else -> m.label
        }
        modeLabel?.text = label
        circle?.setMode(m, animate && shownMode != null)
        val dim = m == Mode.SLEEP || m == Mode.SURVIVAL
        clock?.setMode(m.color, dim, animate && shownMode != null)
        modeName?.text = if (m.isGame) "Game" else m.label
        modeBlurb?.text = (if (ModeEngine.reason != Reason.MANUAL && m != Mode.DAILY) "Automatic · " else "") +
            (if (m.isGame) "${m.short} · " else "") + m.blurb
        modeRow?.contentDescription = "Mode: ${m.label}. Tap to change, hold for settings."
        bigTime?.setTextColor(if (dim) 0xFF8A8A90.toInt() else Ui.TEXT)
        paintLine(m.color, animate && shownMode != null)
        if (shownMode != m) {
            paintGlow(m, animate || shownMode == null)
            shownMode = m
            buildPanel(m, animate)
        }
        updateBackPill()
        renderTodos()
    }

    /**
     * The mode changed without the bubble picker (a game closed, Sleep started or ended, low battery, the "back to" pill):
     * play the same bubble moment, rising from the mode name. Poster look only.
     */
    private fun announce(before: Mode?) {
        val m = ModeEngine.current
        if (before == null || before == m || !poster) return
        if (pickedMode == m) { pickedMode = null; return }
        pickedMode = null
        if (search.isOpen || pinned.isOpen) return
        val name = modeName ?: return
        val at = IntArray(2); val base = IntArray(2)
        name.getLocationInWindow(at); bubbles.view.getLocationInWindow(base)
        val cx = at[0] - base[0] + dpf(60); val cy = at[1] - base[1] + name.height / 2f
        bubbles.announce(m, back = ModeEngine.reason == Reason.MANUAL, cx = cx, cy = cy)
    }

    /**
     * "Finish up" row: things Android doesn't let Umbra switch by itself. One tap opens the right Android page;
     * each pill disappears once it's done. Hold the title to dismiss them all.
     */
    private fun renderTodos() {
        val items = Todo.open()
        val key = ModeEngine.current.name + items.joinToString()
        if (key == todosShown) return
        todosShown = key
        todoBox.removeAllViews()
        if (items.isEmpty()) { todoBox.visibility = View.GONE; return }
        todoBox.visibility = View.VISIBLE
        val m = ModeEngine.current
        val title = if (items.all { it.startsWith("PERM_") }) "Allow once so ${m.short} can work"
            else if (m == Mode.DAILY) "Tap to put back" else "Tap to finish ${m.short}"
        todoBox.addView(text(title, 12f, Ui.FAINT).apply {
            setOnLongClickListener { Todo.clear(); renderTodos(); true }
        }, lp(WRAP, WRAP).margins(b = dp(8)))
        val row = hbox(Gravity.CENTER)
        val scroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(row)
        }
        for (item in items) {
            row.addView(text("${Todo.label(item)}  ›", 13f, Ui.TEXT, Ui.MEDIUM).apply {
                background = pill(0xFF161618.toInt(), 100, withAlpha(m.color, 0x55))
                setPadding(dp(14), dp(10), dp(14), dp(10))
                pressable {
                    Todo.markTapped(item)
                    if (!startSafe(Todo.intent(item))) startSafe(Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            }, lp(WRAP, WRAP).margins(l = dp(4), r = dp(4)))
        }
        todoBox.addView(scroll, lp(WRAP, WRAP))
    }

    /** Android's pop-ups (Internet, Bluetooth) float over Home without pausing it: re-check the finish-up row when they close. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && todoBox.childCount > 0) renderTodos()
    }

    /** A permission asked for by the finish-up row was just allowed: apply the mode again so it takes effect. */
    private fun checkNewPermissions() {
        val asked = Todo.list().filter { it.startsWith("PERM_") }
        if (asked.isNotEmpty() && asked.all { Todo.isDone(it) }) {
            asked.forEach { Todo.remove(it) }
            ModeEngine.reapply()
        }
    }

    private fun buildExtras(m: Mode): View? = when (m) {
        Mode.STUDY -> StudyTimer(this, m.color).view
        Mode.TRAVEL -> vbox().apply {
            val cam = hbox(Gravity.CENTER).apply {
                background = card(24)
                minimumHeight = dp(112)
                addView(icon(R.drawable.ic_camera, m.color, 30))
                addView(text("Camera", 20f, Ui.TEXT, Ui.LIGHT), lp(WRAP, WRAP).margins(l = dp(14)))
                pressable(0.97f) { openCamera() }
            }
            addView(cam, lp())
            val row = hbox()
            row.addView(tile(R.drawable.ic_map, "Maps", m.color) { openMaps() }, lp(0, dp(84), 1f).margins(r = dp(5)))
            row.addView(tile(R.drawable.ic_translate, "Translate", m.color) { openPackage("com.google.android.apps.translate") }, lp(0, dp(84), 1f).margins(l = dp(5)))
            addView(row, lp().margins(t = dp(10)))
        }
        Mode.SURVIVAL -> hbox().apply {
            addView(tile(R.drawable.ic_phone, "Phone", m.color) { startSafe(Intent(Intent.ACTION_DIAL)) }, lp(0, dp(92), 1f).margins(r = dp(5)))
            addView(tile(R.drawable.ic_message, "Messages", m.color) { openMessages() }, lp(0, dp(92), 1f).margins(l = dp(5), r = dp(5)))
            addView(tile(R.drawable.ic_map, "Maps", m.color) { openMaps() }, lp(0, dp(92), 1f).margins(l = dp(5)))
        }
        else -> null
    }

    /**
     * Under the date: the mode's own panel (Study timer, Travel and Survival tiles) or the app-time circle,
     * then the mode's apps: your games in Game (instead of the circle), video apps in Watch, your most used in Daily.
     */
    private fun buildPanel(m: Mode, animate: Boolean) {
        extras.removeAllViews()
        val apps = modeAppList(m)
        val box = vbox()
        val panel = buildExtras(m) ?: if (poster && AppTime.enabled() && !(m.isGame && apps.isNotEmpty())) appTimeCard().view else null
        panel?.let { v -> (v.parent as? ViewGroup)?.removeView(v); box.addView(v, lp()) }
        val slot = FrameLayout(this)
        appsSlot = slot
        box.addView(slot, lp())
        fillApps(m, apps)
        if (box.childCount > 1 || slot.childCount > 0) { extras.addView(box); if (animate) box.rise(80) }
        if (panel != null && panel === appTime?.view) appTime?.refresh()
        clock?.setCompact(extras.childCount > 0)
    }

    /** Settings → Look → Apps on Home: in every mode, only in Game, or never. */
    private fun modeAppList(m: Mode): List<AppEntry> {
        val show = App.prefs.getString("home_apps", "all")
        if (Apps.list.isEmpty() || show == "off" || (show == "games" && !m.isGame)) return emptyList()
        return ModeApps.forMode(m)
    }

    /** Only the app row is rebuilt when you come back (most-used order changes); the panel above keeps running. */
    private fun fillApps(m: Mode, apps: List<AppEntry> = modeAppList(m)) {
        val slot = appsSlot ?: return
        val keys = apps.map { it.key }
        if (keys == appsShown && slot.childCount > 0) return
        appsShown = keys; Apps.homeKeys = keys
        slot.removeAllViews()
        if (apps.isEmpty()) return
        val below = (slot.parent as? ViewGroup)?.indexOfChild(slot) ?: 0
        slot.addView(appGrid(apps, 4, dp(14)) { fillApps(ModeEngine.current) },
            FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = if (below > 0) dp(30) else 0 })
    }

    private fun appTimeCard(): AppTimeCard = appTime ?: AppTimeCard(this).also { appTime = it }

    private fun tile(iconRes: Int, label: String, tint: Int, onClick: () -> Unit): View = vbox(Gravity.CENTER).apply {
        background = card(20)
        addView(icon(iconRes, tint, 24))
        addView(text(label, 13f, Ui.TEXT), lp(WRAP, WRAP).margins(t = dp(10)))
        pressable { onClick() }
    }

    private fun updateBackPill() {
        val show = ModeEngine.current == Mode.SURVIVAL && ModeEngine.reason == Reason.SURVIVAL && charging
        backPill.text = "Charging · back to ${ModeEngine.returnTo.label}"
        backPill.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---- battery level for Survival mode (listens only while Home is visible; Android's status bar shows it) ----

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            ModeEngine.onBattery(level, charging)
            updateBackPill()
        }
    }

    override fun onResume() {
        super.onResume()
        if (lookKey() != look) { recreate(); return }
        live = true
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ModeEngine.listen(onModeChange)
        ModeEngine.onHomeShown()
        checkNewPermissions()
        val before = shownMode
        renderMode(animate = false)
        announce(before)
        if (!search.isOpen && !picker.isOpen) circle?.turn()
        if (appTime?.view?.parent != null) appTime?.refresh()
        // Setup isn't finished yet (e.g. picking Umbra as home closed it): bring it back.
        if (!App.prefs.getBoolean("setup_seen", false)) startActivity(Intent(this, SetupActivity::class.java))
    }

    override fun onPause() {
        super.onPause()
        if (!live) return
        live = false
        unregisterReceiver(batteryReceiver)
        ModeEngine.unlisten(onModeChange)
        search.hideKeyboard()
    }

    /** Back on Home from an app: everything is shown as it was, at once. Only the app row updates, and only if its order changed. */
    override fun onRestart() {
        super.onRestart()
        settleGlow()
        shownMode?.let { if (it == ModeEngine.current) fillApps(it) }
    }

    /** Ends a halo drift that was cut short by opening an app, so the halo is fully there on return. */
    private fun settleGlow() {
        val g = glow ?: return
        g.animate().cancel()
        g.alpha = 1f; g.translationX = 0f; g.translationY = 0f; g.scaleX = 1f; g.scaleY = 1f
        g.setLayerType(View.LAYER_TYPE_NONE, null)
    }

    override fun onStop() {
        super.onStop()
        closeLayers(animate = false)
    }

    /** Pressing Home while already home closes whatever is open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeLayers()
    }

    /** Double-tap to lock only counts on empty space, not on the circle, the finish-up row or a mode's tiles. */
    private fun onEmptySpace(e: MotionEvent): Boolean {
        val r = android.graphics.Rect()
        return listOfNotNull(circle, todoBox, extras, backPill, hint, modeLabel, modeRow).none { v ->
            v.visibility == View.VISIBLE && v.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt())
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!search.isOpen && !picker.isOpen && !bubbles.isOpen && !pinned.isOpen) gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // ---- layers ----

    private fun openSearch() {
        if (search.isOpen) return
        picker.close(false); bubbles.close(false)
        search.open()
    }

    private fun openWidgets() {
        if (widgets.isOpen) return
        search.close(false); picker.close(false); bubbles.close(false); pinned.close(false)
        widgets.open()
    }

    /** A widget's "allow" or setup screen finished. */
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (widgets.onResult(requestCode, resultCode == RESULT_OK)) return
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    }

    private fun openPinned() {
        if (pinned.isOpen) return
        search.close(false); picker.close(false); bubbles.close(false)
        pinned.open()
    }

    private fun openPicker() {
        if (pickerStyle() == "bubbles") bubbles.open() else picker.open()
    }

    /** Bubbles or Bento (Settings → Look). Poster starts with Bubbles, Classic with Bento. */
    private fun pickerStyle() = App.prefs.getString("picker_style", null) ?: if (poster) "bubbles" else "bento"

    private fun closeLayers(animate: Boolean = true) {
        search.close(animate)
        picker.close(animate)
        bubbles.close(animate)
        pinned.close(animate)
        widgets.close(animate)
    }

    @SuppressLint("GestureBackNavigation") // Android 12 and older; newer ones use watchBack
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (bubbles.isOpen && bubbles.back()) return
        if (pinned.isOpen && pinned.back()) return
        if (widgets.isOpen && widgets.back()) return
        if (search.isOpen || picker.isOpen || pinned.isOpen || bubbles.isOpen || widgets.isOpen) closeLayers()
    }

    /**
     * Android 13+ handles Back with callbacks. Umbra always listens: without one, Back on an empty Home
     * makes Android close Home and build it again from nothing.
     */
    private fun watchBack() {
        if (Build.VERSION.SDK_INT < 33) return
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback { goBack() })
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    @SuppressLint("WrongConstant")
    private fun expandNotifications() {
        runCatching {
            val sb = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        }
    }

    // ---- shortcuts used by mode homes ----

    private fun startSafe(i: Intent): Boolean = try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }

    private fun openCamera() {
        if (!startSafe(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) startSafe(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
    }

    private fun openMaps() {
        if (!openPackage("com.google.android.apps.maps", fallbackToStore = false)) startSafe(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
    }

    private fun openMessages() {
        val i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING)
        if (!startSafe(i)) startSafe(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
    }

    private fun openPackage(pkg: String, fallbackToStore: Boolean = true): Boolean {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) return startSafe(i)
        if (fallbackToStore) startSafe(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        return false
    }
}

/** Study home: a focus timer that survives the screen turning off (it stores the end time, not a ticking counter). */
class StudyTimer(private val a: Activity, accent: Int) {
    private val ring = TimerRing(a, accent)
    private val total = App.prefs.getInt("focus_minutes", 25) * 60_000L
    val view: View

    private val tick = object : Runnable {
        override fun run() { render(); if (running()) ring.postDelayed(this, 1000) }
    }

    init {
        val col = a.vbox(Gravity.CENTER_HORIZONTAL)
        col.addView(ring, lp(a.dp(196), a.dp(196)))
        val paused = Lists.study().size
        col.addView(a.text("$paused apps paused · hold the ring to reset", 12f, Ui.FAINT), lp(WRAP, WRAP).margins(t = a.dp(10)))
        ring.pressable(0.97f, onLong = { reset() }) { toggle() }
        ring.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { tick.run() }
            override fun onViewDetachedFromWindow(v: View) { ring.removeCallbacks(tick) }
        })
        view = col
        render()
    }

    private fun running() = App.prefs.getLong("timer_end", 0) > System.currentTimeMillis()
    private fun left(): Long {
        val end = App.prefs.getLong("timer_end", 0)
        return if (end > 0) (end - System.currentTimeMillis()).coerceAtLeast(0) else App.prefs.getLong("timer_left", total)
    }

    private fun toggle() {
        val p = App.prefs.edit()
        if (running()) {
            p.putLong("timer_left", left()).remove("timer_end").apply()
            Schedule.timer(a, null)
        } else {
            var l = left(); if (l <= 0) l = total
            val end = System.currentTimeMillis() + l
            p.putLong("timer_end", end).apply()
            Schedule.timer(a, end)
            if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            ring.post(tick)
        }
        render()
    }

    private fun reset() {
        App.prefs.edit().remove("timer_end").putLong("timer_left", total).apply()
        Schedule.timer(a, null)
        render()
    }

    private fun render() {
        val l = left()
        val s = (l + 999) / 1000
        ring.label = "%d:%02d".format(s / 60, s % 60)
        ring.progress = 1f - l.toFloat() / total
        ring.sub = when { running() -> "Focusing · tap to pause"; l in 1 until total -> "Paused · tap to go on"; l <= 0 -> "Done · tap for another"; else -> "Tap to start" }
    }
}

/** Search layer: keyboard opens at once, results update as you type, Enter opens the top match. */
class SearchLayer(private val a: Activity, private val onClose: () -> Unit) {
    val view: LinearLayout = a.vbox()
    private val field = EditText(a)
    private val heading = a.text("Most used", 13f, Ui.DIM)
    private val topRow = a.hbox()
    private val results = a.vbox()
    private val empty = a.text("No app called that.", 14f, Ui.DIM)
    private val web = a.text("", 14f, Ui.TEXT, Ui.MEDIUM)
    private val own = a.text("Umbra settings  ›", 14f, Ui.TEXT, Ui.MEDIUM)
    private val profileRow = a.hbox(Gravity.CENTER_HORIZONTAL)
    private val rows = ArrayList<Pair<LinearLayout, ImageView>>()
    private var shown: List<AppEntry> = emptyList()
    private var shownShortcuts: List<android.content.pm.ShortcutInfo> = emptyList()
    var isOpen = false; private set
    private val iconPx = a.dp(36)

    init {
        view.setBackgroundColor(Ui.BG)
        view.visibility = View.GONE
        view.isClickable = true // swallow touches so Home below doesn't get them

        val bar = a.hbox().apply { setPadding(a.dp(8), 0, a.dp(16), 0) }
        bar.addView(a.icon(R.drawable.ic_back, Ui.TEXT, 22).apply {
            layoutParams = LinearLayout.LayoutParams(a.dp(44), a.dp(44))
            setPadding(a.dp(11), a.dp(11), a.dp(11), a.dp(11))
            contentDescription = "Back to home"
            pressable { onClose() }
        })
        val box = a.hbox().apply { background = a.card(26); setPadding(a.dp(18), 0, a.dp(14), 0) }
        box.addView(a.icon(R.drawable.ic_search, Ui.DIM, 18))
        field.apply {
            hint = "Search apps"
            setHintTextColor(0xFF85858C.toInt())
            setTextColor(Ui.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Ui.REGULAR
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(a.dp(10), 0, 0, 0)
            setOnEditorActionListener { _, action, ev ->
                if (action == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { enter(); true } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = update()
            })
        }
        box.addView(field, lp(0, a.dp(52), 1f))
        bar.addView(box, lp(0, a.dp(52), 1f).margins(l = a.dp(4)))
        view.addView(bar, lp())

        view.addView(heading, lp().margins(l = a.dp(24), t = a.dp(20), b = a.dp(10)))
        view.addView(topRow, lp().margins(l = a.dp(12), r = a.dp(12)))
        view.addView(profileRow, lp().margins(t = a.dp(14), l = a.dp(12), r = a.dp(12)))
        results.background = a.card(20)
        results.clipToOutline = true
        view.addView(results, lp().margins(l = a.dp(16), r = a.dp(16)))
        repeat(8) {
            val r = a.hbox().apply { setPadding(a.dp(16), 0, a.dp(16), 0); minimumHeight = a.dp(58) }
            val ic = ImageView(a)
            r.addView(ic, LinearLayout.LayoutParams(iconPx, iconPx))
            r.addView(a.text("", 16f), lp(0, WRAP, 1f).margins(l = a.dp(14)))
            results.addView(r, lp())
            rows += r to ic
        }
        empty.setPadding(a.dp(18), a.dp(18), a.dp(18), a.dp(18))
        results.addView(empty, lp())
        web.apply {
            background = a.pill(0xFF161618.toInt(), 100, Ui.LINE)
            setPadding(a.dp(18), a.dp(12), a.dp(18), a.dp(12))
            pressable { AppMenu.webSearch(a, field.text.toString().trim()); hideKeyboard() }
        }
        view.addView(web, lp(WRAP, WRAP).margins(l = a.dp(16), t = a.dp(12)))
        own.apply {
            background = a.pill(0xFF161618.toInt(), 100, Ui.LINE)
            setPadding(a.dp(18), a.dp(12), a.dp(18), a.dp(12))
            visibility = View.GONE
            pressable { hideKeyboard(); a.startActivity(Intent(a, SettingsActivity::class.java)) }
        }
        view.addView(own, lp(WRAP, WRAP).margins(l = a.dp(16), t = a.dp(8)))
    }

    /** Enter opens the top app, else the top added shortcut, else searches the web. */
    private fun enter() {
        val q = field.text.toString().trim()
        when {
            shown.isNotEmpty() -> launch(shown[0])
            shownShortcuts.isNotEmpty() -> { Pins.start(a, shownShortcuts[0]); hideKeyboard() }
            q.isNotEmpty() -> { AppMenu.webSearch(a, q); hideKeyboard() }
        }
    }

    fun open() {
        isOpen = true
        field.setText("")
        update()
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.translationY = a.dpf(24)
        view.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(Ui.EASE).start()
        field.requestFocus()
        showKeyboard()
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        isOpen = false
        hideKeyboard()
        if (!animate) { view.visibility = View.GONE; return }
        view.animate().alpha(0f).translationY(a.dpf(16)).setDuration(160).withEndAction { view.visibility = View.GONE }.start()
    }

    /** Ask twice: right away and on the next frame, because the field must be focused and on screen first. */
    private fun showKeyboard() {
        val imm = a.getSystemService(InputMethodManager::class.java)
        val ask = {
            field.requestFocus()
            if (Build.VERSION.SDK_INT >= 30) field.windowInsetsController?.show(WindowInsets.Type.ime())
            imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
        ask()
        field.post { ask() }
    }

    fun hideKeyboard() {
        a.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun update() {
        val q = field.text.toString()
        if (q.isBlank()) {
            heading.text = "Most used"
            results.visibility = View.GONE
            web.visibility = View.GONE
            own.visibility = View.GONE
            topRow.visibility = View.VISIBLE
            buildTop()
            buildProfiles()
            shown = emptyList(); shownShortcuts = emptyList()
            return
        }
        heading.text = "Results"
        topRow.visibility = View.GONE
        profileRow.visibility = View.GONE
        results.visibility = View.VISIBLE
        shownShortcuts = Pins.searchShortcuts(q).take(2)
        shown = Apps.search(q, rows.size - shownShortcuts.size)
        rows.forEachIndexed { i, (row, ic) ->
            val e = shown.getOrNull(i)
            val s = if (e == null) shownShortcuts.getOrNull(i - shown.size) else null
            row.visibility = if (e == null && s == null) View.GONE else View.VISIBLE
            if (e != null) {
                val paused = Lists.isPaused(e.pkg)
                val quiet = Profiles.isQuiet(e.user)
                val name = e.label + Profiles.tag(e.user)
                (row.getChildAt(1) as TextView).text = when { quiet -> "$name · off"; paused -> "$name · paused"; else -> name }
                row.alpha = if (paused || quiet) 0.4f else 1f
                Apps.bindIcon(ic, e, iconPx)
                row.pressable(0.98f, onLong = { AppMenu.show(a, row, e) { update() } }) { launch(e) }
            } else if (s != null) {
                (row.getChildAt(1) as TextView).text = "${Pins.label(s)} · shortcut"
                row.alpha = 1f
                ic.tag = null
                ic.setImageBitmap(Pins.icon(a, s, iconPx))
                row.pressable(0.98f, onLong = {
                    PopupMenu(a, row).apply { menu.add(0, 1, 0, "Remove"); setOnMenuItemClickListener { Pins.unpin(s); update(); true }; show() }
                }) { Pins.start(a, s); hideKeyboard() }
            }
        }
        empty.visibility = if (shown.isEmpty() && shownShortcuts.isEmpty()) View.VISIBLE else View.GONE
        web.text = "Search the web for \u201C${q.trim()}\u201D  ›"
        web.visibility = View.VISIBLE
        val t = q.trim().lowercase()
        own.visibility = if (t.length >= 2 && ("umbra".startsWith(t) || "settings".startsWith(t) || "setup".startsWith(t))) View.VISIBLE else View.GONE
        if (own.visibility == View.VISIBLE) empty.visibility = View.GONE
    }

    /** Work apps paused, or Private Space: one pill each, shown before you type. */
    private fun buildProfiles() {
        profileRow.removeAllViews()
        val pills = ArrayList<Pair<String, () -> Unit>>()
        Profiles.workUser()?.let { u ->
            if (Profiles.isQuiet(u)) pills += "Work apps are off · turn on" to { Profiles.setQuiet(u, false); Unit }
        }
        Profiles.privateUser()?.let { u ->
            pills += if (Profiles.isQuiet(u)) "Private space · unlock" to { Profiles.setQuiet(u, false); Unit }
                else "Private space · lock" to { Profiles.setQuiet(u, true); Unit }
        }
        profileRow.visibility = if (pills.isEmpty()) View.GONE else View.VISIBLE
        for ((label, act) in pills) profileRow.addView(a.text(label, 13f, Ui.TEXT, Ui.MEDIUM).apply {
            background = a.pill(0xFF161618.toInt(), 100, Ui.LINE)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            pressable { act(); onClose() }
        }, lp(WRAP, WRAP).margins(l = a.dp(4), r = a.dp(4)))
    }

    private fun buildTop() {
        topRow.removeAllViews()
        val size = a.dp(40)
        for (e in Apps.top(4)) {
            val t = a.vbox(Gravity.CENTER).apply { background = a.card(20) }
            val ic = ImageView(a)
            t.addView(ic, LinearLayout.LayoutParams(size, size))
            Apps.bindIcon(ic, e, size)
            t.addView(a.text(e.label, 12f, 0xFFC9C9CE.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(a.dp(6), 0, a.dp(6), 0) },
                lp(WRAP, WRAP).margins(t = a.dp(8)))
            if (Lists.isPaused(e.pkg)) t.alpha = 0.4f
            t.pressable(onLong = { AppMenu.show(a, t, e) { update() } }) { launch(e) }
            topRow.addView(t, lp(0, a.dp(92), 1f).margins(l = a.dp(4), r = a.dp(4)))
        }
        if (Apps.list.isEmpty()) Apps.loadAsync { if (isOpen && field.text.isBlank()) buildTop() }
    }

    private fun launch(e: AppEntry) {
        if (AppMenu.open(a, e)) hideKeyboard()
    }
}

/** Mode picker: a sheet with a bento grid. Game opens a second step (Performance or Casual) before anything changes. */
class PickerLayer(private val a: Activity, private val onPick: (Mode) -> Unit, private val onClose: () -> Unit) {
    val view = FrameLayout(a)
    private val scrim = View(a)
    private val sheet = a.vbox()
    private val grid = a.vbox()
    private val gamePanel = a.vbox()
    var isOpen = false; private set

    init {
        view.visibility = View.GONE
        scrim.setBackgroundColor(0xCC000000.toInt())
        scrim.setOnClickListener { onClose() }
        view.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        sheet.background = a.card(30, top = 0xFF161618.toInt(), bottom = 0xFF0C0C0D.toInt())
        sheet.setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(16))
        sheet.isClickable = true
        view.addView(sheet, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(a.dp(10), 0, a.dp(10), 0) })
        sheet.addView(grid, lp())
        sheet.addView(gamePanel, lp())
    }

    fun open() {
        isOpen = true
        buildGrid()
        grid.visibility = View.VISIBLE
        gamePanel.visibility = View.GONE
        view.visibility = View.VISIBLE
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(220).start()
        sheet.alpha = 0f
        sheet.translationY = a.dpf(60)
        sheet.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Ui.EASE).start()
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        isOpen = false
        if (!animate) { view.visibility = View.GONE; return }
        scrim.animate().alpha(0f).setDuration(180).start()
        sheet.animate().alpha(0f).translationY(a.dpf(40)).setDuration(180).withEndAction { view.visibility = View.GONE }.start()
    }

    private fun header(title: String, sub: String?, onBack: (() -> Unit)?): View = a.hbox().apply {
        if (onBack != null) addView(a.icon(R.drawable.ic_back, Ui.TEXT, 22).apply {
            layoutParams = LinearLayout.LayoutParams(a.dp(40), a.dp(40)).margins(r = a.dp(4))
            setPadding(a.dp(9), a.dp(9), a.dp(9), a.dp(9))
            contentDescription = "Back to modes"
            pressable { showGrid() }
        })
        val col = a.vbox()
        col.addView(a.text(title, 22f, Ui.TEXT, Ui.LIGHT))
        if (sub != null) col.addView(a.text(sub, 12f, Ui.FAINT), lp().margins(t = a.dp(4)))
        addView(col, lp(0, WRAP, 1f))
        setPadding(a.dp(6), 0, 0, a.dp(14))
    }

    private fun buildGrid() {
        grid.removeAllViews()
        grid.addView(header("Modes", "Hold one for its settings", null))
        val cur = ModeEngine.current
        grid.addView(modeTile(Mode.DAILY, cur == Mode.DAILY, wide = true) { onPick(Mode.DAILY) }, lp().margins(b = a.dp(8)))
        val pairs = listOf(Mode.GAME_PERF to Mode.WATCH, Mode.STUDY to Mode.TRAVEL, Mode.SLEEP to Mode.SURVIVAL)
        for ((l, r) in pairs) {
            val row = a.hbox()
            row.addView(modeTile(l, if (l.isGame) cur.isGame else cur == l, gameTile = l.isGame) { if (l.isGame) showGame() else onPick(l) },
                lp(0, a.dp(104), 1f).margins(r = a.dp(4)))
            row.addView(modeTile(r, cur == r) { onPick(r) }, lp(0, a.dp(104), 1f).margins(l = a.dp(4)))
            grid.addView(row, lp().margins(b = a.dp(8)))
        }
        grid.getChildAt(1).rise(0, 10, 300)
        for (i in 2 until grid.childCount) grid.getChildAt(i).rise(30L * i, 10, 300)
    }

    private fun modeTile(m: Mode, active: Boolean, wide: Boolean = false, gameTile: Boolean = false, onClick: () -> Unit): View {
        val t = if (wide) a.hbox() else a.vbox()
        t.background = a.card(22, border = if (active) withAlpha(m.color, 0x99) else Ui.LINE)
        t.setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
        if (!wide) t.gravity = Gravity.BOTTOM
        t.addView(a.icon(m.icon, m.color, 22))
        val texts = a.vbox()
        texts.addView(a.text(if (gameTile) "Game" else m.label, 16f, Ui.TEXT))
        texts.addView(a.text(if (gameTile) "Performance or casual" else m.blurb, 12f, Ui.DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
            lp().margins(t = a.dp(3)))
        if (wide) t.addView(texts, lp(0, WRAP, 1f).margins(l = a.dp(14)))
        else { t.addView(View(a), lp(1, 0, 1f)); t.addView(texts, lp()) }
        if (wide && active) t.addView(a.text("On", 12f, m.color, Ui.MEDIUM))
        t.pressable(onLong = { settingsFor(m) }) { onClick() }
        t.contentDescription = if (gameTile) "Game mode, choose performance or casual" else "${m.label} mode${if (active) ", on now" else ""}"
        return t
    }

    /** Same as the bubbles: hold Daily for Umbra's settings, any other mode for that mode's settings. */
    private fun settingsFor(m: Mode) {
        if (m == Mode.DAILY) a.startActivity(Intent(a, SettingsActivity::class.java))
        else a.startActivity(Intent(a, ModeSettingsActivity::class.java).putExtra("mode", m.key))
    }

    private fun showGrid() {
        gamePanel.visibility = View.GONE
        grid.visibility = View.VISIBLE
        grid.rise(0, 8, 260)
    }

    private fun showGame() {
        gamePanel.removeAllViews()
        gamePanel.addView(header("Game", "Pick how this session should run", onBack = {}))
        for (m in listOf(Mode.GAME_PERF, Mode.GAME_CASUAL)) {
            val c = a.vbox().apply {
                background = a.card(22, border = if (ModeEngine.current == m) withAlpha(m.color, 0x99) else Ui.LINE)
                setPadding(a.dp(18), a.dp(16), a.dp(18), a.dp(16))
                val top = a.hbox()
                top.addView(a.icon(m.icon, m.color, 22))
                top.addView(a.text(m.short, 18f, Ui.TEXT), lp(0, WRAP, 1f).margins(l = a.dp(12)))
                addView(top)
                addView(a.text(m.blurb, 13f, Ui.DIM), lp().margins(t = a.dp(6)))
                val on = m.tweaks.filter { m.isOn(it.first) }.joinToString(" · ") { it.first.label }
                addView(a.text(on, 12f, Ui.FAINT).apply { setLineSpacing(0f, 1.3f) }, lp().margins(t = a.dp(10)))
                pressable(0.97f, onLong = { settingsFor(m) }) { onPick(m) }
            }
            gamePanel.addView(c, lp().margins(b = a.dp(8)))
        }
        grid.visibility = View.GONE
        gamePanel.visibility = View.VISIBLE
        for (i in 0 until gamePanel.childCount) gamePanel.getChildAt(i).rise(40L * i, 12, 320)
    }
}
