package com.example.notifyrelay.server

/**
 * Values shared by the server, the phone client and the watch client.
 * The two client apps contain an identical copy of this object.
 */
object RelayConfig {
    const val SERVER_HOST = "192.168.2.135"
    const val SERVER_PORT = 8765
    const val AUTH_TOKEN = "nr-2026-7f3c9a1d"
    const val NOTIFICATIONS_PATH = "/notifications"
    const val TOKEN_HEADER = "X-Relay-Token"
}
