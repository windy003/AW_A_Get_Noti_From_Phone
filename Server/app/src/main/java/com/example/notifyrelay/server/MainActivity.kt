package com.example.notifyrelay.server

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

class MainActivity : Activity() {

    private lateinit var statusBadge: TextView
    private lateinit var statusDetail: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var addressValue: TextView
    private lateinit var localIpValue: TextView
    private lateinit var countValue: TextView
    private lateinit var toggleButton: Button
    private lateinit var clearButton: Button
    private lateinit var openPermissionButton: Button

    private val handler = Handler(Looper.getMainLooper())

    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusBadge = findViewById(R.id.statusBadge)
        statusDetail = findViewById(R.id.statusDetail)
        permissionStatus = findViewById(R.id.permissionStatus)
        addressValue = findViewById(R.id.addressValue)
        localIpValue = findViewById(R.id.localIpValue)
        countValue = findViewById(R.id.countValue)
        toggleButton = findViewById(R.id.toggleButton)
        clearButton = findViewById(R.id.clearButton)
        openPermissionButton = findViewById(R.id.openPermissionButton)

        addressValue.text = "${RelayConfig.SERVER_HOST}:${RelayConfig.SERVER_PORT}"

        toggleButton.setOnClickListener {
            if (HttpServerService.isRunning || HttpServerService.isStarting) {
                stopRelay()
            } else {
                startRelay()
            }
        }
        clearButton.setOnClickListener { confirmClear() }
        openPermissionButton.setOnClickListener { openNotificationAccess() }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun refreshStatus() {
        val hasAccess = hasNotificationAccess()
        permissionStatus.text = if (hasAccess) "已开启" else "未开启"
        permissionStatus.setTextColor(
            getColor(if (hasAccess) R.color.success else R.color.danger)
        )

        val running = HttpServerService.isRunning
        val starting = HttpServerService.isStarting
        val error = HttpServerService.lastError

        when {
            running -> {
                statusBadge.text = "●  运行中"
                statusBadge.setTextColor(getColor(R.color.success))
            }
            starting -> {
                statusBadge.text = "●  正在启动"
                statusBadge.setTextColor(getColor(R.color.warning))
            }
            error.isNotBlank() -> {
                statusBadge.text = "●  启动失败"
                statusBadge.setTextColor(getColor(R.color.danger))
            }
            else -> {
                statusBadge.text = "●  未运行"
                statusBadge.setTextColor(getColor(R.color.text_secondary))
            }
        }

        statusDetail.text = when {
            running -> "正在 0.0.0.0:${RelayConfig.SERVER_PORT} 监听\n" +
                "客户端地址：http://${RelayConfig.SERVER_HOST}:${RelayConfig.SERVER_PORT}${RelayConfig.NOTIFICATIONS_PATH}"
            starting -> "正在启动局域网服务…"
            error.isNotBlank() -> "启动失败：$error\n请确认端口 ${RelayConfig.SERVER_PORT} 未被占用，然后重试。"
            else -> "点击下方“启动服务”开始共享通知。"
        }

        val localIp = findLocalIpv4()
        when {
            localIp == null -> {
                localIpValue.text = "未检测到局域网 IPv4 地址"
                localIpValue.setTextColor(getColor(R.color.text_secondary))
            }
            localIp == RelayConfig.SERVER_HOST -> {
                localIpValue.text = "本机 IP：$localIp（与客户端配置一致）"
                localIpValue.setTextColor(getColor(R.color.success))
            }
            else -> {
                localIpValue.text = "本机 IP：$localIp；请将路由器固定 IP 设置为 ${RelayConfig.SERVER_HOST}"
                localIpValue.setTextColor(getColor(R.color.warning))
            }
        }

        countValue.text = "${NotificationStore.get(this).size()} 条"

        val active = running || starting
        toggleButton.text = if (active) "停止服务" else "启动服务"
        toggleButton.setBackgroundResource(
            if (active) R.drawable.bg_button_danger else R.drawable.bg_button_primary
        )
        clearButton.isEnabled = true
        openPermissionButton.text =
            if (hasAccess) "管理通知访问权限" else "开启通知访问权限"
    }

    private fun startRelay() {
        if (!hasNotificationAccess()) {
            showPermissionDialog()
            return
        }

        requestNotificationPermissionIfNeeded()

        try {
            startForegroundService(Intent(this, HttpServerService::class.java))
            toggleButton.text = "停止服务"
            toggleButton.setBackgroundResource(R.drawable.bg_button_danger)
            Toast.makeText(this, "正在启动局域网服务…", Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(
                this,
                "无法启动服务：${error.message ?: error.javaClass.simpleName}",
                Toast.LENGTH_LONG
            ).show()
        }
        handler.postDelayed({ refreshStatus() }, 400)
    }

    private fun stopRelay() {
        stopService(Intent(this, HttpServerService::class.java))
        toggleButton.text = "启动服务"
        toggleButton.setBackgroundResource(R.drawable.bg_button_primary)
        Toast.makeText(this, "服务已停止", Toast.LENGTH_SHORT).show()
        handler.postDelayed({ refreshStatus() }, 300)
    }

    private fun showPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("需要通知访问权限")
            .setMessage(
                "Android 要求你手动允许“通知中继”读取通知。\n\n" +
                    "请在随后打开的页面中找到“通知中继”并开启权限，然后返回点击“启动服务”。"
            )
            .setPositiveButton("去开启") { _, _ -> openNotificationAccess() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openNotificationAccess() {
        val listenerSettings = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        try {
            startActivity(listenerSettings)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "无法打开系统设置，请手动前往通知访问权限", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun hasNotificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':').any { flattened ->
            ComponentName.unflattenFromString(flattened)?.packageName == packageName
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS
            )
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("清空通知记录？")
            .setMessage("只会删除主手机中缓存的记录，不会影响系统通知。")
            .setPositiveButton("清空") { _, _ ->
                NotificationStore.get(this).clear()
                refreshStatus()
                Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun findLocalIpv4(): String? {
        return try {
            val networkInterfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val candidates = mutableListOf<Pair<String, String>>()
            for (networkInterface in Collections.list(networkInterfaces)) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                for (address in Collections.list(networkInterface.inetAddresses)) {
                    if (address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        address.isSiteLocalAddress
                    ) {
                        val hostAddress = address.hostAddress ?: continue
                        candidates.add(networkInterface.name to hostAddress)
                    }
                }
            }
            candidates.firstOrNull { it.first.startsWith("wlan") }?.second
                ?: candidates.firstOrNull()?.second
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 1_000L
        private const val REQUEST_NOTIFICATIONS = 2001
    }
}
