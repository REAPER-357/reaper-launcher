package app.reaper.launcher

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Lets the swipe-right panel list your notifications. Only active if you grant access. */
class NotifService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: NotifService? = null
    }

    override fun onListenerConnected() {
        instance = this
        ping()
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        ping()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        ping()
    }

    private fun ping() {
        MainActivity.instance?.js("window.onNotifs&&onNotifs()")
    }
}
