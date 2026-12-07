package com.apkat.app.utils

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.apkat.app.BuildConfig
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DeviceSnapshot
import com.apkat.app.domain.models.NetworkType

/** Reads device health locally. Reading is not uploading: upload happens only with consent. */
class DeviceInfoProvider(private val context: Context) {

    fun snapshot(deviceId: String): DeviceSnapshot {
        val stat = StatFs(Environment.getDataDirectory().path)
        val (type, connected) = network()
        return DeviceSnapshot(
            deviceId = deviceId,
            manufacturer = Build.MANUFACTURER.orEmpty().take(Contract.MANUFACTURER_MAX),
            model = Build.MODEL.orEmpty().take(Contract.MODEL_MAX),
            androidVersion = Build.VERSION.RELEASE.orEmpty().take(Contract.ANDROID_VERSION_MAX),
            sdkInt = Build.VERSION.SDK_INT,
            appVersion = BuildConfig.VERSION_NAME.take(Contract.APP_VERSION_MAX),
            appVersionCode = BuildConfig.VERSION_CODE,
            batteryLevel = batteryLevel(),
            charging = isCharging(),
            totalBytes = stat.totalBytes.coerceAtLeast(0),
            freeBytes = stat.availableBytes.coerceAtLeast(0),
            networkType = type,
            networkConnected = connected,
        )
    }

    private fun batteryIntent(): Intent? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    /** 0–100, or null if the device does not report it. */
    fun batteryLevel(): Int? {
        val bm = context.getSystemService(BatteryManager::class.java)
        val fromManager = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: Int.MIN_VALUE
        if (fromManager in 0..100) return fromManager
        val intent = batteryIntent() ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        return (level * 100 / scale).coerceIn(0, 100)
    }

    fun isCharging(): Boolean? {
        val intent = batteryIntent() ?: return null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (status == -1) return null
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    fun network(): Pair<NetworkType, Boolean> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return NetworkType.NONE to false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return NetworkType.NONE to false
        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkType.VPN
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
            else -> NetworkType.OTHER
        }
        return type to caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Values that, when changed, require a device/ re-registration write. */
    fun fingerprint(deviceId: String): String = listOf(
        deviceId, Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
        BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
    ).joinToString("|")
}
