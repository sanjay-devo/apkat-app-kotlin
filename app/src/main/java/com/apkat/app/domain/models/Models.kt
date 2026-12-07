package com.apkat.app.domain.models

/** permissionRegistry/{permissionId}, validated on read (see data/models/Parsers.kt). */
data class RegistryEntry(
    val permissionId: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val androidPermission: String = "",
    val permissionType: PermissionType = PermissionType.OTHER,
    val icon: String = "",
    val enabled: Boolean = false,
    val archived: Boolean = false,
    val requiresSpecialSettings: Boolean = false,
    val riskLevel: RiskLevel = RiskLevel.MEDIUM,
    val displayOrder: Int = 0,
    val minSdk: Int? = null,
    val maxSdk: Int? = null,
) {
    /** Contract §4: enabled == true && archived != true. */
    val isActive: Boolean get() = enabled && !archived

    /** Contract §4: minSdk <= SDK_INT <= maxSdk, when those are set. */
    fun appliesTo(sdkInt: Int): Boolean =
        (minSdk == null || sdkInt >= minSdk) && (maxSdk == null || sdkInt <= maxSdk)
}

/** Entries to render for this SDK: active, in range, ordered by displayOrder then name. */
fun List<RegistryEntry>.visibleFor(sdkInt: Int): List<RegistryEntry> =
    filter { it.isActive && it.appliesTo(sdkInt) }
        .sortedWith(compareBy<RegistryEntry> { it.displayOrder }.thenBy { it.name.lowercase() })

/** users/{uid}/permissions/{permissionId} as stored remotely. */
data class RemotePermissionState(
    val deviceStatus: DeviceStatus? = null,
    val consent: ConsentStatus? = null,
    val updatedAt: Long? = null,
    val featureEnabled: Boolean? = null,
    val featureUpdatedAt: Long? = null,
)

/** The real Android status of a permission, richer than [DeviceStatus] for the UI. */
enum class PermissionUiStatus {
    NOT_REQUESTED, GRANTED, DENIED, PERMANENTLY_DENIED, RESTRICTED, UNAVAILABLE;

    /**
     * Mapping onto the contract's four values. Permanently denied is still DENIED. Restricted
     * (revoked by device policy, cannot be granted by the user) is UNAVAILABLE.
     */
    fun toDeviceStatus(): DeviceStatus = when (this) {
        NOT_REQUESTED -> DeviceStatus.NOT_REQUESTED
        GRANTED -> DeviceStatus.GRANTED
        DENIED, PERMANENTLY_DENIED -> DeviceStatus.DENIED
        RESTRICTED, UNAVAILABLE -> DeviceStatus.UNAVAILABLE
    }
}

data class PermissionCheck(val status: PermissionUiStatus, val reason: String? = null)

/** Local feature state derived from the admin flag, the OS status and the user's consent. */
enum class FeatureState {
    /** featureEnabled == true, permission granted, consent given. */
    ACTIVE,
    /** The admin has not turned the feature on (featureEnabled false or unset). */
    OFF_BY_ADMIN,
    /** Admin turned it on, but the permission is not granted on this device. */
    NEEDS_PERMISSION,
    /** Admin turned it on and the permission is granted, but the user has not consented. */
    NEEDS_CONSENT,
    /** Not available on this device. */
    UNAVAILABLE,
}

fun resolveFeatureState(
    featureEnabled: Boolean?,
    status: PermissionUiStatus,
    consent: ConsentStatus?,
): FeatureState = when {
    status == PermissionUiStatus.UNAVAILABLE || status == PermissionUiStatus.RESTRICTED -> FeatureState.UNAVAILABLE
    featureEnabled != true -> FeatureState.OFF_BY_ADMIN
    status != PermissionUiStatus.GRANTED -> FeatureState.NEEDS_PERMISSION
    consent != ConsentStatus.GIVEN -> FeatureState.NEEDS_CONSENT
    else -> FeatureState.ACTIVE
}

data class Command(
    val id: String,
    val type: CommandType?,
    val rawType: String,
    val permissionId: String,
    val message: String?,
    val status: CommandStatus,
    val createdAt: Long?,
    val expiresAt: Long,
    val requestedByEmail: String?,
) {
    fun isExpired(serverNow: Long): Boolean = expiresAt <= serverNow
}

data class HistoryEntry(
    val id: String,
    val type: HistoryType,
    val permissionId: String?,
    val from: String?,
    val to: String?,
    val at: Long,
)

data class Profile(
    val name: String,
    val email: String?,
    val phone: String?,
    val createdAt: Long?,
    val updatedAt: Long?,
)

data class RemoteDevice(
    val deviceId: String?,
    val registeredAt: Long?,
    val updatedAt: Long?,
    val appVersionCode: Long?,
    val hasFcmToken: Boolean,
)

data class RemoteConsent(
    val termsAcceptedAt: Long?,
    val privacyPolicyVersion: String?,
    val telemetryGranted: Boolean?,
    val telemetryUpdatedAt: Long?,
)

/** A local reading of battery, storage and network. Shown on the device; uploaded only with consent. */
data class DeviceSnapshot(
    val deviceId: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val appVersion: String,
    val appVersionCode: Int,
    val batteryLevel: Int?,
    val charging: Boolean?,
    val totalBytes: Long,
    val freeBytes: Long,
    val networkType: NetworkType,
    val networkConnected: Boolean,
)
