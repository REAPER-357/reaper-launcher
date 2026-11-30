package app.reaper.launcher

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.accessibilityservice.AccessibilityService
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationManagerCompat
import androidx.core.location.LocationManagerCompat
import org.json.JSONArray
import org.json.JSONObject

/** Everything the web page can ask the phone to do. Exposed to JS as window.Native. */
class Bridge(private val a: MainActivity) {

    // ---------- apps ----------

    @JavascriptInterface
    fun getApps(): String {
        val pm = a.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val arr = JSONArray()
        val seen = HashSet<String>()
        for (ri in pm.queryIntentActivities(intent, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == a.packageName || !seen.add(pkg)) continue
            val ai = ri.activityInfo.applicationInfo
            val o = JSONObject()
            o.put("n", ri.loadLabel(pm).toString())
            o.put("p", pkg)
            o.put("s", (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
            o.put("c", ai.category)
            arr.put(o)
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun launch(pkg: String) {
        a.runOnUiThread {
            val i = a.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { a.startActivity(i) } catch (e: Exception) { }
            }
        }
    }

    @JavascriptInterface
    fun appInfo(pkg: String) {
        start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }

    @JavascriptInterface
    fun uninstall(pkg: String) {
        start(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
    }

    @JavascriptInterface
    fun settings() {
        start(Intent(Settings.ACTION_SETTINGS))
    }

    @JavascriptInterface
    fun camera() {
        start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
    }

    // ---------- system panels (apps may not flip these switches directly) ----------

    @JavascriptInterface
    fun panel(name: String) {
        val q = Build.VERSION.SDK_INT >= 29
        val actions: List<String> = when (name) {
            "wifi" -> listOf(if (q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
            "data" -> listOf(
                if (q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_DATA_ROAMING_SETTINGS
            )
            "bt" -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
            "airplane" -> listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "loc" -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "dnd" -> listOf("android.settings.ZEN_MODE_SETTINGS", Settings.ACTION_SOUND_SETTINGS)
            "hotspot" -> listOf("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
            "saver" -> listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "sync" -> listOf(Settings.ACTION_SYNC_SETTINGS)
            "vpn" -> listOf("android.net.vpn.SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
            "rot" -> listOf(Settings.ACTION_DISPLAY_SETTINGS)
            else -> listOf(Settings.ACTION_SETTINGS)
        }
        a.runOnUiThread {
            for (act in actions) {
                try {
                    a.startActivity(Intent(act))
                    return@runOnUiThread
                } catch (e: ActivityNotFoundException) {
                    // try the next fallback
                } catch (e: Exception) {
                    // try the next fallback
                }
            }
        }
    }

    // ---------- live status ----------

    @JavascriptInterface
    fun getBattery(): String {
        val o = JSONObject()
        try {
            val b = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val temp = b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            val plugged = b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            o.put("level", if (lvl >= 0 && scale > 0) lvl * 100 / scale else 0)
            o.put("temp", temp / 10.0)
            o.put("charging", plugged != 0)
        } catch (e: Exception) {
            o.put("level", 0); o.put("temp", 0); o.put("charging", false)
        }
        return o.toString()
    }

    @JavascriptInterface
    fun getSystem(): String {
        val o = JSONObject()
        try {
            val cm = a.getSystemService(ConnectivityManager::class.java)
            val n = cm.activeNetwork
            val caps = if (n != null) cm.getNetworkCapabilities(n) else null
            o.put(
                "link", when {
                    caps == null -> "none"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
                    else -> "other"
                }
            )
            o.put("vpn", caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
        } catch (e: Exception) {
            o.put("link", "none"); o.put("vpn", false)
        }
        try {
            val am = a.getSystemService(ActivityManager::class.java)
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            o.put("ram", (100 - mi.availMem * 100 / mi.totalMem).toInt())
        } catch (e: Exception) { o.put("ram", 0) }
        o.put("wifi", safe {
            (a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        })
        o.put("bt", safe { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true })
        o.put("airplane", safe {
            Settings.Global.getInt(a.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        })
        o.put("loc", safe {
            LocationManagerCompat.isLocationEnabled(a.getSystemService(LocationManager::class.java))
        })
        o.put("dnd", safe {
            a.getSystemService(NotificationManager::class.java).currentInterruptionFilter >
                NotificationManager.INTERRUPTION_FILTER_ALL
        })
        o.put("saver", safe { a.getSystemService(PowerManager::class.java).isPowerSaveMode })
        o.put("rot", safe {
            Settings.System.getInt(a.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        })
        o.put("sync", safe { ContentResolver.getMasterSyncAutomatically() })
        o.put("torch", a.torchOn)
        try {
            val au = a.getSystemService(AudioManager::class.java)
            val max = au.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            o.put("vol", if (max > 0) au.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max else 0)
        } catch (e: Exception) { o.put("vol", 0) }
        try {
            o.put("bright", Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255)
        } catch (e: Exception) { o.put("bright", 50) }
        return o.toString()
    }

    private inline fun safe(f: () -> Boolean): Boolean = try { f() } catch (e: Exception) { false }

    // ---------- direct controls that Android does allow ----------

    @JavascriptInterface
    fun torch(on: Boolean) {
        try {
            val cm = a.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            cm.setTorchMode(id, on)
        } catch (e: Exception) {
            // no flash or camera busy
        }
    }

    @JavascriptInterface
    fun canWrite(): Boolean = Settings.System.canWrite(a)

    @JavascriptInterface
    fun requestWrite() {
        start(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${a.packageName}")))
    }

    @JavascriptInterface
    fun setBrightness(pct: Int) {
        val p = pct.coerceIn(5, 100)
        a.runOnUiThread {
            try {
                if (Settings.System.canWrite(a)) {
                    Settings.System.putInt(
                        a.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS, p * 255 / 100)
                } else {
                    val lp = a.window.attributes
                    lp.screenBrightness = p / 100f
                    a.window.attributes = lp
                }
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    @JavascriptInterface
    fun setVolume(pct: Int) {
        try {
            val au = a.getSystemService(AudioManager::class.java)
            val max = au.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            au.setStreamVolume(AudioManager.STREAM_MUSIC, pct.coerceIn(0, 100) * max / 100, 0)
        } catch (e: Exception) {
            // do-not-disturb can block this
        }
    }

    // ---------- notifications ----------

    @JavascriptInterface
    fun hasNotifAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(a).contains(a.packageName)

    @JavascriptInterface
    fun requestNotifAccess() {
        start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    @JavascriptInterface
    fun getNotifications(): String {
        val s = NotifService.instance ?: return "[]"
        val pm = a.packageManager
        val list = ArrayList<JSONObject>()
        try {
            for (sbn in s.activeNotifications) {
                val n = sbn.notification
                if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) continue
                if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) continue
                if (sbn.packageName == a.packageName) continue
                val ex = n.extras
                val app = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
                } catch (e: Exception) {
                    sbn.packageName
                }
                val o = JSONObject()
                o.put("k", sbn.key)
                o.put("app", app)
                o.put("title", ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
                o.put("text", ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "")
                o.put("t", sbn.postTime)
                list.add(o)
            }
        } catch (e: Exception) {
            return "[]"
        }
        list.sortByDescending { it.getLong("t") }
        return JSONArray(list).toString()
    }

    @JavascriptInterface
    fun openNotification(key: String) {
        try {
            val s = NotifService.instance ?: return
            val sbn = s.activeNotifications.firstOrNull { it.key == key } ?: return
            sbn.notification.contentIntent?.send()
            s.cancelNotification(key)
        } catch (e: Exception) {
            // intent was cancelled
        }
    }

    @JavascriptInterface
    fun clearNotifications() {
        try { NotifService.instance?.cancelAllNotifications() } catch (e: Exception) { }
    }

    // ---------- system bars and real nav actions ----------

    @JavascriptInterface
    fun setBars(hideStatus: Boolean, hideNav: Boolean) {
        a.setBars(hideStatus, hideNav)
    }

    /** True only in the FULL edition, which declares the notification + accessibility services. */
    @JavascriptInterface
    fun hasServices(): Boolean = try {
        a.packageManager.getServiceInfo(ComponentName(a, NotifService::class.java), 0)
        true
    } catch (e: Exception) {
        false
    }

    @JavascriptInterface
    fun a11yOn(): Boolean = NavService.instance != null

    @JavascriptInterface
    fun openA11y() {
        start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    /** Returns false when the accessibility service is not enabled yet. */
    @JavascriptInterface
    fun nav(name: String): Boolean {
        val s = NavService.instance ?: return false
        return when (name) {
            "back" -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "recents" -> s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            else -> false
        }
    }

    private fun start(i: Intent) {
        a.runOnUiThread {
            try { a.startActivity(i) } catch (e: Exception) { }
        }
    }
}
