package com.example.multicam.net

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class PeerInfo(val id: String, var name: String) {
    @Volatile
    var offsetMs: Double = 0.0

    @Volatile
    var rttMs: Double = 0.0
}

class MasterServer(
    private val port: Int,
    private val token: String,
    private val onPeersChanged: (List<PeerInfo>) -> Unit,
    private val onLog: (String) -> Unit,
    private val onMessage: (PeerInfo, JSONObject) -> Unit = { _, _ -> }
) {
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    private val peers = CopyOnWriteArrayList<PeerInfo>()
    private val handlers = CopyOnWriteArrayList<ClientHandler>()

    fun start() {
        running = true
        thread(name = "mcam-accept") {
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                serverSocket = socket
                onLog("Сервер запущен на порту $port. Жду камеры…")
                Log.i(TAG, "listening on $port")

                while (running) {
                    val client = socket.accept()
                    onLog("Входящее подключение от ${client.inetAddress.hostAddress}")
                    val handler = ClientHandler(client)
                    handlers.add(handler)
                    handler.start()
                }
            } catch (e: Exception) {
                if (running) {
                    onLog("Не удалось открыть порт $port: ${e.javaClass.simpleName}")
                    Log.e(TAG, "accept failed", e)
                }
            }
        }
    }

    /** Отправить команду всем подключённым камерам. Возвращает число камер. */
    fun broadcast(json: JSONObject): Int {
        var sent = 0
        for (h in handlers) {
            if (h.send(json)) sent++
        }
        return sent
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        handlers.forEach { it.close() }
        handlers.clear()
        peers.clear()
        onPeersChanged(emptyList())
    }

    private fun notifyPeers() {
        onPeersChanged(peers.toList())
    }

    private inner class ClientHandler(private val socket: Socket) {

        @Volatile
        private var closed = false

        private var peer: PeerInfo? = null
        private var writer: Writer? = null

        fun start() {
            thread(name = "mcam-peer") { loop() }
        }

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

        private fun loop() {
            try {
                socket.soTimeout = 15000

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val out = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                writer = out

                val helloLine = reader.readLine() ?: return
                val hello = JSONObject(helloLine)

                if (hello.optString("type") != "hello") {
                    onLog("Клиент отправил неверные данные — отключаю")
                    return
                }
                if (hello.optString("token") != token) {
                    onLog("Отклонён клиент: неверный код сеанса")
                    send(JSONObject().put("type", "error").put("reason", "bad_token"))
                    return
                }

                val info = PeerInfo(
                    hello.optString("id", "unknown"),
                    hello.optString("name", "камера")
                )
                peer = info
                peers.add(info)
                notifyPeers()
                onLog("Подключилась камера: ${info.name}")

                send(JSONObject().put("type", "welcome"))

                var bestOffset = 0.0
                var bestRtt = Double.MAX_VALUE
                repeat(9) {
                    val sample = pingOnce(reader)
                    if (sample != null && sample[1] < bestRtt) {
                        bestRtt = sample[1]
                        bestOffset = sample[0]
                    }
                    Thread.sleep(40)
                }
                if (bestRtt != Double.MAX_VALUE) {
                    info.offsetMs = bestOffset
                    info.rttMs = bestRtt
                    notifyPeers()
                }

                while (running && !closed) {
                    Thread.sleep(2000)
                    val sample = pingOnce(reader) ?: break
                    info.offsetMs = info.offsetMs * 0.7 + sample[0] * 0.3
                    info.rttMs = info.rttMs * 0.7 + sample[1] * 0.3
                    notifyPeers()
                }
            } catch (e: Exception) {
                Log.i(TAG, "peer gone: ${e.message}")
            } finally {
                val info = peer
                if (info != null) {
                    peers.remove(info)
                    notifyPeers()
                    onLog("Камера отключилась: ${info.name}")
                }
                close()
                handlers.remove(this)
            }
        }

        /** Возвращает [смещение часов, мс; задержка, мс] или null, если связь потеряна. */
        private fun pingOnce(reader: BufferedReader): DoubleArray? {
            val t1 = SystemClock.elapsedRealtimeNanos()
            send(JSONObject().put("type", "ping").put("t1", t1))

            while (true) {
                val line = reader.readLine() ?: return null
                val message = JSONObject(line)

                if (message.optString("type") == "pong") {
                    val t4 = SystemClock.elapsedRealtimeNanos()
                    val t2 = message.optLong("t2", 0L)
                    val t3 = message.optLong("t3", 0L)

                    val offsetNs = ((t2 - t1) - (t4 - t3)) / 2.0
                    val rttNs = ((t2 - t1) + (t4 - t3)).toDouble()

                    return doubleArrayOf(offsetNs / 1_000_000.0, rttNs / 1_000_000.0)
                }

                val info = peer
                if (info != null) onMessage(info, message)
            }
        }

        fun close() {
            closed = true
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "MasterServer"
    }
}
