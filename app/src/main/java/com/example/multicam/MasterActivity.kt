package com.example.multicam

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Api
import com.example.multicam.net.Peer
import com.example.multicam.net.Session
import java.util.UUID
import kotlin.concurrent.thread

class MasterActivity : AppCompatActivity() {

    private val id: String = UUID.randomUUID().toString().substring(0, 8)
    private var session: Session? = null

    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView

    private val logLines = ArrayList<String>()
    private var creating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_master)

        codeText = findViewById(R.id.codeText)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)

        findViewById<Button>(R.id.btnNew).setOnClickListener { createSession() }
    }

    private fun createSession() {
        if (creating) return
        creating = true

        session?.leave()
        session?.stop()
        session = null

        statusText.text = "Создаю сеанс…"
        addLog("Запрос к серверу…")

        val name = MainActivity.deviceName()

        thread(name = "mcam-create") {
            try {
                val json = Api.get(mapOf("action" to "create", "id" to id, "name" to name))
                val code = json.getString("code")

                runOnUiThread {
                    creating = false
                    codeText.text = code
                    addLog("Сеанс создан, код $code")
                    startSession(code, name)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    creating = false
                    statusText.text = "Сервер не ответил: ${e.message}"
                    addLog("Ошибка: ${e.message}")
                }
            }
        }
    }

    private fun startSession(code: String, name: String) {
        val s = Session(
            code = code,
            role = "master",
            name = name,
            id = id,
            onPeers = { peers, myOffset, rtt ->
                countText.text = "В сеансе: ${peers.size}"
                statusText.text = "Сеанс $code · RTT %.0f мс".format(rtt)
                PeersView.render(peersBox, peers, id, myOffset)
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Связь с сервером потеряна: $message"
                addLog((if (ok) "ok  " else "нет ") + message)
            }
        )
        session = s
        s.start()
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 8) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    override fun onDestroy() {
        super.onDestroy()
        session?.leave()
        session?.stop()
        session = null
    }
}
