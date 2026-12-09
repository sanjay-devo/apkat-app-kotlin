package com.apkat.app.domain.usecases

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.apkat.app.R
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.PermissionType
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.services.system.ApkatAccessibilityService
import com.apkat.app.services.system.ApkatDeviceAdminReceiver

/** How the app asks for a permission. */
sealed interface RequestAction {
    /** ActivityResultContracts.RequestPermission / RequestMultiplePermissions. */
    data class Runtime(val permissions: List<String>) : RequestAction

    /** A system Settings screen (tried in order); the status is re-checked on return. */
    data class OpenSettings(val intents: List<Intent>, val screenName: String) : RequestAction

    /** Cannot be requested right now; [reason] is shown to the user. */
    data class Blocked(val reason: String) : RequestAction
}

/** How the user can withdraw a permission they granted. */
sealed interface RevokeAction {
    /** Android 13+: Context.revokeSelfPermissionsOnKill, applied when the app restarts. */
    data class RevokeRuntimeOnRestart(val permissions: List<String>) : RevokeAction
    data object DeactivateDeviceAdmin : RevokeAction
    data object DisableAccessibilityService : RevokeAction
    data class OpenSettings(val intents: List<Intent>, val screenName: String) : RevokeAction
}

/**
 * Maps registry entries to a real Android checker and requester (contract §4). Every status comes
 * from an OS API; an entry the app cannot handle on this device is UNAVAILABLE.
 */
class PermissionHandlers(private val context: Context, private val store: LocalStore) {

    enum class Kind { RUNTIME, NOTIFICATIONS_LEGACY, OVERLAY, ALL_FILES, USAGE_ACCESS, ACCESSIBILITY, DEVICE_ADMIN, NONE }

    private val pm: PackageManager = context.packageManager
    private val pkg: String = context.packageName

    val deviceAdminComponent = ComponentName(context, ApkatDeviceAdminReceiver::class.java)
    private val accessibilityComponent = ComponentName(context, ApkatAccessibilityService::class.java)

