package com.example.multicam

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Api
import com.example.multicam.net.Peer
import com.example.multicam.net.Session
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Настройка съёмки (мастер): код сеанса, номера камер, ориентация, зум,
 * звук, смена видов. Отсюда — на экран съёмки.
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var logText: TextView
    private lateinit var secVal: TextView
    private lateinit var orderInput: EditText
    private lateinit var timelineBox: LinearLayout
    private lateinit var totalText: TextView

    private val logLines = ArrayList<String>()

    private var session: Session? = null
    private var code: String = ""
    private var creating = false

    private var lastPeers: List<Peer> = emptyList()
    private var nums: Map<String, Int> = emptyMap()

    private var landscape = false
    private var zoomRatio = 1f
    private var audioOnlyMaster = false
    private var stepSeconds = 3

    private val colorByNumber = arrayOf(
        0xFFFC7754.toInt(), 0xFFF24692.toInt(), 0xFFBC3DCA.toInt(),
        0xFFF8C070.toInt(), 0xFF7FD1AE.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        codeText = findViewById(R.id.codeText)
        statusText = findViewById(R.id.statusText)
        peersBox = findViewById(R.id.peersBox)
        logText = findViewById(R.id.logText)
        secVal = findViewById(R.id.secVal)
        orderInput = findViewById(R.id.orderInput)
        timelineBox = findViewById(R.id.timelineBox)
        totalText = findViewById(R.id.totalText)

        setupOrientation()
        setupZoom()
        setupSound()
        setupScenario()

        findViewById<Button>(R.id.btnOpenShoot).setOnClickListener { openShoot() }

        orderInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { renderTimeline() }
        })
        renderTimeline()
        updateSecLabel()

        createSession()
    }

    // ---------- настройки ----------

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

    private fun setupSound() {
        findViewById<Button>(R.id.btnSoundAll).setOnClickListener {
            audioOnlyMaster = false
            markSeg(R.id.btnSoundAll, R.id.btnSoundMaster)
        }
        findViewById<Button>(R.id.btnSoundMaster).setOnClickListener {
            audioOnlyMaster = true
            markSeg(R.id.btnSoundMaster, R.id.btnSoundAll)
        }
        markSeg(R.id.btnSoundAll, R.id.btnSoundMaster)
    }

    private fun setupScenario() {
        findViewById<Button>(R.id.btnSecMinus).setOnClickListener {
            if (stepSeconds > 1) stepSeconds--
            updateSecLabel()
        }
        findViewById<Button>(R.id.btnSecPlus).setOnClickListener {
            if (stepSeconds < 60) stepSeconds++
            updateSecLabel()
        }
    }

    private fun updateSecLabel() {
        secVal.text = "$stepSeconds сек"
        renderTimeline()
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

    // ---------- сценарий ----------

    private fun renderTimeline() {
        val parts = orderInput.text.toString().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        timelineBox.removeAllViews()

        for (part in parts) {
            val n = part.toIntOrNull() ?: 1
            val color = colorByNumber[(n - 1).coerceAtLeast(0) % colorByNumber.size]

            val cell = TextView(this)
            cell.text = n.toString()
            cell.gravity = Gravity.CENTER
            cell.setTextColor(0xFF2B0F22.toInt())
            cell.textSize = 13f
            cell.setTypeface(null, android.graphics.Typeface.BOLD)
            cell.setBackgroundColor(color)
            cell.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            timelineBox.addView(cell)
        }

        totalText.text = "Всего: ${parts.size * stepSeconds} сек"
    }

    // ---------- сеанс ----------

    private fun createSession() {
        if (creating) return
        creating = true
        statusText.text = "Создаю сеанс…"

        thread(name = "mcam-create") {
            try {
                val json = Api.get(
                    mapOf(
                        "action" to "create",
                        "id" to DeviceId.get(this),
                        "name" to MainActivity.deviceName()
                    )
                )
                val newCode = json.getString("code")

                runOnUiThread {
                    creating = false
                    code = newCode
                    codeText.text = newCode
                    startSession(newCode)
                    addLog("Сеанс создан, код $newCode")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    creating = false
                    statusText.text = "Сервер не ответил: ${e.message}"
                    addLog("Ошибка: ${e.message}")
                }
            }
        }
    }

    private fun startSession(codeValue: String) {
        val s = Session(
            code = codeValue,
            role = "master",
            name = MainActivity.deviceName(),
            id = DeviceId.get(this),
            onPeers = { peers, myOffset, rtt ->
                statusText.text = "Сеанс $codeValue · ${peers.size} телеф. · RTT %.0f мс".format(rtt)
                lastPeers = peers
                nums = PeersView.defaultNums(peers, nums)

                val s2 = session
                if (s2 != null && s2.nums.isNotEmpty()) nums = s2.nums

                PeersView.render(peersBox, peers, DeviceId.get(this), myOffset, nums) { peer, current ->
                    cycleNumber(peer, current)
                }
            },
            onStatus = { ok, message ->
                if (!ok) statusText.text = "Нет связи: $message"
            }
        )
        session = s
        s.start()
    }

    private fun cycleNumber(peer: Peer, current: Int) {
        val maxNum = lastPeers.size.coerceAtLeast(1)
        val next = PeersView.nextNum(current, maxNum)

        val updated = HashMap<String, Int>(nums)
        updated[peer.id] = next
        nums = updated

        PeersView.render(peersBox, lastPeers, DeviceId.get(this), 0.0, nums) { p, c ->
            cycleNumber(p, c)
        }
        addLog("${peer.name} → камера №$next")

        val map = JSONObject()
        for ((key, value) in updated) map.put(key, value)

        val codeValue = code
        thread {
            try {
                Api.get(
                    mapOf(
                        "action" to "numbers",
                        "code" to codeValue,
                        "id" to DeviceId.get(this),
                        "nums" to map.toString()
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    // ---------- съёмка ----------

    private fun openShoot() {
        if (code.isEmpty()) {
            statusText.text = "Сеанс ещё не создан"
            return
        }
        session?.stop()
        session = null

        val masterNumber = nums[DeviceId.get(this)] ?: 1
        val views = Uploader.viewsFromOrder(orderInput.text.toString(), stepSeconds, masterNumber)

        startActivity(
            ShootActivity.intent(
                this,
                code = code,
                role = "master",
                audioMode = if (audioOnlyMaster) "master" else "all",
                landscape = landscape,
                zoom = zoomRatio,
                views = views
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
        if (session == null && code.isNotEmpty()) startSession(code)
    }

    override fun onDestroy() {
        super.onDestroy()
        session?.stop()
        session = null
    }
}
