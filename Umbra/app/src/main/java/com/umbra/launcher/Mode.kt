package com.umbra.launcher

/** The seven modes. Game has two flavours, picked only after tapping Game. */
enum class Mode(val key: String, val label: String, val short: String, val color: Int, val icon: Int, val blurb: String) {
    DAILY("daily", "Daily", "Daily", 0xFFEDEDED.toInt(), R.drawable.ic_daily, "Your normal setup"),
    GAME_PERF("game_perf", "Game · Performance", "Performance", 0xFFE8875A.toInt(), R.drawable.ic_game, "Everything for speed"),
    GAME_CASUAL("game_casual", "Game · Casual", "Casual", 0xFFE8875A.toInt(), R.drawable.ic_game, "Light games, long battery"),
    WATCH("watch", "Watch", "Watch", 0xFFE07882.toInt(), R.drawable.ic_watch, "Quiet, rotate, 60 Hz"),
    STUDY("study", "Study", "Study", 0xFF7E9CE8.toInt(), R.drawable.ic_study, "Distractions paused"),
    TRAVEL("travel", "Travel", "Travel", 0xFF5FB89C.toInt(), R.drawable.ic_travel, "Camera and maps first"),
    SLEEP("sleep", "Sleep", "Sleep", 0xFF9A8FD8.toInt(), R.drawable.ic_sleep, "Silent except alarms"),
    SURVIVAL("survival", "Survival", "Survival", 0xFFD9B060.toInt(), R.drawable.ic_survival, "Only the basics");

    val isGame get() = this == GAME_PERF || this == GAME_CASUAL

    /** What this mode changes, and whether each change is on by default. Users flip these in Mode settings. */
    val tweaks: List<Pair<Tweak, Boolean>>
        get() = when (this) {
            DAILY -> emptyList()
            GAME_PERF -> listOf(Tweak.KILL_BACKGROUND to true, Tweak.SAVER_OFF to true, Tweak.HZ_MAX to true,
                Tweak.ANIM_OFF to true, Tweak.DND_PRIORITY to true, Tweak.GAME_PERFORMANCE to true)
            GAME_CASUAL -> listOf(Tweak.SAVER_ON to true, Tweak.HZ_60 to true, Tweak.BLOCK_BACKGROUND to true,
                Tweak.GAME_BATTERY to true, Tweak.DND_PRIORITY to false)
            WATCH -> listOf(Tweak.DND_PRIORITY to true, Tweak.ROTATE_ON to true, Tweak.BRIGHT_AUTO to true, Tweak.HZ_60 to true, Tweak.BLOCK_BACKGROUND to true)
            STUDY -> listOf(Tweak.PAUSE_DISTRACTING to true, Tweak.DND_PRIORITY to true, Tweak.GRAYSCALE to false)
            TRAVEL -> listOf(Tweak.LOCATION_ON to true, Tweak.SAVER_ON to true)
            SLEEP -> listOf(Tweak.DND_ALARMS to true, Tweak.GRAYSCALE to true, Tweak.DARK to true, Tweak.WIFI_OFF to true, Tweak.DATA_OFF to true)
            SURVIVAL -> listOf(Tweak.ONLY_ESSENTIALS to true, Tweak.SAVER_ON to true, Tweak.HZ_60 to true,
                Tweak.ANIM_OFF to true, Tweak.KILL_BACKGROUND to true, Tweak.BT_OFF to false)
        }

    fun isOn(t: Tweak): Boolean = App.prefs.getBoolean("tw_${key}_${t.name}", tweaks.firstOrNull { it.first == t }?.second ?: false)
    fun setOn(t: Tweak, on: Boolean) { App.prefs.edit().putBoolean("tw_${key}_${t.name}", on).apply(); Lists.invalidatePaused() }

    companion object {
        fun of(key: String?): Mode = entries.firstOrNull { it.key == key } ?: DAILY
    }
}

/**
 * How a change happens when Shizuku (Extra power) isn't running:
 * AUTO = by itself with a normal permission, TAP = one tap on Home's "finish up" row,
 * LAUNCHER = Umbra's own search handles it, EXTRA = only possible with Extra power.
 */
enum class Route { AUTO, TAP, LAUNCHER, EXTRA }

/** One system change a mode can make. Each one remembers how to undo itself (see ModeEngine). */
enum class Tweak(val label: String, val detail: String, val route: Route) {
    KILL_BACKGROUND("Stop background apps", "Closes apps waiting in the background, once, to free RAM", Route.EXTRA),
    SAVER_ON("Battery saver on", "Android's own battery saver", Route.TAP),
    SAVER_OFF("Battery saver off", "So the phone can run at full speed", Route.TAP),
    HZ_MAX("Highest refresh rate", "Smoothest motion, uses more battery", Route.TAP),
    HZ_60("60 Hz screen", "Saves battery; videos don't need more", Route.TAP),
    ANIM_OFF("Animations off", "System animations skipped", Route.EXTRA),
    DND_PRIORITY("Do Not Disturb", "Calls, messages and alarms still come through; other apps go quiet", Route.AUTO),
    DND_ALARMS("Silent except alarms", "Nothing rings or buzzes except alarms", Route.AUTO),
    ROTATE_ON("Auto-rotate on", "Turn the phone for full screen", Route.AUTO),
    BRIGHT_AUTO("Auto-brightness on", "The screen follows the light in the room", Route.AUTO),
    GRAYSCALE("Grayscale screen", "Colors off; makes the phone less tempting", Route.AUTO),
    DARK("Dark screen", "Dark theme for apps that support it", Route.AUTO),
    LOCATION_ON("Location on", "For maps and photos", Route.TAP),
    WIFI_OFF("Wi-Fi off", "Turned back on when the mode ends", Route.TAP),
    DATA_OFF("Mobile data off", "Turned back on when the mode ends", Route.TAP),
    BT_OFF("Bluetooth off", "Turned back on when the mode ends", Route.TAP),
    PAUSE_DISTRACTING("Pause distracting apps", "Greyed out in search until the mode ends", Route.LAUNCHER),
    BLOCK_BACKGROUND("Block apps in the background", "Chosen apps can't run unless they're on screen", Route.EXTRA),
    ONLY_ESSENTIALS("Pause everything but the basics", "Only calls, messages, maps and apps you allow", Route.LAUNCHER),
    GAME_PERFORMANCE("Android game mode: performance", "Asks Android to favour speed for this game", Route.EXTRA),
    GAME_BATTERY("Android game mode: battery", "Asks Android to favour battery for this game", Route.EXTRA);

    /** Plain words for Mode settings: how this change will happen on this phone right now. */
    fun howNow(): String = when {
        Shell.ready -> "Automatic (Extra power)"
        route == Route.AUTO && (this == GRAYSCALE || this == DARK) && !Access.hasModes -> "Only with Extra power on this Android version"
        route == Route.AUTO || route == Route.LAUNCHER -> "Automatic"
        route == Route.TAP -> "One tap"
        else -> "Only with Extra power"
    }
}

/** Why a mode changed. Automatic switches remember where to go back to. */
enum class Reason { MANUAL, GAME, SLEEP, SURVIVAL }
