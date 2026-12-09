package com.umbra.launcher

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import android.annotation.TargetApi

/**
 * What Umbra can do with normal permissions (no Developer options, no Shizuku):
 * - Do Not Disturb access: silence and, on Android 15+, Android "Modes" with grayscale and dark screen.
 * - Modify system settings: auto-rotate and auto-brightness.
 * Everything else becomes a one-tap item (see [Todo]).
 */
object Access {
    private val ctx get() = App.ctx
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    fun canSilence(): Boolean = nm.isNotificationPolicyAccessGranted
    fun canWriteSettings(): Boolean = Settings.System.canWrite(ctx)
    fun canNotify(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Grayscale and dark screen need Android 15's Modes. */
    val hasModes: Boolean get() = Build.VERSION.SDK_INT >= 35

    fun silenceIntent() = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
    fun writeSettingsIntent() = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    // ---- silence + screen effects ----

    /**
     * Turns on this mode's Do Not Disturb level and screen effects. Returns the undo entry, or null if nothing
     * was needed or allowed. [filter] is a NotificationManager.INTERRUPTION_FILTER_* value (ALL = no silence).
     */
    fun zenOn(mode: Mode, filter: Int, gray: Boolean, dark: Boolean): String? {
        if (!canSilence()) return null
        if (Build.VERSION.SDK_INT >= 35) {
            val r = runCatching { zenRuleOn(mode, filter, gray, dark) }
            if (r.isSuccess) return r.getOrNull()
            android.util.Log.w("Umbra", "Android Mode refused, using plain Do Not Disturb", r.exceptionOrNull())
        }
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) return null
        val old = nm.currentInterruptionFilter
        nm.setInterruptionFilter(filter)
        return "filter:$old"
    }

    /** Runs one undo entry made by this object. Returns false if the entry isn't ours. */
    fun undo(entry: String): Boolean {
        when {
            entry.startsWith("zen:") -> runCatching { if (Build.VERSION.SDK_INT >= 35) zenRuleOff(Mode.of(entry.removePrefix("zen:"))) }
            entry.startsWith("filter:") -> runCatching { if (canSilence()) nm.setInterruptionFilter(entry.removePrefix("filter:").toInt()) }
            entry.startsWith("sys:") -> runCatching {
                val (k, v) = entry.removePrefix("sys:").split('=', limit = 2)
                if (canWriteSettings()) Settings.System.putInt(ctx.contentResolver, k, v.toInt())
            }
            else -> return false
        }
        return true
    }

    private fun ruleUri(m: Mode) = Uri.parse("umbra://mode/${m.key}")

    @TargetApi(35)
    private fun zenRuleOn(mode: Mode, filter: Int, gray: Boolean, dark: Boolean): String? {
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL && !gray && !dark) return null
        val b = AutomaticZenRule.Builder("Umbra · ${mode.label}", ruleUri(mode))
            .setInterruptionFilter(filter)
            .setConfigurationActivity(ComponentName(ctx, ModeSettingsActivity::class.java))
            .setType(
                when {
                    // TYPE_BEDTIME is reserved for Google's Digital Wellbeing app.
                    mode == Mode.WATCH -> AutomaticZenRule.TYPE_THEATER
                    mode.isGame -> AutomaticZenRule.TYPE_IMMERSIVE
                    else -> AutomaticZenRule.TYPE_OTHER
                },
            )
            .setIconResId(mode.icon)
            .setTriggerDescription("Turned on by Umbra")
            .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(gray).setShouldUseNightMode(dark).build())
        if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
            b.setZenPolicy(
                ZenPolicy.Builder()
                    .allowAlarms(true).allowMedia(true)
                    // Messages (SMS, Messenger and other chat apps) and calls always come through.
                    .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE).allowRepeatCallers(true)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_ANYONE).allowConversations(ZenPolicy.CONVERSATION_SENDERS_ANYONE)
                    .allowReminders(false).allowEvents(false).allowSystem(false)
                    .build(),
            )
        }
        val rule = b.build()
        val key = "zen_rule_${mode.key}"
        var id = App.prefs.getString(key, null)
        if (id != null && nm.getAutomaticZenRule(id) != null) nm.updateAutomaticZenRule(id, rule)
        else { id = nm.addAutomaticZenRule(rule); App.prefs.edit().putString(key, id).apply() }
        nm.setAutomaticZenRuleState(id, Condition(ruleUri(mode), "On", Condition.STATE_TRUE))
        return "zen:${mode.key}"
    }

    @TargetApi(35)
    private fun zenRuleOff(mode: Mode) {
        val id = App.prefs.getString("zen_rule_${mode.key}", null) ?: return
        if (nm.getAutomaticZenRule(id) != null) nm.setAutomaticZenRuleState(id, Condition(ruleUri(mode), "Off", Condition.STATE_FALSE))
    }

    // ---- system settings ----

    /** Writes a public system setting and returns its undo entry. */
    fun putSystem(key: String, value: Int): String? {
        if (!canWriteSettings()) return null
        val cr = ctx.contentResolver
        val old = runCatching { Settings.System.getInt(cr, key) }.getOrNull()
        if (old == value) return null
        if (!runCatching { Settings.System.putInt(cr, key, value) }.getOrDefault(false)) return null
        return old?.let { "sys:$key=$it" }
    }

    // ---- states anyone can read (for one-tap items) ----

    fun saverOn() = ctx.getSystemService(PowerManager::class.java).isPowerSaveMode
    @Suppress("DEPRECATION")
    fun wifiOn() = runCatching { ctx.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false)
    fun locationOn() = runCatching { ctx.getSystemService(LocationManager::class.java).isLocationEnabled }.getOrDefault(false)
    fun bluetoothOn(): Boolean? = runCatching { ctx.getSystemService(BluetoothManager::class.java).adapter?.isEnabled }.getOrNull()
}

