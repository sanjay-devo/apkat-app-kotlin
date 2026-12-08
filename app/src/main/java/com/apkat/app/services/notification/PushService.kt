package com.apkat.app.services.notification

import com.apkat.app.ApkatApp
import com.apkat.app.utils.SafeLog
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch

/**
 * FCM stores the device token and accepts only generic, non-sensitive notification kinds.
 */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val container = ApkatApp.containerOrNull(this) ?: return
        container.appScope.launch {
            container.users.onNewFcmToken(container.auth.currentUid, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val container = ApkatApp.containerOrNull(this) ?: return
        val data = message.data
        NotificationHelper.Kind.fromPayload(data["kind"])?.let { kind ->
            NotificationHelper.postGeneric(this, kind)
        }
    }

}
