package com.example.multicam

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Session

class CameraActivity : AppCompatActivity() {

    private lateinit var codeInput: EditText
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var btnOrient: Button
    private lateinit var btnOpenShoot: Button

    private val logLines = ArrayList<String>()

    private var session: Session? = null
    private var connectedCode: String? = null
    private var landscape = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        codeInput = findViewById(R.id.codeInput)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        btnOrient = findViewById(R.id.btnOrient)
        btnOpenShoot = findViewById(R.id.btnOpenShoot)

        btnOrient.setOnClickListener {
            landscape = !landscape
            updateOrientButton()
        }
        updateOrientButton()

        findViewById<Button>(R.id.btnJoin).setOnClickListener { join() }

        btnOpenShoot.setOnClickListener {
            val code = connectedCode
            if (code == null) {
                statusText.text = "Сначала подключитесь по коду"
                return@setOnClickListener
            }
            session?.stop()
            session = null
            startActivity(
                ShootActivity.intent(
                    this,
                    code = code,
                    role = "cam",
                    landscape = landscape
                )
            )
        }

        findViewById<Button>(R.id.btnLeave).setOnClickListener {
            session?.leave()
            session?.stop()
            session = null
            connectedCode = null
            btnOpenShoot.isEnabled = false
            statusText.text = "Вы вышли из сеанса"
            countText.text = "В сеансе: 0"
            peersBox.removeAllViews()
            addLog("Выход по кнопке")
        }
    }

    private fun updateOrientButton() {
        btnOrient.text = if (landscape) "Ориентация: горизонтально" else "Ориентация: вертикально"
    }

    private fun join() {
        val code = codeInput.text.toString().trim()

        if (code.length != 6) {
            statusText.text = "Код должен быть из 6 цифр — посмотрите на экране мастера"
            return
        }

        session?.leave()
        session?.stop()

        val s = Session(
            code = code,
            role = "cam",
            name = MainActivity.deviceName(),
            id = DeviceId.get(this),
            onPeers = { peers, myOffset, rtt ->
                countText.text = "В сеансе: ${peers.size}"
                statusText.text = "Сеанс $code · RTT %.0f мс".format(rtt)
                PeersView.render(peersBox, peers, DeviceId.get(this), myOffset)
                if (peers.isNotEmpty()) {
                    connectedCode = code
                    btnOpenShoot.isEnabled = true
                }
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Ожидание: $message"
                addLog((if (ok) "ok  " else "нет ") + message)
            }
        )
        session = s
        s.start()

        statusText.text = "Подключаюсь…"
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
