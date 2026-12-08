package com.apkat.app.presentation.permissions

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import com.google.firebase.auth.FirebaseAuth

@Composable
fun PermissionsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: PermissionsViewModel = viewModel(factory = AppViewModelFactory(container) { PermissionsViewModel(it) })
    val state by vm.state.collectAsStateWithLifecycle()
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    val requester = rememberPermissionRequester { id, outcome -> vm.onRequestFinished(id, outcome) }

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
                vm.setConsent(d.item, ConsentStatus.GIVEN)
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
                }
            },
            onRevoke = {
                vm.revoke(d.item)
                if (d.item.entry.permissionId == "fine_location") {
                    LocationConsentManager.stop(context, FirebaseAuth.getInstance().currentUser?.uid)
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
                    "Send shares only this permission's status and your consent choice with your organisation. It does not upload photos, recordings, contacts, files, messages or screen content.",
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
            title = { Text("Confirm sharing") },
            text = {
                Text(
                    "Send the current ${entry.name} permission status and your consent decision to authorised organisation administrators? No private content is uploaded.",
                    style = MaterialTheme.typography.bodyMedium,
                )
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
