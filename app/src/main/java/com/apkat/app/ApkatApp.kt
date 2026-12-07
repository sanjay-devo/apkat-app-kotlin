package com.apkat.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import com.apkat.app.services.notification.NotificationHelper
import com.apkat.app.utils.SafeLog
import com.google.firebase.FirebaseApp

class ApkatApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val configured = try {
            FirebaseApp.getApps(this).isNotEmpty() || FirebaseApp.initializeApp(this) != null
        } catch (e: IllegalStateException) {
            false
        }
        if (!configured) SafeLog.w("App", "Firebase is not configured: add app/google-services.json")
        container = AppContainer(this, configured)
        NotificationHelper.createChannels(this)
        if (configured) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(container.foregroundObserver)
        }
    }

    companion object {
        /** The container, or null when Firebase is not configured (services must then do nothing). */
        fun containerOrNull(context: Context): AppContainer? {
            val app = context.applicationContext as? ApkatApp ?: return null
            return app.container.takeIf { it.firebaseConfigured }
        }
    }
}
