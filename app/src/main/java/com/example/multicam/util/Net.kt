package com.example.multicam.util

import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalAddress(val iface: String, val ip: String)

object Net {

    /** Все IPv4-адреса телефона в локальных сетях, кроме loopback и служебных. */
    fun all(): List<LocalAddress> {
        val result = ArrayList<LocalAddress>()
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                val ifaceName = nif.name.orEmpty()

                if (ifaceName.startsWith("rmnet") ||
                    ifaceName.startsWith("tun") ||
                    ifaceName.startsWith("ppp") ||
                    ifaceName.startsWith("dummy")
                ) {
                    continue
                }

                for (address in nif.inetAddresses) {
                    if (address !is Inet4Address) continue
                    if (address.isLoopbackAddress || address.isLinkLocalAddress) continue
                    val ip = address.hostAddress ?: continue
                    result.add(LocalAddress(ifaceName, ip))
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    /** Адрес в Wi-Fi сети (обычный режим), либо null. */
    fun best(): String? {
        val list = all()
        return list.firstOrNull { it.iface.startsWith("wlan0") }?.ip
            ?: list.firstOrNull { it.iface.startsWith("wlan") }?.ip
            ?: list.firstOrNull()?.ip
    }

    /** Адрес телефона в созданной им самим сети (точка доступа). */
    fun hotspotIp(): String? {
        val list = all()
        return list.firstOrNull {
            it.iface.startsWith("ap") ||
                it.iface.startsWith("softap") ||
                it.iface.startsWith("swlan") ||
                it.iface == "wlan1"
        }?.ip ?: list.firstOrNull { it.ip.startsWith("192.168.43.") }?.ip
    }
}
