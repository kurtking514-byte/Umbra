package com.umbra.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout

/** Mode settings: what each mode changes, which apps it touches, and the Game pick. */
class ModeSettingsActivity : Activity() {
    private lateinit var page: Page
    private var mode = Mode.GAME_PERF
    private val body by lazy { page.ctx.vbox() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, "Modes", "Put back when the mode ends.")
        val c = page.ctx
        val chips = c.hbox()
        val scroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chips) }
        val modes = Mode.entries.filter { it != Mode.DAILY }
        Mode.of(intent.getStringExtra("mode")).takeIf { it != Mode.DAILY }?.let { mode = it }
        fun paint() = modes.forEachIndexed { i, m ->
            val t = chips.getChildAt(i) as android.widget.TextView
            val sel = m == mode
            t.background = if (sel) c.pill(m.color) else c.pill(0xFF141416.toInt(), 100, Ui.LINE)
            t.setTextColor(if (sel) Color.BLACK else Ui.DIM)
        }
        for (m in modes) {
            chips.addView(c.text(m.label.replace("Game · ", "Game: "), 14f, Ui.DIM, Ui.MEDIUM).apply {
                setPadding(c.dp(16), c.dp(10), c.dp(16), c.dp(10))
                pressable(0.97f) { mode = m; paint(); build() }
            }, lp(WRAP, WRAP).margins(r = c.dp(8)))
        }
        paint()
        page.column.addView(scroll, lp())
        page.column.addView(body, lp())
    }

    override fun onResume() { super.onResume(); build() }

    private fun build() {
        val c = page.ctx
        body.removeAllViews()
        fun section(s: String) = body.addView(c.text(s.uppercase(), 12f, Ui.FAINT, Ui.MEDIUM).apply { letterSpacing = 0.08f },
            lp().margins(t = c.dp(22), b = c.dp(10), l = c.dp(4)))
        fun group(): LinearLayout = c.vbox().apply { background = c.card(20) }.also { body.addView(it, lp().margins(b = c.dp(10))) }

        section("What ${mode.label} changes")
        val g = group()
        mode.tweaks.forEachIndexed { i, (t, _) ->
            if (i > 0) g.addView(c.divider())
            g.addView(c.row(t.label, "${t.detail} · ${t.howNow()}", c.toggle(mode.isOn(t), mode.color) { mode.setOn(t, it) }))
        }

        val lists = ArrayList<Triple<String, String, String>>() // key, title, detail
        if (mode.isOn(Tweak.PAUSE_DISTRACTING) || mode == Mode.STUDY) lists += Triple(Lists.KEY_STUDY, "Apps to pause", "${Lists.study().size} apps")
        if (mode.tweaks.any { it.first == Tweak.BLOCK_BACKGROUND }) lists += Triple(Lists.KEY_BG_MODE, "Apps blocked in the background", "${Lists.backgroundBlock().size} apps")
        if (mode == Mode.SURVIVAL) lists += Triple(Lists.KEY_SURVIVAL_ALLOW, "Apps still allowed", "${Lists.survivalAllow().size} extra apps")
        if (mode.isGame) lists += Triple(AppPickerActivity.GAMES, "Games", "${Apps.list.count { it.isGame }} games · on Home")
        ModeApps.key(mode)?.let { k -> lists += Triple(k, "On Home", "${ModeApps.chosen(mode).size} apps") }
        if (lists.isNotEmpty()) {
            section("Apps")
            val ga = group()
            lists.forEachIndexed { i, (key, title, detail) ->
                if (i > 0) ga.addView(c.divider())
                ga.addView(c.row(title, detail) {
                    startActivity(Intent(this, AppPickerActivity::class.java).putExtra("key", key).putExtra("title", title))
                })
            }
        }

        if (mode.isGame) {
            section("When a game opens")
            val cur = Mode.of(App.prefs.getString("game_pick_default", Mode.GAME_PERF.key))
            body.addView(c.segmented(listOf("Performance", "Casual"), if (cur == Mode.GAME_CASUAL) 1 else 0, Mode.GAME_PERF.color) {
                App.prefs.edit().putString("game_pick_default", if (it == 1) Mode.GAME_CASUAL.key else Mode.GAME_PERF.key).apply()
            }, lp())
        }
        if (mode == Mode.STUDY) {
            section("Focus timer")
            val mins = App.prefs.getInt("focus_minutes", 25)
            body.addView(c.segmented(listOf("15 min", "25 min", "45 min", "60 min"), listOf(15, 25, 45, 60).indexOf(mins).coerceAtLeast(1), mode.color) {
                App.prefs.edit().putInt("focus_minutes", listOf(15, 25, 45, 60)[it]).apply()
            }, lp())
        }
        body.rise(0, 6, 240)
    }
}

