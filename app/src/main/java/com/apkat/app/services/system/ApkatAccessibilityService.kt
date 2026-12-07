package com.apkat.app.services.system

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.apkat.app.ApkatApp

/**
 * Accessibility service enabled by the user in Settings > Accessibility. It is configured with
 * canRetrieveWindowContent=false and ignores every event: it never reads, stores or uploads
 * screen content. Its only effect is that the app can report the real enabled status.
 * Genuine accessibility features would be added here, gated by FeatureController.
 */
class ApkatAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ApkatApp.containerOrNull(this)?.session?.requestRecheck()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty: no event content is read or collected.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        ApkatApp.containerOrNull(this)?.session?.requestRecheck()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: ApkatAccessibilityService? = null

        val isRunning: Boolean get() = instance != null

        /** Lets the user turn the service off from inside the app (AccessibilityService.disableSelf). */
        fun disableIfRunning(): Boolean {
            val s = instance ?: return false
            s.disableSelf()
            return true
        }
    }
}
