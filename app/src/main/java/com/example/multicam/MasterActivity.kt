package com.example.multicam

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Api
import com.example.multicam.net.Session
import kotlin.concurrent.thread

class MasterActivity : AppCompatActivity() {

    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var btnAudio: Button
    private lateinit var btnOrient: Button
    private lateinit var btnOpenShoot: Button

    private val logLines = ArrayList<String>()

    private var session: Session? = null
    private var currentCode: String? = null
    private var creating = false

    private var audioOnlyMaster = false
    private var landscape = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_master)

        codeText = findViewById(R.id.codeText)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        btnAudio = findViewById(R.id.btnAudio)
        btnOrient = findViewById(R.id.btnOrient)
        btnOpenShoot = findViewById(R.id.btnOpenShoot)

        btnAudio.setOnClickListener {
            audioOnlyMaster = !audioOnlyMaster
            updateAudioButton()
        }

        btnOrient.setOnClickListener {
            landscape = !landscape
            updateOrientButton()
        }

        findViewById<Button>(R.id.btnNew).setOnClickListener { createSession() }

        btnOpenShoot.setOnClickListener {
            val code = currentCode
            if (code == null) {
                statusText.text = "Сначала создайте сеанс"
                return@setOnClickListener
            }
            session?.stop()
            session = null
            startActivity(
                ShootActivity.intent(
                    this,
                    code = code,
                    role = "master",
                    audioMode = if (audioOnlyMaster) "master" else "all",
                    landscape = landscape
                )
            )
        }

        updateAudioButton()
        updateOrientButton()
    }

    private fun updateAudioButton() {
        btnAudio.text = if (audioOnlyMaster) "Звук: только с мастера" else "Звук: со всех телефонов"
    }

    private fun updateOrientButton() {
        btnOrient.text = if (landscape) "Ориентация: горизонтально" else "Ориентация: вертикально"
    }

    private fun createSession() {
        if (creating) return
        creating = true

        session?.stop()
        session = null

        statusText.text = "Создаю сеанс…"

        thread(name = "mcam-create") {
            try {
                val json = Api.get(
                    mapOf(
                        "action" to "create",
                        "id" to DeviceId.get(this),
                        "name" to MainActivity.deviceName()
                    )
                )
                val code = json.getString("code")

                runOnUiThread {
                    creating = false
                    currentCode = code
                    codeText.text = code
                    addLog("Сеанс создан, код $code")
                    startSession(code)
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

    private fun startSession(code: String) {
        val s = Session(
            code = code,
            role = "master",
            name = MainActivity.deviceName(),
            id = DeviceId.get(this),
            onPeers = { peers, myOffset, rtt ->
                countText.text = "В сеансе: ${peers.size}"
                statusText.text = "Сеанс $code · RTT %.0f мс".format(rtt)
                PeersView.render(peersBox, peers, DeviceId.get(this), myOffset)
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Нет связи: $message"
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
        session?.stop()
        session = null
    }
}
