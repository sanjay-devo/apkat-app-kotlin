package com.apkat.app.domain.models

/**
 * Kotlin mirror of the dashboard's js/services/paths.js enums. These values are part of a
 * public contract with the Security Rules: only ADD values, never rename them.
 */
object Contract {
    const val SCHEMA_VERSION = 1
    const val ROOT = "deviceManagement"
    const val REPORTED_BY_DEVICE = "device"

    /** Same as PERMISSION_ID_PATTERN in paths.js and the rules' $permissionId validation. */
    val PERMISSION_ID_PATTERN = Regex("^[a-z][a-z0-9_]{1,63}$")

    /** Realtime Database push keys (commands, history). */
    val PUSH_KEY_PATTERN = Regex("^[-_A-Za-z0-9]{1,128}$")

    // Field limits enforced by database.rules.json.
    const val NAME_MAX = 100
    const val EMAIL_MAX = 254
    const val PHONE_MAX = 32
    const val DEVICE_ID_MAX = 128
    const val MANUFACTURER_MAX = 64
    const val MODEL_MAX = 64
    const val ANDROID_VERSION_MAX = 16
    const val APP_VERSION_MAX = 32
    const val HISTORY_VALUE_MAX = 32
    const val HISTORY_PERMISSION_ID_MAX = 64
    const val COMMAND_MESSAGE_MAX = 500
}

enum class DeviceStatus {
    GRANTED, DENIED, NOT_REQUESTED, UNAVAILABLE;

    companion object {
        fun parse(value: Any?): DeviceStatus? = entries.firstOrNull { it.name == value }
    }
}

enum class ConsentStatus {
    GIVEN, DECLINED, WITHDRAWN, NOT_ASKED;

    companion object {
        fun parse(value: Any?): ConsentStatus? = entries.firstOrNull { it.name == value }
    }
}

enum class CommandStatus {
    PENDING, DELIVERED, USER_APPROVED, USER_DENIED, EXPIRED, CANCELLED;

    val isActive: Boolean get() = this == PENDING || this == DELIVERED

    companion object {
        fun parse(value: Any?): CommandStatus? = entries.firstOrNull { it.name == value }
    }
}

enum class CommandType {
    REQUEST_PERMISSION, SHOW_EXPLANATION,

    /**
     * Asks the user to review and separately approve a data-sharing module (dashboard contract
     * §8 / §12). It never launches an Android permission dialog or changes Android permission
     * consent. A fine_location approval also records the dedicated live-location sharing choice.
     */
    REQUEST_DATA_SHARING;

    companion object {
        fun parse(value: Any?): CommandType? = entries.firstOrNull { it.name == value }
    }
}

enum class PermissionType {
    RUNTIME, SPECIAL_ACCESS, SYSTEM_SERVICE, DEVICE_ADMIN, OTHER;

    companion object {
        fun parse(value: Any?): PermissionType = entries.firstOrNull { it.name == value } ?: OTHER
    }
}

enum class RiskLevel {
    LOW, MEDIUM, HIGH, CRITICAL;

    companion object {
        fun parse(value: Any?): RiskLevel = entries.firstOrNull { it.name == value } ?: MEDIUM
    }
}

enum class NetworkType { WIFI, CELLULAR, ETHERNET, VPN, NONE, OTHER }

enum class HistoryType {
    PERMISSION_CHANGE, CONSENT_CHANGE, TELEMETRY_CONSENT_CHANGE, DEVICE_REGISTERED;

    companion object {
        fun parse(value: Any?): HistoryType? = entries.firstOrNull { it.name == value }
    }
}
