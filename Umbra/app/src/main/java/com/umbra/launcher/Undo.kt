package com.umbra.launcher

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

/** Puts back everything Umbra changed on the phone, and stops it from changing anything again by itself. */
object Undo {
    private val p get() = App.prefs
    private val ANIM = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")

    /** Runs on the mode engine's own thread, after the current mode has ended. [done] is called on the main thread. */
    fun all(done: () -> Unit) {
        p.edit().putBoolean("auto_game", false).putBoolean("auto_survival", false).putBoolean("sleep_auto", false)
            .putBoolean("dtap_lock", false).apply()
        Schedule.sync(App.ctx)
        LockService.instance?.disableSelf()
        ModeEngine.switchTo(Mode.DAILY)
        ModeEngine.afterModes {
            removeAndroidModes()
            if (Shell.ready) {
                unpauseApps()
                cleaner()
            } else p.edit().remove(Lists.KEY_BG_ALWAYS).remove(Lists.KEY_FREEZE).commit()
            Handler(Looper.getMainLooper()).post(done)
        }
    }

    /** What the Cleaner did: apps off or removed, animation speed, background blocks, the screen-off list. Needs Extra power. */
    fun cleaner() {
        val cmds = ArrayList<String>()
        for (e in p.getStringSet("clean_log", emptySet())!!) {
            val pkg = e.substringAfter(':')
            cmds += "cmd package install-existing --user 0 $pkg"
            cmds += "cmd package enable --user 0 $pkg"
        }
        p.getString("anim_orig", null)?.let { v -> ANIM.forEach { cmds += "settings put global $it $v" } }
        p.getStringSet("bg_always_applied", emptySet())!!.forEach { cmds += "cmd appops set $it RUN_ANY_IN_BACKGROUND default" }
        cmds.chunked(20).forEach { Shell.run(it.joinToString(" ; ")) }
        p.edit().remove("clean_log").remove("anim_orig").remove("anim_level").remove("bg_always_applied")
            .remove(Lists.KEY_BG_ALWAYS).remove(Lists.KEY_FREEZE).commit()
    }

    /** Safety net for the undo list: wakes any app still paused. Only lifts pauses made through Extra power. */
    private fun unpauseApps() {
        val paused = App.ctx.packageManager.getInstalledApplications(0).filter { it.flags and ApplicationInfo.FLAG_SUSPENDED != 0 }
        paused.map { "cmd package unsuspend --user 0 ${it.packageName}" }.chunked(25).forEach { Shell.run(it.joinToString(" ; ")) }
    }

    /** Deletes the "Umbra · Study" style entries from Android's Modes page. */
    private fun removeAndroidModes() {
        if (!Access.canSilence()) return
        val nm = App.ctx.getSystemService(NotificationManager::class.java)
        runCatching { nm.automaticZenRules.keys.forEach { nm.removeAutomaticZenRule(it) } }
        val e = p.edit()
        p.all.keys.filter { it.startsWith("zen_rule_") }.forEach { e.remove(it) }
        e.commit()
    }

    /** Changes made with Extra power that can only be put back with it. */
    fun needsPower() = !Shell.ready && (!p.getString("undo_pending", "").isNullOrBlank() || p.contains("anim_orig") ||
        !p.getStringSet("clean_log", emptySet()).isNullOrEmpty() || !p.getStringSet("bg_always_applied", emptySet()).isNullOrEmpty())

    /** True when no mode, schedule or list is left that could change the phone. */
    fun isClean() = ModeEngine.current == Mode.DAILY && !Schedule.enabled() && !Lock.enabled() &&
        !p.getBoolean("auto_game", true) && !p.getBoolean("auto_survival", true) && p.getString("undo", "").isNullOrBlank() &&
        p.getStringSet(Lists.KEY_FREEZE, emptySet()).isNullOrEmpty() && p.getStringSet(Lists.KEY_BG_ALWAYS, emptySet()).isNullOrEmpty() &&
        !(Shell.ready && (p.contains("anim_orig") || !p.getStringSet("clean_log", emptySet()).isNullOrEmpty()))

    fun accessibilityOn(ctx: Context) = ctx.getSystemService(AccessibilityManager::class.java)
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo.serviceInfo.packageName == ctx.packageName }

    fun developerOn(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
}

/** One button for everything Umbra can put back itself, then the few things only you can switch. Each ticks itself off. */
class UndoActivity : Activity() {
    private lateinit var page: Page
    private var busy = false
    private val access by lazy { getSystemService(AccessibilityManager::class.java) }
    private val accessListener = AccessibilityManager.AccessibilityStateChangeListener { build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, "Undo everything")
        access.addAccessibilityStateChangeListener(accessListener)
    }

    override fun onDestroy() { access.removeAccessibilityStateChangeListener(accessListener); super.onDestroy() }

    override fun onResume() { super.onResume(); build() }

    private fun build() {
        page.column.removeAllViews()
        var n = 1
        page.step(n++, "Put everything back", null, !busy && Undo.isClean(), if (busy) "Wait" else "Undo") { if (!busy) confirm() }
        if (Undo.needsPower()) page.step(n++, "Start Extra power", "Some changes need it to go back. Then tap Undo.", false, "Open") {
            startActivity(Intent(this, ExtraPowerActivity::class.java))
        }
        page.step(n++, "Accessibility off", null, !Undo.accessibilityOn(this), "Open") {
            startSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        page.step(n++, "Developer options off", null, !Undo.developerOn(this), "Open") {
            startSafe(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        page.step(n++, "Use your old home app", null, !SettingsActivity.isHome(this), "Choose") {
            startSafe(Intent(Settings.ACTION_HOME_SETTINGS))
        }
        page.step(n, "Uninstall Umbra", null, false, "Remove") {
            startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
        }
    }

    private fun confirm() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Undo everything?")
            .setMessage("Ends the current mode and turns off everything Umbra does by itself, including double-tap to lock. Your look and apps stay.")
            .setPositiveButton("Undo") { _, _ ->
                busy = true; build()
                Undo.all { busy = false; if (!isFinishing && !isDestroyed) build() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
