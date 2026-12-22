package com.example.multicam

import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import com.example.multicam.net.Peer

/** Отрисовка списка участников сеанса. */
object PeersView {

    fun render(box: LinearLayout, peers: List<Peer>, selfId: String, myOffset: Double) {
        box.removeAllViews()
        val inflater = LayoutInflater.from(box.context)

        for (peer in peers) {
            val row = inflater.inflate(R.layout.item_peer, box, false)
            val title = row.findViewById<TextView>(R.id.peerName)
            val info = row.findViewById<TextView>(R.id.peerInfo)

            val mine = if (peer.id == selfId) "  (это я)" else ""
            val roleName = if (peer.role == "master") "мастер" else "камера"
            title.text = peer.name + mine

            val diff = myOffset - peer.offMs
            info.text = "$roleName · offset ${"%.0f".format(peer.offMs)} мс · " +
                "расхождение часов ${"%+.0f".format(diff)} мс"

            box.addView(row)
        }
    }
}
