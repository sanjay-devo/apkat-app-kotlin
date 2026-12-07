package com.apkat.app.services.system

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.apkat.app.ApkatApp

/**
 * Device admin receiver. Apkat requests no policies (see res/xml/device_admin.xml); activation
 * only lets the app report that the user activated it. Changes trigger a real re-check.
 */
class ApkatDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        ApkatApp.containerOrNull(context)?.session?.requestRecheck()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        ApkatApp.containerOrNull(context)?.session?.requestRecheck()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Apkat will report to your organisation that device admin was deactivated."
}
