package com.example.multicam.net

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

class SlaveClient(
    private val onState: (State, String) -> Unit,
    private val onSyncTick: (Int) -> Unit
) {
    enum class State { CONNECTING, CONNECTED, DISCONNECTED, ERROR }

    private var socket: Socket? = null

    @Volatile
    private var running = false

    fun connect(ip: String, port: Int, token: String, name: String) {
        disconnect()
        running = true
        onState(State.CONNECTING, "Подключаюсь к $ip:$port …")

        thread(name = "mcam-slave") {
            try {
                val client = Socket()
                client.connect(InetSocketAddress(ip, port), 5000)
                client.soTimeout = 25000
                socket = client

                val writer = OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8)
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))

                write(
                    writer,
                    JSONObject()
                        .put("type", "hello")
                        .put("id", UUID.randomUUID().toString().substring(0, 8))
                        .put("name", name)
                        .put("token", token)
                )

                val firstLine = reader.readLine()
                    ?: throw IllegalStateException("мастер закрыл соединение")
                val first = JSONObject(firstLine)

                if (first.optString("type") == "error") {
                    onState(State.ERROR, "Неверный код сеанса. Обновите QR на мастере.")
                    return@thread
                }

                onState(State.CONNECTED, "Связь установлена")

                var ticks = 0
                while (running) {
                    val line = reader.readLine() ?: break
                    val message = JSONObject(line)

                    if (message.optString("type") == "ping") {
                        val t1 = message.optLong("t1", 0L)
                        val t2 = SystemClock.elapsedRealtimeNanos()
                        val pong = JSONObject()
                            .put("type", "pong")
                            .put("t1", t1)
                            .put("t2", t2)
                            .put("t3", SystemClock.elapsedRealtimeNanos())
                        write(writer, pong)

                        ticks++
                        onSyncTick(ticks)
                    }
                }

                onState(State.DISCONNECTED, "Мастер закрыл связь")
            } catch (e: Exception) {
                Log.i("SlaveClient", "error: ${e.message}")
                if (running) onState(State.ERROR, "Нет связи: ${e.message}")
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
        }
    }

    fun disconnect() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun write(writer: Writer, json: JSONObject) {
        writer.write(json.toString())
        writer.write("\n")
        writer.flush()
    }
}
