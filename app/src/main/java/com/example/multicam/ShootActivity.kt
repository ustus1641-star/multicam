package com.example.multicam

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.multicam.net.Session
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Экран съёмки: во весь экран кадр и только три кнопки — старт/пауза и стоп.
 * Зум — по нажатию на кадр, на 3 секунды.
 */
class ShootActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_ROLE = "role"          // master | cam
        const val EXTRA_AUDIO = "audio"        // all | master
        const val EXTRA_LANDSCAPE = "landscape"
        const val EXTRA_ZOOM = "zoom"
        const val EXTRA_VIEWS = "views"

        fun intent(
            context: Context,
            code: String,
            role: String,
            audioMode: String = "all",
            landscape: Boolean = false,
            zoom: Float = 1f,
            views: String = "[]"
        ): Intent = Intent(context, ShootActivity::class.java).apply {
            putExtra(EXTRA_VIEWS, views)
            putExtra(EXTRA_CODE, code)
            putExtra(EXTRA_ROLE, role)
            putExtra(EXTRA_AUDIO, audioMode)
            putExtra(EXTRA_LANDSCAPE, landscape)
            putExtra(EXTRA_ZOOM, zoom)
        }
    }

    private var code = ""
    private var role = "cam"
    private var audioMode = "all"
    private var landscape = false
    private var zoomStart = 1f

    private lateinit var recorder: VideoRec
    private var session: Session? = null

    private lateinit var btnMain: Button
    private lateinit var btnStop: Button
    private lateinit var recBadge: LinearLayout
    private lateinit var recTime: TextView
    private lateinit var ctlStop: android.view.View
    private lateinit var mainLabel: TextView
    private lateinit var pausedBadge: TextView
    private lateinit var zoomLayer: LinearLayout
    private lateinit var hint: TextView
    private lateinit var stopLabel: TextView

    private val main = Handler(Looper.getMainLooper())

    private var cameraReady = false
    private var take = 0
    private var viewsJson = "[]"
    private var peersCount = 1
    private var uploading = false
    private var resultPath: String? = null

    // состояние записи
    private var state = 0 // 0 — не пишем, 1 — пишем, 2 — пауза
    private var startedAt = 0L
    private var pausedTotal = 0L
    private var pausedAt = 0L

    private val zoomTimer = Runnable { zoomLayer.visibility = View.GONE }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) startCamera()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shoot)

        code = intent.getStringExtra(EXTRA_CODE) ?: ""
        role = intent.getStringExtra(EXTRA_ROLE) ?: "cam"
        audioMode = intent.getStringExtra(EXTRA_AUDIO) ?: "all"
        landscape = intent.getBooleanExtra(EXTRA_LANDSCAPE, false)
        zoomStart = intent.getFloatExtra(EXTRA_ZOOM, 1f)
        viewsJson = intent.getStringExtra(EXTRA_VIEWS) ?: "[]"

        btnMain = findViewById(R.id.btnMain)
        btnStop = findViewById(R.id.btnStop)
        recBadge = findViewById(R.id.recBadge)
        recTime = findViewById(R.id.recTime)
        zoomLayer = findViewById(R.id.zoomLayer)
        hint = findViewById(R.id.hint)
        stopLabel = findViewById(R.id.stopLabel)
        ctlStop = findViewById(R.id.ctlStop)
        mainLabel = findViewById(R.id.mainLabel)
        pausedBadge = findViewById(R.id.pausedBadge)

        recorder = VideoRec(this, this, findViewById(R.id.previewView))
        recorder.onInfo = { line -> runOnUiThread { } }
        recorder.onError = { line -> runOnUiThread { hint.text = line } }
        recorder.onFinished = { file -> if (file != null) onClipReady(file) }

        btnMain.setOnClickListener { onMainButton() }
        btnStop.setOnClickListener { stopEverything() }

        findViewById<View>(R.id.previewView).setOnClickListener { showZoom() }
        findViewById<TextView>(R.id.zoom1).setOnClickListener { pickZoom(1f, it as TextView) }
        findViewById<TextView>(R.id.zoom2).setOnClickListener { pickZoom(2f, it as TextView) }
        findViewById<TextView>(R.id.zoom3).setOnClickListener { pickZoom(3f, it as TextView) }
        findViewById<TextView>(R.id.zoom6).setOnClickListener { pickZoom(6f, it as TextView) }
        findViewById<TextView>(R.id.zoomPortrait).setOnClickListener {
            recorder.setZoom(2f)
            showZoom()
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
            recorder.setLandscape(landscape)
            recorder.setZoom(zoomStart)
            if (!ok) hint.text = "Камера не запустилась: $error"
            else connect()
        }
    }

    // ---------- связь с сервером ----------

    private fun connect() {
        val s = Session(
            code = code,
            role = role,
            name = MainActivity.deviceName(),
            id = DeviceId.get(this),
            onPeers = { peers, _, _ -> peersCount = peers.size.coerceAtLeast(1) },
            onStatus = { ok, message -> if (!ok) runOnUiThread { hint.text = "Нет связи: $message" } }
        )
        s.onCommand = { cmd -> if (role == "cam") onCommand(cmd) }
        session = s
        s.start()
    }

    // ---------- зум ----------

    private fun showZoom() {
        zoomLayer.visibility = View.VISIBLE
        hint.visibility = View.GONE
        main.removeCallbacks(zoomTimer)
        main.postDelayed(zoomTimer, 3000)
    }

    private fun pickZoom(ratio: Float, view: TextView) {
        recorder.setZoom(ratio)
        for (id in listOf(R.id.zoom1, R.id.zoom2, R.id.zoom3, R.id.zoom6, R.id.zoomPortrait)) {
            findViewById<TextView>(id).setBackgroundResource(R.drawable.bg_pill_dark)
        }
        view.setBackgroundResource(R.drawable.bg_pill_grad)
        showZoom()
    }

    // ---------- кнопки ----------

    private fun onMainButton() {
        when (state) {
            0 -> startShooting()
            1 -> pauseShooting()
            2 -> resumeShooting()
        }
    }

    private fun startShooting() {
        if (!cameraReady) {
            hint.text = "Камера ещё не готова"
            return
        }
        take++
        val startAt = (session?.serverNowMs() ?: System.currentTimeMillis()) + 2000L

        if (role == "master") {
            sendCommand("record_start", startAt, take)
        }

        val delay = (startAt - (session?.serverNowMs() ?: System.currentTimeMillis())).coerceAtLeast(0)
        main.postDelayed({ beginLocal(take, role == "master" || audioMode == "all") }, delay)
    }

    private fun beginLocal(takeNo: Int, withAudio: Boolean) {
        if (!cameraReady) return
        recorder.start(withAudio, "${role}_t$takeNo")

        state = 1
        startedAt = System.currentTimeMillis()
        pausedTotal = 0L

        btnMain.setBackgroundResource(R.drawable.bg_square_red)
        ctlStop.visibility = View.VISIBLE
        stopLabel.text = "СТОП"
        btnStop.setOnClickListener { stopEverything() }
        recBadge.visibility = View.VISIBLE
        pausedBadge.visibility = View.GONE
        hint.visibility = View.GONE
        mainLabel.text = "ПАУЗА"
        main.post(timerTick)
    }

    private fun pauseShooting() {
        if (state != 1) return
        state = 2
        pausedAt = System.currentTimeMillis()
        recorder.pause()
        btnMain.setBackgroundResource(R.drawable.bg_square_yellow)
        recBadge.visibility = View.GONE
        pausedBadge.visibility = View.VISIBLE
        mainLabel.text = "ПРОДОЛЖИТЬ"

        if (role == "master") sendCommand("record_pause", 0, take)
    }

    private fun resumeShooting() {
        if (state != 2) return
        state = 1
        pausedTotal += System.currentTimeMillis() - pausedAt
        recorder.resume()
        btnMain.setBackgroundResource(R.drawable.bg_square_red)
        recBadge.visibility = View.VISIBLE
        pausedBadge.visibility = View.GONE
        mainLabel.text = "ПАУЗА"

        if (role == "master") sendCommand("record_resume", 0, take)
    }

    private fun stopEverything() {
        if (state == 0) return
        if (role == "master") sendCommand("record_stop", 0, take)
        finishLocal()
    }

    private fun finishLocal() {
        state = 0
        main.removeCallbacks(timerTick)
        recorder.stop()

        btnMain.setBackgroundResource(R.drawable.bg_round_grad)
        recBadge.visibility = View.GONE
        pausedBadge.visibility = View.GONE
        mainLabel.text = "СТАРТ"
        recTime.text = "00:00"

        // после СТОП слева — «СМОТРЕТЬ» (если ролик готов) или «СТОП» скрыт
        if (resultPath != null) {
            ctlStop.visibility = View.VISIBLE
            stopLabel.text = "СМОТРЕТЬ"
            btnStop.setOnClickListener { openResult() }
        } else {
            ctlStop.visibility = View.INVISIBLE
            stopLabel.text = "СТОП"
            btnStop.setOnClickListener { stopEverything() }
        }
    }

    private fun openResult() {
        val path = resultPath ?: return
        startActivity(ResultActivity.intent(this, path, code, take))
    }


    // ---------- загрузка клипа и сборка ролика ----------

    private fun onClipReady(file: java.io.File) {
        if (uploading) return
        uploading = true
        val myId = DeviceId.get(this)
        val takeNo = take

        hint.visibility = View.VISIBLE
        hint.text = "Отправляю клип на сервер…"

        thread(name = "mcam-upload") {
            try {
                Uploader.upload(file, code, myId, takeNo) { percent ->
                    runOnUiThread { hint.text = "Отправляю клип… $percent%" }
                }

                if (role != "master") {
                    runOnUiThread {
                        hint.visibility = View.VISIBLE
                        hint.text = "Клип отправлен"
                    }
                    uploading = false
                    return@thread
                }

                // мастер ждёт, пока остальные телефоны загрузят свои клипы
                var waited = 0
                while (waited < 90 * 1000) {
                    val got = try {
                        Uploader.countUploaded(code, takeNo)
                    } catch (e: Exception) {
                        -1
                    }
                    if (got >= peersCount) break
                    Thread.sleep(2000)
                    waited += 2000
                    runOnUiThread { hint.text = "Жду остальные телефоны… $got из $peersCount" }
                }

                runOnUiThread { hint.text = "Собираю ролик…" }
                val res = Uploader.assemble(code, takeNo, viewsJson)
                val url = res.optString("url", "")
                if (url.isEmpty()) throw Exception("сервер не вернул ссылку на ролик")

                val dir = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES), "MultiCam")
                if (!dir.exists()) dir.mkdirs()
                val out = java.io.File(dir, "Ролик_$takeNo.mp4")
                Uploader.downloadFinal(url, out)

                resultPath = out.absolutePath
                runOnUiThread {
                    uploading = false
                    hint.visibility = View.VISIBLE
                    hint.text = "Ролик готов"
                    startActivity(ResultActivity.intent(this, out.absolutePath, code, takeNo))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    uploading = false
                    hint.visibility = View.VISIBLE
                    hint.text = "Ошибка: ${e.message}"
                }
            }
        }
    }

    // ---------- команды мастера (для камеры) ----------

    private fun onCommand(cmd: JSONObject) {
        when (cmd.optString("type")) {
            "record_start" -> {
                val startAt = (cmd.optDouble("startAt", 0.0) * 1000.0).toLong()
                val takeNo = cmd.optInt("take", 0)
                val withAudio = cmd.optString("audio", "all") == "all"
                val delay = (startAt - (session?.serverNowMs() ?: System.currentTimeMillis())).coerceAtLeast(0)
                take = takeNo
                main.postDelayed({ beginLocal(takeNo, withAudio) }, delay)
            }
            "record_pause" -> if (state == 1) pauseShooting()
            "record_resume" -> if (state == 2) resumeShooting()
            "record_stop" -> if (state != 0) finishLocal()
        }
    }

    private fun sendCommand(type: String, startAtMs: Long, takeNo: Int) {
        val s = session ?: return
        val mode = if (audioMode == "all") "all" else "master"
        thread {
            try {
                com.example.multicam.net.Api.get(
                    mapOf(
                        "action" to "command",
                        "code" to s.code,
                        "id" to DeviceId.get(this),
                        "type" to type,
                        "startAt" to String.format("%.3f", startAtMs / 1000.0),
                        "take" to takeNo.toString(),
                        "audio" to mode
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    // ---------- таймер ----------

    private val timerTick = object : Runnable {
        override fun run() {
            if (state != 1) return
            val elapsed = (System.currentTimeMillis() - startedAt - pausedTotal) / 1000
            val m = elapsed / 60
            val s = elapsed % 60
            recTime.text = String.format("%02d:%02d", m, s)
            main.postDelayed(this, 500)
        }
    }

    override fun onBackPressed() {
        if (state != 0) stopEverything()
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        recorder.release()
        session?.stop()
        session = null
    }
}
