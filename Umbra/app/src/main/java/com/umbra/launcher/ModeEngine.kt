package com.umbra.launcher

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Switches modes. Before any change it reads the current value and stores the command that puts it back
 * (the "undo list"). Ending a mode runs that list, so your own settings always come back.
 */
object ModeEngine {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val prefs get() = App.prefs
    private var warned = false

    val current: Mode get() = Mode.of(prefs.getString("mode", null))
    val reason: Reason get() = runCatching { Reason.valueOf(prefs.getString("reason", null) ?: "MANUAL") }.getOrDefault(Reason.MANUAL)
    val returnTo: Mode get() = Mode.of(prefs.getString("return_to", null))

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun changed() = main.post { listeners.forEach { it() } }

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
        changed()
        if (mode.tweaks.any { mode.isOn(it.first) } && !Shell.ready && !warned) {
            warned = true // once per app start is enough
            main.post { Toast.makeText(App.ctx, "Shizuku is off, so only the look changed. Long-press the circle → Setup.", Toast.LENGTH_LONG).show() }
        }
        worker.execute {
            restoreAll()
            if (Shell.ready) applyMode(mode, gamePkg)
            changed()
        }
    }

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

    // ---- applying and undoing ----

    private fun restoreAll() {
        val undo = prefs.getString("undo", "").orEmpty()
        if (undo.isBlank()) return
        if (!Shell.ready) return // keep the list; it runs once Shizuku is back
        undo.lines().filter { it.isNotBlank() }.reversed().chunked(25).forEach { Shell.run(it.joinToString(" ; ")) }
        prefs.edit().remove("undo").commit()
    }

    private fun applyMode(mode: Mode, gamePkg: String?) {
        val undo = ArrayList<String>()
        for ((t, _) in mode.tweaks) {
            if (!mode.isOn(t)) continue
            runCatching { apply(t, gamePkg, undo) }
            // Save after each tweak, so a crash halfway still knows how to undo what was done.
            prefs.edit().putString("undo", undo.joinToString("\n")).commit()
        }
    }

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

    private fun apply(t: Tweak, game: String?, undo: MutableList<String>) {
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
            Tweak.GRAYSCALE -> {
                setting("secure", "accessibility_display_daltonizer", "0", undo)
                setting("secure", "accessibility_display_daltonizer_enabled", "1", undo)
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
