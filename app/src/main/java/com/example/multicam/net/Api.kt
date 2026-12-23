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

    /** POST обычной формой (нужен для загрузки клипов по частям). */
    fun postForm(params: Map<String, String>, timeoutMs: Int = 60000): JSONObject {
        val body = params.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }.toByteArray(Charsets.UTF_8)

        val conn = URL(BASE).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Connection", "close")
        conn.setFixedLengthStreamingMode(body.size)

        try {
            conn.outputStream.use { it.write(body) }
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

    /** Скачать готовый файл: url может быть полным или относительным (api.php?action=video...). */
    fun download(url: String, dest: java.io.File, timeoutMs: Int = 300000) {
        val full = if (url.startsWith("http")) url
        else BASE.substring(0, BASE.lastIndexOf('/') + 1) + url.trimStart('/')

        val conn = URL(full).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = timeoutMs
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw ApiError("файл не скачался (HTTP $code) $text")
            }
            conn.inputStream.use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        } finally {
            conn.disconnect()
        }
    }

    /** POST обычной формой (нужен для загрузки клипов по частям). */
    fun postForm(params: Map<String, String>, timeoutMs: Int = 60000): JSONObject {
        val body = params.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }.toByteArray(Charsets.UTF_8)

        val conn = URL(BASE).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Connection", "close")
        conn.setFixedLengthStreamingMode(body.size)

        try {
            conn.outputStream.use { it.write(body) }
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
