package com.landrop.desktop.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide holder for discovery, the receiving server and transfer state,
 * mirroring the Android app's core.
 */
object DesktopCore {

    const val VERSION = "1.0.9"

    private const val HISTORY_LIMIT = 500
    private const val MAX_STAGED = 2000

    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_RECEIVING = "receiving_enabled"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_RECEIVE_DIR = "receive_dir"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speedSamples = ConcurrentHashMap<String, SpeedSample>()

    private data class SpeedSample(val bytes: Long, val time: Long)

    val dataDir: File = File(
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home"),
        "LanDrop"
    )

    @Volatile
    var receiveDir: File = defaultReceiveDir()
        private set

    private val historyFile = File(dataDir, "history.json")
    private val prefsFile = File(dataDir, "settings.properties")
    private val props = Properties()

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferItem>>(emptyList())
    val transfers: StateFlow<List<TransferItem>> = _transfers.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _pendingFiles = MutableStateFlow<List<PendingFile>>(emptyList())
    val pendingFiles: StateFlow<List<PendingFile>> = _pendingFiles.asStateFlow()

    private val _receivedFiles = MutableStateFlow<List<ReceivedFile>>(emptyList())
    val receivedFiles: StateFlow<List<ReceivedFile>> = _receivedFiles.asStateFlow()

    private val _status = MutableStateFlow(CoreStatus(receiveDir = receiveDir.absolutePath))
    val status: StateFlow<CoreStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var discovery: Discovery? = null
    private var server: TransferServer? = null
    private var client: TransferClient? = null
    private var statusJob: Job? = null
    private var helloJob: Job? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var running = false

