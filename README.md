# Reaper Launcher

Offline, no-internet-permission Android launcher. Black, neon, matrix.
A native Kotlin shell hosts one WebView; the whole UI lives in `app/src/main/assets/index.html`.

## Two editions

- **lite**: no notification access and no accessibility service. Installs even when Play Protect's
  "App blocked to protect your device" screen refuses the full build. Notifications panel is off,
  and the 3 nav icons only work as a back button for Reaper's own screens (use the phone's own nav).
- **full**: everything. Needs Play Protect to allow it (see below).

Both are built by GitHub Actions and appear in the same download.

## Get the APK (no Android Studio needed)

1. Create a new GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the repo's Actions tab, run "Build APK" (it also runs on every push to main).
3. When it finishes, download the `reaper-launcher-apk` artifact and unzip it.
4. Install `app-lite-debug.apk` on your phone first (not the full one), press Home, choose Reaper, pick "Always".
   Both editions share one app ID, so uninstall the old "Reaper" first and install only one at a time.

## If Play Protect blocks the install

The APK is not from the Play Store, so Play Protect may warn about it. It is a debug-signed build from your own GitHub.
- On the warning, tap "More details" then "Install anyway" (or "Install without scanning").
- If there is no such option: Play Store > profile picture > Play Protect > gear icon > turn off "Scan apps with Play Protect", install, then turn it back on.
- Also allow your browser or Files app to "Install unknown apps" in Settings.

## First-run steps on the phone

- Notification access: deck (swipe down) > ACCESS > NOTIFICATION ACCESS.
- Real back/home/recents icons: deck > ACCESS > REAL NAV ICONS, then turn on "Reaper nav".
- On Android 13+ these two may be greyed out. Open Settings > Apps > Reaper > three dots > "Allow restricted settings", then try again.
- Brightness slider: allow "Modify system settings" when asked.

## Editing the look

Everything visual is in `index.html`. You can open that file in a desktop browser to test:
it falls back to a demo app list when it is not running inside the launcher.

## Files

- `MainActivity.kt` : the WebView, app icons, system bars
- `Bridge.kt` : everything the page can ask the phone to do
- `NotifService.kt` : reads notifications (only if you allow it)
- `NavService.kt` : optional accessibility service for the nav icons; it ignores all events
