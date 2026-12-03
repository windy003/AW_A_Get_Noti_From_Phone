package com.example.notifyrelay.server

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * A small, process-wide cache of recent notifications. It is persisted so the
 * list survives a listener restart and can still be read by clients.
 */
class NotificationStore private constructor(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val items = LinkedHashMap<String, NotificationItem>()

    init {
        load()
        pruneExpiredLocked()
    }

    @Synchronized
    fun upsert(incoming: NotificationItem, appendChatLines: Boolean = false) {
        val previous = items.remove(incoming.key)
        val base = if (previous == null) {
            incoming
        } else {
            incoming.copy(
                appName = incoming.appName.ifBlank { previous.appName },
                title = incoming.title.ifBlank { previous.title },
                text = incoming.text.ifBlank { previous.text },
                subText = incoming.subText.ifBlank { previous.subText }
            )
        }
        val merged = if (appendChatLines && previous != null) {
            base.copy(text = mergeChatText(previous.text, base.text))
        } else {
            base
        }

        items[merged.key] = merged
        pruneExpiredLocked()
        while (items.size > MAX_ITEMS) {
            val iterator = items.keys.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
        persist()
    }

    /** Newest notification first. */
    @Synchronized
    fun snapshot(): List<NotificationItem> {
        pruneExpiredLocked()
        return items.values.toList().asReversed()
    }

    @Synchronized
    fun size(): Int {
        pruneExpiredLocked()
        return items.size
    }

    /**
     * Drops records older than [RETENTION_MS]. Called on load and whenever the
     * store is read or written, so expired records disappear even if no new
     * notification arrives. Only writes back when something was removed.
     */
    private fun pruneExpiredLocked(): Boolean {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        var removed = false
        val iterator = items.entries.iterator()
        while (iterator.hasNext()) {
            val postTime = iterator.next().value.postTime
            if (postTime > 0L && postTime < cutoff) {
                iterator.remove()
                removed = true
            }
        }
        if (removed) {
            persist()
        }
        return removed
    }

    private fun load() {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = NotificationItem.fromJson(array.getJSONObject(index))
                if (item.key.isNotBlank()) {
                    items[item.key] = item
                }
            }
            while (items.size > MAX_ITEMS) {
                val iterator = items.keys.iterator()
                if (!iterator.hasNext()) break
                iterator.next()
                iterator.remove()
            }
        } catch (_: Exception) {
            items.clear()
        }
    }

    private fun persist() {
        try {
            val array = JSONArray()
            items.values.forEach { array.put(it.toJson()) }
            prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
        } catch (_: Exception) {
            // A malformed notification should never break notification capture.
        }
    }

    /**
     * WeChat and some other chat apps update one notification in place. Each
     * update only exposes the newest visible text, so keep the messages seen
     * across updates and render them as separate lines.
     */
    private fun mergeChatText(previousText: String, newText: String): String {
        val previousLines = conversationLines(previousText)
        val newLines = conversationLines(newText)
        if (newLines.isEmpty()) return previousLines.joinToString("\n")
        if (previousLines.isEmpty()) {
            return newLines.takeLast(MAX_CHAT_LINES).joinToString("\n")
        }

        val merged = ArrayList<String>(previousLines)
        for (line in newLines) {
            if (merged.none { it == line }) {
                merged.add(line)
            }
        }
        return merged.takeLast(MAX_CHAT_LINES).joinToString("\n")
    }

    private fun conversationLines(text: String): List<String> {
        return text.split('\n')
            .map { it.trim().replaceFirst(CHAT_COUNT_PREFIX, "").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    companion object {
        private const val PREFS_NAME = "notification_relay_store"
        private const val KEY_ITEMS = "items"
        private const val MAX_ITEMS = 100
        private const val MAX_CHAT_LINES = 20
        private const val RETENTION_MS = 24 * 60 * 60 * 1000L
        private val CHAT_COUNT_PREFIX = Regex("^\\[\\d+\\s*条\\]\\s*")

        @Volatile
        private var instance: NotificationStore? = null

        fun get(context: Context): NotificationStore {
            return instance ?: synchronized(this) {
                instance ?: NotificationStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
