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
import android.Manifest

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
        val perms = listOf(Access.canSilence(), Access.canWriteSettings(), isHome(this)).count { it }
        g1.addView(c.row("Permissions", if (perms == 3) "All allowed. No Developer options needed." else "$perms of 3 allowed. Tap to finish.") {
            startActivity(Intent(this, SetupActivity::class.java))
        })
        g1.addView(c.divider())
        val shizuku = when (Shell.state()) {
            Shell.State.READY -> "On. Every change happens by itself."
            Shell.State.NO_PERMISSION -> "Shizuku is running, but Umbra isn't allowed yet"
            Shell.State.NOT_RUNNING -> "Off. Optional; needs Developer options."
            Shell.State.NOT_INSTALLED -> "Off. Optional; needs Developer options."
        }
        g1.addView(c.row("Extra power", shizuku) { startActivity(Intent(this, ExtraPowerActivity::class.java)) })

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

        page.section("Look")
        val gl = page.group()
        val poster = App.prefs.getString("home_style", "poster") == "poster"
        gl.addView(c.row("Home look", if (poster) "Poster: big time at the bottom, tap the mode name for bubbles"
            else "Classic: clock on the left, mode circle at the bottom"))
        gl.addView(c.segmented(listOf("Poster", "Classic"), if (poster) 0 else 1) {
            App.prefs.edit().putString("home_style", if (it == 0) "poster" else "classic").apply(); build()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        if (poster) {
            gl.addView(c.divider())
            gl.addView(c.row("App time on Home", "A circle showing how long you spent in your top apps today. Tap it for the next app, hold to set a daily limit.",
                c.toggle(AppTime.enabled(), Ui.TEXT) { App.prefs.edit().putBoolean("apptime_on", it).apply() }))
        }
        page.section("Home and search")
        val gh = page.group()
        gh.addView(c.row("Quick apps", "Swipe left on Home. ${Pins.apps().size.let { if (it == 0) "Shows your most used apps until you pin some." else "$it pinned." }} Hold any app in search to pin it."))
        gh.addView(c.divider())
        val hidden = Lists.hidden().size
        gh.addView(c.row("Hidden apps", if (hidden == 0) "None. Hold an app in search to hide it." else "$hidden hidden from search and Quick apps. Tap to change.") {
            startActivity(Intent(this, AppPickerActivity::class.java).putExtra("key", Lists.KEY_HIDDEN).putExtra("title", "Hidden apps"))
        })
        gh.addView(c.divider())
        val lockDetail = when {
            !Lock.enabled() -> "Off"
            Shell.ready -> "Double-tap empty space on Home. Uses Extra power."
            Lock.ready() -> "Double-tap empty space on Home."
            else -> "Needs one switch in Accessibility. Tap to set up."
        }
        gh.addView(c.row("Double-tap to lock", lockDetail,
            c.toggle(Lock.enabled(), Ui.TEXT) { App.prefs.edit().putBoolean("dtap_lock", it).apply(); build() }) {
            if (!Lock.ready()) Lock.setup(this)
        })

        page.section("Speed")
        val gs = page.group()
        gs.addView(c.row("Instant app opening", "Apps appear right away instead of zooming in slowly",
            c.toggle(App.prefs.getBoolean("fast_open", true), Ui.TEXT) { App.prefs.edit().putBoolean("fast_open", it).apply() }))
        gs.addView(c.divider())
        gs.addView(c.row("Heat guard in games", if (Access.canWriteSettings()) "When the phone gets hot, dims the screen a little so games don't slow down. Puts it back after."
            else "When the phone gets hot, tells you to dim the screen. Allow \"rotate and brightness\" in Permissions and it does it for you.",
            c.toggle(HeatGuard.enabled(), Mode.GAME_PERF.color) { App.prefs.edit().putBoolean("heat_guard", it).apply(); HeatGuard.sync() }))

        page.section("Helpful")
        val g3 = page.group()
        g3.addView(c.row("Cleaner", "See what's slowing your phone, and remove junk apps") {
            startActivity(Intent(this, CleanerActivity::class.java))
        })

        page.section("Backup")
        val gb = page.group()
        gb.addView(c.row("Save settings to a file", "Modes, app lists, pins, sleep schedule. Keep it for a new phone or a reinstall.") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "umbra-settings.json"), REQ_SAVE)
        })
        gb.addView(c.divider())
        gb.addView(c.row("Load settings from a file", "Replaces your current choices with the saved ones.") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*"), REQ_LOAD)
        })

        page.section("About")
        val g4 = page.group()
        g4.addView(c.row("Umbra 0.7", "A light home screen with modes. No Developer options needed."))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        val ok = runCatching {
            when (requestCode) {
                REQ_SAVE -> { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export(this).toByteArray()) }; "Settings saved." }
                REQ_LOAD -> {
                    val n = Backup.import(this, contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
                    if (n < 0) "That file isn't an Umbra backup."
                    else { Schedule.sync(this); HeatGuard.sync(); ModeEngine.changed(); "Loaded $n settings." }
                }
                else -> null
            }
        }.getOrElse { "Couldn't use that file." } ?: return
        android.widget.Toast.makeText(this, ok, android.widget.Toast.LENGTH_SHORT).show()
        build()
    }

    private fun pickTime(min: Int, done: (Int) -> Unit) {
        TimePickerDialog(this, android.R.style.Theme_Material_Dialog_Alert, { _, h, m -> done(h * 60 + m) }, min / 60, min % 60,
            android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    companion object {
        private const val REQ_SAVE = 7
        private const val REQ_LOAD = 8
        fun isHome(a: Activity): Boolean = a.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }
}

/**
 * First-time setup without Developer options: make Umbra the home app, then allow two normal permissions.
 * Each step ticks itself off. Extra power (Shizuku) is a separate, optional page.
 */
class SetupActivity : Activity() {
    private lateinit var page: Page
    private var before = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.prefs.edit().putBoolean("setup_seen", true).apply()
        page = Page(this, "Set up Umbra", "Three switches you allow once. No Developer options, so banking and e-wallet apps keep working.")
    }

    private fun perms() = "${Access.canSilence()}${Access.canWriteSettings()}"

    override fun onResume() {
        super.onResume()
        // A permission was just allowed: apply the current mode again so it takes effect now.
        if (before.isNotEmpty() && before != perms() && ModeEngine.current != Mode.DAILY) ModeEngine.reapply()
        before = perms()
        build()
    }

    private fun build() {
        val c = page.ctx
        page.column.removeAllViews()
        val home = SettingsActivity.isHome(this)
        val silence = Access.canSilence()
        val write = Access.canWriteSettings()
        val notify = Access.canNotify()
        val done = listOf(home, silence, write).count { it }
        page.progress(done, 3)

        page.step(1, "Make Umbra your home app", "So the Home button opens Umbra", home, "Choose") {
            val rm = getSystemService(RoleManager::class.java)
            try { startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 2) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
        page.step(2, "Allow silencing", "Find Umbra in the list and switch it on. Lets modes turn on Do Not Disturb" +
            (if (Access.hasModes) ", grayscale and dark screen." else "."), silence, "Open") {
            page.activity.startSafe(Access.silenceIntent())
        }
        page.step(3, "Allow rotate and brightness", "Switch on \"Allow modifying system settings\". Lets Watch turn on auto-rotate and auto-brightness.", write, "Open") {
            page.activity.startSafe(Access.writeSettingsIntent())
        }
        if (!notify) page.step(4, "Notifications (optional)", "For \"Focus session done\" and the low-battery reminder", false, "Allow") {
            if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }

        val tip = c.vbox().apply {
            background = c.card(18, border = 0x664A3A10, top = 0x0DE0D0A6, bottom = 0x0DE0D0A6)
            setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(14))
            addView(c.text("Realme tip: in Umbra's battery settings choose \"Allow background activity\", or Realme may stop the sleep schedule.", 13f, Mode.SURVIVAL.color)
                .apply { setLineSpacing(0f, 1.35f) })
            addView(c.text("Open Umbra's battery settings", 13f, Ui.TEXT, Ui.MEDIUM).apply {
                setPadding(0, c.dp(12), 0, c.dp(2))
                pressable { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            })
        }
        page.column.addView(tip, lp().margins(t = c.dp(10)))

        page.column.addView(c.row("Extra power (optional)", "For people who keep Developer options on: makes every change automatic") {
            startActivity(Intent(this, ExtraPowerActivity::class.java))
        }.apply { background = c.card(20) }, lp().margins(t = c.dp(10)))

        page.column.addView(c.text(if (done == 3) "All set · Done" else "Skip for now", 15f, if (done == 3) 0xFF000000.toInt() else Ui.TEXT, Ui.MEDIUM).apply {
            gravity = android.view.Gravity.CENTER
            background = if (done == 3) c.pill(Ui.TEXT) else c.pill(0xFF141416.toInt(), 100, Ui.LINE)
            setPadding(0, c.dp(16), 0, c.dp(16))
            pressable { finish() }
        }, lp().margins(t = c.dp(20)))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        build()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        build()
    }
}

/** Optional Shizuku page. Needs Developer options (Wireless debugging) and a restart of Shizuku after each phone restart. */
class ExtraPowerActivity : Activity() {
    private lateinit var page: Page
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { build() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { build() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { build(); ModeEngine.reapply() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, "Extra power", "Optional. With Shizuku running, every mode change happens by itself, and the Cleaner can switch off any app.")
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

        val warn = c.vbox().apply {
            background = c.card(18, border = 0x664A3A10, top = 0x0DE0D0A6, bottom = 0x0DE0D0A6)
            setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(14))
            addView(c.text("Shizuku needs Developer options on. Some banking and e-wallet apps (like GCash) refuse to open while they're on. " +
                "Without Extra power, Umbra still works: some changes become one tap instead.", 13f, Mode.SURVIVAL.color)
                .apply { setLineSpacing(0f, 1.35f) })
        }
        page.column.addView(warn, lp().margins(b = c.dp(12)))

        page.progress(listOf(installed, running, allowed).count { it }, 3)
        page.step(1, "Install Shizuku", "Free, from the Play Store", installed, "Get it") {
            openUri("market://details?id=${Shell.SHIZUKU_PKG}") || openUri("https://shizuku.rikka.app/download/")
        }
        page.step(2, "Start Shizuku", "In Shizuku tap Pairing, then Start. It uses Wireless debugging. Do this again after each restart.", running, "Open") {
            packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PKG)?.let { startActivity(it) }
        }
        page.step(3, "Allow Umbra", "Tap Allow when Shizuku asks", allowed, "Allow") {
            if (Shell.alive()) Shizuku.requestPermission(1)
        }
    }

    private fun openUri(u: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))); true
    } catch (_: Exception) { false }
}
