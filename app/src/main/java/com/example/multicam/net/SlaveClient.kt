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
    private val ip: String,
    private val port: Int,
    private val token: String,
    private val name: String,
    private val onState: (State, String) -> Unit,
    private val onSyncTick: (Int) -> Unit
) {
    enum class State { CONNECTING, CONNECTED, DISCONNECTED, ERROR }

    private var socket: Socket? = null

    @Volatile
    private var running = false

    @Volatile
    private var lastSessionConnected = false

    private val id: String = UUID.randomUUID().toString().substring(0, 8)

    fun start() {
        stop()
        running = true
        thread(name = "mcam-slave") { runLoop() }
    }

    fun stop() {
        running = false
        closeSocket()
    }

    private fun runLoop() {
        var attempt = 0
        while (running) {
            attempt++
            onState(State.CONNECTING, "Попытка $attempt из $MAX_ATTEMPTS · мастер $ip:$port")

            lastSessionConnected = false
            tryOnce()

            if (!running) return

            if (lastSessionConnected) {
                attempt = 0
                onState(State.CONNECTING, "Связь потеряна. Переподключаюсь через 2 сек…")
            } else if (attempt >= MAX_ATTEMPTS) {
                onState(
                    State.ERROR,
                    "Не удалось подключиться за $MAX_ATTEMPTS попыток.\n" +
                        "Проверьте: телефоны в одной Wi-Fi сети, мобильный интернет и VPN выключены, " +
                        "на роутере не включена изоляция клиентов. Можно ввести адрес и код вручную ниже."
                )
                return
            } else {
                onState(State.CONNECTING, "Не отвечает. Повтор через 2 сек… (попытка $attempt)")
            }

            sleepQuietly(2000)
            if (!running) return
            if (!lastSessionConnected && attempt >= MAX_ATTEMPTS) return
        }
    }

    private fun tryOnce() {
        var sock: Socket? = null
        try {
            val s = Socket()
            s.connect(InetSocketAddress(ip, port), 4000)
            s.soTimeout = 15000
            sock = s
            socket = s

            val writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))

            write(
                writer,
                JSONObject()
                    .put("type", "hello")
                    .put("id", id)
                    .put("name", name)
                    .put("token", token)
            )

            val firstLine = reader.readLine() ?: return
            val first = JSONObject(firstLine)

            if (first.optString("type") == "error") {
                running = false
                onState(
                    State.ERROR,
                    "Мастер отклонил подключение: неверный код сеанса.\n" +
                        "Обновите QR на мастере и отсканируйте заново."
                )
                return
            }

            lastSessionConnected = true
            onState(State.CONNECTED, "Подключено к мастеру $ip:$port")
            Log.i("SlaveClient", "connected to $ip:$port")

            var ticks = 0
            while (running) {
                val line = reader.readLine() ?: break
                val message = JSONObject(line)

                if (message.optString("type") == "ping") {
                    val t1 = message.optLong("t1", 0L)
                    val t2 = SystemClock.elapsedRealtimeNanos()
                    write(
                        writer,
                        JSONObject()
                            .put("type", "pong")
                            .put("t1", t1)
                            .put("t2", t2)
                            .put("t3", SystemClock.elapsedRealtimeNanos())
                    )
                    ticks++
                    onSyncTick(ticks)
                }
            }

            if (running) onState(State.CONNECTING, "Мастер закрыл соединение")
        } catch (e: Exception) {
            Log.i("SlaveClient", "error: ${e.message}")
            if (running && !lastSessionConnected) {
                onState(State.CONNECTING, "Ошибка: ${describe(e)}")
            }
        } finally {
            try {
                sock?.close()
            } catch (_: Exception) {
            }
            if (socket === sock) socket = null
        }
    }

    private fun describe(e: Exception): String {
        val text = e.message.orEmpty()
        return when {
            e is java.net.SocketTimeoutException -> "нет ответа (таймаут)"
            e is java.net.ConnectException -> "мастер не принимает (отказ)"
            e is java.net.NoRouteToHostException -> "адрес недоступен"
            e is java.net.UnknownHostException -> "неверный адрес"
            text.isEmpty() -> e.javaClass.simpleName
            else -> text
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private fun closeSocket() {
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

    companion object {
        private const val MAX_ATTEMPTS = 10
    }
}
