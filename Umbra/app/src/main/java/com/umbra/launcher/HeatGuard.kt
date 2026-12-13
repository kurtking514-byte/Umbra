package com.umbra.launcher

import android.provider.Settings

/**
 * The old heat guard dimmed the screen during hot games. It's gone (Umbra no longer touches brightness);
 * this only puts the brightness back if an older version left it dimmed.
 */
object HeatGuard {
    private val p get() = App.prefs

    fun sync() {
        val set = p.getInt("heat_set", -1)
        if (set < 0) return
        val cr = App.ctx.contentResolver
        val now = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(set)
        if (now == set && Access.canWriteSettings()) runCatching {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, p.getInt("heat_old_val", set))
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, p.getInt("heat_old_mode", 0))
        }
        p.edit().remove("heat_set").remove("heat_old_val").remove("heat_old_mode").remove("heat_guard").remove("heat_warned").apply()
    }
}
