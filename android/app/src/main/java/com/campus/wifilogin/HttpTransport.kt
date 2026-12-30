package com.campus.wifilogin

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

class HttpTransport(private val open: (URL) -> URLConnection) : Transport {
    override fun get(url: String) = exchange(url, null)

    override fun post(url: String, fields: Map<String, String>) = exchange(
        url,
        fields.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" },
    )

    private fun exchange(url: String, form: String?): Response {
        val connection = open(URL(url)) as HttpURLConnection
        try {
            (connection as? HttpsURLConnection)?.hostnameVerifier = PortalTrust.verifier
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Connection", "close")
            if (form != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(form.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader()?.use { reader ->
                val buffer = CharArray(MAX_BODY)
                var length = 0
                while (length < MAX_BODY) {
                    val read = reader.read(buffer, length, MAX_BODY - length)
                    if (read < 0) break
                    length += read
                }
                String(buffer, 0, length)
            }.orEmpty()
            return Response(code, connection.getHeaderField("Location"), body)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val TIMEOUT_MS = 8_000
        const val MAX_BODY = 64 * 1024
    }
}
