package com.example.notifyrelay.server

import org.json.JSONObject

data class NotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val subText: String,
    val postTime: Long,
    val ongoing: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("packageName", packageName)
        put("appName", appName)
        put("title", title)
        put("text", text)
        put("subText", subText)
        put("postTime", postTime)
        put("ongoing", ongoing)
    }

    companion object {
        fun fromJson(json: JSONObject): NotificationItem = NotificationItem(
            key = json.optString("key"),
            packageName = json.optString("packageName"),
            appName = json.optString("appName"),
            title = json.optString("title"),
            text = json.optString("text"),
            subText = json.optString("subText"),
            postTime = json.optLong("postTime", 0L),
            ongoing = json.optBoolean("ongoing", false)
        )
    }
}
