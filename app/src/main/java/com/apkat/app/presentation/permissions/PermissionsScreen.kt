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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.EmptyState
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.ScreenScaffold

@Composable
fun PermissionsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: PermissionsViewModel = viewModel(factory = AppViewModelFactory(container) { PermissionsViewModel(it) })
    val state by vm.state.collectAsStateWithLifecycle()
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    // Re-check every status when the user returns (e.g. from a Settings screen).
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            "Nothing here is requested automatically. Each permission is asked for only when you choose it, and Android always asks you to confirm.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    s.reportError?.let { item { Banner("Couldn't update the server: $it", Tone.WARNING) } }
                    items(s.items, key = { it.entry.permissionId }) { item ->
                        PermissionCard(item, onPrimary = { vm.onPrimaryAction(item) }, onManage = { vm.onManage(item) })
                    }
.presentation.permissions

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.EmptyState
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.ScreenScaffold

@Composable
fun PermissionsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: PermissionsViewModel = viewModel(factory = AppViewModelFactory(container) { PermissionsViewModel(it) })
    val state by vm.state.collectAsStateWithLifecycle()
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    // Re-check every status when the user returns (e.g. from a Settings screen).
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            "Nothing here is requested automatically. Each permission is asked for only when you choose it, and Android always asks you to confirm.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    s.reportError?.let { item { Banner("Couldn't update the server: $it", Tone.WARNING) } }
                    items(s.items, key = { it.entry.permissionId }) { item ->
                        PermissionCard(item, onPrimary = { vm.onPrimaryAction(item) }, onManage = { vm.onManage(item) })
                    }
                    if (s.notApplicable > 0) {
                        item {
                            Text(
                                "${s.notApplicable} more ${if (s.notApplicable == 1) "permission doesn't" else "permissions don't"} apply to Android ${Build.VERSION.RELEASE} and ${if (s.notApplicable == 1) "is" else "are"} reported as unavailable.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        is PermissionDialog.Rationale -> RationaleDialog(d, onContinue = { vm.confirmRequest(d.item, d.action) }, onNotNow = { vm.declineRequest(d.item) })
        is PermissionDialog.Manage -> ManageDialog(
            d.item,
            onDismiss = vm::dismissDialog,
            onGiveConsent = { vm.setConsent(d.item, ConsentStatus.GIVEN) },
            onWithdrawConsent = { vm.setConsent(d.item, ConsentStatus.WITHDRAWN) },
            onRevoke = { vm.revoke(d.item) },
            onPreview = { vm.previewOverlay(d.item) },
        )
        null -> Unit
    }
}

/** Pre-request explanation shown before any system dialog or Settings screen. */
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
                Text("What happens next", style = MaterialTheme.typography.titleSmall)
                Text(next, style = MaterialTheme.typography.bodyMedium)
                d.item.dataSharingNote?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("$it. Your organisation only sees whether it's allowed.", style = MaterialTheme.typography.bodySmall)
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
    onGiveConsent: () -> Unit,
    onWithdrawConsent: () -> Unit,
    onRevoke: () -> Unit,
    onPreview: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.entry.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Android status: Allowed", style = MaterialTheme.typography.bodyMedium)
                Text("Your consent: ${consentLabel(item.consent)}", style = MaterialTheme.typography.bodyMedium)
                featureLabel(item.feature)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Withdrawing consent turns the app feature off. Turning the permission off removes it from Apkat in Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.entry.permissionId == "display_over_apps" && item.feature == FeatureState.ACTIVE) {
                    TextButton(onClick = onPreview) { Text("Show overlay preview") }
                }
                if (item.consent == ConsentStatus.GIVEN) {
                    TextButton(onClick = onWithdrawConsent) { Text("Withdraw consent") }
                } else {
                    TextButton(onClick = onGiveConsent) { Text("Give consent") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onRevoke) { Text("Turn permission off") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
