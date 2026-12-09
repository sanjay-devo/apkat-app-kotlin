package com.apkat.app.presentation.permissions

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.EmptyState
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.services.location.LocationConsentManager
import com.apkat.app.services.bluetooth.BluetoothSharing
import com.google.firebase.auth.FirebaseAuth

@Composable
fun PermissionsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: PermissionsViewModel = viewModel(factory = AppViewModelFactory(container) { PermissionsViewModel(it) })
    val state by vm.state.collectAsStateWithLifecycle()
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    val requester = rememberPermissionRequester { id, outcome -> vm.onRequestFinished(id, outcome, context) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is PermissionEvent.Launch -> requester.launch(event.permissionId, event.action)?.let(vm::message)
                is PermissionEvent.OpenSettingsForRevoke ->
                    requester.openSettings(event.permissionId, event.action.intents, event.action.screenName)?.let(vm::message)
                is PermissionEvent.RevokeOnRestart -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        context.revokeSelfPermissionsOnKill(event.permissions)
                        vm.onRevokeScheduled(context)
                    }
                }
                PermissionEvent.ShowOverlay -> vm.showOverlay(context)
            }
        }
    }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    ScreenScaffold(title = "Permission management", onBack = onBack, snackbar = snackbar) {
        when (val s = state) {
            PermissionsUiState.Loading -> LoadingState("Loading permissions…")
            is PermissionsUiState.Error -> ErrorState(s.message, title = "Couldn't load permissions", onRetry = vm::retry)
            is PermissionsUiState.Content -> if (s.items.isEmpty()) {
                EmptyState("No permissions to manage", "Your organisation hasn't enabled any permissions for this device.")
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(s.items, key = { it.entry.permissionId }) { item ->
                        PermissionCard(item, onPrimary = { vm.onPrimaryAction(item) }, onManage = { vm.onManage(item) })
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        is PermissionDialog.Rationale -> RationaleDialog(d, onContinue = { vm.confirmRequest(d.item, d.action) }, onNotNow = { vm.declineRequest(d.item) })
        is PermissionDialog.Manage -> ManageDialog(
            item = d.item,
            onDismiss = vm::dismissDialog,
            onSend = {
                if (d.item.entry.permissionId == "phone") {
                    vm.sendPhoneInfo()
                } else if (d.item.entry.permissionId == BluetoothSharing.PERMISSION_ID) {
                    vm.sendBluetooth(context)
                } else {
                    vm.setConsent(d.item, ConsentStatus.GIVEN)
                }
                if (d.item.entry.permissionId == "fine_location") {
                    val uid = FirebaseAuth.getInstance().currentUser?.uid
                    if (uid == null) {
                        vm.message("Sign in again before sharing live location.")
                    } else {
                        LocationConsentManager.start(context, uid) { success, message ->
                            if (!success) vm.message(message)
                        }
                    }
                }
            },
            onWithdraw = {
                vm.setConsent(d.item, ConsentStatus.WITHDRAWN)
                if (d.item.entry.permissionId == "fine_location") {
                    LocationConsentManager.stop(context, FirebaseAuth.getInstance().currentUser?.uid)
                } else if (d.item.entry.permissionId == BluetoothSharing.PERMISSION_ID) {
                    FirebaseAuth.getInstance().currentUser?.uid?.let { BluetoothSharing.stop(context, it) }
                }
            },
            onRevoke = {
                vm.revoke(d.item)
                if (d.item.entry.permissionId == "fine_location") {
                    LocationConsentManager.stop(context, FirebaseAuth.getInstance().currentUser?.uid)
                } else if (d.item.entry.permissionId == BluetoothSharing.PERMISSION_ID) {
                    FirebaseAuth.getInstance().currentUser?.uid?.let { BluetoothSharing.stop(context, it) }
                }
            },
            onPreview = { vm.previewOverlay(d.item) },

        )
        null -> Unit
    }
}

@Composable
fun RationaleDialog(d: PermissionDialog.Rationale, onContinue: () -> Unit, onNotNow: () -> Unit) {
    val entry = d.item.entry
    val next = when (val a = d.action) {
        is RequestAction.Runtime -> "Android will ask you to allow or deny. You can say no."
        is RequestAction.OpenSettings ->
            if (d.item.check?.status == PermissionUiStatus.PERMANENTLY_DENIED)
                "Android won't ask again, so you'll go to App settings > Permissions to allow it. Come back here when you're done."
            else "You'll go to Settings > ${a.screenName}, where you can turn Apkat on. Come back here when you're done."
        is RequestAction.Blocked -> a.reason
    }
    AlertDialog(
        onDismissRequest = onNotNow,
        title = { Text("Allow ${entry.name}?") },
        text = {
            Column {
                if (entry.description.isNotBlank()) Text(entry.description, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Text(next, style = MaterialTheme.typography.bodyMedium)
                d.item.dataSharingNote?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onNotNow) { Text("Not now") } },
    )
}

@Composable
private fun ManageDialog(
    item: PermissionItemUi,
    onDismiss: () -> Unit,
    onSend: () -> Unit,
    onWithdraw: () -> Unit,
    onRevoke: () -> Unit,
    onPreview: () -> Unit,
) {
    var confirmSend by remember(item.entry.permissionId) { mutableStateOf(false) }
    val entry = item.entry
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage ${entry.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Android permission: ${item.check?.status?.name ?: "Checking"}")
                Text("Sharing consent: ${consentLabel(item.consent)}")
                featureLabel(item.feature)?.let { Text(it) }
                Spacer(Modifier.height(4.dp))
                Text(
                    sendSummary(entry.permissionId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.permissionId == "display_over_apps" && item.feature == com.apkat.app.domain.models.FeatureState.ACTIVE) {
                    TextButton(onClick = onPreview) { Text("Show overlay preview") }
                }
                if (item.consent == ConsentStatus.GIVEN) {
                    TextButton(onClick = onWithdraw) { Text("Withdraw consent") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { confirmSend = true }) { Text("Send") }
        },
        dismissButton = {
            TextButton(onClick = onRevoke) { Text("Turn off") }
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
    if (confirmSend) {
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            title = {
                Text(
                    when (entry.permissionId) {
                        "contacts" -> "Share your contact list?"
                        "phone" -> "Share your phone info?"
                        else -> "Confirm sharing"
                    }
                )
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (entry.permissionId == "contacts") {
                        ContactsConsentText()
                    } else if (entry.permissionId == "phone") {
                        PhoneConsentText()
                    } else {
                        Text(sendConfirmText(entry.permissionId, entry.name), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { confirmSend = false; onSend() }) { Text("I agree and send") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSend = false }) { Text("Cancel") }
            },
        )
    }
}


/** One line in the Manage dialog saying what Send shares for this permission. */
private fun sendSummary(permissionId: String): String = when (permissionId) {
    "contacts" -> "Send shares your contact list (names, phone numbers, email addresses) with your organisation, only for the automation work you gave them. You'll see the full details before anything is sent."
    "phone" -> "Send shares your SIM and phone info (carrier, SIM country, phone number) with your organisation, only for the automation work you gave them. You'll see the full details before anything is sent."
    "usage_access" -> "Send shares today's app usage (app names and time used) with your organisation, refreshed about every 15 minutes."
    "fine_location" -> "Send starts live location sharing with your organisation, with a visible notification while it runs."
    "bluetooth" -> "Send asks for Android's Nearby devices permission if needed, then shares up to 100 paired-device names, broad types and pairing states. A visible foreground notification remains while it syncs about once per second. No scanning, hardware addresses, connections or device content."
    else -> "Send shares only this permission's status and your consent choice with your organisation. It does not upload photos, recordings, files, messages or screen content."
}

private fun sendConfirmText(permissionId: String, name: String): String = when (permissionId) {
    "usage_access" -> "Send your consent and today's app usage (app name, package, time in foreground, last used) to authorised organisation administrators? It is refreshed about every 15 minutes until you withdraw, and withdrawing deletes it."
    "fine_location" -> "Send your consent and start live location sharing with authorised organisation administrators? A notification stays visible while it runs, and you can stop it at any time."
    "bluetooth" -> "After you agree, Android may ask for Nearby devices access. Apkat then uploads up to 100 already-paired device names, broad types and pairing states, and refreshes about once per second while its foreground notification is active. It does not scan, collect hardware addresses, connect to devices, or read audio, messages or files. You can withdraw consent at any time; stopping requests deletion of the uploaded paired-device list."
    else -> "Send the current $name permission status and your consent decision to authorised organisation administrators? No private content is uploaded."
}

/** Detailed, plain-language consent for uploading the contact list. */
@Composable
private fun ContactsConsentText() {
    val body = MaterialTheme.typography.bodyMedium
    val head = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    Text(
        "To do the automation work you gave your organisation, Apkat needs your contact list. Please read what this means before you agree.",
        style = body,
    )
    Text("What we take", style = head)
    Text("• Only your contact list: each contact's name, phone numbers and email addresses.", style = body)
    Text("What we never take", style = head)
    Text("• No messages, call history, photos, files, recordings or anything else on your phone.", style = body)
    Text("Why", style = head)
    Text("• Only so your automation tasks can use your contacts and run properly. It is not sold, and not used for ads.", style = body)
    Text("Who can see it", style = head)
    Text("• Authorised administrators of your organisation, in the Apkat admin dashboard (Firebase Realtime Database).", style = body)
    Text("How long", style = head)
    Text("• The list is saved directly to the database now and refreshed about every 15 minutes, so changes you make to contacts are kept up to date.", style = body)
    Text("Your control", style = head)
    Text("• You can stop at any time with Withdraw consent or Turn off. Stopping deletes the uploaded contact list. Android's Contacts permission is separate and can be turned off in Settings.", style = body)
    Text(
        "Hindi: Hum sirf aapki contacts list (naam, phone number, email) lete hain, sirf aapke diye automation kaam ke liye. Aap kabhi bhi Withdraw karke ise band aur delete kar sakte hain.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Detailed, plain-language consent for uploading SIM / phone info. */
@Composable
private fun PhoneConsentText() {
    val body = MaterialTheme.typography.bodyMedium
    val head = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    Text(
        "To do the automation work you gave your organisation, Apkat needs your SIM and phone info. Please read what this means before you agree.",
        style = body,
    )
    Text("What we take", style = head)
    Text("• For each SIM: slot, carrier and SIM name, SIM country and phone number (only when Android lets the app read it). Also the network operator and phone type.", style = body)
    Text("What we never take", style = head)
    Text("• No IMEI or serial number, call history, messages, contacts, photos, files, recordings or anything else on your phone.", style = body)
    Text("Why", style = head)
    Text("• Only so your automation tasks can use your phone details and run properly. It is not sold, and not used for ads.", style = body)
    Text("Who can see it", style = head)
    Text("• Authorised administrators of your organisation, in the Apkat admin dashboard (Firebase Realtime Database).", style = body)
    Text("How long", style = head)
    Text("• It is saved directly to the database now and refreshed about every 15 minutes, so a SIM change is kept up to date.", style = body)
    Text("Your control", style = head)
    Text("• You can stop at any time with Withdraw consent or Turn off. Stopping deletes the uploaded phone info. Android's Phone permission is separate and can be turned off in Settings.", style = body)
    Text(
        "Hindi: Hum sirf aapki SIM aur phone ki jaankari (carrier, SIM country, phone number) lete hain, sirf aapke diye automation kaam ke liye. Aap kabhi bhi Withdraw karke ise band aur delete kar sakte hain.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
