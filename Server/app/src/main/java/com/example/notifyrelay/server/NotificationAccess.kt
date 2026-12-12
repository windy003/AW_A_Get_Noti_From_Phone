package com.example.notifyrelay.server

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/** Shared check for the notification access permission granted in system settings. */
object NotificationAccess {

    fun isGranted(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':').any { flattened ->
            ComponentName.unflattenFromString(flattened)?.packageName == context.packageName
        }
    }
}
