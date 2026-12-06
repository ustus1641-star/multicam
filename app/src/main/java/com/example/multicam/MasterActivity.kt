package com.example.multicam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.multicam.net.MasterServer
import com.example.multicam.net.PeerInfo
import com.example.multicam.record.CamRecorder
import com.example.multicam.util.Hotspot
import com.example.multicam.util.Net
import com.example.multicam.util.Ports
import com.example.multicam.util.Qr
import com.example.multicam.util.WifiPerms
import org.json.JSONObject
import java.security.SecureRandom

class MasterActivity : AppCompatActivity() {

    private val port = 8756
    private var token = ""
    private var server: MasterServer? = null
    private var hotspot: Hotspot? = null

    private lateinit var qrImage: ImageView
    private lateinit var ipText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var recStatus: TextView
    private lateinit var recorder: CamRecorder

    private val intervals = HashMap<String, Int>()
    private val rows = HashMap<String, View>()
    private var lastIds: List<String> = emptyList()

    private val logLines = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())

    private var mode = ""
    private var candidateIps: List<String> = emptyList()
    private var currentSsid: String? = null
    private var currentPass: String? = null

    private var cameraReady = false
    private var takeNumber = 0
    private var recordingOn = false

    private var pendingWifiAction: (() -> Unit)? = null

    private val cameraPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants[Manifest.permission.CAMERA] == true) {
                startCamera()
            } else {
                recStatus.text = "Без разрешения на камеру запись невозможна."
                addLog("Камера запрещена. Настройки → Приложения → MultiCam → Разрешения → Камера")
            }
        }

    private val wifiPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val action = pendingWifiAction
            pendingWifiAction = null
            if (grants.values.all { it }) {
                action?.invoke()
            } else {
                addLog("Нужны разрешения: ${WifiPerms.missing(this)}")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_master)

        qrImage = findViewById(R.id.qrImage)
        ipText = findViewById(R.id.ipText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        recStatus = findViewById(R.id.recStatus)

        recorder = CamRecorder(this, this, findViewById(R.id.previewView))
        recorder.onInfo = { line -> addLog(line); recStatus.text = line }
        recorder.onError = { line -> addLog(line); recStatus.text = line }
        recorder.onFinished = { file ->
            if (file != null) recStatus.text = "Готово: ${file.name}"
        }

        findViewById<Button>(R.id.btnRecord).setOnClickListener { startAll() }
        findViewById<Button>(R.id.btnStopRecord).setOnClickListener { stopAll() }
        findViewById<Button>(R.id.btnHotspot).setOnClickListener { createHotspot() }
        findViewById<Button>(R.id.btnLan).setOnClickListener { createLan() }
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { newCode() }

        ipText.text = "1) Создайте сеть  2) Камеры сканируют QR  3) Нажмите «Начать запись»"

        requestCamera()
    }

    // ---------- камера ----------

    private fun requestCamera() {
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }

        if (need.isEmpty()) {
            startCamera()
        } else {
            cameraPermLauncher.launch(need.toTypedArray())
        }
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

    // ---------- запись ----------

    private fun startAll() {
        if (!cameraReady) {
            addLog("Камера не готова, запись не начата")
            recStatus.text = "Камера не готова"
            return
        }

        takeNumber++
        val delay = 1500L
        val take = takeNumber

        val command = JSONObject()
            .put("type", "record_start")
            .put("delayMs", delay)
            .put("take", take)

        val sent = server?.broadcast(command) ?: 0
        addLog("Дубль $take: команда записи отправлена камерам ($sent)")

        main.postDelayed({
            val file = recorder.startRecording("master_t$take")
            recordingOn = file != null
            recStatus.text = if (recordingOn) "● ИДЁТ ЗАПИСЬ, дубль $take" else "Запись не началась"
        }, delay)
    }

    private fun stopAll() {
        server?.broadcast(JSONObject().put("type", "record_stop"))
        recorder.stopRecording()
        recordingOn = false
        addLog("Команда остановки отправлена")
    }

    // ---------- сеть ----------

    private fun createHotspot() {
        if (!WifiPerms.granted(this)) {
            pendingWifiAction = { createHotspot() }
            wifiPermLauncher.launch(WifiPerms.required())
            return
        }

        stopServer()
        hotspot?.stop()
        hotspot = null
        candidateIps = emptyList()

        addLog("Создаю свою сеть…")
        ipText.text = "Создаю сеть, подождите 5–10 секунд…"

        val h = Hotspot(this)
        hotspot = h

        h.start { creds, error ->
            if (creds == null) {
                ipText.text = "Не удалось создать сеть: $error\nПопробуйте режим «Общий Wi-Fi роутер»."
                addLog("Сеть не создана: $error")
                return@start
            }
            publishHotspot(creds)
        }
    }

    private fun publishHotspot(creds: Hotspot.Creds) {
        addLog("Сеть «${creds.ssid}» создана, пароль «${creds.pass}»")

        Thread {
            var list: List<String> = emptyList()
            for (i in 0 until 30) {
                list = Net.candidatesForAp()
                if (list.isNotEmpty()) break
                try {
                    Thread.sleep(200)
                } catch (_: InterruptedException) {
                }
            }

            val found = list
            runOnUiThread {
                addLog("Адреса телефона:\n${Net.dump()}")

                if (found.isEmpty()) {
                    ipText.text = "Сеть создана, но адрес не определился. Нажмите кнопку ещё раз."
                    addLog("Адреса не найдены")
                    return@runOnUiThread
                }

                mode = "WIFI"
                candidateIps = found
                currentSsid = creds.ssid
                currentPass = creds.pass
                token = randomToken()

                addLog("Адрес для камер: ${found.first()}")
                publishQr()
                startServer()
            }
        }.start()
    }

    private fun createLan() {
        if (!WifiPerms.granted(this)) {
            pendingWifiAction = { createLan() }
            wifiPermLauncher.launch(WifiPerms.required())
            return
        }

        hotspot?.stop()
        hotspot = null

        addLog("Все адреса телефона:\n${Net.dump()}")

        val list = Net.candidatesForLan()
        if (list.isEmpty()) {
            ipText.text = "У телефона нет адреса в Wi-Fi. Подключите к роутеру и нажмите снова."
            qrImage.setImageDrawable(null)
            countText.text = "Подключено камер: 0"
            addLog("Нет Wi-Fi адреса")
            return
        }

        mode = "LAN"
        candidateIps = list
        currentSsid = null
        currentPass = null
        token = randomToken()

        addLog("Режим общего Wi-Fi, адрес ${list.first()}")
        publishQr()
        startServer()
    }

    private fun publishQr() {
        if (candidateIps.isEmpty()) return
        val ips = candidateIps.take(4).joinToString(",")

        val payload = if (mode == "WIFI") {
            "MCAM2|WIFI|${currentSsid}|${currentPass}|$ips|$port|$token"
        } else {
            "MCAM2|LAN|$ips|$port|$token"
        }

        qrImage.setImageBitmap(Qr.bitmap(payload, 900))

        ipText.text = buildString {
            if (mode == "WIFI") {
                append("Режим: своя сеть\n\nСеть: ${currentSsid}\nПароль: ${currentPass}\n")
            } else {
                append("Режим: общий Wi-Fi роутер\n\n")
            }
            append("Адрес: ${candidateIps.first()}\n")
            if (candidateIps.size > 1) {
                append("Ещё адреса: ${candidateIps.drop(1).joinToString(", ")}\n")
            }
            append("Порт: $port\nКод сеанса: $token")
        }
    }

    private fun newCode() {
        if (candidateIps.isEmpty()) {
            addLog("Сначала создайте сеть")
            return
        }
        token = randomToken()
        addLog("Новый код сеанса: $token")
        publishQr()
        startServer()
    }

    private fun startServer() {
        stopServer()
        server = MasterServer(
            port = port,
            token = token,
            onPeersChanged = { peers -> runOnUiThread { renderPeers(peers) } },
            onLog = { line -> runOnUiThread { addLog(line) } },
            onMessage = { peer, message -> runOnUiThread { onRemoteMessage(peer, message) } }
        ).also { it.start() }

        Thread {
            try {
                Thread.sleep(300)
            } catch (_: InterruptedException) {
            }
            val check = Ports.probe("127.0.0.1", port, 1500)
            runOnUiThread { addLog("Самопроверка порта $port: $check") }
        }.start()
    }

    private fun onRemoteMessage(peer: PeerInfo, message: JSONObject) {
        when (message.optString("type")) {
            "record_ack" ->
                addLog("${peer.name}: принял команду записи (дубль ${message.optInt("take")})")

            "record_done" ->
                addLog("${peer.name}: файл ${message.optString("file")} (${message.optLong("kb")} КБ)")

            "record_error" ->
                addLog("${peer.name}: ошибка записи — ${message.optString("message")}")

            else -> addLog("${peer.name}: ${message.optString("type")}")
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        rows.clear()
        lastIds = emptyList()
        peersBox.removeAllViews()
        countText.text = "Подключено камер: 0"
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 16) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    private fun renderPeers(peers: List<PeerInfo>) {
        countText.text = "Подключено камер: ${peers.size}"

        val ids = peers.map { it.id }
        if (ids != lastIds) {
            lastIds = ids
            rows.clear()
            peersBox.removeAllViews()

            for (peer in peers) {
                val row = layoutInflater.inflate(R.layout.item_peer, peersBox, false)
                val field = row.findViewById<EditText>(R.id.peerInterval)
                field.setText((intervals[peer.id] ?: 10).toString())
                field.setOnFocusChangeListener { _, hasFocus ->
                    if (!hasFocus) saveInterval(peer.id, field)
                }
                peersBox.addView(row)
                rows[peer.id] = row
            }
        }

        for (peer in peers) {
            val row = rows[peer.id] ?: continue
            row.findViewById<TextView>(R.id.peerName).text = peer.name
            row.findViewById<TextView>(R.id.peerOffset).text =
                "offset ${"%.1f".format(peer.offsetMs)} мс  ·  RTT ${"%.0f".format(peer.rttMs)} мс"
        }
    }

    private fun saveInterval(id: String, field: EditText) {
        val value = field.text.toString().toIntOrNull() ?: return
        if (value in 1..3600) intervals[id] = value
    }

    private fun randomToken(): String {
        val bytes = ByteArray(3)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        recorder.release()
        stopServer()
        hotspot?.stop()
        hotspot = null
    }
}
