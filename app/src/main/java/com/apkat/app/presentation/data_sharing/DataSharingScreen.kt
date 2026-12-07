package com.apkat.app.presentation.data_sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.DataSharingCategory
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.InfoRow
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SecondaryButton
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.StatusChip
import com.apkat.app.presentation.components.Tone
import com.apkat.app.utils.Formatters

@Composable
fun DataSharingScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: DataSharingViewModel = viewModel(factory = AppViewModelFactory(container) { DataSharingViewModel(it) })
    val s by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    ScreenScaffold(title = "Data sharing", onBack = onBack, snackbar = snackbar) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                if (s.anyOptionalOn) {
                    Banner("Optional sharing is on.", Tone.INFO, action = "Stop all" to vm::stopAll)
                } else {
                    Banner("Only what your account needs is shared. Optional sharing is off.", Tone.SUCCESS)
                }
            }
            item {
                Text(
                    "Separate from Android permissions: these choices control what leaves this device. Apkat never uploads contact lists, messages, call logs, notification contents, recordings or files.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(s.categories, key = { it.category.name }) { cat ->
                CategoryCard(
                    cat,
                    busy = s.busyCategory == cat.category,
                    onToggle = { vm.onToggle(cat.category, it) },
                    onWithdraw = { vm.withdrawRelated(cat.category) },
                )
            }
        }
    }

    s.pendingEnable?.let { cat ->
        AlertDialog(
            onDismissRequest = vm::cancelEnable,
            title = { Text("Share ${cat.title.lowercase()}?") },
            text = {
                Column {
                    Text(cat.purpose, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("What is sent", style = MaterialTheme.typography.titleSmall)
                    cat.fields.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    Spacer(Modifier.height(8.dp))
                    Text("Sent to: ${cat.destination}", style = MaterialTheme.typography.bodySmall)
                    Text("How often: at most once an hour, on Wi-Fi or mobile data, when the battery isn't low", style = MaterialTheme.typography.bodySmall)
                    Text("Kept: ${cat.retention}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmEnable) { Text("Share") } },
            dismissButton = { TextButton(onClick = vm::cancelEnable) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CategoryCard(cat: CategoryUi, busy: Boolean, onToggle: (Boolean) -> Unit, onWithdraw: () -> Unit) {
    val c = cat.category
    SectionCard {
        val toggleable = !c.required && c.uploadable
        val isOn = cat.status == ShareStatus.SHARED
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (toggleable) Modifier.toggleable(value = isOn, enabled = !busy, role = Role.Switch, onValueChange = onToggle)
                    else Modifier
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(c.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                val (label, tone) = when (cat.status) {
                    ShareStatus.SHARED_REQUIRED -> "Shared · required" to Tone.INFO
                    ShareStatus.SHARED -> "Shared" to Tone.INFO
                    ShareStatus.OFF -> "Not shared" to Tone.NEUTRAL
                    ShareStatus.NEVER_UPLOADED -> "Never uploaded" to Tone.SUCCESS
                }
                StatusChip(label, tone)
            }
            if (toggleable) {
                Spacer(Modifier.width(12.dp))
                Switch(checked = isOn, onCheckedChange = null, enabled = !busy)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(c.purpose, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        InfoRow("Fields", c.fields.joinToString(", "))
        InfoRow("Destination", c.destination)
        InfoRow("Retention", c.retention)
        InfoRow("Consent", cat.consentAt?.let { Formatters.dateTime(it) } ?: "—")
        when {
            c.required -> Text(
                "Required for your account. To stop sharing it, delete your account in Settings.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            !c.uploadable && cat.relatedConsentGiven -> {
                Spacer(Modifier.height(4.dp))
                SecondaryButton("Revoke feature consent", onWithdraw, modifier = Modifier.fillMaxWidth())
            }
            !c.uploadable -> Text(
                if (cat.relatedGranted) "The Android permission is allowed, but nothing is uploaded." else "Not in use.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
