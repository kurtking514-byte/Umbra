# Umbra — Plan

## What this is called
**Umbra** (the darkest part of a shadow: a black screen with one glowing ring). Package: `com.umbra.launcher`.
It is a **performance launcher**: a home screen app with a built-in **system optimizer / debloater**.
Think "minimal Linux distro vs bloated Windows" for Android:
- the home screen itself uses almost nothing, and
- it switches off the junk your phone runs in the background.

## Key facts from research (what is and isn't possible)
1. **"RAM cleaner" buttons don't work.** Since Android 14, normal apps can't kill other apps
   (`killBackgroundProcesses` only works on your own app). Even before that, killed apps just
   restarted and wasted battery. So we will NOT build a fake "boost" button.
2. **What really works is stopping apps from running at all.** That needs higher permissions, and we get them
   **without root** through **Shizuku**, a free app that gives other apps ADB-level ("shell") powers.
   With it we can run:
   - `pm disable-user --user 0 <app>`: switch off bloatware completely (you can switch it back on)
   - `am force-stop <app>`: fully stop an app, plus its background services
   - `appops set <app> RUN_ANY_IN_BACKGROUND ignore`: block an app from running in the background
   - `settings put global animator_duration_scale 0.5` (and the two other animation scales): faster animations
   - Limit: Shizuku's shell mode can't disable individual parts of an app. It can only disable the whole app.
     After a reboot it may need to be started again (via wireless debugging).
3. **Which bloat is safe to remove:** the community list from **Universal Android Debloater Next Gen**
   (`uad_lists.json`) rates each system package (Recommended / Advanced / Expert / Unsafe).
   We can bundle it so the app knows what's safe to switch off on your phone.
4. **The launcher itself must be tiny:** small open-source launchers (eja/launcher, under 500 lines;
   Olauncher; Minimal Launcher) show that a plain app list without widgets, feeds or blur is very light.

## Features (v1)
**Launcher (light part)**
- A fast app list or grid, search-to-launch, and a few favorites on the home screen
- No widgets, no Google feed, no blur, no live wallpaper
- Classic Android Views (lighter and quicker to start than Jetpack Compose); app icons loaded only when shown, and cached

**Optimizer (helpful part, needs Shizuku)**
- **Debloat screen:** lists your phone's system apps with UAD safety ratings; switch one off or on with a tap
- **Background blocker:** pick apps that aren't allowed to run in the background
- **Auto-freeze on screen off:** force-stop chosen apps when the screen turns off (like the Greenify/Hail apps)
- **Speed tweaks:** set the animation speed (0.5x / off)
- **Undo everything:** a one-tap restore for every change

## Home screen design (decided)
- The home screen shows only **the time, the date and the battery level**. Nothing else.
- A **round mode button** sits at the bottom middle. Tapping it opens a pop-up where you pick a mode.
- The button shows which mode is on right now (its icon and color).
- **Opening apps: search only.** Swipe up and the keyboard opens right away. Type a few letters, and matching apps show up; tap one to open it. There's no app grid or app drawer.

## Modes (decided)
Only one mode is on at a time. **Daily** is the normal everyday setup.
Before a mode changes anything, the app **saves your current settings**, and it **restores them** when the mode ends.

**How modes switch: a mix**
- **By tapping** the mode button and picking from the pop-up
- **Automatically:**
  - Game mode when you open a game, and back to the previous mode when you close it
  - Sleep mode on a schedule (for example, 11 pm to 7 am)
  - Survival mode when the battery drops below a set level (for example, 15%)

| Mode | What it does |
|---|---|
| 🎮 Game: Performance | Stops background apps before the game opens, battery saver off, highest refresh rate, animations off, Do Not Disturb, sync paused |
| 🎮 Game: Casual | Battery saver on, 60 Hz, background apps blocked, sync paused |
| 🎬 Watch | Do Not Disturb (favorite contacts still allowed), auto-rotate on, brightness up, 60 Hz, background apps blocked |
| 📚 Study | Distracting apps paused (they turn grey), Do Not Disturb, optional grayscale, focus timer |
| ✈️ Travel | One-tap camera, location on, maps and translator pinned, battery saver on (camera and maps never stopped) |
| 🌙 Sleep | Silent except alarms, Wi-Fi and mobile data off, dark grayscale screen |
| 🔋 Survival | Only calls, messages and maps usable, everything else blocked, battery saver, 60 Hz, dark screen |

