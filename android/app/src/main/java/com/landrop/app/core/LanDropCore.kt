package com.landrop.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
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
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Single process-wide holder for discovery, the receiving server and transfer state.
 * Created in [com.landrop.app.LanDropApplication]; kept alive by the foreground service.
 */
// Holds only the application context, which lives as long as the process.
@SuppressLint("StaticFieldLeak")
object LanDropCore {

    private const val PREFS = "landrop_prefs"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_RECEIVING = "receiving_enabled"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val HISTORY_LIMIT = 500

    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferItem>>(emptyList())
    val transfers: StateFlow<List<TransferItem>> = _transfers.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _pendingFiles = MutableStateFlow<List<PendingFile>>(emptyList())
    val pendingFiles: StateFlow<List<PendingFile>> = _pendingFiles.asStateFlow()

    private val _status = MutableStateFlow(CoreStatus())
    val status: StateFlow<CoreStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var discovery: Discovery? = null
    private var server: TransferServer? = null
    private var client: TransferClient? = null
    private var statusJob: Job? = null
    private var helloJob: Job? = null
    private var cleanupJob: Job? = null

    private val speedSamples = ConcurrentHashMap<String, SpeedSample>()

    @Volatile
    private var running = false

    private data class SpeedSample(val bytes: Long, val time: Long)

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() }
            ?: defaultDeviceName()
        val themeMode = prefs.getString(KEY_THEME_MODE, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.LIGHT
        _status.update {
            it.copy(
                deviceName = name,
                receivingEnabled = prefs.getBoolean(KEY_RECEIVING, true),
                themeMode = themeMode
            )
        }
        _history.value = HistoryStore.load(appContext)
        SendCache.sweepStartup(appContext)
        receiveDir().mkdirs()
        sweepPartialFiles()
        refreshNetwork()
    }

    @Synchronized
    fun start() {
        if (!::appContext.isInitialized || running) return
        running = true
        receiveDir().mkdirs()

        val engine = Discovery(
            selfId = deviceId(),
            selfName = { _status.value.deviceName },
            gatewayTargets = { NetworkUtils.gatewayAddresses(appContext) },
            onPeers = { list -> _peers.value = list },
            onError = { message -> _events.tryEmit(message) }
        )
        val receiver = TransferServer(
            receiveDir = receiveDir(),
            accepting = { _status.value.receivingEnabled },
            onHello = { peer -> engine.addPeer(peer) },
            listener = ::onTransferEvent
        )
        val sender = TransferClient(
            context = appContext,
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
        cleanupJob = scope.launch {
            while (isActive) {
                delay(30L * 60L * 1000L)
                SendCache.sweepPeriodic(appContext)
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        statusJob?.cancel()
        statusJob = null
        helloJob?.cancel()
        helloJob = null
        cleanupJob?.cancel()
        cleanupJob = null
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

    /** Stages picked files even when no network is available. */
    fun addPendingFiles(uris: List<Uri>) {
        if (!::appContext.isInitialized || uris.isEmpty()) return
        scope.launch {
            val known = _pendingFiles.value.mapTo(HashSet()) { it.uri }
            val additions = ArrayList<PendingFile>()
            var duplicates = 0
            var unreadable = 0
            for (uri in uris) {
                val key = uri.toString()
                if (!known.add(key)) {
                    duplicates++
                    continue
                }
                val file = resolveFile(uri)
                if (file == null) {
                    unreadable++
                    continue
                }
                additions += PendingFile(
                    id = UUID.randomUUID().toString(),
                    uri = key,
                    name = file.name,
                    size = file.size,
                    mime = file.mime
                )
            }
            if (additions.isNotEmpty()) {
                _pendingFiles.update { it + additions }
            }
            when {
                unreadable > 0 -> _events.tryEmit("已跳过 $unreadable 个无法读取的文件")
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
        if (!::appContext.isInitialized) return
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
                    uri = Uri.parse(pending.uri),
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
        if (!::appContext.isInitialized) return
        val name = raw.trim().take(24).ifBlank { defaultDeviceName() }
        if (name == _status.value.deviceName) return
        prefs.edit().putString(KEY_DEVICE_NAME, name).apply()
        _status.update { it.copy(deviceName = name) }
        // Announce immediately instead of waiting for the next 2 s beacon, and
        // refresh the TCP hello so peers on broadcast-filtering hotspots learn
        // the new name too. Peer identity is the device UUID, so no socket is
        // touched and an in-flight transfer keeps running.
        scope.launch {
            discovery?.announceNow()
            sendHellos()
        }
    }

    fun setReceivingEnabled(enabled: Boolean) {
        if (!::appContext.isInitialized) return
        prefs.edit().putBoolean(KEY_RECEIVING, enabled).apply()
        _status.update { it.copy(receivingEnabled = enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        if (!::appContext.isInitialized) return
        if (_status.value.themeMode == mode) return
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _status.update { it.copy(themeMode = mode) }
    }

    fun clearHistory() {
        if (!::appContext.isInitialized) return
        _history.value = emptyList()
        scope.launch { HistoryStore.save(appContext, emptyList()) }
    }

    fun receiveDir(): File {
        val root = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "Download")
        return File(root, "LanDrop").apply { if (!exists()) mkdirs() }
    }

    /** Removes partial files left behind by a killed process. */
    private fun sweepPartialFiles() {
        runCatching {
            receiveDir().listFiles()
                ?.filter { it.isFile && it.name.startsWith(".") && it.name.endsWith(".part") }
                ?.forEach { it.delete() }
        }
    }

    fun listReceivedFiles(): List<ReceivedFile> {
        if (!::appContext.isInitialized) return emptyList()
        val dir = receiveDir()
        return runCatching {
            dir.listFiles()
                ?.asSequence()
                ?.filter {
                    it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".part")
                }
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

    /** Deletes a file only if it really lives inside the receive directory. */
    fun deleteReceivedFile(path: String): Boolean {
        if (!::appContext.isInitialized) return false
        val root = runCatching { receiveDir().canonicalFile }.getOrNull() ?: return false
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        if (!target.path.startsWith(root.path + File.separator)) return false
        return runCatching { target.delete() }.getOrDefault(false)
    }

    private fun defaultDeviceName(): String =
        Build.MODEL?.take(24)?.takeIf { it.isNotBlank() } ?: "Android 设备"

    private fun deviceId(): String {
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    private fun refreshNetwork() {
        if (!::appContext.isInitialized) return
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
        val model = Build.MODEL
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

    private fun resolveFile(uri: Uri): TransferClient.OutgoingFile? {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File) ?: return null
            if (!file.isFile) return null
            val fileSize = file.length()
            if (fileSize <= 0L) return null
            val mime = appContext.contentResolver.getType(uri)
                ?: MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT))
            return TransferClient.OutgoingFile(
                uri = uri,
                name = Files.safeFileName(file.name),
                size = fileSize,
                mime = mime
            )
        }

        return try {
            val resolver = appContext.contentResolver
            var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
        var size = -1L
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        if (size <= 0L) {
            size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }
        if (size <= 0L) null
        else TransferClient.OutgoingFile(
            uri = uri,
            name = Files.safeFileName(name),
            size = size,
            mime = resolver.getType(uri)
        )
    } catch (_: Exception) {
            null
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

            is TransferEvent.Phase -> {
                speedSamples.remove(event.id)
                _transfers.update { list ->
                    list.map { item ->
                        if (item.id != event.id) {
                            item
                        } else {
                            item.copy(
                                phase = event.phase,
                                totalBytes = event.totalBytes ?: item.totalBytes,
                                bytes = 0L,
                                speedBps = 0L
                            )
                        }
                    }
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
        scope.launch { HistoryStore.save(appContext, updated) }
    }
}