    @Synchronized
    fun init() {
        if (initialized) return
        initialized = true
        dataDir.mkdirs()
        runCatching {
            if (prefsFile.isFile) {
                prefsFile.reader(Charsets.UTF_8).use { props.load(it) }
            }
        }

        val storedDir = props.getProperty(KEY_RECEIVE_DIR)?.takeIf { it.isNotBlank() }
            ?.let { runCatching { File(it) }.getOrNull() }
        receiveDir = storedDir?.takeIf { ensureUsableDir(it) } ?: defaultReceiveDir().also { it.mkdirs() }
        receiveDir.mkdirs()
        sweepPartialFiles()

        val name = props.getProperty(KEY_DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: defaultDeviceName()
        val themeMode = props.getProperty(KEY_THEME_MODE)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.LIGHT
        _status.update {
            it.copy(
                deviceName = name,
                receivingEnabled = props.getProperty(KEY_RECEIVING)?.toBooleanStrictOrNull() ?: true,
                themeMode = themeMode,
                receiveDir = receiveDir.absolutePath
            )
        }
        _history.value = HistoryStore.load(historyFile)
        refreshNetwork()
        refreshReceived()
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        receiveDir.mkdirs()

        val engine = Discovery(
            selfId = deviceId(),
            selfName = { _status.value.deviceName },
            selfModel = { deviceModel() },
            onPeers = { list -> _peers.value = list },
            onError = { message -> _events.tryEmit(message) }
        )
        val receiver = TransferServer(
            receiveDir = { receiveDir },
            accepting = { _status.value.receivingEnabled },
            onHello = { peer -> engine.addPeer(peer) },
            listener = ::onTransferEvent
        )
        val sender = TransferClient(
            selfName = { _status.value.deviceName },
            listener = ::onTransferEvent
        )

        discovery = engine
        server = receiver
        client = sender

        val serverUp = receiver.start()
        if (!serverUp) {
            _events.tryEmit("端口 45889 被占用，暂时无法接收文件")
        }
        engine.start()

        _status.update { it.copy(serverRunning = serverUp) }
        statusJob = scope.launch {
            while (isActive) {
                refreshNetwork()
                delay(3000)
            }
        }
        helloJob = scope.launch { helloLoop() }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        statusJob?.cancel()
        statusJob = null
        helloJob?.cancel()
        helloJob = null
        discovery?.stop()
        discovery = null
        server?.stop()
        server = null
        client?.stop()
        client = null
        speedSamples.clear()
        _peers.value = emptyList()
        _transfers.value = emptyList()
        _status.update { it.copy(serverRunning = false) }
        refreshNetwork()
    }

    /** Stages dropped or picked files; folders are expanded recursively. */
    fun addFiles(paths: List<File>) {
        if (paths.isEmpty()) return
        scope.launch {
            val known = _pendingFiles.value.mapTo(HashSet()) { File(it.path).absolutePath.lowercase() }
            val additions = ArrayList<PendingFile>()
            var duplicates = 0
            var skipped = 0
            var capped = false

            outer@ for (root in paths) {
                val files = when {
                    root.isDirectory -> runCatching {
                        // Canonical paths guard against junction/symlink loops, and the
                        // take() keeps a huge tree from being materialised in memory.
                        val visited = HashSet<String>()
                        root.walkTopDown()
                            .onEnter { dir ->
                                val key = runCatching { dir.canonicalPath.lowercase() }
                                    .getOrDefault(dir.absolutePath.lowercase())
                                visited.add(key)
                            }
                            .filter { it.isFile && !it.name.startsWith(".") }
                            .take(MAX_STAGED + 1)
                            .toList()
                    }.getOrDefault(emptyList())

                    root.isFile -> listOf(root)
                    else -> emptyList()
                }

                for (file in files) {
                    if (_pendingFiles.value.size + additions.size >= MAX_STAGED) {
                        capped = true
                        break@outer
                    }
                    val key = runCatching { file.absolutePath.lowercase() }.getOrDefault(file.path)
                    if (!known.add(key)) {
                        duplicates++
                        continue
                    }
                    val size = runCatching { file.length() }.getOrDefault(0L)
                    if (size <= 0L) {
                        skipped++
                        continue
                    }
                    additions += PendingFile(
                        id = UUID.randomUUID().toString(),
                        path = file.absolutePath,
                        name = Files.safeFileName(file.name),
                        size = size,
                        mime = Files.mimeType(file)
                    )
                }
            }

            if (additions.isNotEmpty()) {
                _pendingFiles.update { it + additions }
            }
            when {
                capped -> _events.tryEmit("一次最多暂存 $MAX_STAGED 个文件")
                skipped > 0 -> _events.tryEmit("已跳过 $skipped 个空文件或无法读取的文件")
                duplicates > 0 -> _events.tryEmit("已忽略 $duplicates 个重复文件")
            }
        }
    }

    fun removePendingFile(id: String) {
        _pendingFiles.update { list -> list.filterNot { it.id == id } }
    }

    fun clearPendingFiles() {
        _pendingFiles.value = emptyList()
    }

    fun sendPending(peer: Peer) {
        val engine = client
        if (!running || engine == null) {
            _events.tryEmit("传输服务尚未就绪，请重新打开应用")
            return
        }
        if (!_status.value.onLan) {
            _events.tryEmit("未连接局域网")
            return
        }
        val files = _pendingFiles.value
        if (files.isEmpty()) return

        _pendingFiles.value = emptyList()
        files.forEach { pending ->
            engine.send(
                peer,
                TransferClient.OutgoingFile(
                    path = pending.path,
                    name = pending.name,
                    size = pending.size,
                    mime = pending.mime
                )
            )
        }
    }

    fun cancelTransfer(id: String) {
        val item = _transfers.value.firstOrNull { it.id == id } ?: return
        _transfers.update { list -> list.filterNot { it.id == id } }
        speedSamples.remove(id)
        if (item.direction == Direction.OUTGOING) {
            client?.cancel(id)
        } else {
            server?.cancel(id)
        }
    }

    fun setDeviceName(raw: String) {
        val name = raw.trim().take(24).ifBlank { defaultDeviceName() }
        if (name == _status.value.deviceName) return
        props.setProperty(KEY_DEVICE_NAME, name)
        savePrefs()
        _status.update { it.copy(deviceName = name) }
        // Announce immediately instead of waiting for the next heartbeat, and
        // refresh the TCP hello so the name update also reaches devices on
        // broadcast-filtering hotspots. Identity is the stable device UUID, so
        // this does not touch sockets or an in-flight transfer.
        scope.launch {
            discovery?.announceNow()
            sendHellos()
        }
    }

    fun setReceivingEnabled(enabled: Boolean) {
        props.setProperty(KEY_RECEIVING, enabled.toString())
        savePrefs()
        _status.update { it.copy(receivingEnabled = enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        if (_status.value.themeMode == mode) return
        props.setProperty(KEY_THEME_MODE, mode.name)
        savePrefs()
        _status.update { it.copy(themeMode = mode) }
    }

    /** Changes where newly received files are written; existing files stay put. */
    @Synchronized
    fun changeReceiveDir(raw: File) {
        val target = runCatching { raw.absoluteFile }.getOrNull() ?: return
        if (target.absolutePath.equals(receiveDir.absolutePath, ignoreCase = true)) {
            _events.tryEmit("已经是当前保存位置")
            return
        }
        if (!ensureUsableDir(target)) {
            _events.tryEmit("无法使用该文件夹，请选择可写目录")
            return
        }
        receiveDir = target
        props.setProperty(KEY_RECEIVE_DIR, target.absolutePath)
        savePrefs()
        _status.update { it.copy(receiveDir = target.absolutePath) }
        refreshReceived()
        _events.tryEmit("保存位置已更改")
    }

    fun clearHistory() {
        _history.value = emptyList()
        scope.launch { HistoryStore.save(historyFile, emptyList()) }
    }

    fun refreshReceived() {
        _receivedFiles.value = runCatching {
            receiveDir.listFiles()
                ?.asSequence()
                ?.filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".part") }
                ?.sortedByDescending { it.lastModified() }
                ?.map {
                    ReceivedFile(
                        path = it.absolutePath,
                        name = it.name,
                        size = it.length(),
                        modifiedAt = it.lastModified()
                    )
                }
                ?.toList()
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    fun openReceivedFile(path: String) {
        val file = File(path)
        if (!file.isFile) {
            _events.tryEmit("文件已被删除")
            refreshReceived()
            return
        }
        runCatching { Desktop.getDesktop().open(file) }
            .onFailure { _events.tryEmit("无法打开文件：${it.message ?: "系统未关联打开方式"}") }
    }

    fun showInExplorer(path: String) {
        val file = File(path)
        if (!file.exists()) {
            _events.tryEmit("文件已被删除")
            refreshReceived()
            return
        }
        runCatching {
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                desktop.browseFileDirectory(file)
            } else {
                ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
            }
        }.onFailure { _events.tryEmit("无法定位文件：${it.message ?: "资源管理器不可用"}") }
    }

    fun openReceiveDir() {
        receiveDir.mkdirs()
        runCatching { Desktop.getDesktop().open(receiveDir) }
            .onFailure { _events.tryEmit("无法打开接收文件夹") }
    }

    /** Deletes a file only if it really lives inside the receive directory. */
    fun deleteReceivedFile(path: String): Boolean {
        val root = runCatching { receiveDir.canonicalFile }.getOrNull() ?: return false
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        if (!target.path.startsWith(root.path + File.separator)) return false
        val deleted = runCatching { target.delete() }.getOrDefault(false)
        if (deleted) refreshReceived()
        return deleted
    }

    private fun defaultReceiveDir(): File =
        File(File(System.getProperty("user.home"), "Downloads"), "LanDrop")

    private fun ensureUsableDir(dir: File): Boolean {
        val target = dir.absoluteFile
        if (!target.exists() && !target.mkdirs()) return false
        if (!target.isDirectory) return false
        return runCatching {
            val probe = File(target, ".landrop-write-test")
            probe.writeText("", Charsets.UTF_8)
            probe.delete()
        }.isSuccess
    }

    private fun defaultDeviceName(): String {
        val env = System.getenv("COMPUTERNAME")?.trim().orEmpty()
        return env.take(24).ifBlank { "Windows 电脑" }
    }

    private fun deviceModel(): String {
        val os = System.getProperty("os.name")?.trim().orEmpty().ifBlank { "Windows" }
        return "$os 电脑"
    }

    private fun deviceId(): String {
        props.getProperty(KEY_DEVICE_ID)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = UUID.randomUUID().toString()
        props.setProperty(KEY_DEVICE_ID, id)
        savePrefs()
        return id
    }

    private fun savePrefs() {
        runCatching {
            dataDir.mkdirs()
            val temp = File(dataDir, "settings.properties.tmp")
            temp.writer(Charsets.UTF_8).use { props.store(it, "LAN Drop desktop") }
            atomicReplace(temp, prefsFile)
        }
    }

    private fun atomicReplace(temp: File, target: File) {
        try {
            java.nio.file.Files.move(
                temp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            runCatching {
                java.nio.file.Files.move(
                    temp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
    }

    /** Removes partial files left behind by a killed process. */
    private fun sweepPartialFiles() {
        runCatching {
            receiveDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith(".") && it.name.endsWith(".part") }
                ?.forEach { it.delete() }
        }
    }

    private fun refreshNetwork() {
        val info = NetworkUtils.currentLan()
        _status.update { it.copy(onLan = info.onLan, localIp = info.ip) }
    }

    /**
     * Some hotspot hosts never receive client broadcasts. Clients that can see
     * the host refresh a lightweight TCP hello so the host learns them through
     * the same port it already uses to receive files.
     */
    private suspend fun helloLoop() {
        while (true) {
            sendHellos()
            delay(4000)
        }
    }

    private fun sendHellos() {
        val targets = _peers.value
        if (targets.isEmpty()) return
        val id = deviceId()
        val name = _status.value.deviceName
        val model = deviceModel()
        targets.forEach { peer ->
            scope.launch {
                runCatching {
                    Socket().use { socket ->
                        socket.keepAlive = true
                        socket.connect(InetSocketAddress(peer.host, peer.port), 3000)
                        socket.soTimeout = 3000
                        val output = socket.getOutputStream()
                        output.write(
                            Protocol.helloMessage(
                                id,
                                name,
                                model,
                                Protocol.TRANSFER_PORT
                            ).toByteArray(Charsets.UTF_8)
                        )
                        output.flush()
                        runCatching { Protocol.readLine(socket.getInputStream()) }
                    }
                }
            }
        }
    }

    private fun onTransferEvent(event: TransferEvent) {
        when (event) {
            is TransferEvent.Started -> {
                speedSamples[event.item.id] =
                    SpeedSample(event.item.bytes, System.currentTimeMillis())
                _transfers.update { list ->
                    list.filterNot { it.id == event.item.id } + event.item
                }
            }

            is TransferEvent.Progress -> updateProgress(event.id, event.bytes)
            is TransferEvent.Finished -> finishTransfer(event)
            is TransferEvent.Failed -> failTransfer(event)
        }
    }

    private fun updateProgress(id: String, bytes: Long) {
        val now = System.currentTimeMillis()
        _transfers.update { list ->
            list.map { item ->
                if (item.id != id || item.state != TransferState.ACTIVE) {
                    item
                } else {
                    val clamped = if (item.totalBytes > 0L) {
                        bytes.coerceAtMost(item.totalBytes)
                    } else {
                        bytes
                    }
                    val sample = speedSamples[id]
                    var speed = item.speedBps
                    if (sample != null) {
                        val elapsed = now - sample.time
                        if (elapsed >= 400) {
                            val instant = ((clamped - sample.bytes).coerceAtLeast(0L) * 1000L) / elapsed
                            speed = if (item.speedBps <= 0L) instant else (item.speedBps * 2 + instant) / 3
                            speedSamples[id] = SpeedSample(clamped, now)
                        }
                    }
                    item.copy(bytes = clamped, speedBps = speed)
                }
            }
        }
    }

    private fun finishTransfer(event: TransferEvent.Finished) {
        val item = _transfers.value.firstOrNull { it.id == event.id } ?: return
        _transfers.update { list ->
            list.map {
                if (it.id == event.id) {
                    it.copy(bytes = it.totalBytes, speedBps = 0, state = TransferState.DONE)
                } else {
                    it
                }
            }
        }
        speedSamples.remove(event.id)
        addHistory(
            HistoryEntry(
                id = item.id,
                fileName = item.fileName,
                sizeBytes = item.totalBytes,
                direction = item.direction,
                peerName = item.peerName,
                timestamp = System.currentTimeMillis(),
                path = event.file?.absolutePath
            )
        )
        if (item.direction == Direction.INCOMING) {
            refreshReceived()
        }
        _events.tryEmit(
            if (item.direction == Direction.INCOMING) "已接收 ${item.fileName}"
            else "已发送 ${item.fileName}"
        )
        scope.launch {
            delay(1600)
            _transfers.update { list -> list.filterNot { it.id == event.id } }
        }
    }

    private fun failTransfer(event: TransferEvent.Failed) {
        if (_transfers.value.none { it.id == event.id }) return
        _transfers.update { list ->
            list.map {
                if (it.id == event.id) {
                    it.copy(state = TransferState.FAILED, error = event.error, speedBps = 0)
                } else {
                    it
                }
            }
        }
        speedSamples.remove(event.id)
        _events.tryEmit("传输失败：${event.error}")
        scope.launch {
            delay(2600)
            _transfers.update { list -> list.filterNot { it.id == event.id } }
        }
    }

    private fun addHistory(entry: HistoryEntry) {
        val updated = (listOf(entry) + _history.value).take(HISTORY_LIMIT)
        _history.value = updated
        scope.launch { HistoryStore.save(historyFile, updated) }
    }
}