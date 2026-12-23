package com.landrop.app.core

import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress

/**
 * UDP-broadcast presence: announces this device and collects peers.
 * All sockets stay off the main thread.
 */
class Discovery(
    private val selfId: String,
    private val selfName: () -> String,
    private val gatewayTargets: () -> List<InetAddress>,
    private val onPeers: (List<Peer>) -> Unit,
    private val onError: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val peers = LinkedHashMap<String, Peer>()

    @Volatile
    private var running = false

    private var receiveSocket: DatagramSocket? = null
    private var sendSocket: DatagramSocket? = null
    private var receiveJob: Job? = null
    private var beaconJob: Job? = null
    private var pruneJob: Job? = null
    private var lastPublished: List<Peer> = emptyList()

    @Synchronized
    fun start() {
        if (running) return
        try {
            receiveSocket = DatagramSocket(null as SocketAddress?).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(Protocol.DISCOVERY_PORT))
            }
            sendSocket = DatagramSocket().apply { broadcast = true }
        } catch (e: Exception) {
            closeSockets()
            onError("发现服务启动失败：${e.message ?: "端口被占用"}")
            return
        }

        running = true
        receiveJob = scope.launch { receiveLoop() }
        beaconJob = scope.launch { beaconLoop() }
        pruneJob = scope.launch { pruneLoop() }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        receiveJob?.cancel()
        beaconJob?.cancel()
        pruneJob?.cancel()
        receiveJob = null
        beaconJob = null
        pruneJob = null
        closeSockets()

        synchronized(peers) { peers.clear() }
        lastPublished = emptyList()
        onPeers(emptyList())
    }

    private suspend fun receiveLoop() {
        val socket = receiveSocket ?: return
        val buffer = ByteArray(4096)
        while (running) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (_: Exception) {
                if (!running) break
                delay(200)
                continue
            }

            val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
            val json = Protocol.parseDiscovery(text) ?: continue
            val id = json.optString("id")
            if (id.isBlank() || id == selfId) continue

            val host = packet.address?.hostAddress ?: continue
            // IPv6 peers are out of scope; raw broadcast discovery is IPv4-only.
            if (host.contains(':')) continue

            val port = json.optInt("port", Protocol.TRANSFER_PORT)
                .takeIf { it in 1..65535 } ?: Protocol.TRANSFER_PORT
            val now = System.currentTimeMillis()
            val existing = synchronized(peers) { peers[id] }
            // A multi-homed PC (Wi-Fi + Ethernet) sends the same id from each
            // interface. Keep the address we already know until it really goes
            // quiet, otherwise transfers would alternate between a good and an
            // unreachable interface every couple of seconds.
            val keepHost = existing != null && now - existing.lastSeen < 8000
            val peer = Peer(
                id = id,
                name = json.optString("name").ifBlank { "Android 设备" },
                model = json.optString("model"),
                host = if (keepHost) existing!!.host else host,
                port = if (keepHost) existing!!.port else port,
                lastSeen = now
            )
            synchronized(peers) { peers[id] = peer }
            publish()

            // Some hotspot APs filter client broadcasts. Answer the sender
            // directly so the hotspot host can still learn the client.
            if (!json.optBoolean("reply", false)) {
                packet.address?.let { replyUnicast(it) }
            }
        }
    }

    /** Registers a peer learned over the TCP hello channel. */
    fun addPeer(peer: Peer) {
        if (peer.id == selfId) return
        val updated = peer.copy(lastSeen = System.currentTimeMillis())
        synchronized(peers) { peers[updated.id] = updated }
        publish()
    }

    private fun replyUnicast(address: InetAddress) {
        val socket = sendSocket ?: return
        val data = Protocol.discoveryPacket(
            id = selfId,
            name = selfName(),
            model = Build.MODEL,
            port = Protocol.TRANSFER_PORT,
            reply = true
        )
        runCatching {
            socket.send(DatagramPacket(data, data.size, address, Protocol.DISCOVERY_PORT))
        }
    }

    private suspend fun beaconLoop() {
        // A short burst makes two devices that start together meet immediately;
        // afterwards the normal 2 s heartbeat is enough.
        var burstLeft = 3
        while (running) {
            sendBeacon()
            if (burstLeft > 0) {
                burstLeft--
                delay(350)
            } else {
                delay(Protocol.DISCOVERY_INTERVAL_MS)
            }
        }
    }

    /** Sends one announcement right now (used after a rename or on resume). */
    fun announceNow() {
        if (running) sendBeacon()
    }

    private fun sendBeacon() {
        val socket = sendSocket ?: return
        val data = Protocol.discoveryPacket(
            selfId,
            selfName(),
            Build.MODEL,
            Protocol.TRANSFER_PORT
        )
        // Broadcast reaches normal LANs. Unicast to each subnet's first host
        // covers hotspots and APs that filter client-to-client broadcasts,
        // where the hotspot host is almost always x.x.x.1.
        val targets = LinkedHashSet<InetAddress>()
        targets += NetworkUtils.broadcastAddresses()
        targets += gatewayTargets()
        for (address in targets) {
            try {
                socket.send(DatagramPacket(data, data.size, address, Protocol.DISCOVERY_PORT))
            } catch (_: Exception) {
                // One unreachable address must not stop the beacon.
            }
        }
    }

    private suspend fun pruneLoop() {
        while (running) {
            delay(2000)
            val cutoff = System.currentTimeMillis() - Protocol.PEER_TIMEOUT_MS
            var changed = false
            synchronized(peers) {
                val iterator = peers.values.iterator()
                while (iterator.hasNext()) {
                    if (iterator.next().lastSeen < cutoff) {
                        iterator.remove()
                        changed = true
                    }
                }
            }
            if (changed) publish()
        }
    }

    private fun publish() {
        // Insertion order, not name order: renaming must not move the selected
        // device around under the user's finger.
        val snapshot = synchronized(peers) { peers.values.toList() }
        if (sameDevices(snapshot, lastPublished)) return
        lastPublished = snapshot
        onPeers(snapshot)
    }

    private fun sameDevices(a: List<Peer>, b: List<Peer>): Boolean =
        a.size == b.size && a.zip(b).all { (x, y) ->
            x.id == y.id && x.name == y.name && x.model == y.model &&
                x.host == y.host && x.port == y.port
        }

    private fun closeSockets() {
        runCatching { receiveSocket?.close() }
        runCatching { sendSocket?.close() }
        receiveSocket = null
        sendSocket = null
    }
}