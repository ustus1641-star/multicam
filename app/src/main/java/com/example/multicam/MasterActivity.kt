package com.example.multicam

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.MasterServer
import com.example.multicam.net.PeerInfo
import com.example.multicam.util.Hotspot
import com.example.multicam.util.Net
import com.example.multicam.util.Qr
import com.example.multicam.util.WifiPerms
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

    /** id телефона -> интервал смены ракурса в секундах */
    private val intervals = HashMap<String, Int>()

    private val rows = HashMap<String, View>()
    private var lastIds: List<String> = emptyList()
    private val logLines = ArrayList<String>()

    // данные текущего сеанса
    private var mode = ""
    private var currentIp: String? = null
    private var currentSsid: String? = null
    private var currentPass: String? = null

    private var pendingAction: (() -> Unit)? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val action = pendingAction
            pendingAction = null
            if (grants.values.all { it }) {
                action?.invoke()
            } else {
                addLog("Нет разрешения на Wi-Fi. Разрешите «Устройства поблизости» в настройках приложения.")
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

        findViewById<Button>(R.id.btnHotspot).setOnClickListener { createHotspot() }
        findViewById<Button>(R.id.btnLan).setOnClickListener { createLan() }
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { newCode() }

        ipText.text = "Нажмите «Создать свою сеть» — это работает без роутера и без интернета."
    }

    // ---------- режим 1: мастер создаёт свою сеть ----------

    private fun createHotspot() {
        if (!WifiPerms.granted(this)) {
            pendingAction = { createHotspot() }
            permissionLauncher.launch(WifiPerms.required())
            return
        }

        stopServer()
        hotspot?.stop()
        hotspot = null
        currentIp = null

        addLog("Создаю свою сеть…")
        ipText.text = "Создаю сеть, подождите 5–10 секунд…"

        val h = Hotspot(this)
        hotspot = h

        h.start { creds, error ->
            if (creds == null) {
                ipText.text = buildString {
                    append("Не удалось создать сеть: ")
                    append(error)
                    append("\n\nЧто можно сделать: включите Wi-Fi вручную и нажмите ещё раз, ")
                    append("либо используйте режим «Общий Wi-Fi».")
                }
                addLog("Сеть не создана: $error")
                return@start
            }
            publishHotspot(creds)
        }
    }

    private fun publishHotspot(creds: Hotspot.Creds) {
        Thread {
            var ip: String? = null
            for (i in 0 until 25) {
                ip = Net.hotspotIp()
                if (ip != null) break
                try {
                    Thread.sleep(200)
                } catch (_: InterruptedException) {
                }
            }

            val foundIp = ip
            runOnUiThread {
                if (foundIp == null) {
                    ipText.text = "Сеть «${creds.ssid}» создана, но адрес не определился.\n" +
                        "Нажмите «Создать свою сеть» ещё раз."
                    addLog("Сеть есть, адрес не найден")
                    return@runOnUiThread
                }

                mode = "WIFI"
                currentIp = foundIp
                currentSsid = creds.ssid
                currentPass = creds.pass
                token = randomToken()

                addLog("Сеть «${creds.ssid}» создана, адрес $foundIp")
                publishQr()
                startServer()
            }
        }.start()
    }

    // ---------- режим 2: общий Wi-Fi роутер ----------

    private fun createLan() {
        hotspot?.stop()
        hotspot = null

        val ip = Net.best()
        if (ip == null) {
            ipText.text = "Телефон не в Wi-Fi. Подключите его к сети роутера и нажмите «Общий Wi-Fi» ещё раз."
            qrImage.setImageDrawable(null)
            countText.text = "Подключено камер: 0"
            addLog("Нет Wi-Fi адреса")
            return
        }

        mode = "LAN"
        currentIp = ip
        currentSsid = null
        currentPass = null
        token = randomToken()

        addLog("Режим общего Wi-Fi, адрес $ip")
        publishQr()
        startServer()
    }

    // ---------- общее ----------

    private fun publishQr() {
        val ip = currentIp ?: return
        val payload = if (mode == "WIFI") {
            "MCAM2|WIFI|${currentSsid}|${currentPass}|$ip|$port|$token"
        } else {
            "MCAM2|LAN|$ip|$port|$token"
        }

        qrImage.setImageBitmap(Qr.bitmap(payload, 900))

        ipText.text = buildString {
            if (mode == "WIFI") {
                append("Режим: своя сеть (интернет не нужен)\n\n")
                append("Сеть: ${currentSsid}\n")
                append("Пароль: ${currentPass}\n")
            } else {
                append("Режим: общий Wi-Fi роутер\n\n")
            }
            append("Адрес: $ip\n")
            append("Порт: $port\n")
            append("Код сеанса: $token")
        }
    }

    private fun newCode() {
        if (currentIp == null) {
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
            onLog = { line -> runOnUiThread { addLog(line) } }
        ).also { it.start() }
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
        while (logLines.size > 8) logLines.removeAt(0)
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
        stopServer()
        hotspot?.stop()
        hotspot = null
    }
}
