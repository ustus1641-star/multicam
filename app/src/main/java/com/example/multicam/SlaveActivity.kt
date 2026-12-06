package com.example.multicam

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.SlaveClient
import com.example.multicam.util.WifiConnect
import com.example.multicam.util.WifiPerms

class SlaveActivity : AppCompatActivity() {

    private var client: SlaveClient? = null
    private var wifi: WifiConnect? = null

    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var ipInput: EditText
    private lateinit var portInput: EditText
    private lateinit var codeInput: EditText

    private val logLines = ArrayList<String>()

    private var pendingQr: String? = null

    private val wifiPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val raw = pendingQr
            pendingQr = null
            if (grants.values.all { it } && raw != null) {
                connectByQr(raw)
            } else if (raw != null) {
                setStatus(
                    "Без разрешения «Устройства поблизости» подключиться к сети мастера нельзя.\n" +
                        "Разрешите его в настройках приложения или введите адрес и код вручную."
                )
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
        ipInput = findViewById(R.id.ipInput)
        portInput = findViewById(R.id.portInput)
        codeInput = findViewById(R.id.codeInput)

        portInput.setText("8756")
        wifi = WifiConnect(this)

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            scanLauncher.launch(Intent(this, QrScanActivity::class.java))
        }

        findViewById<Button>(R.id.btnConnect).setOnClickListener {
            val ip = ipInput.text.toString().trim()
            val port = portInput.text.toString().trim().toIntOrNull() ?: 8756
            val token = codeInput.text.toString().trim().uppercase()

            if (ip.isEmpty() || token.isEmpty()) {
                setStatus("Введите адрес и код сеанса — они написаны под QR-кодом на мастере.")
                return@setOnClickListener
            }
            connectTcp(ip, port, token)
        }

        findViewById<Button>(R.id.btnDisconnect).setOnClickListener {
            client?.stop()
            client = null
            wifi?.disconnect()
            setStatus("Отключено")
        }
    }

    private fun connectByQr(raw: String) {
        val p = raw.split("|")
        when {
            // старый формат: MCAM1|ip|port|token
            p.size == 4 && p[0] == "MCAM1" -> connectTcp(p[1], p[2].toIntOrNull() ?: 8756, p[3])

            // общий Wi-Fi: MCAM2|LAN|ip|port|token
            p.size == 5 && p[0] == "MCAM2" && p[1] == "LAN" ->
                connectTcp(p[2], p[3].toIntOrNull() ?: 8756, p[4])

            // своя сеть мастера: MCAM2|WIFI|ssid|pass|ip|port|token
            p.size == 7 && p[0] == "MCAM2" && p[1] == "WIFI" ->
                connectWifi(p[2], p[3], p[4], p[5].toIntOrNull() ?: 8756, p[6])

            else -> setStatus("Неизвестный код. Отсканируйте QR-код с экрана мастера (версия 0.3).")
        }
    }

    private fun connectWifi(ssid: String, pass: String, ip: String, port: Int, token: String) {
        ipInput.setText(ip)
        portInput.setText(port.toString())
        codeInput.setText(token)

        if (!WifiPerms.granted(this)) {
            pendingQr = "MCAM2|WIFI|$ssid|$pass|$ip|$port|$token"
            wifiPermLauncher.launch(WifiPerms.required())
            return
        }

        setStatus("Подключаюсь к сети «$ssid»…")
        addLog("Сеть «$ssid», адрес мастера $ip:$port")

        wifi?.connect(ssid, pass) { ok, message ->
            runOnUiThread {
                addLog(message)
                if (ok) {
                    setStatus("$message\nСоединяюсь с мастером…")
                    connectTcp(ip, port, token)
                } else {
                    setStatus(
                        "$message\n\nПроверьте, что на мастере нажата кнопка «Создать свою сеть» " +
                            "и QR-код свежий."
                    )
                }
            }
        }
    }

    private fun connectTcp(ip: String, port: Int, token: String) {
        client?.stop()

        val name = "${Build.MANUFACTURER} ${Build.MODEL}"
        addLog("Старт: $ip:$port, код $token")

        client = SlaveClient(
            ip = ip,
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
                runOnUiThread {
                    setStatus("Связь есть. Синхронизация, проб: $ticks")
                }
            }
        ).also { it.start() }
    }

    private fun setStatus(text: String) {
        statusText.text = text
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 10) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    override fun onDestroy() {
        super.onDestroy()
        client?.stop()
        client = null
        wifi?.disconnect()
        wifi = null
    }
}
