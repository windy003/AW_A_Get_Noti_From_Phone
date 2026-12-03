package com.example.notifyrelay.phone

data class RemoteNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val subText: String,
    val postTime: Long,
    val ongoing: Boolean
)
