package com.example.multicam.util

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log

/**
 * Подключает телефон к Wi-Fi сети мастера по имени и паролю из QR-кода,
 * без ручного ввода в системных настройках.
 */
class WifiConnect(private val context: Context) {

    private val cm = context.applicationContext
        .getSystemService(ConnectivityManager::class.java)

    private val main = Handler(Looper.getMainLooper())

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var answered = false
    private var timeout: Runnable? = null

    @Suppress("NewApi")
    fun connect(ssid: String, pass: String, onResult: (Boolean, String) -> Unit) {
        disconnect()
        answered = false

        if (cm == null) {
            onResult(false, "в системе нет службы сетей")
            return
        }

        if (Build.VERSION.SDK_INT < 29) {
            onResult(
                false,
                "Этот телефон на Android 9 или старше не умеет подключаться к сети автоматически. " +
                    "Подключитесь к сети «$ssid» вручную в настройках Wi-Fi, затем вернитесь и " +
                    "нажмите «Проверить адреса»."
            )
            return
        }

        val answer: (Boolean, String) -> Unit = { ok, msg ->
            if (!answered) {
                answered = true
                timeout?.let { main.removeCallbacks(it) }
                onResult(ok, msg)
            }
        }

        try {
            val builder = WifiNetworkSpecifier.Builder().setSsid(ssid)

            if (pass.isNotEmpty()) {
                builder.setWpa2Passphrase(pass)
            }

            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(builder.build())
                .build()

            val cb = object : ConnectivityManager.NetworkCallback() {

                override fun onAvailable(network: Network) {
                    try {
                        cm.bindProcessToNetwork(network)
                    } catch (e: Exception) {
                        Log.w("WifiConnect", "bind failed", e)
                    }
                    answer(true, "Сеть «$ssid» подключена")
                }

                override fun onUnavailable() {
                    answer(
                        false,
                        "Телефон не подключился к сети «$ssid». " +
                            "Подключите её вручную в настройках Wi-Fi, затем нажмите «Проверить адреса»."
                    )
                }

                override fun onLost(network: Network) {
                    answer(false, "Сеть «$ssid» потеряна")
                }
            }

            callback = cb
            cm.requestNetwork(request, cb)

            val runnable = Runnable {
                answer(
                    false,
                    "Система не ответила за 25 секунд. Подключите сеть «$ssid» вручную " +
                        "в настройках Wi-Fi и нажмите «Проверить адреса»."
                )
            }
            timeout = runnable
            main.postDelayed(runnable, 25_000)
        } catch (e: SecurityException) {
            Log.e("WifiConnect", "security", e)
            answer(
                false,
                "Система не разрешила подключиться автоматически (SecurityException: ${e.message}). " +
                    "Подключите сеть «$ssid» вручную в настройках Wi-Fi и нажмите «Проверить адреса»."
            )
        } catch (e: Exception) {
            Log.e("WifiConnect", "error", e)
            answer(false, "Ошибка подключения: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    fun disconnect() {
        answered = true
        timeout?.let { main.removeCallbacks(it) }
        timeout = null

        try {
            callback?.let { cm?.unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        callback = null

        try {
            cm?.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
    }

    companion object {

        /** Открыть системный экран Wi-Fi — запасной путь, если автоподключение запрещено. */
        fun openSettings(context: Context) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {
                }
            }
        }
    }
}
