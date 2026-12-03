package com.example.notifyrelay.server

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class NotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val packageName = sbn.packageName ?: return
        if (packageName == applicationContext.packageName) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.trim().orEmpty()
        var text = extras.getCharSequence(Notification.EXTRA_TEXT)
            ?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?.toString()?.trim().orEmpty()
        if (bigText.length > text.length) {
            text = bigText
        }
        if (text.isBlank()) {
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            if (lines != null && lines.isNotEmpty()) {
                text = lines.joinToString("\n") {
                    it?.toString()?.trim().orEmpty()
                }.trim()
            }
        }

        // Chat apps such as WeChat keep several messages inside one MessagingStyle
        // notification. EXTRA_TEXT only contains the newest message, so read the
        // whole conversation instead and keep every message on its own line.
        val conversation = extractConversation(notification)
        if (conversation.isNotBlank()) {
            text = conversation
        }
        text = text.replaceFirst(CHAT_COUNT_PREFIX, "").trim()

        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            ?.toString()?.trim().orEmpty()

        if (title.isBlank() && text.isBlank() && subText.isBlank()) return

        val item = NotificationItem(
            key = sbn.key ?: "$packageName:${sbn.id}:${notification.`when`}",
            packageName = packageName,
            appName = appLabel(packageName),
            title = title.take(MAX_TEXT_LENGTH),
            text = text.take(MAX_TEXT_LENGTH),
            subText = subText.take(MAX_TEXT_LENGTH),
            postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            ongoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        )
        NotificationStore.get(this).upsert(
            item,
            appendChatLines = isChatNotification(notification)
        )
    }

    private fun isChatNotification(notification: Notification): Boolean {
        if (notification.category == Notification.CATEGORY_MESSAGE) return true
        val extras = notification.extras ?: return false
        if (extras.containsKey(Notification.EXTRA_MESSAGES) ||
            extras.containsKey(Notification.EXTRA_HISTORIC_MESSAGES) ||
            extras.containsKey(Notification.EXTRA_TEXT_LINES)
        ) {
            return true
        }
        val channel = notification.channelId.orEmpty().lowercase()
        return channel.contains("message") || channel.contains("chat")
    }

    @Suppress("DEPRECATION")
    private fun extractConversation(notification: Notification): String {
        val extras = notification.extras ?: return ""
        val messageBundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?: return ""
        if (messageBundles.isEmpty()) return ""

        val messages = Notification.MessagingStyle.Message
            .getMessagesFromBundleArray(messageBundles)
        val lines = messages.mapNotNull { message ->
            val body = message.text?.toString()?.trim().orEmpty()
            if (body.isBlank()) return@mapNotNull null
            val sender = senderName(message)
            if (sender.isBlank()) body else "$sender：$body"
        }
        return lines.takeLast(MAX_CONVERSATION_MESSAGES)
            .joinToString("\n")
            .trim()
    }

    private fun senderName(message: Notification.MessagingStyle.Message): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            message.senderPerson?.name?.toString()?.trim().orEmpty()
        } else {
            legacySenderName(message)
        }
    }

    @Suppress("DEPRECATION")
    private fun legacySenderName(message: Notification.MessagingStyle.Message): String {
        return message.sender?.toString()?.trim().orEmpty()
    }

    private fun appLabel(packageName: String): String {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    companion object {
        private const val MAX_TEXT_LENGTH = 4_000
        private const val MAX_CONVERSATION_MESSAGES = 20
        private val CHAT_COUNT_PREFIX = Regex("^\\[\\d+\\s*条\\]\\s*")
    }
}
