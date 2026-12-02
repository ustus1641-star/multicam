package com.example.multicam

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.multicam.net.MasterServer
import com.example.multicam.net.PeerInfo
import com.example.multicam.util.Net
import com.example.multicam.util.Qr
import java.security.SecureRandom

class MasterActivity : AppCompatActivity() {

    private val port = 8756
    private var token = ""
    private var server: MasterServer? = null

    private lateinit var qrImage: ImageView
    private lateinit var ipText: TextView
    private lateinit var countText: TextView
    private lateinit var peersBox: LinearLayout

    /** id телефона -> интервал смены ракурса в секундах */
    private val intervals = HashMap<String, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_master)

        qrImage = findViewById(R.id.qrImage)
        ipText = findViewById(R.id.ipText)
        countText = findViewById(R.id.countText)
        peersBox = findViewById(R.id.peersBox)

        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            intervals.clear()
            startSession()
        }

        startSession()
    }

    private fun startSession() {
        server?.stop()
        server = null

        token = randomToken()
        val ip = Net.localIp()
        if (ip == null) {
            ipText.text = "Телефон не в Wi-Fi. Подключите его к сети и нажмите «Обновить»."
            qrImage.setImageDrawable(null)
            countText.text = "Подключено камер: 0"
            peersBox.removeAllViews()
            return
        }

        ipText.text = "Адрес: $ip:$port\nКод сеанса: $token"
        qrImage.setImageBitmap(Qr.bitmap("MCAM1|$ip|$port|$token", 720))

        server = MasterServer(port, token) { peers ->
            runOnUiThread { renderPeers(peers) }
        }.also { it.start() }
    }

    private fun renderPeers(peers: List<PeerInfo>) {
        countText.text = "Подключено камер: ${peers.size}"
        peersBox.removeAllViews()

        for (peer in peers) {
            val row = layoutInflater.inflate(R.layout.item_peer, peersBox, false)
            row.findViewById<TextView>(R.id.peerName).text = peer.name
            row.findViewById<TextView>(R.id.peerOffset).text =
                "offset ${"%.1f".format(peer.offsetMs)} мс  ·  RTT ${"%.0f".format(peer.rttMs)} мс"

            val field = row.findViewById<EditText>(R.id.peerInterval)
            field.setText((intervals[peer.id] ?: 10).toString())
            field.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) saveInterval(peer.id, field)
            }

            peersBox.addView(row)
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
        server?.stop()
        server = null
    }
}
