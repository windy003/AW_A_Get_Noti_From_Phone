package com.example.notifyrelay.phone

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var rootScroll: ScrollView
    private lateinit var fetchButton: Button
    private lateinit var loadingProgress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var emptyState: TextView
    private lateinit var notificationsContainer: LinearLayout

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootScroll = findViewById(R.id.rootScroll)
        fetchButton = findViewById(R.id.fetchButton)
        loadingProgress = findViewById(R.id.loadingProgress)
        statusText = findViewById(R.id.statusText)
        emptyState = findViewById(R.id.emptyState)
        notificationsContainer = findViewById(R.id.notificationsContainer)

        fetchButton.setOnClickListener { fetchNotifications() }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun fetchNotifications() {
        setLoading(true)

        executor.execute {
            try {
                val notifications = RelayApi.fetchNotifications()
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    showNotifications(notifications)
                }
            } catch (error: Exception) {
                val message = error.message ?: "获取失败，请稍后重试。"
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    showError(message)
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        fetchButton.isEnabled = !loading
        fetchButton.text = if (loading) "正在获取…" else "获取主手机的通知消息"
        loadingProgress.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading) {
            statusText.text = "正在连接主手机 ${RelayConfig.SERVER_HOST}:${RelayConfig.SERVER_PORT}…"
            statusText.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun showNotifications(notifications: List<RemoteNotification>) {
        setLoading(false)
        notificationsContainer.removeAllViews()

        emptyState.visibility = if (notifications.isEmpty()) View.VISIBLE else View.GONE
        notifications.forEach { item ->
            notificationsContainer.addView(createNotificationRow(item))
        }

        val refreshTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        statusText.text = if (notifications.isEmpty()) {
            "连接成功，主手机暂无缓存通知 · $refreshTime"
        } else {
            "已获取 ${notifications.size} 条通知 · $refreshTime"
        }
        statusText.setTextColor(
            getColor(if (notifications.isEmpty()) R.color.text_secondary else R.color.primary)
        )

        rootScroll.post { rootScroll.fullScroll(View.FOCUS_UP) }
    }

    private fun showError(message: String) {
        setLoading(false)
        emptyState.visibility = View.GONE
        statusText.text = message
        statusText.setTextColor(getColor(R.color.danger))
    }

    private fun createNotificationRow(item: RemoteNotification): View {
        val row = LayoutInflater.from(this)
            .inflate(R.layout.row_notification, notificationsContainer, false)

        val appNameView = row.findViewById<TextView>(R.id.appName)
        val timeView = row.findViewById<TextView>(R.id.postTime)
        val titleView = row.findViewById<TextView>(R.id.title)
        val bodyView = row.findViewById<TextView>(R.id.body)
        val subTextView = row.findViewById<TextView>(R.id.subText)

        appNameView.text = item.appName.ifBlank { item.packageName.ifBlank { "未知应用" } }
        titleView.text = item.title.ifBlank { "通知" }

        if (item.text.isBlank()) {
            bodyView.visibility = View.GONE
        } else {
            bodyView.text = item.text
        }

        if (item.subText.isBlank()) {
            subTextView.visibility = View.GONE
        } else {
            subTextView.text = item.subText
        }

        if (item.postTime > 0L) {
            timeView.text = dateFormat.format(Date(item.postTime))
        } else {
            timeView.visibility = View.GONE
        }

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(10)
        }
        row.layoutParams = params
        return row
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
