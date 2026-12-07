package com.apkat.app.services.notification

import com.apkat.app.ApkatApp
import com.apkat.app.data.firebase.ServerClock
import com.apkat.app.domain.models.CommandStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.utils.SafeLog
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FCM (contract §9). The token is saved to device/fcmToken. A data message { commandId } is never
 * trusted as content: the command is read from the database (rules apply), delivered or expired,
 * and the user gets a generic notification that opens the in-app review screen.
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
        val commandId = data["commandId"]
        if (commandId != null) {
            if (!Contract.PUSH_KEY_PATTERN.matches(commandId)) return
            // onMessageReceived runs on a background thread with a ~20 s budget.
            runBlocking { withTimeoutOrNull(15_000) { handleCommand(commandId) } }
            return
        }
        NotificationHelper.Kind.fromPayload(data["kind"])?.let { kind ->
            NotificationHelper.postGeneric(this, kind)
        }
    }

    private suspend fun handleCommand(commandId: String) {
        val container = ApkatApp.containerOrNull(this) ?: return
        val uid = container.auth.currentUid ?: return
        try {
            container.connection.withConnection {
                ServerClock.start()
                val command = container.commands.fetch(uid, commandId) ?: return@withConnection
                if (!command.status.isActive) return@withConnection
                if (command.isExpired(ServerClock.now())) {
                    container.commands.expire(uid, command.id)
                    return@withConnection
                }
                if (command.status == CommandStatus.PENDING) container.commands.markDelivered(uid, command.id)
                if (!container.connection.isForeground) {
                    val name = runCatching { container.registry.fetchEntry(command.permissionId)?.name }.getOrNull()
                    NotificationHelper.postCommand(this, command.id, name)
                }
            }
        } catch (e: Exception) {
            SafeLog.e("Push", "command push handling failed", e)
        }
    }
}
