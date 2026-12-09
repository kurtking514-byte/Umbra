package com.umbra.launcher

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Runs shell commands through Shizuku (shell-level rights, no root).
 * Shizuku 13 hides newProcess, so we reach it by reflection, the same way Hail and other tools do.
 */
object Shell {
    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    fun state(): State {
        val installed = try {
            App.ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true
        } catch (_: PackageManager.NameNotFoundException) { false }
        return when {
            !alive() -> if (installed) State.NOT_RUNNING else State.NOT_INSTALLED
            granted() -> State.READY
            else -> State.NO_PERMISSION
        }
    }

    fun alive(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun granted(): Boolean = try {
        alive() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    val ready: Boolean get() = granted()

    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            .apply { isAccessible = true }
    }

    /** Runs one command line; returns stdout + stderr. Never throws. Call off the main thread. */
    fun run(cmd: String, timeoutSec: Long = 20): String {
        if (!ready) return "ERR: Shizuku not ready"
        return try {
            val p = newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            p.waitFor(timeoutSec, TimeUnit.SECONDS)
            (out + err).trim()
        } catch (t: Throwable) {
            "ERR: ${t.message}"
        }
    }

    /** Reads a setting; returns null when it isn't set. */
    fun getSetting(ns: String, key: String): String? =
        run("settings get $ns $key").takeIf { it.isNotEmpty() && it != "null" && !it.startsWith("ERR") }

    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
}
