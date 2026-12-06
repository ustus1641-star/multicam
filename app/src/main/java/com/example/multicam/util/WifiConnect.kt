package com.example.multicam.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.util.Log

/**
 * Подключает телефон к Wi-Fi сети мастера по имени и паролю из QR-кода,
 * без ручного ввода в системных настройках.
 */
class WifiConnect(context: Context) {

    private val cm = context.applicationContext
        .getSystemService(ConnectivityManager::class.java)

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun connect(ssid: String, pass: String, onResult: (Boolean, String) -> Unit) {
        disconnect()

        if (cm == null) {
            onResult(false, "в системе нет службы сетей")
            return
        }

        try {
            val builder = WifiNetworkSpecifier.Builder().setSsid(ssid)
            if (pass.isNotEmpty()) builder.setWpa2Passphrase(pass)

            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(builder.build())
                .build()

            val cb = object : ConnectivityManager.NetworkCallback() {

                override fun onAvailable(network: Network) {
                    cm.bindProcessToNetwork(network)
                    onResult(true, "Сеть «$ssid» подключена")
                }

                override fun onUnavailable() {
                    onResult(
                        false,
                        "Телефон не подключился к сети «$ssid».\n" +
                            "Подтвердите подключение в системном окне и отсканируйте QR заново."
                    )
                }

                override fun onLost(network: Network) {
                    onResult(false, "Сеть «$ssid» потеряна")
                }
            }

            callback = cb
            cm.requestNetwork(request, cb)
        } catch (e: Exception) {
            Log.e("WifiConnect", "error", e)
            onResult(false, "ошибка подключения: ${e.javaClass.simpleName}")
        }
    }

    fun disconnect() {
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
}
