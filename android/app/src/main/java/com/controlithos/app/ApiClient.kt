package com.controlithos.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

private const val USER_AGENT = "Controlithos/0.2"

class ApiException(message: String) : Exception(message)

class ApiClient(private val baseUrl: String, private val token: String) {

    fun normalizedBaseUrl(): String = baseUrl.trim().trimEnd('/')

    private fun open(path: String, readTimeoutMs: Int, connectTimeoutMs: Int = 6000): HttpURLConnection {
        val url = URL(normalizedBaseUrl() + path)
        if (url.protocol != "https") {
            throw ApiException("La URL debe usar https:// (Tailscale)")
        }
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        return conn
    }

    fun getObject(path: String, readTimeoutMs: Int = 8000, connectTimeoutMs: Int = 6000): JSONObject {
        val conn = open(path, readTimeoutMs, connectTimeoutMs)
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                if (code == 401) throw ApiException("Token incorrecto (401)")
                throw ApiException("Error HTTP $code")
            }
            return try {
                JSONObject(body)
            } catch (e: Exception) {
                throw ApiException("Respuesta no JSON")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun postJson(path: String, body: JSONObject, readTimeoutMs: Int = 8000): JSONObject {
        val conn = open(path, readTimeoutMs)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                if (code == 401) throw ApiException("Token incorrecto (401)")
                throw ApiException("Error HTTP $code")
            }
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                JSONObject()
            }
        } finally {
            conn.disconnect()
        }
    }

    fun streamAlerts(
        isActive: () -> Boolean,
        onEvent: (JSONObject) -> Unit,
        onConnected: () -> Unit,
        onError: (String) -> Unit,
    ) {
        var first = true
        while (isActive()) {
            var conn: HttpURLConnection? = null
            try {
                conn = open("/api/v1/alerts/stream", 0)
                val code = conn.responseCode
                if (code != 200) {
                    if (code == 401) throw ApiException("Token incorrecto (401)")
                    throw ApiException("Error HTTP $code")
                }
                onConnected()
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    while (isActive()) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("data: ")) {
                            try {
                                val obj = JSONObject(line.removePrefix("data: "))
                                onEvent(obj)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                if (isActive() && first) {
                    first = false
                    onError("El stream se cerró")
                }
            } catch (e: Exception) {
                if (!isActive()) return
                first = false
                onError(e.message ?: "sin conexión")
            } finally {
                conn?.disconnect()
            }
            if (!isActive()) return
            try {
                Thread.sleep(4000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    fun streamLive(
        isActive: () -> Boolean,
        onSample: (JSONObject) -> Unit,
        onConnected: () -> Unit,
        onError: (String) -> Unit,
    ) {
        var first = true
        while (isActive()) {
            var conn: HttpURLConnection? = null
            try {
                conn = open("/api/v1/live", 0)
                conn.connectTimeout = 6000
                val code = conn.responseCode
                if (code != 200) {
                    if (code == 401) throw ApiException("Token incorrecto (401)")
                    throw ApiException("Error HTTP $code")
                }
                onConnected()
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    while (isActive()) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("data: ")) {
                            try {
                                val obj = JSONObject(line.removePrefix("data: "))
                                onSample(obj)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                if (isActive() && first) {
                    first = false
                    onError("El stream se cerró")
                }
            } catch (e: Exception) {
                if (!isActive()) return
                first = false
                onError(e.message ?: "sin conexión")
            } finally {
                conn?.disconnect()
            }
            if (!isActive()) return
            try {
                Thread.sleep(2000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }
}
