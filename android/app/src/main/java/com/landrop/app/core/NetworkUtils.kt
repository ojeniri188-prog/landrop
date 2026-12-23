package com.landrop.app.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections

object NetworkUtils {

    data class LanInfo(val onLan: Boolean, val ip: String?)

    /**
     * Treats any Wi-Fi / hotspot / Ethernet interface with an IPv4 address as a LAN.
     *
     * This deliberately does not look at ConnectivityManager's active network:
     * when a phone is the hotspot host (or is on a Wi-Fi network without internet),
     * the active network may be cellular even though a perfectly usable LAN
     * interface exists. Interface enumeration lets hotspot transfer and mobile
     * data coexist.
     */
    fun currentLan(): LanInfo {
        val best = candidates()
            .filter { isLanInterface(it.first) }
            .sortedWith(compareBy({ rankInterface(it.first) }, { rankAddress(it.second.hostAddress ?: "") }))
            .firstOrNull()
        return LanInfo(onLan = best != null, ip = best?.second?.hostAddress)
    }

    fun broadcastAddresses(): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces()).forEach { nif ->
                if (!nif.isUp || nif.isLoopback || !isLanInterface(nif.name ?: "")) {
                    return@forEach
                }
                nif.interfaceAddresses.forEach { address ->
                    val broadcast = address.broadcast
                    if (broadcast is Inet4Address) targets += broadcast
                }
            }
        }
        return targets.toList()
    }

    /**
     * Gateways worth probing with a unicast discovery datagram. On a phone
     * hotspot the host is the gateway; when a hotspot filters client-to-client
     * broadcasts, x.x.x.1 is often the only address that still answers.
     */
    @Suppress("DEPRECATION")
    fun gatewayAddresses(context: Context): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        runCatching {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val gateway = wifi?.dhcpInfo?.gateway ?: 0
            if (gateway != 0) {
                targets += InetAddress.getByAddress(
                    byteArrayOf(
                        (gateway and 0xFF).toByte(),
                        ((gateway ushr 8) and 0xFF).toByte(),
                        ((gateway ushr 16) and 0xFF).toByte(),
                        ((gateway ushr 24) and 0xFF).toByte()
                    )
                )
            }
        }
        runCatching {
            val manager = context.applicationContext
                .getSystemService(ConnectivityManager::class.java)
            manager.allNetworks.forEach { network ->
                val props = manager.getLinkProperties(network) ?: return@forEach
                props.routes.forEach { route ->
                    val gateway = route.gateway
                    if (route.isDefaultRoute && gateway is Inet4Address &&
                        !gateway.isLoopbackAddress && !gateway.isLinkLocalAddress
                    ) {
                        targets += gateway
                    }
                }
            }
        }
        return targets.filterIsInstance<Inet4Address>()
            .filterNot { it.isLoopbackAddress || it.isLinkLocalAddress }
    }

    private fun candidates(): List<Pair<String, Inet4Address>> = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { nif ->
            if (!nif.isUp || nif.isLoopback) {
                emptyList()
            } else {
                nif.interfaceAddresses.mapNotNull { it.address as? Inet4Address }
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .map { (nif.name ?: "") to it }
            }
        }
    }.getOrDefault(emptyList())

    private fun isLanInterface(name: String): Boolean {
        val normalized = name.lowercase()
        return normalized.startsWith("wlan") ||
            normalized.startsWith("ap") ||
            normalized.startsWith("swlan") ||
            normalized.startsWith("softap") ||
            normalized.startsWith("eth") ||
            normalized.startsWith("rndis") ||
            normalized.startsWith("p2p") ||
            normalized.startsWith("bnep") ||
            normalized.startsWith("br")
    }

    private fun rankInterface(name: String): Int = when {
        name.startsWith("wlan") -> 0
        name.startsWith("ap") || name.startsWith("softap") -> 1
        name.startsWith("eth") || name.startsWith("rndis") -> 2
        name.startsWith("p2p") -> 3
        else -> 4
    }

    private fun rankAddress(ip: String): Int = when {
        ip.startsWith("192.168.") -> 0
        ip.startsWith("10.") -> 1
        ip.startsWith("172.") -> 2
        ip.startsWith("169.254.") -> 9
        else -> 3
    }
}