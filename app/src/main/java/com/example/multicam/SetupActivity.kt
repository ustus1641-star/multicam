package com.example.multicam

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.Api
import com.example.multicam.net.Peer
import com.example.multicam.net.Session
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Настройка съёмки (мастер): код, название ролика, номера камер, ориентация,
 * зум, звук, «Виды» (камера X включается на N секунде и показывается M секунд).
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var viewsBox: LinearLayout
    private lateinit var stripBox: LinearLayout
    private lateinit var sumText: TextView
    private lateinit var clipName: EditText
    private lateinit var logText: TextView

    private val logLines = ArrayList<String>()

    private var session: Session? = null
    private var code = ""
    private var creating = false

    private var lastPeers: List<Peer> = emptyList()
    private var nums: Map<String, Int> = emptyMap()

    /** Секунда включения и длительность для каждой камеры (по номеру камеры). */
    private val viewAt = HashMap<Int, Int>()
    private val viewDur = HashMap<Int, Int>()
    private val viewOn = HashMap<Int, Boolean>()

    private var landscape = false
    private var zoomRatio = 1f
    private var audioOnlyMaster = false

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
        viewsBox = findViewById(R.id.viewsBox)
        stripBox = findViewById(R.id.stripBox)
        sumText = findViewById(R.id.sumText)
        clipName = findViewById(R.id.clipName)
        logText = findViewById(R.id.logText)

        setupOrientation()
        setupZoom()
        setupSound()

        findViewById<Button>(R.id.btnOpenShoot).setOnClickListener { openShoot() }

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

    // ---------- «Виды» ----------

    private fun myNumber(): Int = nums[DeviceId.get(this)] ?: 1

    /** Перерисовать карточки камер: главная — фон, остальные со секундами включения. */
    private fun renderViews() {
        viewsBox.removeAllViews()
        val inflater = LayoutInflater.from(this)

        // карточка главной камеры
        val head = TextView(this)
        head.text = "Камера ${myNumber()} — главная, работает всё время (фон)"
        head.textSize = 13f
        head.setTextColor(0xFFF9E4C7.toInt())
        head.setPadding(0, 8, 0, 2)
        viewsBox.addView(head)

        val numbers = nums.values.distinct().sorted()
        val others = numbers.filter { it != myNumber() }

        for (num in others) {
            if (!viewAt.containsKey(num)) viewAt[num] = 7 + (num - 2) * 8
            if (!viewDur.containsKey(num)) viewDur[num] = 2
            if (!viewOn.containsKey(num)) viewOn[num] = true

            val card = inflater.inflate(R.layout.item_viewcard, viewsBox, false)
            card.findViewById<TextView>(R.id.vcNum).text = num.toString()
            card.findViewById<TextView>(R.id.vcName).text = "Камера $num"
            val atText = card.findViewById<TextView>(R.id.vcAt)
            val durText = card.findViewById<TextView>(R.id.vcDur)
            val close = card.findViewById<TextView>(R.id.vcClose)

            atText.text = "${viewAt[num]} сек"
            durText.text = "${viewDur[num]} сек"
            close.text = if (viewOn[num] == true) "выкл" else "вкл"

            card.findViewById<Button>(R.id.vcAtMinus).setOnClickListener {
                viewAt[num] = ((viewAt[num] ?: 0) - 1).coerceAtLeast(0)
                renderViews()
            }
            card.findViewById<Button>(R.id.vcAtPlus).setOnClickListener {
                viewAt[num] = ((viewAt[num] ?: 0) + 1).coerceAtMost(600)
                renderViews()
            }
            card.findViewById<Button>(R.id.vcDurMinus).setOnClickListener {
                viewDur[num] = ((viewDur[num] ?: 1) - 1).coerceAtLeast(1)
                renderViews()
            }
            card.findViewById<Button>(R.id.vcDurPlus).setOnClickListener {
                viewDur[num] = ((viewDur[num] ?: 1) + 1).coerceAtMost(10)
                renderViews()
            }
            close.setOnClickListener {
                viewOn[num] = !(viewOn[num] ?: true)
                renderViews()
            }
            viewsBox.addView(card)
        }

        renderStrip()
    }

    /** Полоска: фон — главная камера, метки — вставки других камер. */
    private fun renderStrip() {
        stripBox.removeAllViews()

        val active = viewOn.filter { it.value }.keys.sorted()
        val maxEnd = active.maxOfOrNull { (viewAt[it] ?: 0) + (viewDur[it] ?: 0) } ?: 20
        val scale = (maxEnd + 6).coerceAtLeast(10)

        val bg = View(this)
        bg.setBackgroundColor(colorByNumber[0])
        bg.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        stripBox.addView(bg)

        if (active.isEmpty()) {
            sumText.text = "Вставок нет — всё время главная камера"
        } else {
            val parts = active.joinToString(" · ") { num ->
                "камера $num — с ${viewAt[num]}-й на ${viewDur[num]} сек"
            }
            sumText.text = parts
        }

        stripBox.post {
            val w = stripBox.width
            if (w <= 0) return@post
            for (num in active) {
                val m = TextView(this)
                m.text = num.toString()
                m.textSize = 9f
                m.gravity = android.view.Gravity.CENTER
                m.setTextColor(0xFF2B0F22.toInt())
                m.setBackgroundColor(colorByNumber[(num - 1).coerceAtLeast(0) % colorByNumber.size])
                val at = viewAt[num] ?: 0
                val dur = viewDur[num] ?: 1
                val lp = LinearLayout.LayoutParams(
                    (w * dur / scale).coerceAtLeast(8), LinearLayout.LayoutParams.MATCH_PARENT
                )
                lp.leftMargin = (w * at / scale).toInt()
                m.layoutParams = lp
                stripBox.addView(m)
            }
        }
    }

    /** Сформировать JSON вставок для сборки: [{at, dur, cam}]. */
    private fun viewsJson(): String {
        val arr = JSONArray()
        for (num in viewOn.filter { it.value }.keys.sorted()) {
            val o = JSONObject()
            o.put("at", viewAt[num] ?: 0)
            o.put("dur", viewDur[num] ?: 2)
            o.put("cam", num)
            arr.put(o)
        }
        return arr.toString()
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
                renderViews()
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
        renderViews()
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
        // команда всем телефонам: открыть экран съёмки
        val myId = DeviceId.get(this)
        thread {
            try {
                Api.get(
                    mapOf(
                        "action" to "command",
                        "code" to code,
                        "id" to myId,
                        "type" to "open_shoot",
                        "startAt" to "0",
                        "take" to "0",
                        "audio" to "all"
                    ),
                    timeoutMs = 15000
                )
            } catch (_: Exception) {
            }
        }

        session?.stop()
        session = null

        startActivity(
            ShootActivity.intent(
                this,
                code = code,
                role = "master",
                audioMode = if (audioOnlyMaster) "master" else "all",
                landscape = landscape,
                zoom = zoomRatio,
                views = viewsJson()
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
