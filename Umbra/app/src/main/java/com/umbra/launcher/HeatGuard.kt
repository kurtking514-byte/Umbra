package com.umbra.launcher

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

/**
 * Heat guard. A hot phone slows itself down, which is the lag that shows up after 10-20 minutes of a game.
 * Android tells apps shortly before that happens. While a Game mode is on, Umbra listens for it and dims the
 * screen a little (the screen is one of the biggest heat sources), then puts the brightness back once the
 * phone has cooled or the game ends. Listens only during games; no polling outside them.
 */
object HeatGuard {
    private val main = Handler(Looper.getMainLooper())
    private val pm get() = App.ctx.getSystemService(PowerManager::class.java)
    private val p get() = App.prefs
    private var listening = false

    private val listener = PowerManager.OnThermalStatusChangedListener { check() }
    // The forecast below can warn a little earlier than the status change; asked at most every 20 s.
    private val poll = object : Runnable {
        override fun run() { check(); main.postDelayed(this, 20_000) }
    }

    fun enabled() = p.getBoolean("heat_guard", true)

    /** Call after any mode change (main thread). Starts or stops listening, and restores brightness when a game ends. */
    fun sync() {
        val want = enabled() && ModeEngine.current.isGame
        if (want && !listening) {
            runCatching { pm.addThermalStatusListener(App.ctx.mainExecutor, listener) }
            main.postDelayed(poll, 20_000)
            listening = true
            p.edit().remove("heat_warned").apply()
            check()
        } else if (!want && listening) {
            runCatching { pm.removeThermalStatusListener(listener) }
            main.removeCallbacks(poll)
            listening = false
        }
        if (!want) cool()
    }

    private fun headroom(): Float =
        if (Build.VERSION.SDK_INT >= 30) runCatching { pm.getThermalHeadroom(10) }.getOrDefault(Float.NaN) else Float.NaN

    /** The forecast value at which this phone reaches [status]. Each phone has its own; Android 15+ tells us. */
    private fun level(status: Int, fallback: Float): Float =
        if (Build.VERSION.SDK_INT >= 35) runCatching { pm.thermalHeadroomThresholds[status] }.getOrNull()?.takeIf { !it.isNaN() } ?: fallback
        else fallback

    private fun check() {
        val status = pm.currentThermalStatus
        val h = headroom() // 1.0 = Android starts slowing down; NaN = this phone doesn't say
        val hotAt = level(PowerManager.THERMAL_STATUS_MODERATE, 0.95f)
        val calmBelow = level(PowerManager.THERMAL_STATUS_LIGHT, 0.85f)
        when {
            status >= PowerManager.THERMAL_STATUS_MODERATE || (!h.isNaN() && h >= hotAt) -> dim()
            status <= PowerManager.THERMAL_STATUS_LIGHT && (h.isNaN() || h < calmBelow) -> cool()
        }
    }

    private fun dim() {
        if (p.contains("heat_set")) return
        if (!Access.canWriteSettings()) {
            if (!p.getBoolean("heat_warned", false)) {
                p.edit().putBoolean("heat_warned", true).apply()
                toast("Phone is getting hot. Lower the brightness a little to keep the game smooth.")
            }
            return
        }
        val cr = App.ctx.contentResolver
        val mode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        // With auto-brightness the stored value isn't what's on screen, so start from a sensible cap.
        val base = if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) minOf(cur, 180) else cur
        val target = maxOf(25, base * 7 / 10)
        if (mode != Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC && target >= cur) return
        val ok = runCatching {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, target)
        }.getOrDefault(false)
        if (!ok) return
        p.edit().putInt("heat_old_mode", mode).putInt("heat_old_val", cur).putInt("heat_set", target).apply()
        toast("Phone is getting hot. Screen dimmed a little to keep the game smooth.")
    }

    /** Put the brightness back, unless you changed it yourself in the meantime. */
    private fun cool() {
        val set = p.getInt("heat_set", -1)
        if (set < 0) return
        val cr = App.ctx.contentResolver
        val now = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(set)
        if (now == set && Access.canWriteSettings()) runCatching {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, p.getInt("heat_old_val", set))
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, p.getInt("heat_old_mode", 0))
        }
        p.edit().remove("heat_set").remove("heat_old_val").remove("heat_old_mode").apply()
    }

    private fun toast(s: String) = main.post { Toast.makeText(App.ctx, s, Toast.LENGTH_LONG).show() }
}
