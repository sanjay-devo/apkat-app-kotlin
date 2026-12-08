package com.apkat.app.presentation.commands

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.CommandType
import com.apkat.app.domain.models.dataSharingNoteFor
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.Tone
import com.apkat.app.presentation.permissions.rememberPermissionRequester
import com.apkat.app.utils.Formatters

/** Global host for admin requests; rendered above every main screen. */
@Composable
fun CommandHost(container: AppContainer) {
    val vm: CommandsViewModel = viewModel(factory = AppViewModelFactory(container) { CommandsViewModel(it) })
    val current by vm.current.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val requester = rememberPermissionRequester { id, outcome -> vm.onRequestFinished(id, outcome) }

    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                is CommandEvent.Launch -> requester.launch(e.permissionId, e.action)?.let {
                    Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                }
                is CommandEvent.Message -> Toast.makeText(context, e.text, Toast.LENGTH_LONG).show()
            }
        }
    }

    val ui = current ?: return
    CommandDialog(ui, onApprove = vm::approve, onDecline = vm::decline, onLater = vm::later)
}

@Composable
private fun CommandDialog(ui: CommandUi, onApprove: () -> Unit, onDecline: () -> Unit, onLater: () -> Unit) {
    val cmd = ui.command
    val name = ui.entry?.name ?: cmd.permissionId
    val isExplanation = cmd.type == CommandType.SHOW_EXPLANATION
    val isDataSharing = cmd.type == CommandType.REQUEST_DATA_SHARING
    val from = cmd.requestedByEmail?.takeIf { it.isNotBlank() }?.let { "From $it" } ?: "From your organisation"

    AlertDialog(
        onDismissRequest = { if (!ui.busy) onLater() },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            Text(
                when {
                    isExplanation -> "Information about $name"
                    isDataSharing -> "Request: share $name data?"
                    else -> "Request: allow $name?"
                }
            )
        },
        text = if (isDataSharing && cmd.permissionId == "fine_location") {
            null
        } else {
            {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(from, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    cmd.message?.let { message ->
                        Spacer(Modifier.height(10.dp))
                        // Rendered as plain text only, never as HTML or a link.
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(12.dp))
                        }
                    }
                    ui.entry?.description?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(10.dp))
                        Text("About $name", style = MaterialTheme.typography.titleSmall)
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("What this does", style = MaterialTheme.typography.titleSmall)
                    Text(whatThisDoes(ui), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Expires ${Formatters.dateTime(cmd.expiresAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ui.error?.let { Spacer(Modifier.height(10.dp)); Banner(it, Tone.DANGER) }
                }
            }
        },
        confirmButton = {
            val label = when {
                isExplanation -> "Got it"
                isDataSharing -> "Agree"
                ui.unavailable -> "Close"
                ui.alreadyGranted -> "OK"
                else -> "Continue"
            }
            TextButton(
                onClick = if (!isExplanation && !isDataSharing && ui.unavailable) onDecline else onApprove,
                enabled = !ui.busy,
            ) { Text(label) }
        },
        dismissButton = {
            if (!(isDataSharing && cmd.permissionId == "fine_location") &&
                (isExplanation || isDataSharing || (!ui.unavailable && !ui.alreadyGranted))) {
                TextButton(onClick = if (isExplanation) onLater else onDecline, enabled = !ui.busy) {
                    Text(if (isExplanation) "Later" else "Decline")
                }
            }
        },
    )
}

private fun whatThisDoes(ui: CommandUi): String {
    if (ui.command.type == CommandType.SHOW_EXPLANATION) {
        return "This is information only. Nothing on your device changes."
    }
    if (ui.command.type == CommandType.REQUEST_DATA_SHARING) {
        if (ui.command.permissionId == "fine_location") {
            return "Agreeing enables live location sharing with authorised organisation administrators. " +
                "Apkat uploads your latitude, longitude, accuracy and update time approximately every 5 seconds " +
                "while its visible location foreground service is running. Android location permission is still " +
                "required. A persistent notification is shown, and you can stop sharing at any time in Data Sharing."
        }
        val name = ui.entry?.name ?: ui.command.permissionId
        val note = dataSharingNoteFor(ui.command.permissionId)?.let { " $it." }.orEmpty()
        return "Your organisation asks you to share $name data. This is a separate choice from any Android " +
            "permission: no Android permission is requested. Your answer is sent to your organisation. " +
            "This version does not upload any $name data.$note"
    }
    if (ui.entry == null) return "This permission isn't offered by the app anymore, so nothing can be changed."
    if (ui.unavailable) {
        return (ui.check?.reason ?: "This permission isn't available on this device.") + " Closing tells your organisation it couldn't be done."
    }
    if (ui.alreadyGranted) return "${ui.entry.name} is already allowed. Nothing else will change."
    return when (val a = ui.action) {
        is RequestAction.Runtime ->
            "If you continue, Android will ask you to allow ${ui.entry.name}. You can still say no there. Your organisation only sees whether it is allowed, never your data."
        is RequestAction.OpenSettings ->
            "If you continue, Apkat opens Settings > ${a.screenName}, where you decide. Your organisation cannot turn it on for you and only sees whether it is allowed."
        else -> "Nothing changes unless you allow it."
    }
}
