package com.example.multicam.net

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Единственная точка общения с сервером: https://tipdoc.ru/vmaster/api.php
 * Обычные GET-запросы, ответ — JSON.
 */
object Api {

    const val BASE = "https://tipdoc.ru/vmaster/api.php"
    const val HOST = "tipdoc.ru"

    class ApiError(message: String) : Exception(message)

    fun get(params: Map<String, String>, timeoutMs: Int = 8000): JSONObject {
        val query = params.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }

        val conn = URL("$BASE?$query").openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Connection", "close")

        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiError("сервер ответил не по-нашему (HTTP $code)")
            }

            if (code !in 200..299 || !json.optBoolean("ok", false)) {
                throw ApiError(json.optString("error", "HTTP $code"))
            }

            return json
        } finally {
            conn.disconnect()
        }
    }
}