## Screens (what you'll see)
| # | Screen | What's on it | How you get there |
|---|---|---|---|
| 1 | **Home** | Time, date, battery, the mode circle | Home button |
| 2 | **Mode picker** | A pop-up with the 7 modes; Game asks Performance or Casual | Tap the circle |
| 3 | **Search** | Keyboard opens at once, results as you type, top 4 most used apps shown before typing | Swipe up on Home |
| 4 | **Study home** | Home plus a focus timer (start / pause), "paused apps" count | Pick Study |
| 5 | **Travel home** | Home plus a big camera button, maps and translator shortcuts | Pick Travel |
| 6 | **Survival home** | Home in dim colors, only calls, messages and maps, battery time left | Pick Survival, or battery under 15% |
| 7 | **First-time setup** | 3 steps: install Shizuku → start it → allow our app; "Set as home app" | First launch |
| 8 | **Cleaner** | Built-in apps with safe / careful / risky labels, a switch per app, undo all | Long-press the circle → Cleaner |
| 9 | **Mode settings** | What a mode changes (switches), which apps it allows, when it turns on by itself | Long-press the circle → Modes |

Settings are hidden behind a **long-press on the mode circle**, so the home screen stays empty.

## Flows (step by step)
- **Switching a mode by tapping:** tap the circle → pop-up → pick a mode → settings are saved → the mode's changes are applied → the circle changes icon and color.
- **Game auto-switch:** open a game → Game mode (the pick saved for that game, Performance or Casual) → close the game → the previous mode comes back.
- **Sleep schedule:** at the start time → Sleep mode; at the end time → back to the mode you were in.
- **Survival:** battery under 15% (and not charging) → a small notice → Survival mode. Plugging in the charger offers to switch back.
- **Ending a mode:** pick another mode or Daily → everything the old mode changed is restored first.

## Look
- **Pure black background.** On your Realme's screen, black pixels are switched off, which saves battery.
- White text, one color per mode (Game orange, Watch red, Study blue, Travel green, Sleep purple, Survival yellow, Daily white).
- **Soft dark "bento" style** (from your reference pictures and video): charcoal cards with soft light from above, thin large numbers, thin line icons.
- **The mode circle** sits in the middle of dashed rings that turn slowly, with a soft glow in the mode's color under it.
- **Smooth motion:** things fade in and rise a little when a screen opens (about 0.5 seconds), cards shrink slightly when pressed, and switches slide.
- **Keeping it fast:** the glows are plain painted shapes, not live blur. Blur is what makes phones lag. Animations only move or fade things, which the phone's graphics chip does for almost free. The slowly turning rings stop when the screen is off.
- No pictures and no wallpaper.
- **Mode picker:** tapping Game first shows the two choices (Performance / Casual). Only after you pick one does Game mode turn on.

## Phone: Realme (Realme UI)
- Realme UI is based on Oppo's ColorOS, so some setting names (like refresh rate) differ from stock Android. We'll test each one on the phone.
- Realme closes background apps aggressively, so Shizuku and our app must be set to "Allow background activity" in battery settings.
- Some Realme system apps refuse `pm disable-user`. For those, `pm uninstall --user 0` (removes it for your user only; restorable) is the fallback.
- Realme has its own "Game Space". We should check that it doesn't fight with our Game mode.
- Android version: **16** (probably Realme UI 7). Double-check it in Settings → About device.
- Android 16 is new, so we build and test for it first.

## Tech choices
- Language: Kotlin; minimum Android 10 (API 29)
- Tools: Android Studio (free), plus Shizuku installed on the phone
- No heavy libraries; the app should be under about 3 MB with low RAM use, checked with Android Studio's profiler

## Build steps
1. Set up Android Studio and a new empty project
2. A basic launcher: the home screen with time, date and battery; set it as the home app
3. Swipe up to search and open apps; the mode button and pop-up (no real actions yet)
4. Connect to Shizuku (ask for permission, run a test command)
5. Debloat screen with the UAD list
6. Background blocker and auto-freeze
7. Speed tweaks and undo
8. Measure RAM against Lawnchair and tune


