package com.example.multicam

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.SlaveClient

class SlaveActivity : AppCompatActivity() {

    private var client: SlaveClient? = null
    private lateinit var statusText: TextView

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val raw = result.data?.getStringExtra(QrScanActivity.EXTRA_QR)
                if (!raw.isNullOrBlank()) connectByQr(raw)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_slave)

        statusText = findViewById(R.id.statusText)

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            scanLauncher.launch(Intent(this, QrScanActivity::class.java))
        }

        findViewById<Button>(R.id.btnDisconnect).setOnClickListener {
            client?.disconnect()
            client = null
            statusText.text = "Отключено"
        }
    }

    private fun connectByQr(raw: String) {
        val parts = raw.split("|")
        if (parts.size != 4 || parts[0] != "MCAM1") {
            statusText.text = "Это не код MultiCam. Отсканируйте QR с экрана мастера."
            return
        }

        val ip = parts[1]
        val port = parts[2].toIntOrNull() ?: 8756
        val token = parts[3]
        val name = "${Build.MANUFACTURER} ${Build.MODEL}"

        client?.disconnect()
        client = SlaveClient(
            onState = { _, message -> runOnUiThread { statusText.text = message } },
            onSyncTick = { ticks ->
                runOnUiThread { statusText.text = "Связь есть. Синхронизация, проб: $ticks" }
            }
        ).also { it.connect(ip, port, token, name) }
    }

    override fun onDestroy() {
        super.onDestroy()
        client?.disconnect()
        client = null
    }
}
