package com.apkat.app.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.BuildConfig
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.InfoRow
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.ProfileFields
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.SectionHeader
import com.apkat.app.presentation.components.Tone
import com.apkat.app.presentation.theme.LocalStatusColors

@Composable
fun SettingsScreen(container: AppContainer) {
    val vm: SettingsViewModel = viewModel(factory = AppViewModelFactory(container) { SettingsViewModel(it) })
    val s by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(title = "Settings") {
        when {
            s.loading -> LoadingState("Loading your profile…")
            s.loadError != null -> ErrorState(s.loadError!!, title = "Couldn't load your profile", onRetry = vm::load)
            else -> Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionHeader("Profile")
                SectionCard {
                    ProfileFields(
                        s.name, vm::setName, s.email, vm::setEmail, s.phone, vm::setPhone,
                        showErrors = s.showErrors, enabled = s.save != SaveState.SAVING && s.save != SaveState.QUEUED, onDone = vm::save,
                    )
                    s.saveError?.let { Spacer(Modifier.height(8.dp)); Banner(it, Tone.DANGER) }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrimaryButton(
                            "Save", vm::save,
                            loading = s.save == SaveState.SAVING,
                            enabled = s.dirty || s.save == SaveState.SAVING,
                        )
                        if (s.save == SaveState.QUEUED) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Saved on this device · syncing…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        if (s.save == SaveState.SAVED) {
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = LocalStatusColors.current.success, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Synced", color = LocalStatusColors.current.success,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    }
                }

                SectionHeader("Account")
                SectionCard {
                    InfoRow("Account", if (s.anonymous) "Anonymous · this device" else "Kept from an earlier version")
                    InfoRow("User ID", s.userId ?: "—")
                    InfoRow("App version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Delete account and data", color = LocalStatusColors.current.danger) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (confirmDelete || s.deleting) {
        DeleteAccountDialog(
            deleting = s.deleting,
            error = s.deleteError,
            onConfirm = vm::deleteAccount,
            onDismiss = { confirmDelete = false; vm.clearDeleteError() },
        )
    }
}

@Composable
private fun DeleteAccountDialog(deleting: Boolean, error: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("Delete your account?") },
        text = {
            Column {
                Text(
                    "This permanently deletes your profile, device record, permission history, shared data and pending requests from the server, then resets this app to a fresh start. This can't be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                error?.let { Spacer(Modifier.height(8.dp)); Banner(it, Tone.DANGER) }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !deleting) {
                Text(if (deleting) "Deleting…" else "Delete", color = LocalStatusColors.current.danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !deleting) { Text("Cancel") } },
    )
}
