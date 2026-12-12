package com.example.notifyrelay.server

import android.content.Context

/** Small user settings that need to survive reboots. */
object RelayPreferences {

    private const val PREFS_NAME = "notification_relay_settings"
    private const val KEY_AUTO_START = "auto_start_on_boot"

    fun isAutoStartEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_AUTO_START, true)
    }

    fun setAutoStartEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_START, enabled).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
