package com.example.multicam

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Session

/**
 * Настройка у камеры: вход по коду, свой номер, ориентация и зум.
 * Сценарий и звук задаёт мастер.
 */
class CameraActivity : AppCompatActivity() {

    private lateinit var codeInput: EditText
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var joinBox: View
    private lateinit var setupBox: View
    private lateinit var myNum: TextView
    private lateinit var myNumTitle: TextView

    private val logLines = ArrayList<String>()

    private var session: Session? = null
    private var connectedCode: String = ""

    private var landscape = false
    private var zoomRatio = 1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        codeInput = findViewById(R.id.codeInput)
        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)
        joinBox = findViewById(R.id.joinBox)
        setupBox = findViewById(R.id.setupBox)
        myNum = findViewById(R.id.myNum)
        myNumTitle = findViewById(R.id.myNumTitle)

        findViewById<Button>(R.id.btnJoin).setOnClickListener { join() }
        findViewById<Button>(R.id.btnLeave).setOnClickListener { leave() }

        setupOrientation()
        setupZoom()

        findViewById<Button>(R.id.btnOpenShoot).setOnClickListener { openShoot() }
    }

    private fun setupOrientation() {
        findViewById<Button>(R.id.btnVert).setOnClickListener {
            landscape = false
            markSeg(R.id.btnVert, R.id.btnHoriz)
        }
        findViewById<Button>(R.id.btnHoriz).setOnClickListener {
            landscape = true
            markSeg(R.id.btnHoriz, R.id.btnVert)
        }
        markSeg(R.id.btnVert, R.id.btnHoriz)
    }

    private fun setupZoom() {
        findViewById<Button>(R.id.btnZ1).setOnClickListener { zoomRatio = 1f; markZoom(R.id.btnZ1) }
        findViewById<Button>(R.id.btnZ2).setOnClickListener { zoomRatio = 2f; markZoom(R.id.btnZ2) }
        findViewById<Button>(R.id.btnZ3).setOnClickListener { zoomRatio = 3f; markZoom(R.id.btnZ3) }
        findViewById<Button>(R.id.btnZ6).setOnClickListener { zoomRatio = 6f; markZoom(R.id.btnZ6) }
        findViewById<Button>(R.id.btnZPortrait).setOnClickListener {
            zoomRatio = 2f
            landscape = false
            markSeg(R.id.btnVert, R.id.btnHoriz)
            markZoom(R.id.btnZPortrait)
        }
        markZoom(R.id.btnZ1)
    }

    private fun markSeg(onId: Int, offId: Int) {
        findViewById<Button>(onId).setBackgroundResource(R.drawable.bg_btn_grad)
        findViewById<Button>(onId).setTextColor(0xFF2B0F22.toInt())
        findViewById<Button>(offId).setBackgroundResource(R.drawable.bg_card)
        findViewById<Button>(offId).setTextColor(0xFFF9E4C7.toInt())
    }

    private fun markZoom(onId: Int) {
        val ids = listOf(R.id.btnZ1, R.id.btnZ2, R.id.btnZ3, R.id.btnZ6, R.id.btnZPortrait)
        for (id in ids) {
            val b = findViewById<Button>(id)
            if (id == onId) {
                b.setBackgroundResource(R.drawable.bg_btn_grad)
                b.setTextColor(0xFF2B0F22.toInt())
            } else {
                b.setBackgroundResource(R.drawable.bg_card)
                b.setTextColor(0xFFF9E4C7.toInt())
            }
        }
    }

    private fun join() {
        val entered = codeInput.text.toString().trim()

        if (entered.length != 6) {
            statusText.text = "Код должен быть из 6 цифр — посмотрите на экране мастера"
            return
        }

        session?.stop()

        val s = Session(
            code = entered,
            role = "cam",
            name = MainActivity.deviceName(),
            id = DeviceId.get(this),
            onPeers = { peers, myOffset, rtt ->
                statusText.text = "Сеанс $entered · на связи · RTT %.0f мс".format(rtt)

                val my = peers.firstOrNull { it.id == DeviceId.get(this) }
                val number = session?.nums?.get(DeviceId.get(this)) ?: 2

                myNum.text = number.toString()
                myNumTitle.text = "Вы — камера №$number"

                if (peers.isNotEmpty()) {
                    connectedCode = entered
                    joinBox.visibility = View.GONE
                    setupBox.visibility = View.VISIBLE
                }
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Ожидание: $message"
                addLog((if (ok) "ok  " else "нет ") + message)
            }
        )
        s.onCommand = { cmd ->
            if (cmd.optString("type") == "open_shoot") {
                runOnUiThread { openShootFromMaster() }
            }
        }
        session = s
        s.start()

        statusText.text = "Подключаюсь…"
    }

    private fun leave() {
        session?.leave()
        session?.stop()
        session = null
        connectedCode = ""
        joinBox.visibility = View.VISIBLE
        setupBox.visibility = View.GONE
        statusText.text = "Вы вышли из сеанса"
        addLog("Выход")
    }

    /** Мастер нажал «Открыть экран съёмки» — переходим сами. */
    private fun openShootFromMaster() {
        if (connectedCode.isEmpty()) return
        session?.stop()
        session = null

        startActivity(
            ShootActivity.intent(
                this,
                code = connectedCode,
                role = "cam",
                landscape = landscape,
                zoom = zoomRatio
            )
        )
    }

    private fun openShoot() {
        if (connectedCode.isEmpty()) {
            statusText.text = "Сначала подключитесь по коду"
            return
        }
        session?.stop()
        session = null

        startActivity(
            ShootActivity.intent(
                this,
                code = connectedCode,
                role = "cam",
                landscape = landscape,
                zoom = zoomRatio
            )
        )
    }

    private fun addLog(line: String) {
        logLines.add(line)
        while (logLines.size > 6) logLines.removeAt(0)
        logText.text = logLines.joinToString("\n")
    }

    override fun onResume() {
        super.onResume()
        if (connectedCode.isNotEmpty() && session == null) {
            codeInput.setText(connectedCode)
            join()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        session?.stop()
        session = null
    }
}
