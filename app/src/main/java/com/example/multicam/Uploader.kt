package com.example.multicam

import com.example.multicam.net.Api
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.Base64

/**
 * Загрузка клипа на сервер по частям и сборка ролика.
 * Части по 400 КБ: обычные хостинги не пускают большие файлы одним запросом.
 */
object Uploader {

    private const val CHUNK = 400 * 1024

    /** Вернуть длительность видео в секундах (0 — если не удалось). */
    fun durationSec(file: File): Double {
        return try {
            val mmr = android.media.MediaMetadataRetriever()
            mmr.setDataSource(file.absolutePath)
            val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            mmr.release()
            ms / 1000.0
        } catch (e: Exception) {
            0.0
        }
    }

    /** Отправить файл частями. onProgress(процент 0..100). */
    fun upload(
        file: File,
        code: String,
        id: String,
        take: Int,
        onProgress: ((Int) -> Unit)? = null
    ) {
        val total = file.length()
        val parts = ((total + CHUNK - 1) / CHUNK).toInt().coerceAtLeast(1)
        val raf = RandomAccessFile(file, "r")
        try {
            val buf = ByteArray(CHUNK)
            for (i in 0 until parts) {
                val read = raf.read(buf)
                if (read <= 0) break
                val data = Base64.getEncoder().encodeToString(buf.copyOf(read))
                Api.postForm(
                    mapOf(
                        "action" to "upload_chunk",
                        "code" to code,
                        "id" to id,
                        "take" to take.toString(),
                        "index" to i.toString(),
                        "data" to data
                    )
                )
                onProgress?.invoke(((i + 1) * 100) / parts)
            }
        } finally {
            raf.close()
        }

        val dur = durationSec(file)
        Api.get(
            mapOf(
                "action" to "upload_done",
                "code" to code,
                "id" to id,
                "take" to take.toString(),
                "parts" to parts.toString(),
                "dur" to String.format("%.2f", dur).replace(',', '.')
            ),
            timeoutMs = 30000
        )
    }

    /** Сколько файлов уже лежит на сервере для этого дубля. */
    fun countUploaded(code: String, take: Int): Int {
        val json = Api.get(mapOf("action" to "files", "code" to code, "take" to take.toString()))
        val arr = json.optJSONArray("files") ?: return 0
        return arr.length()
    }

    /** Собрать ролик из всех сцен. views — JSON-массив [{at, dur, cam}]. */
    fun assemble(code: String, takes: List<Int>, viewsJson: String): JSONObject {
        return Api.get(
            mapOf(
                "action" to "assemble",
                "code" to code,
                "takes" to takes.joinToString(","),
                "views" to viewsJson
            ),
            timeoutMs = 600000
        )
    }

    /** Сколько телефонов уже загрузили клип этой сцены. */
    fun uploadedForTake(code: String, take: Int): Int {
        val json = Api.get(mapOf("action" to "files", "code" to code, "take" to take.toString()))
        val arr = json.optJSONArray("files") ?: return 0
        return arr.length()
    }

    /** Скачать готовый ролик. */
    fun downloadFinal(url: String, dest: File) {
        Api.download(url, dest)
    }

    /** Собрать views из строки сценария: "1 2 1 3 1" + шаг в секундах. */
    fun viewsFromOrder(order: String, stepSec: Int, masterNumber: Int): String {
        val parts = order.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val arr = JSONArray()
        var t = 0
        for (p in parts) {
            val cam = p.toIntOrNull() ?: masterNumber
            if (cam != masterNumber) {
                val o = JSONObject()
                o.put("at", t)
                o.put("dur", stepSec)
                o.put("cam", cam)
                arr.put(o)
            }
            t += stepSec
        }
        return arr.toString()
    }
}