    private val declaredPermissions: Set<String> by lazy {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        }
        info.requestedPermissions?.toSet().orEmpty()
    }

    fun kindOf(entry: RegistryEntry): Kind {
        val perm = entry.androidPermission
        return when {
            perm == Manifest.permission.SYSTEM_ALERT_WINDOW -> Kind.OVERLAY
            perm == "android.permission.MANAGE_EXTERNAL_STORAGE" -> Kind.ALL_FILES
            perm == "android.permission.PACKAGE_USAGE_STATS" -> Kind.USAGE_ACCESS
            perm == Manifest.permission.BIND_ACCESSIBILITY_SERVICE -> Kind.ACCESSIBILITY
            perm == Manifest.permission.BIND_DEVICE_ADMIN || entry.permissionType == PermissionType.DEVICE_ADMIN -> Kind.DEVICE_ADMIN
            perm == POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33 -> Kind.NOTIFICATIONS_LEGACY
            entry.permissionType == PermissionType.RUNTIME && isRequestableRuntime(perm) -> Kind.RUNTIME
            else -> Kind.NONE
        }
    }

    /** Declared in the manifest, known to this Android version, and a dangerous (runtime) permission. */
    private fun isRequestableRuntime(permission: String): Boolean {
        if (permission.isBlank() || permission !in declaredPermissions) return false
        val introducedIn = RUNTIME_INTRODUCED_IN[permission]
        if (introducedIn != null && Build.VERSION.SDK_INT < introducedIn) return false
        val info = try {
            pm.getPermissionInfo(permission, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return false
        }
        val base = if (Build.VERSION.SDK_INT >= 28) info.protection
        else @Suppress("DEPRECATION") (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE)
        return base == PermissionInfo.PROTECTION_DANGEROUS
    }

    private fun requiredHardware(entry: RegistryEntry): String? = when (entry.androidPermission) {
        Manifest.permission.CAMERA -> PackageManager.FEATURE_CAMERA_ANY
        Manifest.permission.RECORD_AUDIO -> PackageManager.FEATURE_MICROPHONE
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
        BACKGROUND_LOCATION -> PackageManager.FEATURE_LOCATION
        Manifest.permission.READ_PHONE_STATE -> PackageManager.FEATURE_TELEPHONY
        BLUETOOTH_CONNECT -> PackageManager.FEATURE_BLUETOOTH
        Manifest.permission.BIND_DEVICE_ADMIN -> PackageManager.FEATURE_DEVICE_ADMIN
        else -> if (entry.permissionType == PermissionType.DEVICE_ADMIN) PackageManager.FEATURE_DEVICE_ADMIN else null
    }

    /**
     * The real status. [previous] is the last reported status, used only to tell "never asked"
     * from "asked and refused" when the app's local record was lost (e.g. reinstall).
     */
    suspend fun check(entry: RegistryEntry, previous: DeviceStatus? = null): PermissionCheck {
        val sdk = Build.VERSION.SDK_INT
        if (!entry.appliesTo(sdk)) {
            return PermissionCheck(PermissionUiStatus.UNAVAILABLE, "Not available on Android ${Build.VERSION.RELEASE}.")
        }
        val kind = kindOf(entry)
        if (kind == Kind.NONE) {
            return PermissionCheck(PermissionUiStatus.UNAVAILABLE, "This version of Apkat doesn't support this permission.")
        }
        requiredHardware(entry)?.let { feature ->
            if (!pm.hasSystemFeature(feature)) {
                return PermissionCheck(PermissionUiStatus.UNAVAILABLE, "This device doesn't support it.")
            }
        }
        val asked = store.wasRequested(entry.permissionId) ||
            previous == DeviceStatus.GRANTED || previous == DeviceStatus.DENIED
        return when (kind) {
            Kind.RUNTIME -> checkRuntime(entry, asked)
            Kind.NOTIFICATIONS_LEGACY -> special(NotificationManagerCompat.from(context).areNotificationsEnabled(), true)
            Kind.OVERLAY -> special(Settings.canDrawOverlays(context), asked)
            Kind.ALL_FILES -> if (Build.VERSION.SDK_INT >= 30) special(Environment.isExternalStorageManager(), asked)
            else PermissionCheck(PermissionUiStatus.UNAVAILABLE, "Requires Android 11 or newer.")
            Kind.USAGE_ACCESS -> special(isUsageAccessGranted(), asked)
            Kind.ACCESSIBILITY -> special(isAccessibilityServiceEnabled(), asked)
            Kind.DEVICE_ADMIN -> special(isDeviceAdminActive(), asked)
            Kind.NONE -> PermissionCheck(PermissionUiStatus.UNAVAILABLE)
        }
    }

    private suspend fun checkRuntime(entry: RegistryEntry, asked: Boolean): PermissionCheck {
        val perm = entry.androidPermission
        val primaryGranted =
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        // The Phone registry item represents SIM metadata sharing, so it must reflect BOTH
        // Android grants. READ_PHONE_STATE alone cannot authorize reading a SIM line number.
        val phoneNumberGranted = perm != Manifest.permission.READ_PHONE_STATE ||
            Build.VERSION.SDK_INT < 26 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) ==
                PackageManager.PERMISSION_GRANTED
        if (primaryGranted && phoneNumberGranted) {
            if (store.isPermanentlyDenied(entry.permissionId)) store.setPermanentlyDenied(entry.permissionId, false)
            return PermissionCheck(PermissionUiStatus.GRANTED)
        }
        if (pm.isPermissionRevokedByPolicy(perm, pkg)) {
            return PermissionCheck(PermissionUiStatus.RESTRICTED, "Blocked by a device policy set by your organisation.")
        }
        return when {
            store.isPermanentlyDenied(entry.permissionId) -> PermissionCheck(
                PermissionUiStatus.PERMANENTLY_DENIED, "Denied. Android will no longer ask; allow it in App settings.",
            )
            asked -> PermissionCheck(PermissionUiStatus.DENIED)
            else -> PermissionCheck(PermissionUiStatus.NOT_REQUESTED)
        }
    }

    private fun special(granted: Boolean, asked: Boolean): PermissionCheck = PermissionCheck(
        when {
            granted -> PermissionUiStatus.GRANTED
            asked -> PermissionUiStatus.DENIED
            else -> PermissionUiStatus.NOT_REQUESTED
        }
    )

    fun isUsageAccessGranted(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg)
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkCallingOrSelfPermission("android.permission.PACKAGE_USAGE_STATS") == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        if (!enabled) return false
        val services = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return services.split(':').any { ComponentName.unflattenFromString(it) == accessibilityComponent }
    }

    fun isDeviceAdminActive(): Boolean =
        context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(deviceAdminComponent) == true

    private fun packageUri(): Uri = Uri.fromParts("package", pkg, null)

    fun appDetailsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri())

    private fun notificationSettingsIntents(): List<Intent> = buildList {
        if (Build.VERSION.SDK_INT >= 26) {
            add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
        }
        add(appDetailsIntent())
    }

    private fun settingsFor(kind: Kind): RequestAction.OpenSettings? = when (kind) {
        Kind.OVERLAY -> RequestAction.OpenSettings(
            listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            ), "Display over other apps",
        )
        Kind.ALL_FILES -> if (Build.VERSION.SDK_INT >= 30) RequestAction.OpenSettings(
            listOf(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri()),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            ), "All files access",
        ) else null
        Kind.USAGE_ACCESS -> RequestAction.OpenSettings(
            buildList {
                if (Build.VERSION.SDK_INT >= 29) add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, packageUri()))
                add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }, "Usage access",
        )
        Kind.ACCESSIBILITY -> RequestAction.OpenSettings(
            listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)), "Accessibility",
        )
        Kind.DEVICE_ADMIN -> RequestAction.OpenSettings(
            listOf(
                Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent)
                    .putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        context.getString(R.string.device_admin_explanation),
                    )
            ), "Device admin",
        )
        Kind.NOTIFICATIONS_LEGACY -> RequestAction.OpenSettings(notificationSettingsIntents(), "Notifications")
        else -> null
    }

    /** What to launch for [entry], given its current [check]. */
    fun requestAction(entry: RegistryEntry, check: PermissionCheck): RequestAction {
        when (check.status) {
            PermissionUiStatus.UNAVAILABLE -> return RequestAction.Blocked(check.reason ?: "Not available on this device.")
            PermissionUiStatus.RESTRICTED -> return RequestAction.Blocked(check.reason ?: "Blocked by a device policy.")
            PermissionUiStatus.PERMANENTLY_DENIED -> return RequestAction.OpenSettings(listOf(appDetailsIntent()), "App settings")
            else -> Unit
        }
        val kind = kindOf(entry)
        if (kind != Kind.RUNTIME) {
            return settingsFor(kind) ?: RequestAction.Blocked("Not available on this device.")
        }
        val perm = entry.androidPermission
        return when {
            perm == Manifest.permission.READ_PHONE_STATE && Build.VERSION.SDK_INT >= 26 ->
                RequestAction.Runtime(listOf(
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.READ_PHONE_NUMBERS,
                ))
            perm == BACKGROUND_LOCATION -> {
                val fineOrCoarse = granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
                    granted(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (!fineOrCoarse) RequestAction.Blocked("Allow Location while using the app first, then come back here.")
                else RequestAction.Runtime(listOf(BACKGROUND_LOCATION))
            }
            // Android 12+ ignores a request for fine location unless coarse is requested with it.
            perm == Manifest.permission.ACCESS_FINE_LOCATION && Build.VERSION.SDK_INT >= 31 ->
                RequestAction.Runtime(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            else -> RequestAction.Runtime(listOf(perm))
        }
    }

    /** How the user can withdraw the permission behind [entry]. */
    fun revokeAction(entry: RegistryEntry): RevokeAction = when (val kind = kindOf(entry)) {
        Kind.RUNTIME -> if (Build.VERSION.SDK_INT >= 33) {
            RevokeAction.RevokeRuntimeOnRestart(
                when (entry.androidPermission) {
                    Manifest.permission.ACCESS_FINE_LOCATION ->
                        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    Manifest.permission.READ_PHONE_STATE -> listOf(
                        Manifest.permission.READ_PHONE_STATE,
                        Manifest.permission.READ_PHONE_NUMBERS,
                    ).filter { Build.VERSION.SDK_INT >= 26 || it != Manifest.permission.READ_PHONE_NUMBERS }
                    else -> listOf(entry.androidPermission)
                }
            )
        } else {
            RevokeAction.OpenSettings(listOf(appDetailsIntent()), "App settings")
        }
        Kind.DEVICE_ADMIN -> RevokeAction.DeactivateDeviceAdmin
        Kind.ACCESSIBILITY -> if (ApkatAccessibilityService.isRunning) RevokeAction.DisableAccessibilityService
        else RevokeAction.OpenSettings(listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)), "Accessibility")
        else -> settingsFor(kind)?.let { RevokeAction.OpenSettings(it.intents, it.screenName) }
            ?: RevokeAction.OpenSettings(listOf(appDetailsIntent()), "App settings")
    }

    fun deactivateDeviceAdmin() {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
        if (dpm.isAdminActive(deviceAdminComponent)) dpm.removeActiveAdmin(deviceAdminComponent)
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
        const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
        const val BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"

        /** Runtime permissions that do not exist before a given API level. */
        val RUNTIME_INTRODUCED_IN: Map<String, Int> = mapOf(
            "android.permission.ANSWER_PHONE_CALLS" to 26,
            "android.permission.READ_PHONE_NUMBERS" to 26,
            "android.permission.ACCEPT_HANDOVER" to 28,
            BACKGROUND_LOCATION to 29,
            "android.permission.ACTIVITY_RECOGNITION" to 29,
            "android.permission.ACCESS_MEDIA_LOCATION" to 29,
            BLUETOOTH_CONNECT to 31,
            "android.permission.BLUETOOTH_SCAN" to 31,
            "android.permission.BLUETOOTH_ADVERTISE" to 31,
            "android.permission.UWB_RANGING" to 31,
            POST_NOTIFICATIONS to 33,
            "android.permission.READ_MEDIA_IMAGES" to 33,
            "android.permission.READ_MEDIA_VIDEO" to 33,
            "android.permission.READ_MEDIA_AUDIO" to 33,
            "android.permission.NEARBY_WIFI_DEVICES" to 33,
            "android.permission.BODY_SENSORS_BACKGROUND" to 33,
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" to 34,
        )
    }
}
