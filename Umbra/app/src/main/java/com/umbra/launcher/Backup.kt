package com.umbra.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Saves Umbra's settings (modes, lists, pins, schedule, app counts) to a file you choose, and loads them back. */
object Backup {
    /** Things that describe "right now" (the active mode, undo lists, timers), not your choices. */
    private val skip = setOf(
        "mode", "reason", "return_to", "return_reason", "game_pkg", "undo", "undo_pending",
        "todo", "todo_tapped", "todo_before", "timer_end", "timer_left", "survival_snooze",
        "heat_set", "heat_old_val", "heat_old_mode", "heat_warned", "anim_orig", "bg_always_applied", "clean_log",
    )
    private fun keep(k: String) = k !in skip && !k.startsWith("zen_rule_")

    fun export(ctx: Context): String {
        val out = JSONObject().put("app", "umbra").put("version", 1)
        out.put("prefs", dump(App.prefs.all.filterKeys(::keep)))
        out.put("counts", dump(ctx.getSharedPreferences("counts", Context.MODE_PRIVATE).all))
        return out.toString(2)
    }

    /** Returns how many settings were loaded, or -1 if the file isn't an Umbra backup. */
    fun import(ctx: Context, text: String): Int {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return -1
        if (root.optString("app") != "umbra") return -1
        var n = load(root.optJSONObject("prefs"), App.prefs.edit()) { keep(it) }
        n += load(root.optJSONObject("counts"), ctx.getSharedPreferences("counts", Context.MODE_PRIVATE).edit()) { true }
        Lists.invalidatePaused()
        Pins.invalidate()
        return n
    }

    private fun dump(m: Map<String, *>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) {
            val t = when (v) {
                is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is String -> "s"; is Set<*> -> "set"; else -> continue
            }
            o.put(k, JSONObject().put("t", t).put("v", if (v is Set<*>) JSONArray(v.toList()) else v))
        }
        return o
    }

    private fun load(o: JSONObject?, e: android.content.SharedPreferences.Editor, ok: (String) -> Boolean): Int {
        if (o == null) return 0
        var n = 0
        for (k in o.keys()) {
            if (!ok(k)) continue
            val item = o.optJSONObject(k) ?: continue
            when (item.optString("t")) {
                "b" -> e.putBoolean(k, item.optBoolean("v"))
                "i" -> e.putInt(k, item.optInt("v"))
                "l" -> e.putLong(k, item.optLong("v"))
                "f" -> e.putFloat(k, item.optDouble("v").toFloat())
                "s" -> e.putString(k, item.optString("v"))
                "set" -> { val a = item.optJSONArray("v") ?: continue; e.putStringSet(k, (0 until a.length()).map { a.optString(it) }.toHashSet()) }
                else -> continue
            }
            n++
        }
        e.commit()
        return n
    }
}
