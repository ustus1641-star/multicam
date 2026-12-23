package com.example.multicam

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.example.multicam.net.Peer

/** Список подключённых телефонов с номерами камер. */
object PeersView {

    fun render(
        box: LinearLayout,
        peers: List<Peer>,
        selfId: String,
        myOffset: Double,
        nums: Map<String, Int>,
        onNumClick: ((Peer, Int) -> Unit)? = null
    ) {
        box.removeAllViews()
        val inflater = LayoutInflater.from(box.context)

        peers.forEachIndexed { index, peer ->
            val row = inflater.inflate(R.layout.item_peer, box, false)
            val numView = row.findViewById<TextView>(R.id.peerNum)
            val title = row.findViewById<TextView>(R.id.peerName)
            val info = row.findViewById<TextView>(R.id.peerInfo)

            val number = nums[peer.id] ?: (index + 1)
            numView.text = number.toString()

            val mine = if (peer.id == selfId) "  (это я)" else ""
            val roleName = if (peer.role == "master") "мастер" else "камера"
            title.text = peer.name + mine

            val diff = myOffset - peer.offMs
            info.text = "$roleName · offset ${"%.0f".format(peer.offMs)} мс · " +
                "расхождение ${"%+.0f".format(diff)} мс"

            if (onNumClick != null) {
                numView.isClickable = true
                numView.setOnClickListener { onNumClick(peer, number) }
            }

            box.addView(row)
        }
    }

    /** Какая цифра следующая за текущей (1 → 2 → 3 → … → 1). */
    fun nextNum(current: Int, maxNum: Int): Int {
        return if (current >= maxNum) 1 else current + 1
    }

    /** Номера по умолчанию: сколько участников, столько и номеров 1..N. */
    fun defaultNums(peers: List<Peer>, current: Map<String, Int>): Map<String, Int> {
        val result = HashMap<String, Int>()
        val count = peers.size.coerceAtLeast(1)
        peers.forEachIndexed { index, peer ->
            result[peer.id] = current[peer.id] ?: (index + 1).coerceAtMost(count)
        }
        return result
    }
}
