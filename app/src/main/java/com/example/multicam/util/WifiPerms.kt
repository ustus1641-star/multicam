package com.example.multicam.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object WifiPerms {

    /**
     * Разрешения для подключения к сети и создания точки доступа.
     * На Android 13+ одного «Устройства поблизости» некоторым прошивкам мало —
     * просим ещё и «Местоположение», иначе система выбрасывает SecurityException.
     */
    fun required(): Array<String> {
        val list = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        return list.toTypedArray()
    }

    fun granted(context: Context): Boolean =
        required().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    /** Чего именно не хватает — для журнала. */
    fun missing(context: Context): String =
        required()
            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            .joinToString(", ") { it.substringAfterLast('.') }
}
