package com.example.notifyrelay.server

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Restarts the relay after a reboot (or an app update) when the user enabled
 * "开机自动启动" in the app. Android won't deliver this broadcast until the app
 * has been launched at least once after installation.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in TRIGGER_ACTIONS) return
        if (!RelayPreferences.isAutoStartEnabled(context)) return
        // Without notification access the relay has nothing to share, so don't
        // leave a foreground service running until the user enables it.
        if (!NotificationAccess.isGranted(context)) return

        try {
            context.startForegroundService(Intent(context, HttpServerService::class.java))
        } catch (error: Exception) {
            Log.e(TAG, "Could not auto-start the relay service", error)
        }
    }

    companion object {
        private const val TAG = "BootReceiver"

        /** Some vendor ROMs send a quick-boot action instead of BOOT_COMPLETED. */
        private val TRIGGER_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
