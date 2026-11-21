# Reaper Launcher

Offline, no-internet-permission Android launcher. Black, neon, matrix.
A native Kotlin shell hosts one WebView; the whole UI lives in `app/src/main/assets/index.html`.

## Get the APK (no Android Studio needed)

1. Create a new GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the repo's Actions tab, run "Build APK" (it also runs on every push to main).
3. When it finishes, download the `reaper-launcher-apk` artifact and unzip it.
4. Install the APK on your phone, press Home, choose Reaper, pick "Always".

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
