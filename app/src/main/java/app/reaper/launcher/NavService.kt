package app.reaper.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional. Only used so the launcher's own back / home / recents icons can trigger the real
 * system actions. It ignores every event and does not read the screen.
 */
class NavService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NavService? = null
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // intentionally empty
    }

    override fun onInterrupt() {
        // intentionally empty
    }
}
