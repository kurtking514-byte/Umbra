package com.umbra.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Switches modes. Each change can happen three ways, best first:
 *  1. Extra power (Shizuku) if it's running: everything automatic.
 *  2. A normal permission (Do Not Disturb access, Modify system settings): automatic, no Developer options.
 *  3. A one-tap item on Home ([Todo]) for what Android doesn't let normal apps switch.
 * Before any automatic change Umbra stores how to put it back (the "undo list"); ending a mode runs that list.
 */
object ModeEngine {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val prefs get() = App.prefs

    val current: Mode get() = Mode.of(prefs.getString("mode", null))
    val reason: Reason get() = runCatching { Reason.valueOf(prefs.getString("reason", null) ?: "MANUAL") }.getOrDefault(Reason.MANUAL)
    val returnTo: Mode get() = Mode.of(prefs.getString("return_to", null))

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() = main.post { listeners.forEach { it() } }

    fun switchTo(mode: Mode, why: Reason = Reason.MANUAL, gamePkg: String? = null, keepReturn: Boolean = false) {
        val prev = current
        val prevReason = reason
        val e = prefs.edit().putString("mode", mode.key).putString("reason", why.name).putString("game_pkg", gamePkg)
        if (!keepReturn) {
            if (why == Reason.MANUAL) e.remove("return_to").remove("return_reason")
            else e.putString("return_to", prev.key).putString("return_reason", prevReason.name)
        }
        if (mode == Mode.STUDY && prev != Mode.STUDY) e.remove("timer_end").remove("timer_left")
        e.apply()
        Lists.invalidatePaused()
        changed()
        worker.execute {
            restoreAll()
            applyMode(mode, gamePkg)
            if (why == Reason.SURVIVAL) remindSurvival()
            changed()
            main.post { HeatGuard.sync() }
        }
    }

    /** Apply the current mode again, e.g. after a permission was just allowed. */
    fun reapply() = switchTo(current, reason, prefs.getString("game_pkg", null), keepReturn = true)

    /** Leave an automatic mode and go back to whatever was on before it. */
    fun endAuto() {
        val back = returnTo
        val backReason = runCatching { Reason.valueOf(prefs.getString("return_reason", null) ?: "MANUAL") }.getOrDefault(Reason.MANUAL)
        prefs.edit().remove("return_to").remove("return_reason").apply()
        switchTo(back, backReason, keepReturn = true)
    }

    // ---- automatic triggers ----

    fun onGameLaunch(pkg: String) {
        if (!prefs.getBoolean("auto_game", true)) return
        val cur = current
        if (cur.isGame || cur == Mode.SURVIVAL) return
        val pick = Mode.of(prefs.getString("game_pick_$pkg", null) ?: prefs.getString("game_pick_default", Mode.GAME_PERF.key))
        switchTo(if (pick.isGame) pick else Mode.GAME_PERF, Reason.GAME, pkg)
    }

    /** Called when Home comes back on screen: the game was closed or left. */
    fun onHomeShown() {
        if (reason == Reason.GAME && current.isGame) endAuto()
    }

    fun onSleepStart() {
        val cur = current
        if (cur == Mode.SLEEP || cur == Mode.SURVIVAL || cur.isGame) return
        switchTo(Mode.SLEEP, Reason.SLEEP)
    }

    fun onSleepEnd() {
        if (current == Mode.SLEEP && reason == Reason.SLEEP) endAuto()
    }

    fun onBattery(level: Int, charging: Boolean) {
        if (charging) { prefs.edit().remove("survival_snooze").apply(); return }
        if (!prefs.getBoolean("auto_survival", true)) return
        val limit = prefs.getInt("survival_level", 15)
        if (level > limit || current == Mode.SURVIVAL || prefs.getBoolean("survival_snooze", false)) return
        prefs.edit().putBoolean("survival_snooze", true).apply() // don't force it again until the next charge
        switchTo(Mode.SURVIVAL, Reason.SURVIVAL)
        main.post { Toast.makeText(App.ctx, "Battery at $level%. Survival mode is on.", Toast.LENGTH_LONG).show() }
    }

    /** Shizuku came back: run any undo commands that had to wait for it (e.g. after a restart mid-mode). */
    fun retryPending() = worker.execute {
        val pending = prefs.getString("undo_pending", "").orEmpty().lines().filter { it.isNotBlank() }
        if (pending.isEmpty() || !Shell.ready) return@execute
        pending.chunked(25).forEach { Shell.run(it.joinToString(" ; ")) }
        prefs.edit().remove("undo_pending").commit()
        changed()
    }

