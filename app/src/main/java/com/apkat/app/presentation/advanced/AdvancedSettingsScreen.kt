package com.apkat.app.presentation.advanced

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.SharingPrefs
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.SectionHeader
import com.apkat.app.presentation.navigation.Routes
import com.apkat.app.utils.Formatters

/** Advanced Settings hub, opened by long-pressing the Settings tab. Sections are clearly separated. */
@Composable
fun AdvancedSettingsScreen(container: AppContainer, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val checks by container.session.checks.collectAsStateWithLifecycle()
    val sharing by container.localStore.sharing.collectAsStateWithLifecycle(initialValue = SharingPrefs())
    val sync by container.localStore.sync.collectAsStateWithLifecycle(initialValue = null)
    val granted = checks.values.count { it.status == PermissionUiStatus.GRANTED }

    ScreenScaffold(title = "Advanced settings", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader("Privacy and control")
            SectionCard {
                HubRow(Icons.Outlined.Security, "Permission management",
                    if (checks.isEmpty()) "Review what Apkat may use" else "$granted of ${checks.size} allowed") { onOpen(Routes.PERMISSIONS) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HubRow(Icons.Outlined.Share, "Data sharing management",
                    if (sharing.anyTelemetry) "Optional sharing on" else "Only required data shared") { onOpen(Routes.DATA_SHARING) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HubRow(Icons.Outlined.History, "Activity history", "Every change reported from this device") { onOpen(Routes.ACTIVITY) }
            }
            SectionHeader("Device")
            SectionCard {
                HubRow(Icons.Outlined.PhoneAndroid, "Device information", "Model, versions, battery, storage, network") { onOpen(Routes.DEVICE_INFO) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HubRow(Icons.Outlined.Sync, "Synchronization status",
                    "Last sync: ${Formatters.relative(sync?.lastSuccessAt)}") { onOpen(Routes.SYNC) }
            }
            SectionHeader("About")
            SectionCard {
                HubRow(Icons.Outlined.Info, "App information", "Version, build and support details") { onOpen(Routes.APP_INFO) }
            }
        }
    }
}

@Composable
private fun HubRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