/**
 * One-tap items: things Android doesn't let normal apps switch, so Umbra opens the right Android page or pop-up
 * and you tap once. Stored as "KIND:want" in prefs. Each disappears when it's done.
 */
object Todo {
    private val p get() = App.prefs

    fun list(): List<String> = p.getString("todo", "").orEmpty().split(',').filter { it.isNotBlank() }
    private fun save(l: List<String>) = p.edit().putString("todo", l.distinct().joinToString(",")).apply()
    fun clear() = p.edit().remove("todo").remove("todo_tapped").apply()

    fun add(item: String) = save(list().filterNot { it.substringBefore(':') == item.substringBefore(':') } + item)
    fun remove(item: String) = save(list() - item)

    private fun tapped(): Set<String> = p.getStringSet("todo_tapped", emptySet())!!
    fun markTapped(item: String) = p.edit().putStringSet("todo_tapped", tapped() + item).apply()

    /** Items still to do. Ones Umbra can check (battery saver, Wi-Fi, location, Bluetooth, permissions) clear themselves. */
    fun open(): List<String> = list().filter { !isDone(it) }

    fun isDone(item: String): Boolean {
        val (kind, want) = item.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val on = want == "1"
        return when (kind) {
            "SAVER" -> Access.saverOn() == on
            "NET" -> item in tapped() && Access.wifiOn() == on
            "LOC" -> Access.locationOn() == on
            "BT" -> Access.bluetoothOn()?.let { it == on } ?: (item in tapped())
            "HZ" -> item in tapped()
            "PERM_DND" -> Access.canSilence()
            "PERM_WRITE" -> Access.canWriteSettings()
            else -> true
        }
    }

    fun label(item: String): String = when (item) {
        "SAVER:1" -> "Battery saver on"
        "SAVER:0" -> "Battery saver off"
        "NET:0" -> "Wi-Fi and data off"
        "NET:1" -> "Wi-Fi and data back on"
        "LOC:1" -> "Location on"
        "LOC:0" -> "Location back off"
        "BT:0" -> "Bluetooth off"
        "BT:1" -> "Bluetooth back on"
        "HZ:max" -> "Highest refresh rate"
        "HZ:60" -> "60 Hz screen"
        "HZ:back" -> "Refresh rate back"
        "PERM_DND:1" -> "Allow silencing"
        "PERM_WRITE:1" -> "Allow rotate and brightness"
        else -> item
    }

    fun intent(item: String): Intent = when (item.substringBefore(':')) {
        "SAVER" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        "NET" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        "LOC" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "BT" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        "HZ" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        "PERM_DND" -> Access.silenceIntent()
        "PERM_WRITE" -> Access.writeSettingsIntent()
        else -> Intent(Settings.ACTION_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Remembers how things were when a mode started, so its end can offer to put them back. */
    fun rememberBefore(kinds: Collection<String>) {
        val before = kinds.mapNotNull { k ->
            when (k) {
                "SAVER" -> "SAVER:${if (Access.saverOn()) 1 else 0}"
                "NET" -> "NET:${if (Access.wifiOn()) 1 else 0}"
                "LOC" -> "LOC:${if (Access.locationOn()) 1 else 0}"
                "BT" -> Access.bluetoothOn()?.let { "BT:${if (it) 1 else 0}" }
                "HZ" -> "HZ:back"
                else -> null
            }
        }
        p.edit().putString("todo_before", before.joinToString(",")).apply()
    }

    /** At the end of a mode: offer to put back whatever the mode asked you to change and you did change. */
    fun offerRestore() {
        val before = p.getString("todo_before", "").orEmpty().split(',').filter { it.isNotBlank() }
        val tappedKinds = tapped().map { it.substringBefore(':') }.toSet()
        val back = before.filter { b ->
            val kind = b.substringBefore(':')
            when (kind) {
                "HZ" -> "HZ" in tappedKinds
                "NET" -> "NET" in tappedKinds && Access.wifiOn() != b.endsWith(":1")
                else -> !isDone(b)
            }
        }
        clear()
        p.edit().remove("todo_before").apply()
        back.forEach { add(it) }
    }
}
