package com.apkat.app.presentation.permissions

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.ui.graphics.vector.ImageVector
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.RiskLevel
import com.apkat.app.presentation.components.Tone

/** Registry "icon" names (as used by the dashboard) mapped to Material icons; unknown → lock. */
fun iconFor(name: String): ImageVector = when (name) {
    "camera" -> Icons.Outlined.CameraAlt
    "mic" -> Icons.Outlined.Mic
    "map-pin" -> Icons.Outlined.Place
    "navigation" -> Icons.Outlined.Navigation
    "user" -> Icons.Outlined.Person
    "phone" -> Icons.Outlined.Phone
    "message" -> Icons.AutoMirrored.Outlined.Message
    "clock" -> Icons.Outlined.History
    "folder" -> Icons.Outlined.Folder
    "eye" -> Icons.Outlined.Visibility
    "bar-chart" -> Icons.Outlined.BarChart
    "bell" -> Icons.Outlined.Notifications
    "layers" -> Icons.Outlined.Layers
    "bluetooth" -> Icons.Outlined.Bluetooth
    "shield" -> Icons.Outlined.AdminPanelSettings
    else -> Icons.Outlined.Lock
}

fun statusLabel(status: PermissionUiStatus?): Pair<String, Tone> = when (status) {
    null -> "Checking…" to Tone.NEUTRAL
    PermissionUiStatus.GRANTED -> "Allowed" to Tone.SUCCESS
    PermissionUiStatus.DENIED -> "Denied" to Tone.DANGER
    PermissionUiStatus.PERMANENTLY_DENIED -> "Denied permanently" to Tone.DANGER
    PermissionUiStatus.NOT_REQUESTED -> "Not requested" to Tone.NEUTRAL
    PermissionUiStatus.RESTRICTED -> "Restricted" to Tone.WARNING
    PermissionUiStatus.UNAVAILABLE -> "Unavailable" to Tone.NEUTRAL
}

fun riskLabel(risk: RiskLevel): Pair<String, Tone> = when (risk) {
    RiskLevel.LOW -> "Low risk" to Tone.NEUTRAL
    RiskLevel.MEDIUM -> "Medium risk" to Tone.INFO
    RiskLevel.HIGH -> "High risk" to Tone.WARNING
    RiskLevel.CRITICAL -> "Critical" to Tone.DANGER
}

fun consentLabel(consent: ConsentStatus): String = when (consent) {
    ConsentStatus.GIVEN -> "You agreed"
    ConsentStatus.DECLINED -> "You declined"
    ConsentStatus.WITHDRAWN -> "You withdrew consent"
    ConsentStatus.NOT_ASKED -> "Not asked yet"
}

fun featureLabel(feature: FeatureState?): String? = when (feature) {
    FeatureState.ACTIVE -> "App feature on"
    FeatureState.OFF_BY_ADMIN -> "App feature off (not enabled by your organisation)"
    FeatureState.NEEDS_PERMISSION -> "App feature waiting for this permission"
    FeatureState.NEEDS_CONSENT -> "App feature waiting for your consent"
    FeatureState.UNAVAILABLE, null -> null
}

fun primaryActionLabel(status: PermissionUiStatus?): String? = when (status) {
    PermissionUiStatus.NOT_REQUESTED -> "Allow…"
    PermissionUiStatus.DENIED -> "Ask again…"
    PermissionUiStatus.PERMANENTLY_DENIED -> "Open settings…"
    PermissionUiStatus.GRANTED -> "Manage"
    PermissionUiStatus.RESTRICTED, PermissionUiStatus.UNAVAILABLE, null -> null
}
