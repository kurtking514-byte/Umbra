package com.umbra.launcher

import android.app.Activity
import android.app.TimePickerDialog
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import rikka.shizuku.Shizuku

/** Long-press the mode circle to get here. Everything that isn't "the home screen" lives behind this. */
class SettingsActivity : Activity() {
    private lateinit var page: Page

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, "Settings")
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        page.column.removeAllViews()
        val c = page.ctx

        page.section("Setup")
        val g1 = page.group()
        val shizuku = when (Shell.state()) {
            Shell.State.READY -> "Connected. Modes and Cleaner can change settings."
            Shell.State.NO_PERMISSION -> "Running, but Umbra isn't allowed yet"
            Shell.State.NOT_RUNNING -> "Installed but not running (start it after each restart)"
            Shell.State.NOT_INSTALLED -> "Not installed. Modes only change the look."
        }
        g1.addView(c.row("Shizuku", shizuku) { startActivity(Intent(this, SetupActivity::class.java)) })
        g1.addView(c.divider())
        g1.addView(c.row("Home app", if (isHome(this)) "Umbra is your home app" else "Not set yet. Tap to choose Umbra.") {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        })

        page.section("Modes")
        val g2 = page.group()
        g2.addView(c.row("What each mode changes", "Switches, app lists and game picks") {
            startActivity(Intent(this, ModeSettingsActivity::class.java))
        })
        g2.addView(c.divider())
        g2.addView(c.row("Sleep schedule", if (Schedule.enabled()) "${Schedule.fmt(Schedule.start())} to ${Schedule.fmt(Schedule.end())}" else "Off",
            c.toggle(Schedule.enabled(), Mode.SLEEP.color) { App.prefs.edit().putBoolean("sleep_auto", it).apply(); Schedule.sync(this); build() }) {
            pickTime(Schedule.start()) { s ->
                App.prefs.edit().putInt("sleep_start", s).apply()
                pickTime(Schedule.end()) { e -> App.prefs.edit().putInt("sleep_end", e).apply(); Schedule.sync(this); build() }
            }
        })
        g2.addView(c.divider())
        val lvl = App.prefs.getInt("survival_level", 15)
        g2.addView(c.row("Survival when battery is low", "Turns on below $lvl% when not charging. Tap to change the level.",
            c.toggle(App.prefs.getBoolean("auto_survival", true), Mode.SURVIVAL.color) { App.prefs.edit().putBoolean("auto_survival", it).apply() }) {
            val next = when (lvl) { 10 -> 15; 15 -> 20; 20 -> 25; else -> 10 }
            App.prefs.edit().putInt("survival_level", next).apply(); build()
        })
        g2.addView(c.divider())
        g2.addView(c.row("Game mode when a game opens", "Back to your previous mode when you return home",
            c.toggle(App.prefs.getBoolean("auto_game", true), Mode.GAME_PERF.color) { App.prefs.edit().putBoolean("auto_game", it).apply() }))

        page.section("Helpful")
        val g3 = page.group()
        g3.addView(c.row("Cleaner", "Switch off built-in junk apps, speed up animations, undo anything") {
            startActivity(Intent(this, CleanerActivity::class.java))
        })

        page.section("About")
        val g4 = page.group()
        g4.addView(c.row("Umbra 0.1", "A light home screen with modes. Pure black, nothing running in the background."))
    }

    private fun pickTime(min: Int, done: (Int) -> Unit) {
        TimePickerDialog(this, android.R.style.Theme_Material_Dialog_Alert, { _, h, m -> done(h * 60 + m) }, min / 60, min % 60,
            android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    companion object {
        fun isHome(a: Activity): Boolean = a.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }
}

/** First-time setup: install Shizuku, start it, allow Umbra, make Umbra the home app. Each step ticks itself off. */
class SetupActivity : Activity() {
    private lateinit var page: Page
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { build() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { build() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { build() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.prefs.edit().putBoolean("setup_seen", true).apply()
        page = Page(this, "Set up Umbra", "Modes need Shizuku, a free helper app that lets Umbra switch settings and apps on and off. No rooting.")
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        Shizuku.addRequestPermissionResultListener(permListener)
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    override fun onResume() { super.onResume(); build() }

    private fun build() {
        val c = page.ctx
        page.column.removeAllViews()
        val st = Shell.state()
        val installed = st != Shell.State.NOT_INSTALLED
        val running = st == Shell.State.READY || st == Shell.State.NO_PERMISSION
        val allowed = st == Shell.State.READY
        val home = SettingsActivity.isHome(this)
        val done = listOf(installed, running, allowed, home).count { it }

        // progress bar
        val bar = LinearLayout(c).apply { background = c.pill(0xFF17171A.toInt()) }
        val fill = View(c).apply { background = c.pill(Ui.TEXT) }
        bar.addView(fill, LinearLayout.LayoutParams(0, c.dp(4), done.toFloat()))
        bar.addView(View(c), LinearLayout.LayoutParams(0, c.dp(4), (4 - done).toFloat()))
        page.column.addView(bar, lp(MATCH, c.dp(4)))
        page.column.addView(c.text("$done of 4 done", 12f, Ui.FAINT), lp().margins(t = c.dp(8), b = c.dp(14)))

        step(1, "Install Shizuku", "Free, from the Play Store", installed, "Get it") {
            openUri("market://details?id=${Shell.SHIZUKU_PKG}") || openUri("https://shizuku.rikka.app/download/")
        }
        step(2, "Start Shizuku", "In Shizuku tap Pairing, then Start. It uses Wireless debugging. Do this again after each restart.", running, "Open") {
            packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PKG)?.let { startActivity(it) }
        }
        step(3, "Allow Umbra", "Tap Allow when Shizuku asks", allowed, "Allow") {
            if (Shell.alive()) Shizuku.requestPermission(1)
        }
        step(4, "Make Umbra your home app", "So the Home button opens Umbra", home, "Choose") {
            val rm = getSystemService(RoleManager::class.java)
            try { startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 2) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }

        val tip = c.vbox().apply {
            background = c.card(18, border = 0x664A3A10, top = 0x0DF5C044, bottom = 0x0DF5C044)
            setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(14))
            addView(c.text("Realme tip: in Battery settings, set Shizuku and Umbra to \"Allow background activity\", or Realme may close them.", 13f, Mode.SURVIVAL.color)
                .apply { setLineSpacing(0f, 1.35f) })
            addView(c.text("Open Umbra's battery settings", 13f, Ui.TEXT, Ui.MEDIUM).apply {
                setPadding(0, c.dp(12), 0, c.dp(2))
                pressable { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            })
        }
        page.column.addView(tip, lp().margins(t = c.dp(10)))

        page.column.addView(c.text(if (done == 4) "All set · Done" else "Skip for now", 15f, if (done == 4) 0xFF000000.toInt() else Ui.TEXT, Ui.MEDIUM).apply {
            gravity = android.view.Gravity.CENTER
            background = if (done == 4) c.pill(Ui.TEXT) else c.pill(0xFF141416.toInt(), 100, Ui.LINE)
            setPadding(0, c.dp(16), 0, c.dp(16))
            pressable { finish() }
        }, lp().margins(t = c.dp(20)))
    }

    private fun step(n: Int, title: String, detail: String, ok: Boolean, action: String, onClick: () -> Unit) {
        val c = page.ctx
        val badge: View = if (ok) c.icon(R.drawable.ic_check, 0xFF000000.toInt(), 16).apply {
            background = c.pill(Mode.TRAVEL.color)
            setPadding(c.dp(5), c.dp(5), c.dp(5), c.dp(5))
            layoutParams = LinearLayout.LayoutParams(c.dp(26), c.dp(26))
        } else c.text("$n", 13f, Ui.DIM, Ui.MEDIUM).apply {
            gravity = android.view.Gravity.CENTER
            background = c.pill(0, 100, 0x33FFFFFF)
            layoutParams = LinearLayout.LayoutParams(c.dp(26), c.dp(26))
        }
        val r = c.hbox().apply {
            background = c.card(20)
            setPadding(c.dp(16), c.dp(16), c.dp(14), c.dp(16))
            addView(badge)
            val col = c.vbox()
            col.addView(c.text(title, 16f, if (ok) Ui.DIM else Ui.TEXT))
            col.addView(c.text(detail, 13f, Ui.FAINT).apply { setLineSpacing(0f, 1.3f) }, lp().margins(t = c.dp(4)))
            addView(col, lp(0, WRAP, 1f).margins(l = c.dp(14)))
            if (!ok) addView(c.text(action, 13f, 0xFF000000.toInt(), Ui.MEDIUM).apply {
                background = c.pill(Ui.TEXT)
                setPadding(c.dp(14), c.dp(8), c.dp(14), c.dp(8))
                pressable { onClick() }
            })
        }
        page.column.addView(r, lp().margins(b = c.dp(8)))
    }

    private fun openUri(u: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))); true
    } catch (_: Exception) { false }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        build()
    }

}