## Sources
- Shizuku: https://github.com/RikkaApps/Shizuku
- Hail (freezer using Shizuku): https://github.com/aistra0528/Hail
- Blocker (Shizuku limits): https://github.com/zhaobozhen/blocker
- UAD-ng: https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/wiki/FAQ
- Android 14 task-killer restriction: https://9to5google.com/2023/03/13/android-14-background-processes/
- https://blog.esper.io/google-crack-down-task-killer
- Minimal launchers: https://github.com/eja/launcher , https://github.com/BrkGGM/minimal

## Status — 9 Dec 2026 (overnight build, v0.1)
Built and running on an Android test phone (emulator, Android 17). Release APK: `Umbra-0.1.apk` (187 KB).
- Code: `Umbra/app/src/main/java/com/umbra/launcher/` (plain Views, no AppCompat/Material; only library: Shizuku)
- Done: Home (time, date, battery, mode circle), swipe-up search, swipe-down notifications, mode picker with
  the Game step, all 7 modes with save-and-restore, auto Game / Sleep schedule / Survival, Study timer,
  Travel and Survival homes, Setup, Settings (long-press circle), Mode settings, Cleaner with Undo all.
- Every shell command the modes use was tested by hand on the emulator (same rights as Shizuku).
- Not yet tested: the real Shizuku connection and Realme's own behaviour. Test on the phone first.
- Known: on Android 17 the Cleaner's "remove for this user" fallback is refused; on Android 16 it should work.
- Choices for each step (built option + alternatives) are on the previews canvas, section
  "The real app, and your choices".

## Status — 9 Dec 2026 (v0.2: works without Developer options)

Shizuku needs Developer options, and GCash won't open while they're on. So Umbra now works without them; Shizuku stays as optional "Extra power".

Each mode change happens the best way available:
- **Extra power (Shizuku) running** → everything automatic, as in v0.1.
- **Automatic with normal permissions** (allowed once in setup):
  - Do Not Disturb access → silence, plus an Android "Mode" per Umbra mode with grayscale and dark screen (Android 15+).
  - Modify system settings → auto-rotate, auto-brightness.
  - Umbra's own search → paused apps in Study and Survival (greyed out, hold → Open anyway).
- **One tap** on Home's "Tap to finish" row → battery saver, refresh rate, Wi-Fi/data, location, Bluetooth. When the mode ends, a "Tap to put back" row offers to undo what you changed. Survival also sends a notification for battery saver.
- **Not possible without Extra power** → stop background apps, animations off, Android game mode, block apps in background.

Cleaner without Extra power: "Remove" for removable extras, "Info" (App info → Disable) for the rest, and `tools/pc-clean.ps1` for a one-time clean from the PC (asks per app, keeps a log, `-Undo` brings everything back).

Tested on the emulator (Android 17): setup ticks itself off; Sleep → alarms-only + grayscale + dark, all put back by Daily; Watch → rotate + auto-brightness + silence, put back; pills open Android's pop-ups and clear themselves; Study greys out YouTube; PC script switches an app off and back on.
Note: Android reserves the "Bedtime" rule type for Digital Wellbeing, so Sleep uses a normal type.

## Status — 10 Dec 2026 (v0.3: speed)

Focus is speed, not limits. Three additions, all without Developer options:
- **Instant app opening** (Settings → Speed): apps fade in over 120 ms instead of Android's slower zoom. On by default.
- **Heat guard in games** (Settings → Speed): while a Game mode is on, Umbra listens for Android's "getting hot" warning (thermal status + forecast, using the phone's own heat levels on Android 15+). When hot it dims the screen to 70% and says so; it puts the brightness back when the phone cools or the game ends, unless you changed it yourself. Without "Modify system settings" it only tells you. Listens only during games.
- **Cleaner → "What's slowing your phone"**: storage fullness (with "Free up" when 85%+ full), and with "Usage access" allowed once: apps not opened in 30+ days (biggest first, Remove/Info) and the apps using the most space (with cache size; Info → Storage → Clear cache). Scans only while the Cleaner is open.

