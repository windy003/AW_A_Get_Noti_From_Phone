package com.example.notifyrelay.phone

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

class RelayApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

object RelayApi {

    @Throws(RelayApiException::class)
    fun fetchNotifications(): List<RemoteNotification> {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(
                "http://${RelayConfig.SERVER_HOST}:${RelayConfig.SERVER_PORT}" +
                    RelayConfig.NOTIFICATIONS_PATH
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty(RelayConfig.TOKEN_HEADER, RelayConfig.AUTH_TOKEN)
                setRequestProperty("Accept", "application/json")
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()

            if (statusCode == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw RelayApiException("认证失败，请确认客户端与主手机的通知中继版本一致。")
            }
            if (statusCode != HttpURLConnection.HTTP_OK) {
                throw RelayApiException("主手机返回错误（HTTP $statusCode）。")
            }

            val root = JSONObject(body)
            if (!root.optBoolean("ok", false)) {
                throw RelayApiException("主手机拒绝了请求，请稍后重试。")
            }

            val array = root.optJSONArray("notifications") ?: JSONArray()
            val result = ArrayList<RemoteNotification>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                result.add(
                    RemoteNotification(
                        key = item.optString("key"),
                        packageName = item.optString("packageName"),
                        appName = item.optString("appName"),
                        title = item.optString("title"),
                        text = item.optString("text"),
                        subText = item.optString("subText"),
                        postTime = item.optLong("postTime", 0L),
                        ongoing = item.optBoolean("ongoing", false)
                    )
                )
            }
            return result
        } catch (error: RelayApiException) {
            throw error
        } catch (_: SocketTimeoutException) {
            throw RelayApiException("连接超时。请确认主手机已启动服务，且两台设备连接同一 Wi-Fi。")
        } catch (_: ConnectException) {
            throw RelayApiException("无法连接主手机。请确认主手机 IP 为 ${RelayConfig.SERVER_HOST} 且服务已启动。")
        } catch (_: UnknownHostException) {
            throw RelayApiException("找不到主手机地址，请检查网络配置。")
        } catch (error: IOException) {
            throw RelayApiException("网络错误：${error.message ?: "连接失败"}")
        } catch (_: JSONException) {
            throw RelayApiException("主手机返回的数据格式不正确，请确认应用版本一致。")
        } finally {
            connection?.disconnect()
        }
    }

    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 8_000
}
