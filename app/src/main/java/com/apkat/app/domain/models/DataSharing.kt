package com.apkat.app.domain.models

/**
 * Data-sharing categories, kept separate from Android permissions. Each one says exactly what
 * is sent, where, and for how long. Categories marked [uploadable] = false are NEVER uploaded:
 * the database schema has no field for them and the Security Rules reject unknown fields.
 */
enum class DataSharingCategory(
    val title: String,
    val purpose: String,
    val fields: List<String>,
    val destination: String,
    val retention: String,
    val required: Boolean,
    val uploadable: Boolean,
    /** Registry permissionIds whose in-app consent governs the on-device feature. */
    val relatedPermissionIds: List<String> = emptyList(),
) {
    PROFILE(
        title = "Profile",
        purpose = "Identifies your account to your organisation's admin dashboard.",
        fields = listOf("Full name", "Email", "Phone"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, project apkat-app)",
        retention = "Until you delete your account",
        required = true,
        uploadable = true,
    ),
    DEVICE_INFO(
        title = "Device info",
        purpose = "Lets the admin see which device and app version you use, and whether it is online.",
        fields = listOf(
            "App-generated device ID (not IMEI or serial)", "Manufacturer and model",
            "Android version", "App version", "Online status and last active time",
            "Notification token", "Permission status and your consent choices",
        ),
        destination = "Apkat admin dashboard (Firebase Realtime Database, project apkat-app)",
        retention = "Until you delete your account; history entries follow the admin's retention period",
        required = true,
        uploadable = true,
    ),
    BATTERY_STORAGE(
        title = "Battery and storage",
        purpose = "Optional health information that helps support your device.",
        fields = listOf("Battery level (0–100)", "Charging (yes/no)", "Total storage", "Free storage"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, project apkat-app)",
        retention = "Overwritten on each sync; erased as soon as you turn sharing off",
        required = false,
        uploadable = true,
    ),
    NETWORK(
        title = "Network",
        purpose = "Optional connection type, to help diagnose sync problems.",
        fields = listOf("Network type (Wi-Fi, cellular, ethernet, VPN, none)", "Connected (yes/no)"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, project apkat-app)",
        retention = "Overwritten on each sync; erased as soon as you turn sharing off",
        required = false,
        uploadable = true,
    ),
    CONTACTS(
        title = "Contacts",
        purpose = "Your contact list, sent only after you read the consent and tap \"I agree and send\" on Contacts. Used only for the automation work you gave your organisation.",
        fields = listOf("Contact name", "Phone numbers", "Email addresses"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, users/{uid}/contacts)",
        retention = "Refreshed about every 15 minutes; erased as soon as you withdraw or turn it off",
        required = false,
        uploadable = false,
        relatedPermissionIds = listOf("contacts"),
    ),
    PHONE(
        title = "Phone",
        purpose = "Your SIM and phone info, sent only after you read the consent and tap \"I agree and send\" on Phone. Used only for the automation work you gave your organisation.",
        fields = listOf("SIM slot", "Carrier and SIM name", "SIM country", "Phone number (when Android allows)", "Network operator", "Phone type"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, users/{uid}/phoneInfo)",
        retention = "Refreshed about every 15 minutes; erased as soon as you withdraw or turn it off",
        required = false,
        uploadable = false,
        relatedPermissionIds = listOf("phone"),
    ),
    FILES(
        title = "Files",
        purpose = "Only files you pick, used on this device. Files are never uploaded.",
        fields = listOf("Nothing is uploaded"),
        destination = "Stays on this device",
        retention = "Not stored by Apkat",
        required = false,
        uploadable = false,
        relatedPermissionIds = listOf("all_files_access"),
    ),
    APP_USAGE(
        title = "App usage",
        purpose = "Today's app usage, sent only after you tap Send on Usage access and allow Usage access in Android Settings.",
        fields = listOf("App name and package", "Foreground time today", "Last used time", "Total screen time today"),
        destination = "Apkat admin dashboard (Firebase Realtime Database, users/{uid}/appUsage)",
        retention = "Updated about every 15 minutes; erased as soon as you withdraw",
        required = false,
        uploadable = false,
        relatedPermissionIds = listOf("usage_access"),
    );

    /** Uploaded by its own consent flow (Send on the related permission), not the telemetry toggle. */
    val uploadsOnPermissionConsent: Boolean get() = this == APP_USAGE || this == CONTACTS || this == PHONE

    /** Optional categories that map onto the consent-gated telemetry node (contract §6). */
    val isTelemetry: Boolean get() = this == BATTERY_STORAGE || this == NETWORK
}

/** The user's local per-category telemetry choices and when they were made. */
data class SharingPrefs(
    val batteryStorage: Boolean = false,
    val network: Boolean = false,
    val batteryStorageAt: Long? = null,
    val networkAt: Long? = null,
) {
    val anyTelemetry: Boolean get() = batteryStorage || network

    fun isOn(category: DataSharingCategory): Boolean = when (category) {
        DataSharingCategory.BATTERY_STORAGE -> batteryStorage
        DataSharingCategory.NETWORK -> network
        else -> false
    }

    fun with(category: DataSharingCategory, on: Boolean, at: Long): SharingPrefs = when (category) {
        DataSharingCategory.BATTERY_STORAGE -> copy(batteryStorage = on, batteryStorageAt = at)
        DataSharingCategory.NETWORK -> copy(network = on, networkAt = at)
        else -> this
    }
}

/** A short note for a permission card about whether data from it is shared. */
fun dataSharingNoteFor(permissionId: String): String? = when (permissionId) {
    "fine_location", "background_location" -> "Live location is shared only after separate opt-in in Data Sharing"
    "contacts" -> "After Send, your contact list (names, numbers, emails) is written to the database for your automation"
    "all_files_access" -> "Files are never uploaded"
    "usage_access" -> "After Send, today's app usage is written to the database about every 15 minutes"
    "microphone" -> "Recordings are never uploaded"
    "camera" -> "Photos and video are never uploaded"
    "sms" -> "Message contents are never collected"
    "call_logs" -> "Call logs and recordings are never collected"
    "notifications" -> "Other apps' notifications are never read"
    "accessibility" -> "Screen content is never read or uploaded"
    "phone" -> "After Send, your SIM info (carrier, SIM country, phone number) is written to the database for your automation"
    "bluetooth" -> "After explicit Send, paired Bluetooth device names, broad types and pairing state are written to the database; no nearby scanning or device addresses"
    else -> null
}
