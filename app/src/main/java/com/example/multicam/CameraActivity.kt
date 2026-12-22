package com.example.multicam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.multicam.net.Session
import org.json.JSONObject
import java.util.UUID

class CameraActivity : AppCompatActivity() {

    private val id: String = UUID.randomUUID().toString().substring(0, 8)
    private var session: Session? = null
    private lateinit var recorder: VideoRec

    private lateinit var codeInput: EditText
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var recStatus: TextView

    private val logLines = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())
    private var cameraReady = false

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) startCamera()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        codeInput = findViewById(R.id.codeInput)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        recStatus = findViewById(R.id.recStatus)

        recorder = VideoRec(this, this, findViewById(R.id.previewView))
        recorder.onInfo = { line -> addLog(line); recStatus.text = line }
        recorder.onError = { line -> addLog(line); recStatus.text = line }
        recorder.onFinished = { file ->
            if (file != null) recStatus.text = "Готово: ${file.name}"
        }

        findViewById<Button>(R.id.btnJoin).setOnClickListener { join() }

        findViewById<Button>(R.id.btnLeave).setOnClickListener {
            session?.leave()
            session?.stop()
            session = null
            statusText.text = "Вы вышли из сеанса"
            countText.text = "В сеансе: 0"
            peersBox.removeAllViews()
            addLog("Выход по кнопке")
        }

        requestPermissions()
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

    private fun join() {
        val code = codeInput.text.toString().trim()

        if (code.length != 6) {
            statusText.text = "Код должен быть из 6 цифр — посмотрите на экране мастера"
            return
        }

        session?.leave()
        session?.stop()

        val name = MainActivity.deviceName()
        addLog("Вхожу в сеанс $code")

        val s = Session(
            code = code,
            role = "cam",
            name = name,
            id = id,
            onPeers = { peers, myOffset, rtt ->
                countText.text = "В сеансе: ${peers.size}"
                statusText.text = "Сеанс $code · RTT %.0f мс".format(rtt)
                PeersView.render(peersBox, peers, id, myOffset)
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Ожидание: $message"
                addLog((if (ok) "ok  " else "нет ") + message)
            }
        )

        s.onCommand = { cmd -> onCommand(cmd) }
        session = s
        s.start()

        statusText.text = "Подключаюсь…"
    }

    private fun onCommand(cmd: JSONObject) {
        when (cmd.optString("type")) {
            "record_start" -> {
                val startAt = (cmd.optDouble("startAt", 0.0) * 1000.0).toLong()
                val take = cmd.optInt("take", 0)
                val audioMode = cmd.optString("audio", "all")
                val withAudio = audioMode == "all"

                val s = session
                val delay = if (s != null) (startAt - s.serverNowMs()).coerceAtLeast(0) else 0L

                addLog("Команда: запись через $delay мс, дубль $take, звук=${if (withAudio) "да" else "нет"}")

                main.postDelayed({
                    if (!cameraReady) {
                        recStatus.text = "Камера не готова — запись не началась"
                        addLog("Камера не готова")
                        return@postDelayed
                    }
                    val file = recorder.start(withAudio, "cam_t$take")
                    recStatus.text = if (file != null) {
                        "● ИДЁТ ЗАПИСЬ, дубль $take" + if (withAudio) "" else " (без звука)"
                    } else {
                        "Запись не началась"
                    }
                }, delay)
            }

            "record_stop" -> {
                addLog("Команда: стоп")
                recorder.stop()
            }
        }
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
