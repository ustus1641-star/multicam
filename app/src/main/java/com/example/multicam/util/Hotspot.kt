package com.example.multicam.util

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Создаёт локальную Wi-Fi сеть (Local Only Hotspot): телефоны видят друг друга,
 * интернет никому не раздаётся и мобильный трафик не расходуется.
 */
class Hotspot(private val context: Context) {

    data class Creds(val ssid: String, val pass: String)

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    @Suppress("DEPRECATION")
    fun start(onResult: (Creds?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 26) {
            onResult(null, "нужен Android 8 или новее")
            return
        }

        val wifi = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? WifiManager

        if (wifi == null) {
            onResult(null, "в системе нет Wi-Fi")
            return
        }

        try {
            wifi.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {

                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res

                        var ssid: String? = null
                        var pass: String? = null

                        try {
                            if (Build.VERSION.SDK_INT >= 30) {
                                val cfg = res.softApConfiguration
                                ssid = cfg.ssid
                                pass = cfg.passphrase
                            } else {
                                val cfg = res.wifiConfiguration
                                ssid = cfg?.SSID
                                pass = cfg?.preSharedKey
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "не удалось прочитать имя сети", e)
                        }

                        if (ssid.isNullOrBlank()) {
                            onResult(null, "система не сообщила имя сети")
                        } else {
                            onResult(Creds(ssid, pass.orEmpty()), null)
                        }
                    }

                    override fun onFailed(reason: Int) {
                        onResult(null, describe(reason))
                    }

                    override fun onStopped() {
                        Log.i(TAG, "hotspot stopped")
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            onResult(null, "исключение: ${e.javaClass.simpleName}")
        }
    }

    fun stop() {
        try {
            reservation?.close()
        } catch (_: Exception) {
        }
        reservation = null
    }

    private fun describe(reason: Int): String = when (reason) {
        1 -> "нет разрешения — разрешите «Устройства поблизости» в настройках приложения"
        2 -> "системная ошибка, попробуйте ещё раз"
        3 -> "конфликт режимов — выключите VPN и раздачу интернета"
        4 -> "раздача запрещена на этом телефоне (ограничение прошивки)"
        else -> "код ошибки $reason"
    }

    companion object {
        private const val TAG = "Hotspot"
    }
}
