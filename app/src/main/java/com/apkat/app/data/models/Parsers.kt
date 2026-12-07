package com.apkat.app.data.models

import com.apkat.app.data.firebase.bool
import com.apkat.app.data.firebase.int
import com.apkat.app.data.firebase.long
import com.apkat.app.data.firebase.str
import com.apkat.app.domain.models.Command
import com.apkat.app.domain.models.CommandStatus
import com.apkat.app.domain.models.CommandType
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.HistoryEntry
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.PermissionType
import com.apkat.app.domain.models.Profile
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.RemoteConsent
import com.apkat.app.domain.models.RemoteDevice
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.domain.models.RiskLevel
import com.google.firebase.database.DataSnapshot

/**
 * Hand-written, validating parsers for database snapshots. Database data is treated as
 * untrusted input: wrong types are ignored, strings are length-capped, and unknown enum values
 * fall back to safe defaults. Unknown fields are ignored (forward compatibility).
 */
object Parsers {

    fun registryEntry(s: DataSnapshot): RegistryEntry? {
        val id = s.key ?: return null
        if (!Contract.PERMISSION_ID_PATTERN.matches(id)) return null
        val name = s.str("name")?.take(80)?.takeIf { it.isNotBlank() } ?: return null
        return RegistryEntry(
            permissionId = id,
            name = name,
            description = s.str("description")?.take(500).orEmpty(),
            category = s.str("category")?.take(40).orEmpty(),
            androidPermission = s.str("androidPermission")?.take(200).orEmpty(),
            permissionType = PermissionType.parse(s.str("permissionType")),
            icon = s.str("icon")?.take(40).orEmpty(),
            enabled = s.bool("enabled") == true,
            archived = s.bool("archived") == true,
            requiresSpecialSettings = s.bool("requiresSpecialSettings") == true,
            riskLevel = RiskLevel.parse(s.str("riskLevel")),
            displayOrder = s.int("displayOrder") ?: 0,
            minSdk = s.int("minSdk"),
            maxSdk = s.int("maxSdk"),
        )
    }

    fun registry(s: DataSnapshot): List<RegistryEntry> = s.children.mapNotNull { registryEntry(it) }

    fun permissionState(s: DataSnapshot) = RemotePermissionState(
        deviceStatus = DeviceStatus.parse(s.str("deviceStatus")),
        consent = ConsentStatus.parse(s.str("consent")),
        updatedAt = s.long("updatedAt"),
        featureEnabled = s.bool("featureEnabled"),
        featureUpdatedAt = s.long("featureUpdatedAt"),
    )

    fun permissionStates(s: DataSnapshot): Map<String, RemotePermissionState> =
        s.children.mapNotNull { c -> c.key?.let { it to permissionState(c) } }.toMap()

    fun command(s: DataSnapshot): Command? {
        val id = s.key ?: return null
        if (!Contract.PUSH_KEY_PATTERN.matches(id)) return null
        val status = CommandStatus.parse(s.str("status")) ?: return null
        val permissionId = s.str("permissionId")?.takeIf { Contract.PERMISSION_ID_PATTERN.matches(it) } ?: return null
        val expiresAt = s.long("expiresAt") ?: return null
        val rawType = s.str("type").orEmpty().take(40)
        return Command(
            id = id,
            type = CommandType.parse(rawType),
            rawType = rawType,
            permissionId = permissionId,
            message = s.str("message")?.take(Contract.COMMAND_MESSAGE_MAX)?.trim()?.takeIf { it.isNotEmpty() },
            status = status,
            createdAt = s.long("createdAt"),
            expiresAt = expiresAt,
            requestedByEmail = s.str("requestedByEmail")?.take(254),
        )
    }

    fun history(s: DataSnapshot): HistoryEntry? {
        val id = s.key ?: return null
        val type = HistoryType.parse(s.str("type")) ?: return null
        val at = s.long("at") ?: return null
        return HistoryEntry(
            id = id,
            type = type,
            permissionId = s.str("permissionId")?.take(64),
            from = s.str("from")?.take(32),
            to = s.str("to")?.take(32),
            at = at,
        )
    }

    fun profile(s: DataSnapshot): Profile? {
        if (!s.exists()) return null
        val name = s.str("name") ?: return null
        return Profile(
            name = name.take(Contract.NAME_MAX),
            email = s.str("email")?.take(Contract.EMAIL_MAX),
            phone = s.str("phone")?.take(Contract.PHONE_MAX),
            createdAt = s.long("createdAt"),
            updatedAt = s.long("updatedAt"),
        )
    }

    fun device(s: DataSnapshot): RemoteDevice? {
        if (!s.exists()) return null
        return RemoteDevice(
            deviceId = s.str("deviceId"),
            registeredAt = s.long("registeredAt"),
            updatedAt = s.long("updatedAt"),
            appVersionCode = s.long("appVersionCode"),
            hasFcmToken = !s.str("fcmToken").isNullOrEmpty(),
        )
    }

    fun consent(s: DataSnapshot): RemoteConsent = RemoteConsent(
        termsAcceptedAt = s.long("termsAcceptedAt"),
        privacyPolicyVersion = s.str("privacyPolicyVersion"),
        telemetryGranted = s.child("telemetry").bool("granted"),
        telemetryUpdatedAt = s.child("telemetry").long("updatedAt"),
    )
}
