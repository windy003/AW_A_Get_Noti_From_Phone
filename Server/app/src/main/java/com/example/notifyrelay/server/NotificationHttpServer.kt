package com.example.notifyrelay.server

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Minimal blocking HTTP server. Keeping it dependency-free means the three
 * apps can be built with only the Android SDK and no third-party libraries.
 */
class NotificationHttpServer(private val store: NotificationStore) {

    @Volatile
    private var running = false

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var clientPool: ExecutorService? = null

    private var acceptThread: Thread? = null

    @Synchronized
    @Throws(IOException::class)
    fun start() {
        if (running) return

        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress("0.0.0.0", RelayConfig.SERVER_PORT))
        serverSocket = socket
        clientPool = Executors.newFixedThreadPool(MAX_CLIENTS)
        running = true
        acceptThread = Thread({ acceptLoop(socket) }, "notify-relay-accept").apply {
            isDaemon = true
            start()
        }
        Log.i(TAG, "HTTP server listening on port ${RelayConfig.SERVER_PORT}")
    }

    @Synchronized
    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        clientPool?.shutdownNow()
        clientPool = null
        Log.i(TAG, "HTTP server stopped")
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            try {
                val client = socket.accept()
                client.soTimeout = READ_TIMEOUT_MS
                val pool = clientPool
                if (pool == null || pool.isShutdown) {
                    client.close()
                    break
                }
                try {
                    pool.execute { handleConnection(client) }
                } catch (_: Exception) {
                    client.close()
                }
            } catch (_: SocketException) {
                break
            } catch (error: IOException) {
                if (running) {
                    Log.w(TAG, "Accept failed", error)
                }
            }
        }
    }

    private fun handleConnection(client: Socket) {
        try {
            client.use { socket ->
                val reader = BufferedReader(
                    InputStreamReader(socket.getInputStream(), Charsets.US_ASCII),
                    INPUT_BUFFER_SIZE
                )
                val requestLine = reader.readLine() ?: return
                if (requestLine.length > MAX_REQUEST_LINE) {
                    send(socket, 400, "Bad Request", "application/json; charset=utf-8",
                        errorBody("bad_request"))
                    return
                }
                val parts = requestLine.split(Regex("\\s+"))
                if (parts.size < 2) {
                    send(socket, 400, "Bad Request", "application/json; charset=utf-8",
                        errorBody("bad_request"))
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?').ifEmpty { "/" }
                val normalizedPath = if (path.length > 1) path.trimEnd('/') else path

                val headers = HashMap<String, String>()
                var headerCount = 0
                while (headerCount < MAX_HEADERS) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    headerCount++
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }

                if (method == "OPTIONS") {
                    send(socket, 204, "No Content", "text/plain; charset=utf-8", ByteArray(0))
                    return
                }
                if (method != "GET") {
                    send(socket, 405, "Method Not Allowed", "application/json; charset=utf-8",
                        errorBody("method_not_allowed"))
                    return
                }

                when (normalizedPath) {
                    "/" -> {
                        val help = """
                            Notify Relay is running.
                            GET /health        - service status
                            GET /notifications - cached notifications (requires ${RelayConfig.TOKEN_HEADER})
                            """.trimIndent()
                        send(socket, 200, "OK", "text/plain; charset=utf-8", help.toByteArray(Charsets.UTF_8))
                    }

                    "/health" -> {
                        val body = JSONObject().apply {
                            put("ok", true)
                            put("service", "notify-relay")
                            put("port", RelayConfig.SERVER_PORT)
                            put("serverTime", System.currentTimeMillis())
                        }.toString().toByteArray(Charsets.UTF_8)
                        send(socket, 200, "OK", JSON_CONTENT_TYPE, body)
                    }

                    RelayConfig.NOTIFICATIONS_PATH -> {
                        val token = headers[RelayConfig.TOKEN_HEADER.lowercase()]
                        if (token != RelayConfig.AUTH_TOKEN) {
                            send(socket, 401, "Unauthorized", JSON_CONTENT_TYPE,
                                errorBody("unauthorized"))
                            return
                        }
                        try {
                            send(socket, 200, "OK", JSON_CONTENT_TYPE, notificationsBody())
                        } catch (error: Exception) {
                            Log.e(TAG, "Could not serialize notifications", error)
                            send(socket, 500, "Internal Server Error", JSON_CONTENT_TYPE,
                                errorBody("internal_error"))
                        }
                    }

                    else -> send(socket, 404, "Not Found", JSON_CONTENT_TYPE, errorBody("not_found"))
                }
            }
        } catch (_: Exception) {
            // A client can disappear at any point; one bad connection must not
            // affect the accept loop or other clients.
        }
    }

    private fun notificationsBody(): ByteArray {
        val json = JSONObject().apply {
            put("ok", true)
            put("serverHost", RelayConfig.SERVER_HOST)
            put("serverPort", RelayConfig.SERVER_PORT)
            put("serverTime", System.currentTimeMillis())
            val notifications = store.snapshot()
            put("count", notifications.size)
            put("notifications", JSONArray().apply {
                notifications.forEach { put(it.toJson()) }
            })
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    private fun errorBody(code: String): ByteArray {
        val json = JSONObject().apply {
            put("ok", false)
            put("error", code)
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    private fun send(
        socket: Socket,
        statusCode: Int,
        reason: String,
        contentType: String,
        body: ByteArray
    ) {
        val header = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: ")
                .append(RelayConfig.TOKEN_HEADER)
                .append(", Content-Type\r\n")
            append("Access-Control-Allow-Methods: GET, OPTIONS\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("\r\n")
        }
        val output = socket.getOutputStream()
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    companion object {
        private const val TAG = "NotifyRelayHttp"
        private const val MAX_CLIENTS = 4
        private const val READ_TIMEOUT_MS = 5_000
        private const val INPUT_BUFFER_SIZE = 4_096
        private const val MAX_REQUEST_LINE = 8_192
        private const val MAX_HEADERS = 100
        private const val JSON_CONTENT_TYPE = "application/json; charset=utf-8"
    }
}
