package com.umbra.launcher

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.view.Display
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Starts with the app process. Keeps only three tiny listeners: battery low (Survival), charger, and screen off
 * (auto-freeze). The home app's process is kept alive by Android anyway, so these cost almost nothing.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        prefs = getSharedPreferences("umbra", MODE_PRIVATE)
        maxHz = runCatching {
            val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            d.supportedModes.maxOf { it.refreshRate }.toString()
        }.getOrDefault("60.0")

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_BATTERY_LOW -> {
                        val bm = getSystemService(BatteryManager::class.java)
                        ModeEngine.onBattery(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), bm.isCharging)
                    }
                    Intent.ACTION_POWER_CONNECTED -> ModeEngine.onBattery(100, true)
                    Intent.ACTION_SCREEN_OFF -> freezeOnScreenOff()
                }
            }
        }, f)
        // Work profile or Private Space turned on/off: refresh the app list.
        val profiles = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE); addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            if (android.os.Build.VERSION.SDK_INT >= 31) { addAction(Intent.ACTION_PROFILE_AVAILABLE); addAction(Intent.ACTION_PROFILE_UNAVAILABLE) }
        }
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = Apps.reload()
        }, profiles)
        Schedule.sync(this)
        HeatGuard.sync() // picks up a game still running after a restart, or puts back brightness left dimmed
        // Extra power: when Shizuku connects (e.g. after a restart), finish any undo that had to wait for it.
        runCatching { rikka.shizuku.Shizuku.addBinderReceivedListenerSticky { ModeEngine.retryPending() } }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Leaving Home: keep only Home's own icons. Android is short on memory: drop them all.
        if (level >= TRIM_MEMORY_BACKGROUND) Apps.trimIcons()
        else if (level >= TRIM_MEMORY_UI_HIDDEN) Apps.trimIcons(keepHome = true)
    }

    private fun freezeOnScreenOff() {
        val apps = Lists.get(Lists.KEY_FREEZE) { emptySet() }
        if (apps.isEmpty() || !Shell.ready) return
        bg.execute { Shell.run(apps.joinToString(" ; ") { "am force-stop $it" }) }
    }

    companion object {
        lateinit var ctx: App; private set
        lateinit var prefs: SharedPreferences; private set
        var maxHz = "60.0"; private set
        val bg = Executors.newSingleThreadExecutor()
    }
}

/** Sleep schedule and focus-timer alarms. Uses inexact alarms: no special permission, a few minutes of slack is fine. */
object Schedule {
    const val ACTION_SLEEP_START = "com.umbra.launcher.SLEEP_START"
    const val ACTION_SLEEP_END = "com.umbra.launcher.SLEEP_END"
    const val ACTION_TIMER_DONE = "com.umbra.launcher.TIMER_DONE"

    fun enabled() = App.prefs.getBoolean("sleep_auto", true)
    fun start() = App.prefs.getInt("sleep_start", 23 * 60)   // minutes after midnight
    fun end() = App.prefs.getInt("sleep_end", 7 * 60)

    fun fmt(min: Int): String {
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, min / 60); set(Calendar.MINUTE, min % 60) }
        return android.text.format.DateFormat.getTimeFormat(App.ctx).format(c.time)
    }

    private fun pi(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, Receiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun next(minOfDay: Int): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minOfDay / 60); set(Calendar.MINUTE, minOfDay % 60)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun sync(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val s = pi(ctx, ACTION_SLEEP_START, 1)
        val e = pi(ctx, ACTION_SLEEP_END, 2)
        am.cancel(s); am.cancel(e)
        if (!enabled()) return
        am.setWindow(AlarmManager.RTC_WAKEUP, next(start()), 5 * 60_000L, s)
        am.setWindow(AlarmManager.RTC_WAKEUP, next(end()), 5 * 60_000L, e)
    }

    /** True if right now is inside the sleep window. */
    fun inWindow(): Boolean {
        val c = Calendar.getInstance()
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val s = start(); val e = end()
        return if (s <= e) now in s until e else now >= s || now < e
    }

    fun timer(ctx: Context, atMillis: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val t = pi(ctx, ACTION_TIMER_DONE, 3)
        am.cancel(t)
        if (atMillis != null) am.setWindow(AlarmManager.RTC_WAKEUP, atMillis, 30_000L, t)
    }

    fun notifyTimerDone(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("focus", "Focus timer", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(ctx, "focus")
            .setSmallIcon(R.drawable.ic_study)
            .setContentTitle("Focus session done")
            .setContentText("Take a short break.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(7, n) }
    }
}

class Receiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Schedule.ACTION_SLEEP_START -> { waitForShizuku(); ModeEngine.onSleepStart(); Schedule.sync(ctx) }
            Schedule.ACTION_SLEEP_END -> { waitForShizuku(); ModeEngine.onSleepEnd(); Schedule.sync(ctx) }
            Schedule.ACTION_TIMER_DONE -> {
                App.prefs.edit().remove("timer_end").putLong("timer_left", 0).apply()
                Schedule.notifyTimerDone(ctx)
            }
        }
    }

    /** After a cold start Shizuku's connection arrives a moment later; give it up to two seconds. */
    private fun waitForShizuku() {
        var n = 0
        while (!Shell.alive() && n++ < 20) Thread.sleep(100)
    }
}

/** Boot, app update or clock change: set the sleep alarms again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = Schedule.sync(ctx)
}
