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

/**
 * Клиент камеры. Пробует по очереди все адреса мастера из QR-кода.
 * Умеет принимать команды мастера (старт и стоп записи).
 */
class SlaveClient(
    private val ips: List<String>,
    private val port: Int,
    private val token: String,
    private val name: String,
    private val onState: (State, String) -> Unit,
    private val onSyncTick: (Int) -> Unit,
    private val onCommand: (JSONObject) -> Unit = {}
) {
    enum class State { CONNECTING, CONNECTED, DISCONNECTED, ERROR }

    private var socket: Socket? = null
    private var writer: Writer? = null

    @Volatile
    private var running = false

    private val id: String = UUID.randomUUID().toString().substring(0, 8)

    fun start() {
        stop()
        if (ips.isEmpty()) {
            onState(State.ERROR, "В коде нет ни одного адреса мастера.")
            return
        }
        running = true
        thread(name = "mcam-slave") { runLoop() }
    }

    fun stop() {
        running = false
        closeSocket()
    }

    /** Сообщение мастеру. Возвращает false, если связи нет. */
    fun send(json: JSONObject): Boolean {
        val w = writer ?: return false
        return try {
            synchronized(this) {
                w.write(json.toString())
                w.write("\n")
                w.flush()
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    val connected: Boolean get() = socket != null && writer != null

    private fun runLoop() {
        var attempt = 0

        while (running) {
            attempt++
            var connectedOnce = false
            var fatal = false
            var lastError = "нет связи"

            for (ip in ips) {
                if (!running || fatal) break

                onState(State.CONNECTING, "Попытка $attempt из $MAX_ATTEMPTS · мастер $ip:$port")
                val result = session(ip)

                if (result.fatal) {
                    fatal = true
                    break
                }
                if (result.connected) {
                    connectedOnce = true
                    break
                }
                lastError = result.error
            }

            if (!running || fatal) return

            if (connectedOnce) {
                attempt = 0
                onState(State.CONNECTING, "Связь потеряна. Переподключаюсь через 2 сек…")
            } else if (attempt >= MAX_ATTEMPTS) {
                onState(
                    State.ERROR,
                    "Не удалось подключиться за $MAX_ATTEMPTS попыток ($lastError).\n" +
                        "Нажмите «Проверить адреса» и убедитесь, что оба телефона в одной сети."
                )
                return
            } else {
                onState(State.CONNECTING, "Не отвечает ($lastError). Повтор через 2 сек… (попытка $attempt)")
            }

            try {
                Thread.sleep(2000)
            } catch (_: InterruptedException) {
            }
        }
    }

    private class Result(val connected: Boolean, val fatal: Boolean, val error: String)

    private fun session(ip: String): Result {
        var sock: Socket? = null

        try {
            val s = Socket()
            s.connect(InetSocketAddress(ip, port), 3000)
            s.soTimeout = 15000
            sock = s
            socket = s

            val out = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
            writer = out
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))

            send(
                JSONObject()
                    .put("type", "hello")
                    .put("id", id)
                    .put("name", name)
                    .put("token", token)
            )

            val firstLine = reader.readLine()
                ?: return Result(false, false, "мастер закрыл соединение")

            val first = JSONObject(firstLine)

            if (first.optString("type") == "error") {
                running = false
                onState(
                    State.ERROR,
                    "Мастер отклонил подключение: неверный код сеанса.\n" +
                        "Нажмите на мастере «Новый код сеанса» и отсканируйте QR заново."
                )
                return Result(false, true, "неверный код")
            }

            onState(State.CONNECTED, "Подключено к мастеру $ip:$port")
            Log.i("SlaveClient", "connected to $ip:$port")

            var ticks = 0
            while (running) {
                val line = reader.readLine() ?: break
                val message = JSONObject(line)

                when (message.optString("type")) {
                    "ping" -> {
                        val t1 = message.optLong("t1", 0L)
                        val t2 = SystemClock.elapsedRealtimeNanos()
                        send(
                            JSONObject()
                                .put("type", "pong")
                                .put("t1", t1)
                                .put("t2", t2)
                                .put("t3", SystemClock.elapsedRealtimeNanos())
                        )
                        ticks++
                        onSyncTick(ticks)
                    }

                    else -> onCommand(message)
                }
            }

            return Result(true, false, "соединение закрыто")
        } catch (e: Exception) {
            Log.i("SlaveClient", "error $ip: ${e.message}")
            return Result(false, false, describe(e))
        } finally {
            try {
                sock?.close()
            } catch (_: Exception) {
            }
            if (socket === sock) {
                socket = null
                writer = null
            }
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is java.net.SocketTimeoutException -> "таймаут"
        is java.net.ConnectException -> "отказ, порт закрыт"
        is java.net.NoRouteToHostException -> "адрес недоступен"
        is java.net.UnknownHostException -> "неверный адрес"
        else -> e.javaClass.simpleName
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        writer = null
    }

    companion object {
        private const val MAX_ATTEMPTS = 6
    }
}
