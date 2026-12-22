package com.example.multicam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.multicam.net.Api
import com.example.multicam.net.Peer
import com.example.multicam.net.Session
import java.util.UUID
import kotlin.concurrent.thread

class MasterActivity : AppCompatActivity() {

    private val id: String = UUID.randomUUID().toString().substring(0, 8)
    private var session: Session? = null
    private lateinit var recorder: VideoRec

    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var recStatus: TextView
    private lateinit var btnAudio: Button

    private val logLines = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())

    private var creating = false
    private var cameraReady = false
    private var take = 0

    /** true — звук пишет только мастер; false — звук пишут все телефоны. */
    private var audioOnlyMaster = false

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) startCamera()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_master)

        codeText = findViewById(R.id.codeText)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        recStatus = findViewById(R.id.recStatus)
        btnAudio = findViewById(R.id.btnAudio)

        recorder = VideoRec(this, this, findViewById(R.id.previewView))
        recorder.onInfo = { line -> addLog(line); recStatus.text = line }
        recorder.onError = { line -> addLog(line); recStatus.text = line }
        recorder.onFinished = { file ->
            if (file != null) recStatus.text = "Готово: ${file.name}"
        }

        btnAudio.setOnClickListener {
            audioOnlyMaster = !audioOnlyMaster
            updateAudioButton()
            addLog(if (audioOnlyMaster) "Звук: только с мастера" else "Звук: со всех телефонов")
        }
        updateAudioButton()

        findViewById<Button>(R.id.btnNew).setOnClickListener { createSession() }
        findViewById<Button>(R.id.btnRecord).setOnClickListener { startRecording() }
        findViewById<Button>(R.id.btnStopRecord).setOnClickListener { stopRecording() }

        requestPermissions()
    }

    private fun updateAudioButton() {
        btnAudio.text = if (audioOnlyMaster) {
            "Звук: ТОЛЬКО С МАСТЕРА"
        } else {
            "Звук: СО ВСЕХ ТЕЛЕФОНОВ"
        }
    }

    private fun requestPermissions() {
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
        if (need.isEmpty()) startCamera() else permLauncher.launch(need.toTypedArray())
    }

    private fun startCamera() {
        recorder.startCamera { ok, error ->
            cameraReady = ok
            recStatus.text = if (ok) "Камера готова" else "Камера не запустилась: $error"
            addLog(recStatus.text.toString())
        }
    }

    private fun createSession() {
        if (creating) return
        creating = true

        session?.leave()
        session?.stop()
        session = null

        statusText.text = "Создаю сеанс…"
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

    private fun startRecording() {
        val s = session ?: run {
            addLog("Сначала создайте сеанс")
            statusText.text = "Сначала создайте сеанс"
            return
        }
        if (!cameraReady) {
            addLog("Камера не готова")
            return
        }

        take++
        val takeNow = take
        val delayMs = 2000L
        val startAt = s.serverNowMs() + delayMs

        val mode = if (audioOnlyMaster) "master" else "all"

        thread {
            try {
                Api.get(
                    mapOf(
                        "action" to "command",
                        "code" to s.code,
                        "id" to id,
                        "type" to "record_start",
                        "startAt" to String.format("%.3f", startAt / 1000.0),
                        "take" to takeNow.toString(),
                        "audio" to mode
                    )
                )
                runOnUiThread { addLog("Дубль $takeNow: команда ушла (звук: $mode)") }
            } catch (e: Exception) {
                runOnUiThread { addLog("Команда не ушла: ${e.message}") }
            }
        }

        val delay = (startAt - s.serverNowMs()).coerceAtLeast(0)
        main.postDelayed({
            val file = recorder.start(true, "master_t$takeNow")
            recStatus.text = if (file != null) "● ИДЁТ ЗАПИСЬ, дубль $takeNow" else "Запись не началась"
        }, delay)
    }

    private fun stopRecording() {
        val s = session
        if (s != null) {
            thread {
                try {
                    Api.get(
                        mapOf(
                            "action" to "command",
                            "code" to s.code,
                            "id" to id,
                            "type" to "record_stop"
                        )
                    )
                } catch (_: Exception) {
                }
            }
        }
        recorder.stop()
        addLog("Остановлено")
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 10) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        recorder.release()
        session?.leave()
        session?.stop()
        session = null
    }
}
