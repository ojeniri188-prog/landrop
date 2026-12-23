package com.landrop.desktop.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale

/**
 * Finds the IPv4 interfaces that can actually reach another device on the LAN.
 *
 * Windows exposes a long list of adapters (Wi-Fi, Ethernet, Hyper-V, WSL, VMware,
 * VPN tunnels...). Virtual ones either cannot carry the broadcast or would send
 * it into a private virtual switch, so they are deprioritised and left out of
 * broadcast targets when a real adapter exists.
 */
object NetworkUtils {

    data class LanInfo(val onLan: Boolean, val ip: String?)

    private val VIRTUAL_HINTS = listOf(
        "vethernet", "hyper-v", "vmware", "virtualbox", "vbox",
        "docker", "wsl", "tap-windows", "tap adapter", "tun", "wireguard",
        "tailscale", "zerotier", "npcap", "loopback", "bluetooth",
        "vpn", "clash", "radmin", "hamachi", "openvpn", "wintun"
    )

    private data class Adapter(val nif: NetworkInterface, val address: Inet4Address, val virtual: Boolean)

    fun currentLan(): LanInfo {
        val best = adapters()
            .sortedWith(
                compareBy<Adapter>({ if (it.virtual) 1 else 0 }, { rankAddress(it.address) })
            )
            .firstOrNull()
        return LanInfo(onLan = best != null, ip = best?.address?.hostAddress)
    }

    /**
     * Subnet broadcast address of every usable IPv4 adapter, plus the global
     * broadcast as a fallback. The global one only leaves through the default
     * route, so per-adapter targets are what make hotspots and multi-NIC
     * desktops work.
     */
    fun broadcastAddresses(): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        val all = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces()).filter { usable(it) }
        }.getOrDefault(emptyList())

        val ordered = all.sortedBy { if (isVirtual(it)) 1 else 0 }
        val physical = ordered.filterNot { isVirtual(it) }
        val chosen = if (physical.isNotEmpty()) physical else ordered

        chosen.forEach { nif ->
            nif.interfaceAddresses.forEach { info ->
                broadcastOf(info)?.let { targets += it }
            }
        }
        runCatching { targets += InetAddress.getByName("255.255.255.255") }
        return targets.toList()
    }

    fun localIp(): String? = currentLan().ip

    /**
     * First host of every physical IPv4 subnet. A phone hotspot is reached at
     * x.x.x.1, and some hotspots filter client-to-client broadcasts, so this
     * unicast probe is the fallback that still lets the two sides meet.
     */
    fun gatewayCandidates(): List<InetAddress> {
        val own = adapters().mapNotNull { it.address.hostAddress }.toSet()
        val targets = LinkedHashSet<InetAddress>()
        runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { usable(it) && !isVirtual(it) }
                .forEach { nif ->
                    nif.interfaceAddresses.forEach { info ->
                        val address = info.address as? Inet4Address ?: return@forEach
                        if (address.isLoopbackAddress || address.isLinkLocalAddress) return@forEach
                        val prefix = info.networkPrefixLength.toInt()
                        if (prefix !in 8..30) return@forEach
                        val octets = address.address.map { it.toInt() and 0xFF }
                        val value = (octets[0] shl 24) or (octets[1] shl 16) or
                            (octets[2] shl 8) or octets[3]
                        val mask = -1 shl (32 - prefix)
                        val first = (value and mask) + 1
                        val candidate = InetAddress.getByAddress(
                            byteArrayOf(
                                ((first ushr 24) and 0xFF).toByte(),
                                ((first ushr 16) and 0xFF).toByte(),
                                ((first ushr 8) and 0xFF).toByte(),
                                (first and 0xFF).toByte()
                            )
                        )
                        if (candidate.hostAddress !in own) targets += candidate
                    }
                }
        }
        return targets.toList()
    }

    private fun adapters(): List<Adapter> = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { usable(it) }
            .flatMap { nif ->
                val virtual = isVirtual(nif)
                nif.interfaceAddresses.mapNotNull { info ->
                    val address = info.address as? Inet4Address ?: return@mapNotNull null
                    if (address.isLoopbackAddress || address.isLinkLocalAddress) return@mapNotNull null
                    Adapter(nif, address, virtual)
                }
            }
    }.getOrDefault(emptyList())

    private fun usable(nif: NetworkInterface): Boolean = runCatching {
        nif.isUp && !nif.isLoopback &&
            nif.interfaceAddresses.any { it.address is Inet4Address }
    }.getOrDefault(false)

    private fun isVirtual(nif: NetworkInterface): Boolean {
        val label = ((nif.name ?: "") + " " + (nif.displayName ?: "")).lowercase(Locale.ROOT)
        return VIRTUAL_HINTS.any { label.contains(it) }
    }

    private fun broadcastOf(info: InterfaceAddress): InetAddress? {
        info.broadcast?.let { return it }
        val address = info.address as? Inet4Address ?: return null
        val prefix = info.networkPrefixLength.toInt()
        if (prefix !in 1..31) return null
        val ip = address.address.map { it.toInt() and 0xFF }
        val value = (ip[0] shl 24) or (ip[1] shl 16) or (ip[2] shl 8) or ip[3]
        val mask = (-1 shl (32 - prefix))
        val broadcast = value or mask.inv()
        return InetAddress.getByAddress(
            byteArrayOf(
                (broadcast ushr 24 and 0xFF).toByte(),
                (broadcast ushr 16 and 0xFF).toByte(),
                (broadcast ushr 8 and 0xFF).toByte(),
                (broadcast and 0xFF).toByte()
            )
        )
    }

    private fun rankAddress(ip: Inet4Address): Int {
        val octets = ip.address.map { it.toInt() and 0xFF }
        return when {
            octets[0] == 192 && octets[1] == 168 -> 0
            octets[0] == 10 -> 1
            octets[0] == 172 && octets[1] in 16..31 -> 2
            octets[0] == 169 && octets[1] == 254 -> 9
            else -> 3
        }
    }
}