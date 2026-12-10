package com.apkat.app.services.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.apkat.app.data.firebase.Db
import com.google.firebase.database.ServerValue
import java.util.concurrent.ConcurrentHashMap

/**
 * User-consented Bluetooth sharing. Reads only paired-device metadata.
 * Does not scan nearby devices, collect MAC addresses, connect to devices, or read device content.
 */
object BluetoothSharing {
    const val PERMISSION_ID = "bluetooth"
    private const val CONSENT_VERSION = "bluetooth-2026-12"

    // Active classic ACL links observed while the consented foreground service is running.
    // Keys (MAC addresses) stay in process memory and are never persisted or uploaded.
    private val aclConnections = ConcurrentHashMap<String, BluetoothDevice>()
    private val profileConnections = ConcurrentHashMap<String, Pair<BluetoothDevice, MutableSet<String>>>()

    @SuppressLint("MissingPermission")
    fun recordAclConnection(device: BluetoothDevice) {
        aclConnections[device.address] = device
    }

    @SuppressLint("MissingPermission")
    fun recordAclDisconnection(device: BluetoothDevice) {
        aclConnections.remove(device.address)
    }

    @SuppressLint("MissingPermission")
    fun recordProfileConnections(profileName: String, devices: List<BluetoothDevice>) {
        val seen = devices.associateBy { it.address }
        profileConnections.entries.forEach { entry ->
            entry.value.second.remove(profileName)
            if (entry.value.second.isEmpty()) profileConnections.remove(entry.key, entry.value)
        }
        seen.forEach { (address, device) ->
            val current = profileConnections[address]
            if (current == null) {
                profileConnections[address] = device to ConcurrentHashMap.newKeySet<String>().apply { add(profileName) }
            } else {
                current.second.add(profileName)
            }
        }
    }

    fun clearAclConnections() {
        aclConnections.clear()
        profileConnections.clear()
    }

