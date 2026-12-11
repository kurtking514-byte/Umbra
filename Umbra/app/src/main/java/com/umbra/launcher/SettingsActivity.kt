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
        g1.addView(c.row("Permissions", if (perms == 3) "All allowed" else "$perms of 3 · tap to finish") {
            startActivity(Intent(this, SetupActivity::class.java))
        })
        g1.addView(c.divider())
        val shizuku = when (Shell.state()) {
            Shell.State.READY -> "On"
            Shell.State.NO_PERMISSION -> "Not allowed yet"
            Shell.State.NOT_RUNNING -> "Off"
            Shell.State.NOT_INSTALLED -> "Off"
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
        g2.addView(c.row("Survival when battery is low", "Below $lvl%",
            c.toggle(App.prefs.getBoolean("auto_survival", true), Mode.SURVIVAL.color) { App.prefs.edit().putBoolean("auto_survival", it).apply() }) {
            val next = when (lvl) { 10 -> 15; 15 -> 20; 20 -> 25; else -> 10 }
            App.prefs.edit().putInt("survival_level", next).apply(); build()
        })
        g2.addView(c.divider())
        g2.addView(c.row("Game mode when a game opens", null,
            c.toggle(App.prefs.getBoolean("auto_game", true), Mode.GAME_PERF.color) { App.prefs.edit().putBoolean("auto_game", it).apply() }))

        page.section("Look")
        val gl = page.group()
        val poster = App.prefs.getString("home_style", "poster") == "poster"
        gl.addView(c.row("Home look", null))
        gl.addView(c.pictureChoice(listOf("Poster", "Classic"), if (poster) 0 else 1, 110, { LookPics.home(this, it == 0) }) {
            App.prefs.edit().putString("home_style", if (it == 0) "poster" else "classic").apply(); build()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        gl.addView(c.divider())
        gl.addView(c.row("Mode picker", null))
        val bubbles = (App.prefs.getString("picker_style", null) ?: if (poster) "bubbles" else "bento") == "bubbles"
        gl.addView(c.pictureChoice(listOf("Bubbles", "Bento"), if (bubbles) 0 else 1, 90, { LookPics.picker(this, it == 0) }) {
            App.prefs.edit().putString("picker_style", if (it == 0) "bubbles" else "bento").apply()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        gl.addView(c.divider())
        gl.addView(c.row("Icons", null))
        val shapes = listOf("box", "circle"); val styles = listOf("default", "dark", "clear", "tinted")
        gl.addView(c.pictureChoice(listOf("Box", "Circle"), shapes.indexOf(IconLook.shape()).coerceAtLeast(0), 56, { LookPics.icons(this, shapes[it], IconLook.style(), 3) }) {
            App.prefs.edit().putString("icon_shape", shapes[it]).apply(); build()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(8)))
        gl.addView(c.pictureChoice(listOf("Default", "Dark", "Clear", "Tinted"), styles.indexOf(IconLook.style()).coerceAtLeast(0), 56, { LookPics.icons(this, IconLook.shape(), styles[it], 2) }) {
            App.prefs.edit().putString("icon_style", styles[it]).apply(); build()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        gl.addView(c.divider())
        gl.addView(c.row("Apps on Home", null))
        val homeApps = listOf("all", "games", "off")
        gl.addView(c.pictureChoice(listOf("All modes", "Games only", "Off"), homeApps.indexOf(App.prefs.getString("home_apps", "all")).coerceAtLeast(0), 90, { LookPics.homeApps(this, it) }) {
            App.prefs.edit().putString("home_apps", homeApps[it]).apply()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        gl.addView(c.divider())
        gl.addView(c.row("App pages", "Swipe left on Home"))
        val az = App.prefs.getString("pages_sort", "groups") == "az"
        gl.addView(c.pictureChoice(listOf("Groups", "A to Z"), if (az) 1 else 0, 90, { LookPics.pages(this, it == 0) }) {
            App.prefs.edit().putString("pages_sort", if (it == 1) "az" else "groups").apply()
        }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
        if (poster) {
            gl.addView(c.divider())
            gl.addView(c.row("Halo", null))
            val halo = listOf("strong", "soft", "off").indexOf(App.prefs.getString("halo", "strong")).coerceAtLeast(0)
            gl.addView(c.pictureChoice(listOf("Strong", "Soft", "Off"), halo, 110, { LookPics.halo(this, listOf("strong", "soft", "off")[it]) }) {
                App.prefs.edit().putString("halo", listOf("strong", "soft", "off")[it]).apply()
            }, lp().margins(l = c.dp(14), r = c.dp(14), b = c.dp(14)))
            gl.addView(c.divider())
            gl.addView(c.row("App time on Home", null,
                c.toggle(AppTime.enabled(), Ui.TEXT) { App.prefs.edit().putBoolean("apptime_on", it).apply() }))
        }
        page.section("Home and search")
        val gh = page.group()
        gh.addView(c.row("Quick apps", Pins.apps().size.let { if (it == 0) "Most used" else "$it pinned" }))
        gh.addView(c.divider())
        val hidden = Lists.hidden().size
        gh.addView(c.row("Hidden apps", if (hidden == 0) "None" else "$hidden hidden") {
            startActivity(Intent(this, AppPickerActivity::class.java).putExtra("key", Lists.KEY_HIDDEN).putExtra("title", "Hidden apps"))
        })
        gh.addView(c.divider())
        val lockDetail = when {
            !Lock.enabled() -> "Off"
            Lock.ready() || Shell.ready -> "On"
            else -> "Tap to set up"
        }
        gh.addView(c.row("Double-tap to lock", lockDetail,
            c.toggle(Lock.enabled(), Ui.TEXT) { App.prefs.edit().putBoolean("dtap_lock", it).apply(); build() }) {
            if (!Lock.ready()) Lock.setup(this)
        })

        page.section("Speed")
        val gs = page.group()
        gs.addView(c.row("Instant app opening", null,
            c.toggle(App.prefs.getBoolean("fast_open", true), Ui.TEXT) { App.prefs.edit().putBoolean("fast_open", it).apply() }))
        gs.addView(c.divider())
        gs.addView(c.row("Heat guard in games", "Dims the screen when the phone gets hot",
            c.toggle(HeatGuard.enabled(), Mode.GAME_PERF.color) { App.prefs.edit().putBoolean("heat_guard", it).apply(); HeatGuard.sync() }))

        page.section("Helpful")
        val g3 = page.group()
        g3.addView(c.row("Cleaner", null) {
            startActivity(Intent(this, CleanerActivity::class.java))
        })

        page.section("Backup")
        val gb = page.group()
        gb.addView(c.row("Save settings to a file", null) {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "umbra-settings.json"), REQ_SAVE)
        })
        gb.addView(c.divider())
        gb.addView(c.row("Load settings from a file", null) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*"), REQ_LOAD)
        })

        page.section("About")
        val g4 = page.group()
        g4.addView(c.row("Umbra 0.9.1", null))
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
        page = Page(this, "Set up Umbra", "Allow these once.")
    }

    private fun perms() = "${Access.canSilence()}${Access.canWriteSettings()}"

    /** Only Done, Skip or Back count as finished. Becoming the home app can close this page; Home then opens it again. */
    override fun finish() {
        App.prefs.edit().putBoolean("setup_seen", true).apply()
        super.finish()
    }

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

        page.step(1, "Make Umbra your home app", null, home, "Choose") {
            val rm = getSystemService(RoleManager::class.java)
            try { startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 2) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
        page.step(2, "Allow silencing", "Find Umbra and switch it on", silence, "Open") {
            page.activity.startSafe(Access.silenceIntent())
        }
        page.step(3, "Allow auto-rotate", "Switch on \"Allow modifying system settings\"", write, "Open") {
            page.activity.startSafe(Access.writeSettingsIntent())
        }
        if (!notify) page.step(4, "Notifications (optional)", null, false, "Allow") {
            if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }

        val tip = c.vbox().apply {
            background = c.card(18, border = 0x664A3A10, top = 0x0DE0D0A6, bottom = 0x0DE0D0A6)
            setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(14))
            addView(c.text("Realme: set Umbra's battery to \"Allow background activity\".", 13f, Mode.SURVIVAL.color)
                .apply { setLineSpacing(0f, 1.35f) })
            addView(c.text("Open battery settings", 13f, Ui.TEXT, Ui.MEDIUM).apply {
                setPadding(0, c.dp(12), 0, c.dp(2))
                pressable { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            })
        }
        page.column.addView(tip, lp().margins(t = c.dp(10)))

        page.column.addView(c.row("Extra power (optional)", null) {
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
        page = Page(this, "Extra power", "Optional. Makes every change automatic.")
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
            addView(c.text("Needs Developer options, which some banking apps (like GCash) refuse.", 13f, Mode.SURVIVAL.color)
                .apply { setLineSpacing(0f, 1.35f) })
        }
        page.column.addView(warn, lp().margins(b = c.dp(12)))

        page.progress(listOf(installed, running, allowed).count { it }, 3)
        page.step(1, "Install Shizuku", null, installed, "Get it") {
            openUri("market://details?id=${Shell.SHIZUKU_PKG}") || openUri("https://shizuku.rikka.app/download/")
        }
        page.step(2, "Start Shizuku", "Pairing, then Start. Again after each restart.", running, "Open") {
            packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PKG)?.let { startActivity(it) }
        }
        page.step(3, "Allow Umbra", null, allowed, "Allow") {
            if (Shell.alive()) Shizuku.requestPermission(1)
        }
    }

    private fun openUri(u: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))); true
    } catch (_: Exception) { false }
}
