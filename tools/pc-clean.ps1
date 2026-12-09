<#
  Umbra · one-time clean from a PC (no Shizuku needed afterwards).

  Before running:
    1. Phone: Settings > About phone > Version > tap "Build number" 7 times.
    2. Phone: Settings > Additional settings > Developer options > turn on "USB debugging".
    3. Plug the phone in and tap "Allow" on the phone.

  Run:   powershell -ExecutionPolicy Bypass -File tools\pc-clean.ps1
         add -Undo to switch everything this script turned off back on.

  It asks about each app before switching it off. Apps switched off stay off after
  Developer options are turned off again, so GCash and other banking apps work as normal.
#>
param([switch]$Undo)

$ErrorActionPreference = "Stop"
$log = Join-Path $PSScriptRoot "pc-clean-log.txt"

# Find adb (Android Studio's copy, or one on PATH)
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $adb = $cmd.Source } else { Write-Host "adb not found. Install Android Studio or platform-tools."; exit 1 }
}

$devices = & $adb devices | Select-String "\tdevice$"
if (-not $devices) {
    Write-Host "No phone found. Check USB debugging is on, the cable is plugged in, and you tapped Allow on the phone."
    exit 1
}

if ($Undo) {
    if (-not (Test-Path $log)) { Write-Host "Nothing to undo."; exit 0 }
    foreach ($pkg in Get-Content $log | Where-Object { $_ }) {
        & $adb shell -n cmd package install-existing --user 0 $pkg | Out-Null
        $r = & $adb shell -n pm enable --user 0 $pkg
        Write-Host "On again: $pkg  ($r)"
    }
    Remove-Item $log
    Write-Host "Done. Everything this script switched off is back."
    exit 0
}

