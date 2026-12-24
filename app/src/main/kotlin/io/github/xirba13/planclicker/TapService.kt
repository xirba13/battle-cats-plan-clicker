package io.github.xirba13.planclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import io.github.xirba13.planclicker.core.Spot

/**
 * Makes the taps. Only an accessibility service can tap in another app, and Android runs it for as long as the user has
 * it turned on. It asks for nothing else: it hears which app has opened a window, but can't read what's in there.
 */
class TapService : AccessibilityService() {
    override fun onServiceConnected() {
        current = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        current = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val app = event.packageName?.toString() ?: return
        // What this app shows over the game doesn't count.
        if (app == packageName && event.className?.toString() != MainActivity::class.java.name) return
        onOpened?.invoke(app)
    }

    override fun onInterrupt() = Unit

    /** Android then ends any touch that is under way, also the user's. */
    fun tap(spot: Spot): Boolean {
        val finger = Path().apply { moveTo(spot.x.toFloat(), spot.y.toFloat()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(StrokeDescription(finger, 0, TAP_MS)).build(), null, null)
    }

    companion object {
        /** As long as in Android's own example. */
        private const val TAP_MS = 100L

        /** Null while the user has it turned off. */
        @Volatile
        var current: TapService? = null
            private set

        /** Hears which app has opened a window, or got back to one. */
        @Volatile
        var onOpened: ((app: String) -> Unit)? = null
    }
}
