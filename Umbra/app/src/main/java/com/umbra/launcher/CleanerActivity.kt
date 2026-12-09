package com.umbra.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Toast

/** Safety rating, in the spirit of the UAD-ng community list. */
enum class Safety(val label: String, val color: Int) { SAFE("Safe", Ui.SAFE), CAREFUL("Careful", Ui.CAREFUL), RISKY("Risky", Ui.RISKY) }

class Bloat(val pkg: String, val name: String, val safety: Safety, val note: String)

/**
 * Built-in apps worth switching off on a Realme (ColorOS) phone with Google apps. Only the ones actually
 * installed are shown. Switching off is always reversible: the app stays on the phone, just asleep.
 */
val BLOAT = listOf(
    Bloat("com.facebook.appmanager", "Facebook App Manager", Safety.SAFE, "Pre-installed updater for Facebook"),
    Bloat("com.facebook.services", "Facebook Services", Safety.SAFE, "Runs in the background even without Facebook"),
    Bloat("com.facebook.system", "Facebook App Installer", Safety.SAFE, "Pre-installed installer"),
    Bloat("com.netflix.partner.activation", "Netflix activation", Safety.SAFE, "Partner stub, not the Netflix app"),
    Bloat("com.heytap.pictorial", "Lock screen magazine", Safety.SAFE, "Downloads wallpapers and ads"),
    Bloat("com.nearme.instant.platform", "Quick apps", Safety.SAFE, "Mini-app platform, mostly ads"),
    Bloat("com.heytap.browser", "Realme Browser", Safety.SAFE, "Keep one browser you actually use"),
    Bloat("com.heytap.music", "Realme Music", Safety.SAFE, "Only plays files stored on the phone"),
    Bloat("com.heytap.speechassist", "Breeno assistant", Safety.SAFE, "Voice assistant"),
    Bloat("com.coloros.assistantscreen", "Smart Assistant", Safety.SAFE, "The swipe-right card page; Umbra doesn't use it"),
    Bloat("com.coloros.healthcheck", "Phone health check", Safety.SAFE, "Diagnostics tool"),
    Bloat("com.coloros.compass2", "Compass", Safety.SAFE, "Maps has its own compass"),
    Bloat("com.google.android.apps.subscriptions.red", "Google One", Safety.SAFE, "Storage plan app"),
    Bloat("com.google.android.apps.tachyon", "Google Meet", Safety.SAFE, "Video calls"),
    Bloat("com.google.android.videos", "Google TV", Safety.SAFE, "Movie store"),
    Bloat("com.google.android.apps.magazines", "Google News", Safety.SAFE, "News feed"),
    Bloat("com.google.android.apps.podcasts", "Google Podcasts", Safety.SAFE, "Discontinued app"),
    Bloat("com.google.android.feedback", "Google Feedback", Safety.SAFE, "Sends crash reports"),
    Bloat("com.google.android.apps.youtube.music", "YouTube Music", Safety.SAFE, "Music streaming"),
    Bloat("com.google.android.apps.googleassistant", "Assistant shortcut", Safety.SAFE, "Just a shortcut icon"),
    Bloat("com.google.ar.core", "Google AR services", Safety.SAFE, "Only for AR apps and games"),
    Bloat("com.coloros.video", "Realme Video", Safety.CAREFUL, "Default video player; install another first"),
    Bloat("com.heytap.quicksearchbox", "Realme global search", Safety.CAREFUL, "Umbra has its own search"),
    Bloat("com.oppo.quicksearchbox", "Realme global search", Safety.CAREFUL, "Umbra has its own search"),
    Bloat("com.coloros.soundrecorder", "Recorder", Safety.CAREFUL, "Voice recorder"),
    Bloat("com.coloros.gamespaceui", "Game Space", Safety.CAREFUL, "Realme's game tools; may fight with Game mode"),
    Bloat("com.oplus.games", "Games (Realme)", Safety.CAREFUL, "Realme's game hub"),
    Bloat("com.heytap.themestore", "Theme Store", Safety.CAREFUL, "Themes and wallpapers"),
    Bloat("com.heytap.market", "App Market", Safety.CAREFUL, "Also updates some Realme apps"),
    Bloat("com.heytap.cloud", "HeyTap Cloud", Safety.CAREFUL, "Backup; switch off only if you don't use it"),
    Bloat("com.coloros.weather2", "Weather", Safety.CAREFUL, "Also feeds the weather on the lock screen"),
    Bloat("com.coloros.floatassistant", "Assistive ball", Safety.CAREFUL, "Floating shortcut button"),
    Bloat("com.coloros.smartsidebar", "Smart Sidebar", Safety.CAREFUL, "Edge panel"),
    Bloat("com.google.android.apps.wellbeing", "Digital Wellbeing", Safety.CAREFUL, "Screen-time stats and bedtime"),
    Bloat("com.google.android.projection.gearhead", "Android Auto", Safety.CAREFUL, "Needed for car screens"),
    Bloat("com.google.android.apps.docs", "Google Drive", Safety.CAREFUL, "Cloud files"),
    Bloat("com.google.android.apps.photos", "Google Photos", Safety.CAREFUL, "Install another gallery first"),
    Bloat("com.google.android.gm", "Gmail", Safety.CAREFUL, "Email"),
    Bloat("com.google.android.googlequicksearchbox", "Google app", Safety.CAREFUL, "Google search, Lens, Discover"),
    Bloat("com.android.chrome", "Chrome", Safety.CAREFUL, "Install another browser first"),
    Bloat("com.google.android.marvin.talkback", "TalkBack", Safety.CAREFUL, "Screen reader for blind users"),
    Bloat("com.android.vending", "Play Store", Safety.RISKY, "No app installs or updates while off"),
    Bloat("com.heytap.usercenter", "HeyTap account", Safety.RISKY, "Realme account; some system features need it"),
    Bloat("com.coloros.phonemanager", "Phone Manager", Safety.RISKY, "Realme's cleaner and permission tools"),
)

