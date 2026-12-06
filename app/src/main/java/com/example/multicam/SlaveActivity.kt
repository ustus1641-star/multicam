package com.example.multicam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.multicam.net.SlaveClient
import com.example.multicam.record.CamRecorder
import com.example.multicam.util.Ports
import com.example.multicam.util.WifiConnect
import com.example.multicam.util.WifiPerms
import org.json.JSONObject

class SlaveActivity : AppCompatActivity() {

    private var client: SlaveClient? = null
    private var wifi: WifiConnect? = null
    private lateinit var recorder: CamRecorder

    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var recStatus: TextView
    private lateinit var ipInput: EditText
    private lateinit var portInput: EditText
    private lateinit var codeInput: EditText

    private val logLines = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())

    private var candidates: List<String> = emptyList()
    private var currentSsid: String? = null
    private var currentPass: String? = null
    private var pendingQr: String? = null
    private var cameraReady = false
    private var takeNumber = 0

    private val cameraPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) {
                startCamera()
            } else {
                recStatus.text = "Без разрешения на камеру запись невозможна."
                addLog("Камера запрещена")
            }
        }

    private val wifiPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val raw = pendingQr
            pendingQr = null
            if (grants.values.all { it }) {
                if (raw != null) connectByQr(raw)
            } else {
                setStatus("Не выданы разрешения: ${WifiPerms.missing(this)}")
            }
        }

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val raw = result.data?.getStringExtra(QrScanActivity.EXTRA_QR)
                if (!raw.isNullOrBlank()) connectByQr(raw)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_slave)

        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)
        recStatus = findViewById(R.id.recStatus)
        ipInput = findViewById(R.id.ipInput)
        portInput = findViewById(R.id.portInput)
        codeInput = findViewById(R.id.codeInput)

        portInput.setText("8756")
        wifi = WifiConnect(this)

        recorder = CamRecorder(this, this, findViewById(R.id.previewView))
        recorder.onInfo = { line -> addLog(line); recStatus.text = line }
        recorder.onError = { line -> addLog(line); recStatus.text = line }
        recorder.onFinished = { file ->
            if (file != null) {
                recStatus.text = "Готово: ${file.name}"
                notifyMaster(file.name, file.length() / 1024)
            }
        }

        findViewById<Button>(R.id.btnRecord).setOnClickListener {
            if (!cameraReady) {
                addLog("Камера не готова")
                return@setOnClickListener
            }
            takeNumber++
            val file = recorder.startRecording("cam_t$takeNumber")
            recStatus.text = if (file != null) "● ИДЁТ ЗАПИСЬ (вручную)" else "Запись не началась"
        }

        findViewById<Button>(R.id.btnStopRecord).setOnClickListener {
            recorder.stopRecording()
        }

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            scanLauncher.launch(Intent(this, QrScanActivity::class.java))
        }

        findViewById<Button>(R.id.btnConnect).setOnClickListener {
            val typed = parseIps(ipInput.text.toString())
            val port = portInput.text.toString().trim().toIntOrNull() ?: 8756
            val token = codeInput.text.toString().trim().uppercase()

            if (typed.isEmpty() || token.isEmpty()) {
                setStatus("Введите адрес и код сеанса — они под QR-кодом на мастере.")
                return@setOnClickListener
            }

            candidates = typed
            connectTcp(typed, port, token)
        }

        findViewById<Button>(R.id.btnCheck).setOnClickListener { checkAddresses() }

        findViewById<Button>(R.id.btnWifiSettings).setOnClickListener {
            val ssid = currentSsid
            if (ssid != null) {
                setStatus("Подключите телефон к сети «$ssid» (пароль ${currentPass.orEmpty()}), затем «Проверить адреса».")
            }
            WifiConnect.openSettings(this)
        }

        findViewById<Button>(R.id.btnDisconnect).setOnClickListener {
            client?.stop()
            client = null
            wifi?.disconnect()
            setStatus("Отключено")
        }

        requestCamera()
    }

    private fun requestCamera() {
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }

        if (need.isEmpty()) startCamera() else cameraPermLauncher.launch(need.toTypedArray())
    }

    private fun startCamera() {
        recorder.startCamera { ok, error ->
            cameraReady = ok
            if (ok) {
                recStatus.text = "Камера готова"
                addLog("Камера готова")
            } else {
                recStatus.text = "Камера не запустилась: $error"
                addLog("Камера не запустилась: $error")
            }
        }
    }

    // ---------- команды мастера ----------

    private fun onCommand(message: JSONObject) {
        runOnUiThread {
            when (message.optString("type")) {
                "record_start" -> {
                    val delay = message.optLong("delayMs", 1500L)
                    val take = message.optInt("take", 0)

                    client?.send(JSONObject().put("type", "record_ack").put("take", take))
                    addLog("Команда мастера: запись через ${delay} мс, дубль $take")

                    main.postDelayed({
                        if (!cameraReady) {
                            client?.send(
                                JSONObject()
                                    .put("type", "record_error")
                                    .put("message", "камера не готова")
                            )
                            return@postDelayed
                        }
                        val file = recorder.startRecording("cam_t$take")
                        recStatus.text = if (file != null) "● ИДЁТ ЗАПИСЬ, дубль $take" else "Запись не началась"
                        if (file == null) {
                            client?.send(
                                JSONObject()
                                    .put("type", "record_error")
                                    .put("message", "не удалось начать запись")
                            )
                        }
                    }, delay)
                }

                "record_stop" -> {
                    addLog("Команда мастера: стоп")
                    recorder.stopRecording()
                }

                else -> addLog("Мастер: ${message.optString("type")}")
            }
        }
    }

    private fun notifyMaster(fileName: String, kb: Long) {
        client?.send(
            JSONObject()
                .put("type", "record_done")
                .put("file", fileName)
                .put("kb", kb)
        )
    }

    // ---------- соединение ----------

    private fun parseIps(raw: String): List<String> =
        raw.split(",", " ", "\n").map { it.trim() }.filter { it.isNotEmpty() }

    private fun connectByQr(raw: String) {
        val p = raw.split("|")
        when {
            p.size == 4 && p[0] == "MCAM1" -> {
                val ips = parseIps(p[1])
                candidates = ips
                connectTcp(ips, p[2].toIntOrNull() ?: 8756, p[3])
            }

            p.size == 5 && p[0] == "MCAM2" && p[1] == "LAN" -> {
                val ips = parseIps(p[2])
                candidates = ips
                showAddresses(ips)
                connectTcp(ips, p[3].toIntOrNull() ?: 8756, p[4])
            }

            p.size == 7 && p[0] == "MCAM2" && p[1] == "WIFI" ->
                connectWifi(p[2], p[3], parseIps(p[4]), p[5].toIntOrNull() ?: 8756, p[6])

            else -> setStatus("Неизвестный код. Отсканируйте QR с экрана мастера версии 0.5.")
        }
    }

    private fun showAddresses(ips: List<String>) {
        ipInput.setText(ips.firstOrNull().orEmpty())
        addLog("Адреса мастера: ${ips.joinToString(", ")}")
    }

    private fun connectWifi(ssid: String, pass: String, ips: List<String>, port: Int, token: String) {
        currentSsid = ssid
        currentPass = pass
        candidates = ips

        showAddresses(ips)
        portInput.setText(port.toString())
        codeInput.setText(token)

        if (!WifiPerms.granted(this)) {
            pendingQr = "MCAM2|WIFI|$ssid|$pass|${ips.joinToString(",")}|$port|$token"
            wifiPermLauncher.launch(WifiPerms.required())
            return
        }

        setStatus("Подключаюсь к сети «$ssid»…")
        addLog("Сеть «$ssid», пароль: $pass")

        wifi?.connect(ssid, pass) { ok, message ->
            runOnUiThread {
                addLog(message)
                if (ok) {
                    setStatus("$message\nСоединяюсь с мастером…")
                    connectTcp(ips, port, token)
                } else {
                    setStatus("$message\n\nПароль сети: $pass\nКнопка «Открыть настройки Wi-Fi».")
                }
            }
        }
    }

    private fun checkAddresses() {
        val typed = parseIps(ipInput.text.toString())
        val list = if (typed.isNotEmpty()) typed else candidates
        val port = portInput.text.toString().trim().toIntOrNull() ?: 8756

        if (list.isEmpty()) {
            setStatus("Нечего проверять: сначала отсканируйте QR мастера.")
            return
        }

        setStatus("Проверяю адреса…")
        addLog("Проверка порта $port: ${list.joinToString(", ")}")

        Thread {
            for (ip in list) {
                val result = Ports.probe(ip, port, 2000)
                runOnUiThread { addLog("$ip:$port — $result") }
            }
            runOnUiThread { setStatus("Проверка закончена, смотрите журнал.") }
        }.start()
    }

    private fun connectTcp(ips: List<String>, port: Int, token: String) {
        client?.stop()

        val name = "${Build.MANUFACTURER} ${Build.MODEL}"
        addLog("Старт: ${ips.joinToString(", ")}:$port, код $token")

        client = SlaveClient(
            ips = ips,
            port = port,
            token = token,
            name = name,
            onState = { state, message ->
                runOnUiThread {
                    setStatus(message)
                    addLog("${state.name}: $message")
                }
            },
            onSyncTick = { ticks ->
                runOnUiThread { setStatus("Связь есть. Синхронизация, проб: $ticks") }
            },
            onCommand = { message -> onCommand(message) }
        ).also { it.start() }
    }

    private fun setStatus(text: String) {
        statusText.text = text
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 12) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        recorder.release()
        client?.stop()
        client = null
        wifi?.disconnect()
        wifi = null
    }
}
