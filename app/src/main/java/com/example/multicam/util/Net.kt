package com.example.multicam.util

import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalAddress(val iface: String, val ip: String)

object Net {

    /** Префиксы интерфейсов мобильного интернета и служебных туннелей. */
    private val MOBILE_PREFIXES = listOf(
        "rmnet", "ccmni", "pdp", "clat", "v4-", "wwan", "seth", "radio",
        "dummy", "tun", "ppp", "ip6", "sit", "gre", "p2p", "rndis", "usb"
    )

    /** Все IPv4-адреса телефона. */
    fun all(): List<LocalAddress> {
        val result = ArrayList<LocalAddress>()
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                val ifaceName = nif.name.orEmpty()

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

    fun isMobile(name: String): Boolean = MOBILE_PREFIXES.any { name.startsWith(it) }

    private fun isAp(name: String): Boolean =
        name.startsWith("ap") ||
            name.startsWith("softap") ||
            name.startsWith("swlan") ||
            name.startsWith("wlan1") ||
            name.startsWith("wlan2")

    private fun isWlan(name: String): Boolean = name.startsWith("wlan")

    /**
     * Адреса, по которым камеры могут искать мастера в созданной им сети.
     * Сначала интерфейс точки доступа, потом остальные не-мобильные.
     */
    fun candidatesForAp(): List<String> {
        val all = all()
        val nonMobile = all.filter { !isMobile(it.iface) }

        val ap = nonMobile.filter { isAp(it.iface) }.map { it.ip }
        val rest = nonMobile.map { it.ip }
        val result = (ap + rest).distinct()

        return if (result.isNotEmpty()) result else all.map { it.ip }.distinct()
    }

    /** Адреса, по которым камеры могут искать мастера в обычной Wi-Fi сети. */
    fun candidatesForLan(): List<String> {
        val all = all()
        val nonMobile = all.filter { !isMobile(it.iface) }

        val wlan = nonMobile.filter { isWlan(it.iface) }.map { it.ip }
        val rest = nonMobile.map { it.ip }
        return (wlan + rest).distinct()
    }

    fun hasWlan(): Boolean = all().any { isWlan(it.iface) && !isMobile(it.iface) }

    /** Текст для журнала: все интерфейсы и их адреса. */
    fun dump(): String {
        val list = all()
        if (list.isEmpty()) return "  (нет ни одного адреса)"
        return list.joinToString("\n") { "  ${it.iface}: ${it.ip}" }
    }
}
