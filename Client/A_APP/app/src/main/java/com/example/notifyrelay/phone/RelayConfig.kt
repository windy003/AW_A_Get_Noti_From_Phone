package com.example.notifyrelay.phone

/**
 * Must stay in sync with the server and the watch app.
 */
object RelayConfig {
    const val SERVER_HOST = "192.168.2.135"
    const val SERVER_PORT = 8765
    const val AUTH_TOKEN = "nr-2026-7f3c9a1d"
    const val NOTIFICATIONS_PATH = "/notifications"
    const val TOKEN_HEADER = "X-Relay-Token"
}
