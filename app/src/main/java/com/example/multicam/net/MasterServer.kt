package com.example.multicam.net

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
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
    private val onPeersChanged: (List<PeerInfo>) -> Unit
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
                val socket = ServerSocket(port)
                socket.reuseAddress = true
                serverSocket = socket
                Log.i(TAG, "listening on $port")
                while (running) {
                    val client = socket.accept()
                    val handler = ClientHandler(client)
                    handlers.add(handler)
                    handler.start()
                }
            } catch (e: Exception) {
                if (running) Log.e(TAG, "accept failed", e)
            }
        }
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

        fun start() {
            thread(name = "mcam-peer") { loop() }
        }

        private fun loop() {
            try {
                socket.soTimeout = 8000

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)

                val helloLine = reader.readLine() ?: return
                val hello = JSONObject(helloLine)

                if (hello.optString("type") != "hello" || hello.optString("token") != token) {
                    write(writer, JSONObject().put("type", "error").put("reason", "bad_token"))
                    return
                }

                val info = PeerInfo(
                    hello.optString("id", "unknown"),
                    hello.optString("name", "камера")
                )
                peer = info
                peers.add(info)
                notifyPeers()

                write(writer, JSONObject().put("type", "welcome"))

                var bestOffset = 0.0
                var bestRtt = Double.MAX_VALUE
                repeat(9) {
                    val sample = pingOnce(reader, writer) ?: return@repeat
                    if (sample[1] < bestRtt) {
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

                socket.soTimeout = 15000

                while (running && !closed) {
                    Thread.sleep(2000)
                    val sample = pingOnce(reader, writer) ?: break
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
                }
                close()
            }
        }

        /** Возвращает [смещение часов, мс; задержка, мс] или null, если связь потеряна. */
        private fun pingOnce(reader: BufferedReader, writer: Writer): DoubleArray? {
            val t1 = SystemClock.elapsedRealtimeNanos()
            write(writer, JSONObject().put("type", "ping").put("t1", t1))

            val line = reader.readLine() ?: return null
            val t4 = SystemClock.elapsedRealtimeNanos()

            val pong = JSONObject(line)
            if (pong.optString("type") != "pong") return null

            val t2 = pong.optLong("t2", 0L)
            val t3 = pong.optLong("t3", 0L)

            val offsetNs = ((t2 - t1) - (t4 - t3)) / 2.0
            val rttNs = ((t2 - t1) + (t4 - t3)).toDouble()

            return doubleArrayOf(offsetNs / 1_000_000.0, rttNs / 1_000_000.0)
        }

        private fun write(writer: Writer, json: JSONObject) {
            writer.write(json.toString())
            writer.write("\n")
            writer.flush()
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