/** Cleaner: switch off junk, speed up animations, block apps in the background, freeze on screen off, undo all. */
class CleanerActivity : Activity() {
    private lateinit var page: Page
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, "Cleaner", "Switch off what you never use. Nothing is deleted; every switch can be turned back on.")
    }

    override fun onResume() {
        super.onResume()
        syncBackgroundBlock()
        build()
    }

    private fun build() {
        val c = page.ctx
        page.column.removeAllViews()
        val ready = Shell.ready

        if (!ready) {
            val g = page.group()
            g.addView(c.row("Shizuku isn't connected", "The Cleaner needs it to switch apps off. Tap to set it up.") {
                startActivity(Intent(this, SetupActivity::class.java))
            })
        }

        page.section("Speed")
        val anim = App.prefs.getString("anim_level", "1") ?: "1"
        page.column.addView(c.segmented(listOf("Normal", "Fast (0.5x)", "Off"), when (anim) { "0.5" -> 1; "0" -> 2; else -> 0 }) { i ->
            if (!ready) { needShizuku(); return@segmented }
            val v = listOf("1", "0.5", "0")[i]
            App.prefs.edit().putString("anim_level", v).apply()
            App.bg.execute {
                if (App.prefs.getString("anim_orig", null) == null)
                    App.prefs.edit().putString("anim_orig", Shell.getSetting("global", "animator_duration_scale") ?: "1").apply()
                Shell.run(listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").joinToString(" ; ") { "settings put global $it $v" })
            }
        }, lp())
        page.column.addView(c.text("System animations only. Umbra itself always stays quick.", 12f, Ui.FAINT), lp().margins(t = c.dp(8), l = c.dp(4)))

        page.section("Built-in apps")
        val installed = BLOAT.mapNotNull { b -> appInfo(b.pkg)?.let { b to it } }.distinctBy { it.first.pkg }
        val g = page.group()
        if (installed.isEmpty()) g.addView(c.row("Nothing found", "None of the known junk apps are on this phone."))
        installed.forEachIndexed { i, (b, ai) ->
            if (i > 0) g.addView(c.divider())
            val on = isOn(ai)
            val label = runCatching { packageManager.getApplicationLabel(ai).toString() }.getOrDefault(b.name)
            val r = c.row(label, "${b.safety.label} · ${b.note}", c.toggle(on, Ui.TEXT) { want ->
                if (!ready) { needShizuku(); build(); return@toggle }
                if (!want && b.safety == Safety.RISKY) confirmRisky(b) { setApp(b.pkg, false) } else setApp(b.pkg, want)
            })
            (r.tag as? android.widget.TextView)?.let { d ->
                val s = android.text.SpannableString(d.text)
                s.setSpan(android.text.style.ForegroundColorSpan(b.safety.color), 0, b.safety.label.length, 0)
                d.text = s
            }
            g.addView(r)
        }

        page.section("Background")
        val g2 = page.group()
        g2.addView(c.row("Never run in the background", "${Lists.get(Lists.KEY_BG_ALWAYS) { emptySet() }.size} apps. They still work when you open them.") {
            startActivity(Intent(this, AppPickerActivity::class.java).putExtra("key", Lists.KEY_BG_ALWAYS).putExtra("title", "Never in background"))
        })
        g2.addView(c.divider())
        g2.addView(c.row("Stop when the screen turns off", "${Lists.get(Lists.KEY_FREEZE) { emptySet() }.size} apps. Fully closed each time you lock the phone.") {
            startActivity(Intent(this, AppPickerActivity::class.java).putExtra("key", Lists.KEY_FREEZE).putExtra("title", "Stop on screen off"))
        })

        page.column.addView(c.text("Undo everything", 15f, Ui.RISKY, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            background = c.pill(0xFF141416.toInt(), 100, withAlpha(Ui.RISKY, 0x55))
            setPadding(0, c.dp(16), 0, c.dp(16))
            pressable { confirmUndo() }
        }, lp().margins(t = c.dp(26)))
    }

    private fun appInfo(pkg: String): ApplicationInfo? = try {
        packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
    } catch (_: PackageManager.NameNotFoundException) { null }

    private fun isOn(ai: ApplicationInfo) = ai.enabled && (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0

    private fun log(): MutableSet<String> = HashSet(App.prefs.getStringSet("clean_log", emptySet())!!)

    /** Off: disable for this user; if Realme refuses, remove for this user only (restorable). On: the reverse. */
    private fun setApp(pkg: String, on: Boolean) {
        App.bg.execute {
            val l = log()
            var ok: Boolean
            if (!on) {
                ok = Shell.run("cmd package disable-user --user 0 $pkg").contains("disabled")
                if (ok) l += "disabled:$pkg"
                else {
                    ok = Shell.run("cmd package uninstall -k --user 0 $pkg").contains("Success")
                    if (ok) l += "removed:$pkg"
                }
            } else {
                Shell.run("cmd package install-existing --user 0 $pkg")
                ok = Shell.run("cmd package enable --user 0 $pkg").contains("enabled")
                l.remove("disabled:$pkg"); l.remove("removed:$pkg")
            }
            App.prefs.edit().putStringSet("clean_log", l).apply()
            main.post {
                if (!ok) Toast.makeText(this, "Realme didn't allow that for this app.", Toast.LENGTH_SHORT).show()
                if (!isFinishing) build()
            }
        }
    }

    /** Applies the "never in background" list: new apps get blocked, removed apps get their normal rights back. */
    private fun syncBackgroundBlock() {
        if (!Shell.ready) return
        val want = Lists.get(Lists.KEY_BG_ALWAYS) { emptySet() }
        val had = App.prefs.getStringSet("bg_always_applied", emptySet())!!
        if (want == had) return
        App.bg.execute {
            val cmds = (want - had).map { "cmd appops set $it RUN_ANY_IN_BACKGROUND ignore" } +
                (had - want).map { "cmd appops set $it RUN_ANY_IN_BACKGROUND default" }
            cmds.chunked(20).forEach { Shell.run(it.joinToString(" ; ")) }
            App.prefs.edit().putStringSet("bg_always_applied", HashSet(want)).apply()
        }
    }

    private fun confirmRisky(b: Bloat, go: () -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Switch off ${b.name}?")
            .setMessage("${b.note}. You can switch it back on here at any time.")
            .setPositiveButton("Switch off") { _, _ -> go() }
            .setNegativeButton("Cancel") { _, _ -> build() }
            .show()
    }

    private fun confirmUndo() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Undo everything?")
            .setMessage("Turns every app back on, puts animations back, and clears the background and screen-off lists.")
            .setPositiveButton("Undo all") { _, _ -> undoAll() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun undoAll() {
        if (!Shell.ready) { needShizuku(); return }
        App.bg.execute {
            val cmds = ArrayList<String>()
            for (e in log()) {
                val pkg = e.substringAfter(':')
                cmds += "cmd package install-existing --user 0 $pkg"
                cmds += "cmd package enable --user 0 $pkg"
            }
            App.prefs.getString("anim_orig", null)?.let { v ->
                listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").forEach { cmds += "settings put global $it $v" }
            }
            App.prefs.getStringSet("bg_always_applied", emptySet())!!.forEach { cmds += "cmd appops set $it RUN_ANY_IN_BACKGROUND default" }
            cmds.chunked(20).forEach { Shell.run(it.joinToString(" ; ")) }
            App.prefs.edit().remove("clean_log").remove("anim_orig").remove("anim_level").remove("bg_always_applied")
                .remove(Lists.KEY_BG_ALWAYS).remove(Lists.KEY_FREEZE).apply()
            main.post { Toast.makeText(this, "Everything is back to how it was.", Toast.LENGTH_SHORT).show(); if (!isFinishing) build() }
        }
    }

    private fun needShizuku() = Toast.makeText(this, "Start Shizuku first (Settings → Shizuku).", Toast.LENGTH_SHORT).show()
}