    // ---- undoing ----

    private fun restoreAll() {
        val undo = prefs.getString("undo", "").orEmpty().lines().filter { it.isNotBlank() }.reversed()
        val shell = ArrayList<String>()
        for (entry in undo) {
            if (Access.undo(entry)) continue
            shell += entry
        }
        if (shell.isNotEmpty()) {
            if (Shell.ready) shell.chunked(25).forEach { Shell.run(it.joinToString(" ; ")) }
            else {
                // Keep them; they run as soon as Shizuku is back (see retryPending).
                val pending = prefs.getString("undo_pending", "").orEmpty()
                prefs.edit().putString("undo_pending", (pending.lines().filter { it.isNotBlank() } + shell).joinToString("\n")).commit()
            }
        }
        prefs.edit().remove("undo").commit()
        Todo.offerRestore()
    }

    // ---- applying ----

    private fun applyMode(mode: Mode, gamePkg: String?) {
        val on = mode.tweaks.map { it.first }.filter { mode.isOn(it) }
        if (on.isEmpty()) return
        val undo = ArrayList<String>()
        fun save() = prefs.edit().putString("undo", undo.joinToString("\n")).commit()

        if (Shell.ready) {
            retryPendingNow()
            for (t in on) {
                runCatching { applyShell(t, gamePkg, undo) }
                save() // after each one, so a crash halfway still knows how to undo what was done
            }
            return
        }

        // Normal permissions: silence and screen effects together, as one Android "Mode".
        val filter = when {
            Tweak.DND_ALARMS in on -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            Tweak.DND_PRIORITY in on -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else -> NotificationManager.INTERRUPTION_FILTER_ALL
        }
        val gray = Tweak.GRAYSCALE in on && Access.hasModes
        val dark = Tweak.DARK in on && Access.hasModes
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL || gray || dark) {
            if (Access.canSilence()) runCatching { Access.zenOn(mode, filter, gray, dark) }
                .onFailure { android.util.Log.w("Umbra", "silence failed", it) }.getOrNull()?.let { undo += it }
            else Todo.add("PERM_DND:1")
        }
        if (Tweak.ROTATE_ON in on || Tweak.BRIGHT_AUTO in on) {
            if (Access.canWriteSettings()) {
                if (Tweak.ROTATE_ON in on) Access.putSystem(Settings.System.ACCELEROMETER_ROTATION, 1)?.let { undo += it }
                if (Tweak.BRIGHT_AUTO in on) Access.putSystem(Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)?.let { undo += it }
            } else Todo.add("PERM_WRITE:1")
        }
        save()

