package com.example.multicam

import android.content.Context
import java.util.UUID

/** Постоянный идентификатор телефона — чтобы не теряться в сеансе при перезапуске экрана. */
object DeviceId {
    fun get(context: Context): String {
        val prefs = context.getSharedPreferences("masha", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)
        if (id.isNullOrEmpty()) {
            id = UUID.randomUUID().toString().substring(0, 8)
            prefs.edit().putString("device_id", id).apply()
        }
        return id
    }
}
