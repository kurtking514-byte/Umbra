package com.umbra.launcher

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings

/**
 * Finds what slows the phone down: a nearly full storage, apps you never open (they can still run in the
 * background), and the apps taking the most space. Needs "Usage access", a normal switch in Settings.
 * Runs only while the Cleaner is open; nothing in the background.
 */
object SlowScan {
    class Storage(val free: Long, val total: Long)
    class AppSize(val pkg: String, val total: Long, val cache: Long, val lastUsed: Long, val system: Boolean)
    class Result(val unused: List<AppSize>, val biggest: List<AppSize>)

    private const val DAY = 86_400_000L

    fun storage(): Storage = StatFs(Environment.getDataDirectory().path).let { Storage(it.availableBytes, it.totalBytes) }

    fun allowed(): Boolean {
        val ops = App.ctx.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), App.ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun openAccess(ctx: Context) {
        val withPkg = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        if (!ctx.startSafe(withPkg)) ctx.startSafe(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun run(): Result {
        val ctx = App.ctx
        val now = System.currentTimeMillis()
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val used = runCatching { usm.queryAndAggregateUsageStats(now - 60 * DAY, now) }.getOrDefault(emptyMap())
        Apps.ensureLoaded()
        val pkgs = Apps.list.filter { it.user == Process.myUserHandle() }.map { it.pkg }.distinct() - ctx.packageName
        val all = pkgs.mapNotNull { pkg ->
            runCatching {
                val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
                val pi = ctx.packageManager.getPackageInfo(pkg, 0)
                val last = used[pkg]?.lastTimeUsed ?: 0L
                // Installed in the last 30 days counts as "used": you just got it.
                AppSize(pkg, s.appBytes + s.dataBytes, s.cacheBytes, maxOf(last, pi.firstInstallTime),
                    (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
            }.getOrNull()
        }
        val unused = all.filter { now - it.lastUsed > 30 * DAY }.sortedByDescending { it.total }.take(15)
            .map { if (now - it.lastUsed > 59 * DAY) AppSize(it.pkg, it.total, it.cache, 0, it.system) else it }
        val biggest = all.sortedByDescending { it.total }.take(8)
        return Result(unused, biggest)
    }

    fun size(b: Long): String = when {
        b >= 1L shl 30 -> String.format("%.1f GB", b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> "${b shr 20} MB"
        else -> "${b shr 10} KB"
    }
}
