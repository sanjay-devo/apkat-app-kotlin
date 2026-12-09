package com.apkat.app.services.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.apkat.app.data.firebase.Db
import com.google.firebase.database.ServerValue

/**
 * User-triggered Bluetooth sharing. Reads only the device's paired-device metadata.
 * Does not scan nearby devices, collect MAC addresses, connect to devices, or run in background.
 */
object BluetoothSharing {
    const val PERMISSION_ID = "bluetooth"
    private const val CONSENT_VERSION = "bluetooth-2026-12"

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
            val paired = if (adapter.isEnabled) adapter.bondedDevices.orEmpty() else emptySet()
            val records = linkedMapOf<String, Any>()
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
            val payload = mapOf(
                "enabled" to true,
                "consentStatus" to "GIVEN",
                "consentAt" to ServerValue.TIMESTAMP,
                "consentVersion" to CONSENT_VERSION,
                "purpose" to "user_requested_device_inventory",
                "bluetoothGranted" to hasConnectPermission(context),
                "adapterEnabled" to adapter.isEnabled,
                "pairedDeviceCount" to records.size,
                "pairedDevices" to records,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
            // Replace the complete snapshot so devices removed from the paired list
            // cannot remain as stale records from a previous upload.
            Db.user(uid).child("bluetoothInfo").setValue(payload)
                .addOnSuccessListener {
                    Db.user(uid).child("permissions").child(PERMISSION_ID).updateChildren(
                        mapOf("consent" to "GIVEN", "updatedAt" to ServerValue.TIMESTAMP)
                    ).addOnSuccessListener {
                        onComplete(true, "Bluetooth device information sent to Firebase.")
                    }.addOnFailureListener {
                        onComplete(false, "Bluetooth data was saved, but permission status could not be updated.")
                    }
                }
                .addOnFailureListener { onComplete(false, "Bluetooth data could not be saved. Check your connection and retry.") }
        } catch (security: SecurityException) {
            onComplete(false, "Android denied Bluetooth access. Allow Nearby devices and retry.")
        } catch (error: Exception) {
            onComplete(false, "Could not read Bluetooth information: ${error.localizedMessage ?: "unknown error"}")
        }
    }

    fun stop(context: Context, uid: String) {
        Db.user(uid).child("permissions").child(PERMISSION_ID).updateChildren(
            mapOf("consent" to "WITHDRAWN", "updatedAt" to ServerValue.TIMESTAMP)
        )
        Db.user(uid).child("bluetoothInfo").updateChildren(
            mapOf(
                "enabled" to false,
                "consentStatus" to "WITHDRAWN",
                "pairedDevices" to null,
                "pairedDeviceCount" to null,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
        )
    }
}
