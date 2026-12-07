package com.apkat.app.presentation.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.apkat.app.BuildConfig
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.ProfileFields
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.Tone
import com.apkat.app.utils.Validators

private val COLLECTED = listOf(
    "Your profile: name, email and phone.",
    "Basic device identity: an app-generated device ID (not IMEI or serial), manufacturer, model, Android and app versions, and whether the app is online.",
    "The status of each permission and your consent choices, as Android reports them.",
    "Optional, only if you turn it on: battery level, storage totals and network type. You can stop this any time, and it is erased when you do.",
)

private val NEVER = listOf(
    "SMS or message contents, call logs or recordings.",
    "Your contact list, files, photos or recordings.",
    "Notification contents from other apps, or what's on your screen.",
    "Location history, passwords or other credentials.",
)

@Composable
fun TermsScreen(busy: Boolean, error: String?, onAccept: () -> Unit, onSignOut: () -> Unit) {
    var agreed by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text("Before you continue", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(
            "Apkat connects this device to your organisation's admin dashboard. Here is exactly what is shared.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        SectionCard {
            Text("What is shared", style = MaterialTheme.typography.titleMedium)
            COLLECTED.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            Text("What is never collected", style = MaterialTheme.typography.titleMedium)
            NEVER.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            Text("Your control", style = MaterialTheme.typography.titleMedium)
            Text(
                "Apkat never asks for permissions at start-up. Each permission is requested only when you choose a feature or approve a request, and Android always asks you to confirm. Your organisation cannot grant a permission for you. You can delete your account and its data from Settings at any time.",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = agreed, role = Role.Checkbox, onValueChange = { agreed = it })
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = agreed, onCheckedChange = null)
            Spacer(Modifier.padding(start = 8.dp))
            Text(
                "I have read and accept the terms and privacy notice (version ${BuildConfig.PRIVACY_POLICY_VERSION}).",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        error?.let { Spacer(Modifier.height(8.dp)); Banner(it, Tone.DANGER) }
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Accept and continue", onAccept, enabled = agreed, loading = busy, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = onSignOut, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Sign out") }
    }
}

@Composable
fun ProfileSetupScreen(
    initialEmail: String,
    busy: Boolean,
    error: String?,
    onSubmit: (String, String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var phone by rememberSaveable { mutableStateOf("") }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val submit = {
        showErrors = true
        if (Validators.validateProfile(name, email, phone).isValid) onSubmit(name, email, phone)
    }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text("Your profile", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(
            "Your organisation sees this to recognise your device. You can change it later in Settings.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        ProfileFields(
            name, { name = it }, email, { email = it }, phone, { phone = it },
            showErrors = showErrors, enabled = !busy, onDone = submit,
        )
        error?.let { Spacer(Modifier.height(8.dp)); Banner(it, Tone.DANGER) }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Continue", submit, loading = busy, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = onSignOut, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Sign out") }
    }
}
