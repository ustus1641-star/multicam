package com.example.multicam

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Session
import java.util.UUID

class CameraActivity : AppCompatActivity() {

    private val id: String = UUID.randomUUID().toString().substring(0, 8)
    private var session: Session? = null

    private lateinit var codeInput: EditText
    private lateinit var statusText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView

    private val logLines = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        codeInput = findViewById(R.id.codeInput)
        statusText = findViewById(R.id.statusText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)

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
        session?.leave()
        session?.stop()
        session = null
    }
}