Tested on the emulator: heat guard dims at a faked hot status, restores when cooled, dims again, restores on Daily; Clock opens with the fast fade; Cleaner shows the Allow row, then the lists after access is allowed.
Not tested: whether Realme sends the heat warning early enough. Test in a long game on the phone.

## Status — 10 Dec 2026 (v0.4: everything on the list)

- **Quick apps**: swipe left on Home. Pinned apps as big icons (most used until you pin some), plus shortcuts other apps added. Swipe right or Back to return. Pin/unpin from any app's hold menu.
- **Hold menu** (search, Most used, Quick apps): the app's own shortcuts first (recent chats, "New alarm"…), then Pin, Open anyway, App info, game, Hide, Uninstall. Menus now have a dark card background.
- **"Add to home screen"** from other apps is accepted (no icon grid, so it lands on Quick apps and in search, marked "· shortcut"). The calling app stays on screen.
- **Memory**: icon pictures are dropped when Android says it's short on memory (`onTrimMemory`, app and Home).
- **Hidden apps**: hold → Hide; Settings → Hidden apps to bring back.
- **Search the web**: a "Search the web for …" pill under results; Enter searches the web when nothing matches.
- **Double-tap empty Home to lock**: Extra power if on, else a tiny accessibility service that listens to nothing and only presses "lock" (setup explains Realme's "Allow restricted settings").
- **Work profile and Private Space**: work apps labelled "· work"; paused work apps / locked Private Space shown as a pill in search; a locked Private Space stays hidden.
- **Backup**: Settings → Save/Load settings to a JSON file (choices only, not the current mode or undo lists).
- **RAM (emulator, Home idle)**: Umbra 41 MB PSS; the Pixel launcher running in the background at the same time: 49 MB. Lawnchair comparison still needs the phone.

Tested on the emulator: Quick apps opens/closes, pinning, Clock's shortcuts open, contact "Add to home screen" appears on Quick apps and in search, web search, hide, double-tap locks (accessibility path), work-profile app shows "· work", backup saves and loads.
Not tested: low-memory trim (Android won't send it to a home app that has an accessibility service from the PC), Private Space (emulator has none), quiet work profile.

## Gaps vs standard launchers (checked 9 Dec 2026)
Compared with Lawnchair, Neo Launcher, ARK Launcher and LineageOS Trebuchet (all but ARK are Google's Launcher3).

**Must-have: a launcher feels broken without these**
1. ~~Long-press app shortcuts~~ Done in v0.4.
2. ~~"Add to home screen" from other apps~~ Done in v0.4 (Quick apps + search).
3. ~~Bug: if Shizuku stops while a mode is on, the saved settings are never put back once Shizuku returns.~~ Fixed in v0.2: pending undo runs when Shizuku reconnects.
   ~~4 (partly). Paused apps should look paused in search.~~ Done in v0.2 (greyed out, "Open anyway" on hold).
4. ~~Paused apps should look paused in search; refresh when paused/unpaused.~~ Done (v0.2).
5. ~~Free memory when Android asks (`onTrimMemory`)~~ Done in v0.4.
6. ~~Open apps with a zoom from the tapped row (launch animation), like Launcher3.~~ Replaced in v0.3 by Instant app opening (a fast fade), which is quicker.

**Should-have**
7. ~~Work profile and Private Space~~ Done in v0.4.
8. ~~Hide apps from search~~ Done in v0.4.
9. ~~Search the web when nothing matches~~ Done in v0.4 (settings pages in search: not done).
10. ~~Double-tap Home to lock~~ Done in v0.4 (Extra power, or a no-events accessibility switch).
11. ~~Back up and restore settings~~ Done in v0.4.
12. Measure RAM against Lawnchair: Umbra measured on the emulator (41 MB); Lawnchair needs the phone.

**Left out on purpose (keeps Umbra light)**
Widgets, icon grid, dock and folders on Home, notification dots, icon packs and shapes, wallpaper, blur, news feed, extra pages.

**Limits no third-party launcher can fix**
With gesture navigation, the "swipe up to go home" and recents animations belong to the system launcher (Quickstep). Lawnchair, Neo and ARK have the same limit; only Trebuchet, as a built-in system app, avoids it.