/** Pick apps for a list. Search at the top, a tick per app. */
class AppPickerActivity : Activity() {
    private lateinit var page: Page
    private lateinit var key: String
    private val chosen = HashSet<String>()
    private val listBox by lazy { page.ctx.vbox().apply { background = page.ctx.card(20) } }
    private var filter = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = intent.getStringExtra("key") ?: return finish()
        page = Page(this, intent.getStringExtra("title") ?: "Apps")
        Apps.ensureLoaded()
        chosen += when (key) {
            GAMES -> Apps.list.filter { it.isGame }.map { it.pkg }
            Lists.KEY_STUDY -> Lists.study()
            Lists.KEY_BG_MODE -> Lists.backgroundBlock()
            else -> Mode.entries.firstOrNull { ModeApps.key(it) == key }?.let { ModeApps.chosen(it) } ?: Lists.get(key) { emptySet() }
        }
        val c = page.ctx
        val field = EditText(c).apply {
            hint = "Search"
            setHintTextColor(Ui.FAINT); setTextColor(Ui.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = c.card(22)
            setPadding(c.dp(18), c.dp(14), c.dp(18), c.dp(14))
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: Editable?) { filter = Apps.normalize(s.toString()); render() }
            })
        }
        page.column.addView(field, lp().margins(b = c.dp(12)))
        page.column.addView(listBox, lp())
        render()
    }

    private fun render() {
        val c = page.ctx
        listBox.removeAllViews()
        val apps = Apps.list.filter { filter.isEmpty() || it.norm.contains(filter) }
            .sortedWith(compareByDescending<AppEntry> { it.pkg in chosen }.thenBy { it.norm })
            .distinctBy { it.pkg }
        val size = c.dp(32)
        apps.forEachIndexed { i, e ->
            if (i > 0) listBox.addView(c.divider())
            val r = c.hbox().apply { setPadding(c.dp(16), c.dp(10), c.dp(10), c.dp(10)) }
            val ic = ImageView(c)
            r.addView(ic, LinearLayout.LayoutParams(size, size))
            Apps.bindIcon(ic, e, size)
            r.addView(c.text(e.label, 15f), lp(0, WRAP, 1f).margins(l = c.dp(14)))
            val box = CheckBox(c).apply {
                isChecked = e.pkg in chosen
                buttonTintList = android.content.res.ColorStateList.valueOf(Ui.TEXT)
                setOnCheckedChangeListener { _, on -> toggle(e.pkg, on) }
            }
            r.addView(box)
            r.setOnClickListener { box.isChecked = !box.isChecked }
            listBox.addView(r, lp())
        }
        if (apps.isEmpty()) listBox.addView(c.text("No apps match.", 14f, Ui.DIM).apply { setPadding(c.dp(18), c.dp(18), c.dp(18), c.dp(18)); gravity = Gravity.START })
    }

    private fun toggle(pkg: String, on: Boolean) {
        if (on) chosen += pkg else chosen -= pkg
        if (key == GAMES) Lists.setGame(pkg, on) else Lists.set(key, chosen)
    }

    companion object { const val GAMES = "__games" }
}