# package, name, safety, note  (same list as Umbra's Cleaner)
$apps = @(
    @("com.facebook.appmanager", "Facebook App Manager", "Safe", "Pre-installed updater for Facebook"),
    @("com.facebook.services", "Facebook Services", "Safe", "Runs in the background even without Facebook"),
    @("com.facebook.system", "Facebook App Installer", "Safe", "Pre-installed installer"),
    @("com.netflix.partner.activation", "Netflix activation", "Safe", "Partner stub, not the Netflix app"),
    @("com.heytap.pictorial", "Lock screen magazine", "Safe", "Downloads wallpapers and ads"),
    @("com.nearme.instant.platform", "Quick apps", "Safe", "Mini-app platform, mostly ads"),
    @("com.heytap.browser", "Realme Browser", "Safe", "Keep one browser you actually use"),
    @("com.heytap.music", "Realme Music", "Safe", "Only plays files stored on the phone"),
    @("com.heytap.speechassist", "Breeno assistant", "Safe", "Voice assistant"),
    @("com.coloros.assistantscreen", "Smart Assistant", "Safe", "The swipe-right card page; Umbra doesn't use it"),
    @("com.coloros.healthcheck", "Phone health check", "Safe", "Diagnostics tool"),
    @("com.coloros.compass2", "Compass", "Safe", "Maps has its own compass"),
    @("com.google.android.apps.subscriptions.red", "Google One", "Safe", "Storage plan app"),
    @("com.google.android.apps.tachyon", "Google Meet", "Safe", "Video calls"),
    @("com.google.android.videos", "Google TV", "Safe", "Movie store"),
    @("com.google.android.apps.magazines", "Google News", "Safe", "News feed"),
    @("com.google.android.apps.podcasts", "Google Podcasts", "Safe", "Discontinued app"),
    @("com.google.android.feedback", "Google Feedback", "Safe", "Sends crash reports"),
    @("com.google.android.apps.youtube.music", "YouTube Music", "Safe", "Music streaming"),
    @("com.google.android.apps.googleassistant", "Assistant shortcut", "Safe", "Just a shortcut icon"),
    @("com.google.ar.core", "Google AR services", "Safe", "Only for AR apps and games"),
    @("com.coloros.video", "Realme Video", "Careful", "Default video player; install another first"),
    @("com.heytap.quicksearchbox", "Realme global search", "Careful", "Umbra has its own search"),
    @("com.oppo.quicksearchbox", "Realme global search", "Careful", "Umbra has its own search"),
    @("com.coloros.soundrecorder", "Recorder", "Careful", "Voice recorder"),
    @("com.coloros.gamespaceui", "Game Space", "Careful", "Realme's game tools; may fight with Game mode"),
    @("com.oplus.games", "Games (Realme)", "Careful", "Realme's game hub"),
    @("com.heytap.themestore", "Theme Store", "Careful", "Themes and wallpapers"),
    @("com.heytap.market", "App Market", "Careful", "Also updates some Realme apps"),
    @("com.heytap.cloud", "HeyTap Cloud", "Careful", "Backup; switch off only if you don't use it"),
    @("com.coloros.weather2", "Weather", "Careful", "Also feeds the weather on the lock screen"),
    @("com.coloros.floatassistant", "Assistive ball", "Careful", "Floating shortcut button"),
    @("com.coloros.smartsidebar", "Smart Sidebar", "Careful", "Edge panel"),
    @("com.google.android.apps.wellbeing", "Digital Wellbeing", "Careful", "Screen-time stats and bedtime"),
    @("com.google.android.projection.gearhead", "Android Auto", "Careful", "Needed for car screens"),
    @("com.google.android.apps.docs", "Google Drive", "Careful", "Cloud files"),
    @("com.google.android.apps.photos", "Google Photos", "Careful", "Install another gallery first"),
    @("com.google.android.gm", "Gmail", "Careful", "Email"),
    @("com.google.android.googlequicksearchbox", "Google app", "Careful", "Google search, Lens, Discover"),
    @("com.android.chrome", "Chrome", "Careful", "Install another browser first"),
    @("com.google.android.marvin.talkback", "TalkBack", "Careful", "Screen reader for blind users"),
    @("com.android.vending", "Play Store", "Risky", "No app installs or updates while off"),
    @("com.heytap.usercenter", "HeyTap account", "Risky", "Realme account; some system features need it"),
    @("com.coloros.phonemanager", "Phone Manager", "Risky", "Realme's cleaner and permission tools")
)

$installed = (& $adb shell -n pm list packages) -replace "^package:", ""
$found = $apps | Where-Object { $installed -contains $_[0] }
if (-not $found) { Write-Host "None of the known junk apps are on this phone."; exit 0 }

Write-Host ""
Write-Host "Found $($found.Count) built-in apps. Answer y to switch one off, Enter to keep it."
Write-Host "Safe = fine to switch off. Careful = read the note. Risky = only if you're sure."
Write-Host ""

$off = @()
foreach ($a in $found) {
    $q = "[{0}] {1} - {2}. Switch off? (y/N) " -f $a[2], $a[1], $a[3]
    if ((Read-Host $q) -match "^[yY]") {
        $r = & $adb shell -n pm disable-user --user 0 $a[0]
        if ($r -notmatch "disabled") { $r = & $adb shell -n pm uninstall -k --user 0 $a[0] }
        if ($r -match "disabled|Success") { $off += $a[0]; Write-Host "  off" } else { Write-Host "  Realme refused: $r" }
    }
}
if ($off) { Add-Content -Path $log -Value $off }

if ((Read-Host "Make system animations faster (0.5x)? (y/N) ") -match "^[yY]") {
    foreach ($k in "window_animation_scale", "transition_animation_scale", "animator_duration_scale") {
        & $adb shell -n settings put global $k 0.5
    }
    Write-Host "  animations at 0.5x"
}

Write-Host ""
Write-Host "Done: $($off.Count) apps switched off."
Write-Host "Now turn Developer options off on the phone and restart it."
Write-Host "To undo later: run this script again with -Undo (Developer options on again for that), or App info > Enable on the phone."
