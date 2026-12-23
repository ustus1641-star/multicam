package com.example.multicam.net

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import kotlin.concurrent.thread

/** Участник сеанса. */
data class Peer(
    val id: String,
    val name: String,
    val role: String,
    val offMs: Double
)

/**
 * Сеанс связи через сервер. Раз в 1.5 секунды спрашивает у сервера список
 * участников, команды мастера и заодно измеряет расхождение часов.
 */
class Session(
    val code: String,
    val role: String,
    val name: String,
    val id: String,
    private val onPeers: (List<Peer>, Double, Double) -> Unit,
    private val onStatus: (Boolean, String) -> Unit
) {
    @Volatile
    private var running = false

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var offsetMs: Double = 0.0
        private set

    @Volatile
    var rttMs: Double = 0.0
        private set

    /** Приходит, когда мастер отдал новую команду (старт или стоп записи). */
    var onCommand: ((JSONObject) -> Unit)? = null

    /** Номера камер, назначенные мастером: id телефона → номер. */
    @Volatile
    var nums: Map<String, Int> = emptyMap()
        private set

    private var bestOffset = 0.0
    private var bestRtt = Double.MAX_VALUE
    private var lastCid = ""
    private var firstPoll = true

    fun start() {
        if (running) return
        running = true
        thread(name = "mcam-session") { loop() }
    }

    fun stop() {
        running = false
    }

    /** Сообщить серверу, что выходим. */
    fun leave() {
        running = false
        thread {
            try {
                Api.get(mapOf("action" to "leave", "code" to code, "id" to id), 5000)
            } catch (_: Exception) {
            }
        }
    }

    /** Текущее время сервера по нашим замерам, в миллисекундах. */
    fun serverNowMs(): Long = System.currentTimeMillis() + bestOffset.toLong()

    private fun loop() {
        while (running) {
            try {
                val t1 = System.currentTimeMillis()

                val json = Api.get(
                    mapOf(
                        "action" to "poll",
                        "code" to code,
                        "id" to id,
                        "name" to name,
                        "role" to role,
                        "off" to String.format("%.1f", bestOffset)
                    )
                )

                val t4 = System.currentTimeMillis()
                val t2 = (json.optDouble("time", 0.0) * 1000.0).toLong()

                val rtt = (t4 - t1).toDouble()
                val offset = t2 - (t1 + t4) / 2.0

                if (rtt < bestRtt) {
                    bestRtt = rtt
                    bestOffset = offset
                    rttMs = rtt
                    offsetMs = offset
                }

                val peers = parsePeers(json)
                firstPoll = false

                val rawNums = json.optJSONObject("nums")
                if (rawNums != null) {
                    val map = HashMap<String, Int>()
                    val it = rawNums.keys()
                    while (it.hasNext()) {
                        val key = it.next()
                        map[key] = rawNums.optInt(key, 1)
                    }
                    nums = map
                }

                val cmd = json.optJSONObject("cmd")
                var fresh: JSONObject? = null
                if (cmd != null) {
                    val cid = cmd.optString("cid", "")
                    if (cid.isNotEmpty() && cid != lastCid) {
                        lastCid = cid
                        // Первый опрос — просто запоминаем, что уже было: старую команду не выполняем.
                        if (!firstPoll) fresh = cmd
                    }
                }

                val commandToSend = fresh

                main.post {
                    onStatus(true, "На связи")
                    onPeers(peers, bestOffset, bestRtt)
                    if (commandToSend != null) onCommand?.invoke(commandToSend)
                }
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                main.post { onStatus(false, message) }
            }

            try {
                Thread.sleep(1500)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun parsePeers(json: JSONObject): List<Peer> {
        val result = ArrayList<Peer>()
        val array = json.optJSONArray("peers") ?: return result

        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            result.add(
                Peer(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    role = o.optString("role", "cam"),
                    offMs = o.optDouble("off", 0.0)
                )
            )
        }
        return result
    }
}
