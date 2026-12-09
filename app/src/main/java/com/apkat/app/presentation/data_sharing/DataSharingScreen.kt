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
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.data.firebase.Db
import com.apkat.app.services.location.LocationSharingService
import com.apkat.app.services.location.LocationConsentManager
import com.apkat.app.services.bluetooth.BluetoothSharing
import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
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
            item { LocationSharingCard() }
            item { BluetoothSharingCard() }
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
private fun BluetoothSharingCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var showConsent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Not sent") }
    var sharingActive by remember { mutableStateOf(false) }
    LaunchedEffect(uid) {
        if (uid == null) return@LaunchedEffect
        val ref = Db.user(uid).child("bluetoothInfo")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                sharingActive = snapshot.child("enabled").getValue(Boolean::class.java) == true &&
                    snapshot.child("consentStatus").getValue(String::class.java) == "GIVEN"
            }
            override fun onCancelled(error: DatabaseError) { }
        }
        ref.addValueEventListener(listener)
        try { kotlinx.coroutines.awaitCancellation() } finally { ref.removeEventListener(listener) }
    }
    val requestConnect = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && uid != null) {
            BluetoothSharing.start(context, uid) { success, message ->
                busy = false
                status = if (success) "Sharing active" else "Not sent"
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            }
        } else {
            busy = false
            status = "Permission not granted"
            android.widget.Toast.makeText(context, "Nearby devices permission is required to share paired-device details.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    SectionCard {
        Text("Bluetooth devices", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "After you explicitly agree, Apkat synchronizes Bluetooth adapter status and names/types of up to 100 devices already paired with this phone every second through a visible foreground service. It does not scan for nearby strangers, collect device addresses, or connect to devices. A persistent notification remains visible while sharing is active.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        StatusChip(if (sharingActive) "Data shared" else status, if (sharingActive) Tone.INFO else Tone.NEUTRAL)
        Spacer(Modifier.height(8.dp))
        if (sharingActive) {
            SecondaryButton(
                "Withdraw consent and delete Bluetooth data",
                onClick = {
                    if (uid != null) {
                        BluetoothSharing.stop(context, uid)
                        sharingActive = false
                        status = "Sharing stopped"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            SecondaryButton(
                if (busy) "Sending…" else "Review and start 1-second Bluetooth sharing",
                onClick = { if (!busy) showConsent = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showConsent) {
        AlertDialog(
            onDismissRequest = { showConsent = false },
            title = { Text("Share paired Bluetooth devices?") },
            text = {
                Text("If you agree, Apkat synchronizes Bluetooth adapter ON/OFF status and metadata (device name, broad type and pairing state) for up to 100 paired devices every 1 second to your organisation's authorised admin dashboard in Firebase Realtime Database. A persistent foreground-service notification remains visible. Device addresses, nearby scan results, audio, files and message contents are not collected. Sharing starts only after this action and continues until you withdraw consent. You can stop sharing and delete the uploaded list at any time.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showConsent = false
                    if (uid == null) return@TextButton
                    busy = true
                    if (Build.VERSION.SDK_INT >= 31 && !BluetoothSharing.hasConnectPermission(context)) {
                        requestConnect.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    } else {
                        BluetoothSharing.start(context, uid) { success, message ->
                            busy = false
                            status = if (success) "Sent successfully" else "Not sent"
                            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("I agree and send") }
            },
            dismissButton = {
                TextButton(onClick = { showConsent = false }) { Text("Cancel") }
            },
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
                when {
                    c.uploadsOnPermissionConsent -> "Tap Send on ${when (c) { DataSharingCategory.CONTACTS -> "Contacts"; DataSharingCategory.PHONE -> "Phone"; else -> "Usage access" }} in Permission management to start sharing."
                    cat.relatedGranted -> "The Android permission is allowed, but nothing is uploaded."
                    else -> "Not in use."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
private fun LocationSharingCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var enabled by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var showAgree by remember { mutableStateOf(false) }

    LaunchedEffect(uid) {
        if (uid == null) return@LaunchedEffect
        val ref = Db.user(uid).child("locationSharing")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                enabled = snapshot.child("enabled").getValue(Boolean::class.java) == true
            }
            override fun onCancelled(error: DatabaseError) { busy = false }
        }
        ref.addValueEventListener(listener)
        try { kotlinx.coroutines.awaitCancellation() } finally { ref.removeEventListener(listener) }
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted || uid == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        LocationConsentManager.start(context, uid) { success, message ->
            busy = false
            if (!success) android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    SectionCard {
        Text("Live location sharing", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "When you agree, Apkat sends your device's latitude, longitude, accuracy and update time to your organisation's admin dashboard approximately every 10 seconds. Sharing continues with a visible notification until you stop it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        StatusChip(if (enabled) "Sharing active" else "Sharing off", if (enabled) Tone.INFO else Tone.NEUTRAL)
        Spacer(Modifier.height(8.dp))
        if (enabled) {
            SecondaryButton(
                "Stop sharing and delete latest location",
                onClick = {
                    LocationConsentManager.stop(context, uid)
                    enabled = false
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            SecondaryButton("Agree and start location sharing", onClick = { showAgree = true }, modifier = Modifier.fillMaxWidth())
        }
    }

    if (showAgree) {
        AlertDialog(
            onDismissRequest = { showAgree = false },
            title = { Text("Agree to live location sharing?") },
            text = { Text("Your live latitude and longitude, accuracy and timestamp will be visible to authorised organisation administrators. Updates are targeted at every 10 seconds while the foreground location service is running. A persistent notification will be shown. You can stop sharing at any time; stopping also deletes the latest saved coordinates.") },
            confirmButton = {
                TextButton(onClick = {
                    showAgree = false
                    busy = true
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        if (uid != null) {
                            LocationConsentManager.start(context, uid) { success, message ->
                                busy = false
                                if (!success) android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                }) { Text("I agree") }
            },
            dismissButton = { TextButton(onClick = { showAgree = false }) { Text("Cancel") } },
        )
    }
}