        // One-tap items for the rest.
        val items = LinkedHashMap<String, String>()
        for (t in on) when (t) {
            Tweak.SAVER_ON -> items["SAVER"] = "SAVER:1"
            Tweak.SAVER_OFF -> items["SAVER"] = "SAVER:0"
            Tweak.HZ_MAX -> items["HZ"] = "HZ:max"
            Tweak.HZ_60 -> items["HZ"] = "HZ:60"
            Tweak.WIFI_OFF, Tweak.DATA_OFF -> items["NET"] = "NET:0"
            Tweak.LOCATION_ON -> items["LOC"] = "LOC:1"
            Tweak.BT_OFF -> items["BT"] = "BT:0"
            else -> {}
        }
        Todo.rememberBefore(items.keys)
        items.values.forEach { if (!Todo.isDone(it)) Todo.add(it) }
    }

    private fun retryPendingNow() {
        val pending = prefs.getString("undo_pending", "").orEmpty().lines().filter { it.isNotBlank() }
        if (pending.isEmpty()) return
        pending.chunked(25).forEach { Shell.run(it.joinToString(" ; ")) }
        prefs.edit().remove("undo_pending").commit()
    }

    /** Survival switched on by itself and battery saver needs a tap: say so in a notification. */
    private fun remindSurvival() {
        if (!Todo.open().contains("SAVER:1") || !Access.canNotify()) return
        val ctx = App.ctx
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("survival", "Low battery", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, 5, Todo.intent("SAVER:1"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, "survival")
            .setSmallIcon(R.drawable.ic_survival)
            .setContentTitle("Survival mode is on")
            .setContentText("Tap to turn on battery saver too.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(8, n) }
    }

    // ---- Extra power (Shizuku): everything automatic ----

    private fun setting(ns: String, key: String, value: String, undo: MutableList<String>) {
        val old = Shell.getSetting(ns, key)
        if (old == value) return
        Shell.run("settings put $ns $key $value")
        undo += if (old == null) "settings delete $ns $key" else "settings put $ns $key $old"
    }

    private fun power(on: Boolean, undo: MutableList<String>) {
        val was = Shell.getSetting("global", "low_power") == "1"
        if (was == on) return
        Shell.run("cmd power set-mode ${if (on) 1 else 0}")
        undo += "cmd power set-mode ${if (was) 1 else 0}"
    }

    private fun dnd(level: String, undo: MutableList<String>) {
        val old = when (Shell.getSetting("global", "zen_mode")) { "1" -> "priority"; "2" -> "none"; "3" -> "alarms"; else -> "off" }
        if (old == level) return
        Shell.run("cmd notification set_dnd $level")
        undo += "cmd notification set_dnd $old"
    }

    private fun suspend(pkgs: Collection<String>, undo: MutableList<String>) {
        if (pkgs.isEmpty()) return
        pkgs.chunked(25).forEach { part -> Shell.run(part.joinToString(" ; ") { "cmd package suspend --user 0 $it" }) }
        pkgs.forEach { undo += "cmd package unsuspend --user 0 $it" }
    }

    private fun applyShell(t: Tweak, game: String?, undo: MutableList<String>) {
        when (t) {
            Tweak.KILL_BACKGROUND -> Shell.run("am kill-all")
            Tweak.SAVER_ON -> power(true, undo)
            Tweak.SAVER_OFF -> power(false, undo)
            Tweak.HZ_MAX -> { setting("system", "peak_refresh_rate", App.maxHz, undo); setting("system", "min_refresh_rate", App.maxHz, undo) }
            Tweak.HZ_60 -> { setting("system", "peak_refresh_rate", "60.0", undo); setting("system", "min_refresh_rate", "60.0", undo) }
            Tweak.ANIM_OFF -> listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
                .forEach { setting("global", it, "0", undo) }
            Tweak.DND_PRIORITY -> dnd("priority", undo)
            Tweak.DND_ALARMS -> dnd("alarms", undo)
            Tweak.ROTATE_ON -> setting("system", "accelerometer_rotation", "1", undo)
            Tweak.BRIGHT_AUTO -> setting("system", "screen_brightness_mode", "1", undo)
            Tweak.GRAYSCALE -> {
                setting("secure", "accessibility_display_daltonizer", "0", undo)
                setting("secure", "accessibility_display_daltonizer_enabled", "1", undo)
            }
            Tweak.DARK -> {
                val was = Shell.run("cmd uimode night").substringAfter(':', "").trim()
                if (was != "yes") { Shell.run("cmd uimode night yes"); undo += "cmd uimode night ${was.ifEmpty { "no" }}" }
            }
            Tweak.LOCATION_ON -> if (!Shell.run("cmd location is-location-enabled").contains("true")) {
                Shell.run("cmd location set-location-enabled true")
                undo += "cmd location set-location-enabled false"
            }
            Tweak.WIFI_OFF -> if (Shell.getSetting("global", "wifi_on") != "0") {
                Shell.run("cmd wifi set-wifi-enabled disabled || svc wifi disable")
                undo += "cmd wifi set-wifi-enabled enabled || svc wifi enable"
            }
            Tweak.DATA_OFF -> if (Shell.getSetting("global", "mobile_data") == "1") {
                Shell.run("svc data disable"); undo += "svc data enable"
            }
            Tweak.BT_OFF -> if (Shell.getSetting("global", "bluetooth_on") == "1") {
                Shell.run("cmd bluetooth_manager disable || svc bluetooth disable")
                undo += "cmd bluetooth_manager enable || svc bluetooth enable"
            }
            Tweak.PAUSE_DISTRACTING -> suspend(Lists.study(), undo)
            Tweak.ONLY_ESSENTIALS -> suspend(Lists.survivalTargets(), undo)
            Tweak.BLOCK_BACKGROUND -> for (pkg in Lists.backgroundBlock()) {
                if (Shell.run("cmd appops get $pkg RUN_ANY_IN_BACKGROUND").contains("ignore")) continue
                Shell.run("cmd appops set $pkg RUN_ANY_IN_BACKGROUND ignore")
                undo += "cmd appops set $pkg RUN_ANY_IN_BACKGROUND default"
            }
            Tweak.GAME_PERFORMANCE -> if (game != null) { Shell.run("cmd game mode performance $game"); undo += "cmd game mode standard $game" }
            Tweak.GAME_BATTERY -> if (game != null) { Shell.run("cmd game mode battery $game"); undo += "cmd game mode standard $game" }
        }
    }
}
