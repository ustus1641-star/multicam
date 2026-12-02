package com.example.multicam.util

import java.net.Inet4Address
import java.net.NetworkInterface

object Net {

    /** Локальный IPv4 в Wi-Fi, либо null, если телефон не в сети. */
    fun localIp(): String? {
        return try {
            val found = ArrayList<Pair<String, String>>()

            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (address in nif.inetAddresses) {
                    if (address is Inet4Address && !address.isLoopbackAddress && address.isSiteLocalAddress) {
                        found.add(nif.name to address.hostAddress.orEmpty())
                    }
                }
            }

            found.firstOrNull { it.first.startsWith("wlan") }?.second
                ?: found.firstOrNull()?.second
        } catch (e: Exception) {
            null
        }
    }
}