    fun hasConnectPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit) {
        if (Build.VERSION.SDK_INT < 31) {
            onComplete(false, "Bluetooth data sharing requires Android 12 or newer in this app version.")
            return
        }
        if (!hasConnectPermission(context)) {
            onComplete(false, "Allow Nearby devices / Bluetooth permission, then tap Send again.")
            return
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            onComplete(false, "This device does not support Bluetooth.")
            return
        }
        try {
            val payload = buildSnapshot(context, adapter, includeConsent = true)
            // Rules require the permission-consent leaf to be GIVEN before inventory writes.
            Db.user(uid).child("permissions").child(PERMISSION_ID).updateChildren(
                mapOf("consent" to "GIVEN", "updatedAt" to ServerValue.TIMESTAMP)
            ).addOnSuccessListener {
                Db.user(uid).child("bluetoothInfo").setValue(payload)
                    .addOnSuccessListener {
                        try {
                            BluetoothSyncService.start(context, uid)
                            onComplete(true, "Bluetooth sharing started. Paired and supported connected-device information refreshes every five seconds while the foreground notification is active.")
                        } catch (error: Exception) {
                            stop(context, uid)
                            onComplete(false, "Bluetooth data was saved, but the foreground service could not start: ${error.localizedMessage ?: "unknown error"}")
                        }
                    }
                    .addOnFailureListener {
                        stop(context, uid)
                        onComplete(false, "Bluetooth data could not be saved. Check your connection and retry.")
                    }
            }.addOnFailureListener {
                onComplete(false, "Bluetooth consent could not be saved. No Bluetooth information was sent.")
            }
        } catch (security: SecurityException) {
            onComplete(false, "Android denied Bluetooth access. Allow Nearby devices and retry.")
        } catch (error: Exception) {
            onComplete(false, "Could not read Bluetooth information: ${error.localizedMessage ?: "unknown error"}")
        }
    }

    /** Refreshes paired and connected-device snapshots on the five-second foreground-service cadence. */
    fun refresh(context: Context, uid: String, onComplete: (Boolean, String) -> Unit) {
        if (Build.VERSION.SDK_INT < 31 || !hasConnectPermission(context)) {
            onComplete(false, "Bluetooth Connect permission is unavailable or was revoked.")
            stop(context, uid)
            return
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            onComplete(false, "This device does not support Bluetooth.")
            return
        }
        try {
            val payload = buildSnapshot(context, adapter, includeConsent = false)
            Db.user(uid).child("bluetoothInfo").get()
                .addOnSuccessListener { current ->
                    val consentAt = current.child("consentAt").value
                    val snapshot = payload.toMutableMap()
                    if (consentAt != null) snapshot["consentAt"] = consentAt
                    Db.user(uid).child("bluetoothInfo").setValue(snapshot)
                        .addOnSuccessListener { onComplete(true, "Bluetooth snapshot synchronized.") }
                        .addOnFailureListener { error -> onComplete(false, error.localizedMessage ?: "Firebase write failed.") }
                }
                .addOnFailureListener { error -> onComplete(false, error.localizedMessage ?: "Could not read existing consent metadata.") }
        } catch (security: SecurityException) {
            onComplete(false, "Android denied Bluetooth access. Sharing has been stopped.")
            stop(context, uid)
        } catch (error: Exception) {
            onComplete(false, "Could not refresh Bluetooth information: ${error.localizedMessage ?: "unknown error"}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun buildSnapshot(
        context: Context,
        adapter: BluetoothAdapter,
        includeConsent: Boolean,
    ): Map<String, Any> {
        // Keep the runtime permission guard in this function as well as at its call sites.
        // The lint suppression is narrowly scoped to the guarded Bluetooth API access below.
        if (!hasConnectPermission(context)) {
            throw SecurityException("BLUETOOTH_CONNECT permission is not granted")
        }
        val paired = if (adapter.isEnabled) adapter.bondedDevices.orEmpty() else emptySet()
        // Query Android's connected-device list for every public profile available on this OS.
        // No discovery/scan is started. Addresses are used only in-memory to deduplicate devices;
        // they are never written to Firebase.
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        // Use only SDK-public profile identifiers. HID_HOST, PAN, MAP and PBAP_CLIENT
        // are hidden from the public Android SDK and fail Kotlin compilation.
        val profileNames = linkedMapOf<Int, String>(
            BluetoothProfile.A2DP to "A2DP",
            BluetoothProfile.HEADSET to "HEADSET",
            BluetoothProfile.GATT to "GATT",
        )
        if (Build.VERSION.SDK_INT >= 29) {
            profileNames[BluetoothProfile.HEARING_AID] = "HEARING_AID"
        }
        if (Build.VERSION.SDK_INT >= 33) {
            profileNames[BluetoothProfile.LE_AUDIO] = "LE_AUDIO"
        }
        val connectedByAddress = linkedMapOf<String, Pair<BluetoothDevice, MutableSet<String>>>()
        if (adapter.isEnabled) {
            profileNames.forEach { (profileId, profileName) ->
                try {
                    manager.getConnectedDevices(profileId).forEach { device ->
                        val key = device.address
                        connectedByAddress.getOrPut(key) { device to linkedSetOf() }.second.add(profileName)
                    }
                } catch (unsupported: IllegalArgumentException) {
                    // This Android build does not expose the queried profile.
                }
            }
        }
        // ACL state supplements profile APIs: some classic links (for example, RFCOMM
        // connections) do not appear in the A2DP/HEADSET profile lists.
        profileConnections.forEach { (address, entry) ->
            connectedByAddress.getOrPut(address) { entry.first to linkedSetOf() }.second.addAll(entry.second)
        }
        aclConnections.forEach { (address, device) ->
            connectedByAddress.getOrPut(address) { device to linkedSetOf() }.second.add("ACL")
        }

        val records = linkedMapOf<String, Any>()
        val connectedRecords = linkedMapOf<String, Any>()
        paired.take(100).forEachIndexed { index, device ->
            val kind = when (device.bluetoothClass?.majorDeviceClass) {
                BluetoothClass.Device.Major.AUDIO_VIDEO -> "AUDIO_VIDEO"
                BluetoothClass.Device.Major.COMPUTER -> "COMPUTER"
                BluetoothClass.Device.Major.PHONE -> "PHONE"
                BluetoothClass.Device.Major.PERIPHERAL -> "PERIPHERAL"
                BluetoothClass.Device.Major.IMAGING -> "IMAGING"
                BluetoothClass.Device.Major.WEARABLE -> "WEARABLE"
                else -> "OTHER"
            }
            records["device_$index"] = mapOf(
                "name" to (device.name?.take(128) ?: "Unnamed device"),
                "type" to kind,
                "bondState" to when (device.bondState) {
                    android.bluetooth.BluetoothDevice.BOND_BONDED -> "BONDED"
                    android.bluetooth.BluetoothDevice.BOND_BONDING -> "BONDING"
                    else -> "NONE"
                },
            )
        }
        connectedByAddress.values.take(100).forEachIndexed { index, (device, profiles) ->
            val kind = when (device.bluetoothClass?.majorDeviceClass) {
                BluetoothClass.Device.Major.AUDIO_VIDEO -> "AUDIO_VIDEO"
                BluetoothClass.Device.Major.COMPUTER -> "COMPUTER"
                BluetoothClass.Device.Major.PHONE -> "PHONE"
                BluetoothClass.Device.Major.PERIPHERAL -> "PERIPHERAL"
                BluetoothClass.Device.Major.IMAGING -> "IMAGING"
                BluetoothClass.Device.Major.WEARABLE -> "WEARABLE"
                else -> "OTHER"
            }
            connectedRecords["connected_$index"] = mapOf(
                "name" to (device.name?.take(128) ?: "Unnamed device"),
                "type" to kind,
                "connectionState" to "CONNECTED",
                "profiles" to profiles.sorted().joinToString(","),
            )
        }
        val payload = mutableMapOf<String, Any>(
            "enabled" to true,
            "consentStatus" to "GIVEN",
            "consentVersion" to CONSENT_VERSION,
            "purpose" to "user_requested_device_inventory",
            "bluetoothGranted" to hasConnectPermission(context),
            "adapterEnabled" to adapter.isEnabled,
            "pairedDeviceCount" to records.size,
            "pairedDevices" to records,
            "connectedDeviceCount" to connectedRecords.size,
            "connectedDevices" to connectedRecords,
            "updatedAt" to ServerValue.TIMESTAMP,
        )
        if (includeConsent) payload["consentAt"] = ServerValue.TIMESTAMP
        return payload
    }

    fun stop(context: Context, uid: String) {
        BluetoothSyncService.stop(context)
        Db.user(uid).child("permissions").child(PERMISSION_ID).updateChildren(
            mapOf("consent" to "WITHDRAWN", "updatedAt" to ServerValue.TIMESTAMP)
        )
        Db.user(uid).child("bluetoothInfo").updateChildren(
            mapOf(
                "enabled" to false,
                "consentStatus" to "WITHDRAWN",
                "pairedDevices" to null,
                "pairedDeviceCount" to null,
                "connectedDevices" to null,
                "connectedDeviceCount" to null,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
        )
    }
}
