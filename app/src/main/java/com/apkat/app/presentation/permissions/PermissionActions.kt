package com.apkat.app.presentation.permissions

import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.services.phone.PhoneSharing

/** Permission request and consent logic initiated only by the device user. */
class PermissionActions(private val c: AppContainer) {

    data class Prepared(val entry: RegistryEntry, val check: PermissionCheck, val action: RequestAction)

    suspend fun entry(permissionId: String): RegistryEntry? =
        c.session.entry(permissionId) ?: c.session.awaitRegistry()?.firstOrNull { it.permissionId == permissionId }

    suspend fun prepare(permissionId: String): Prepared? {
        val entry = entry(permissionId) ?: return null
        val previous = c.session.remoteStates.value?.get(permissionId)?.deviceStatus
        val check = c.permissionHandlers.check(entry, previous)
        return Prepared(entry, check, c.permissionHandlers.requestAction(entry, check))
    }

    /** Recorded before the system dialog so "denied" can be told apart from "never asked". */
    suspend fun beforeLaunch(permissionId: String) {
        c.localStore.markRequested(permissionId)
    }

    /** Records the outcome, triggers a real re-check and report, and returns a message for the user. */
    suspend fun onFinished(permissionId: String, outcome: RequestOutcome): String {
        if (outcome is RequestOutcome.Runtime && !outcome.dismissed) {
            c.localStore.setPermanentlyDenied(permissionId, outcome.permanentlyDenied && !outcome.granted)
        }
        // The phone number permission is requested together with READ_PHONE_STATE.
        // Re-upload immediately after the system dialog returns so newly granted access
        // is reflected in Firebase without waiting for the next 15-minute worker.
        if (permissionId == PhoneSharing.PERMISSION_ID) {
            val uid = c.session.uid
            if (uid != null && PhoneSharing.hasLocalConsent(c.app, uid) && PhoneSharing.isPhoneGranted(c.app)) {
                PhoneSharing.upload(c.app, uid)
            }
        }
        c.session.requestRecheck()
        val entry = entry(permissionId)
        val name = entry?.name ?: "The permission"
        val status = entry?.let {
            c.permissionHandlers.check(it, c.session.remoteStates.value?.get(permissionId)?.deviceStatus).status
        }
        return when {
            status == PermissionUiStatus.GRANTED -> "$name is allowed."
            outcome is RequestOutcome.ReturnedFromSettings -> "Settings closed without allowing $name."
            outcome is RequestOutcome.Runtime && outcome.dismissed -> "The request was dismissed. Nothing changed."
            outcome is RequestOutcome.Runtime && outcome.permanentlyDenied ->
                "$name was denied. Android won't ask again; you can allow it in App settings."
            else -> "$name was not allowed."
        }
    }

    suspend fun setConsent(permissionId: String, consent: ConsentStatus, onSyncComplete: (com.apkat.app.utils.AppError?) -> Unit = {}) =
        c.session.setConsent(permissionId, consent, onSyncComplete)
}
