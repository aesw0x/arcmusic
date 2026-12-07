package com.aeswox.arcmusic.sharing

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import com.aeswox.arcmusic.MusicViewModel // Needed for importM3uPlaylist if available from a static context, or we can broadcast it. But actually MusicViewModel is a ViewModel. We might need a different way to import.
import com.aeswox.arcmusic.db.MusicRepository
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import android.content.ContentValues
import android.provider.MediaStore
import android.content.Intent

enum class SharingState {
    IDLE,
    ADVERTISING,
    DISCOVERING,
    CONNECTED,
    TRANSFERRING,
    COMPLETED,
    ERROR
}

data class DiscoveredEndpoint(val id: String, val name: String, val deviceKey: String = id)
data class ConnectionRequest(val endpointId: String, val endpointName: String, val authCode: String)

@Singleton
class NearbySharingManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository,
    private val importMediaUseCase: ImportMediaUseCase
) {
    private val connectionsClient: ConnectionsClient = Nearby.getConnectionsClient(context)
    private val strategy = Strategy.P2P_STAR
    private val serviceId = "com.aeswox.arcmusic.SERVICE_ID"
    private val prefs = context.getSharedPreferences("nearby_sharing_prefs", Context.MODE_PRIVATE)

    var userName: String
        get() = prefs.getString("device_name", android.os.Build.MODEL) ?: android.os.Build.MODEL
        set(value) {
            prefs.edit().putString("device_name", value).apply()
        }

    /** Persistent 6-char ID that survives reinstalls and distinguishes two phones of the same model. */
    private val deviceUniqueId: String = prefs.getString("device_unique_id", null) ?: run {
        val newId = java.util.UUID.randomUUID().toString().take(6)
        prefs.edit().putString("device_unique_id", newId).apply()
        newId
    }
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processingJobs = java.util.Collections.synchronizedList(mutableListOf<kotlinx.coroutines.Job>())

    private val _sharingState = MutableStateFlow(SharingState.IDLE)
    val sharingState: StateFlow<SharingState> = _sharingState.asStateFlow()

    private val _transferProgress = MutableStateFlow(0f)
    val transferProgress: StateFlow<Float> = _transferProgress.asStateFlow()
    
    private val _totalTransferCount = MutableStateFlow(0)
    val totalTransferCount: StateFlow<Int> = _totalTransferCount.asStateFlow()

    private val _completedTransferCount = MutableStateFlow(0)
    val completedTransferCount: StateFlow<Int> = _completedTransferCount.asStateFlow()
    
    private val _currentTransferTitle = MutableStateFlow<String?>(null)
    val currentTransferTitle: StateFlow<String?> = _currentTransferTitle.asStateFlow()
    
    private val _currentTransferArtworkB64 = MutableStateFlow<String?>(null)
    val currentTransferArtworkB64: StateFlow<String?> = _currentTransferArtworkB64.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    private val _incomingSenderName = MutableStateFlow<String?>(null)
    val incomingSenderName: StateFlow<String?> = _incomingSenderName.asStateFlow()

    private val _discoveredEndpoints = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    val discoveredEndpoints: StateFlow<List<DiscoveredEndpoint>> = _discoveredEndpoints.asStateFlow()

    private val _connectionRequest = MutableStateFlow<ConnectionRequest?>(null)
    val connectionRequest: StateFlow<ConnectionRequest?> = _connectionRequest.asStateFlow()

    private var currentPayload: SharePayload? = null
    private var isInitiator = false
    @Volatile private var passiveListeningRequested = false
    @Volatile private var passiveListeningShowsState = false
    @Volatile private var passiveAdvertising = false
    @Volatile private var passiveDiscovering = false
    @Volatile private var passiveSessionStarting = false
    @Volatile private var pendingEndpointId: String? = null
    @Volatile private var passiveRetryCount = 0
    private var passiveRetryJob: kotlinx.coroutines.Job? = null

    /** Keeps Nearby ready for NFC initiated connections while the app is in the foreground. */
    fun setPassiveListening(enabled: Boolean, showState: Boolean) {
        passiveListeningRequested = enabled
        passiveListeningShowsState = showState
        if (!enabled) {
            passiveRetryJob?.cancel()
            passiveRetryJob = null
            passiveRetryCount = 0
            stopAdvertising()
            stopDiscovery()
            passiveAdvertising = false
            passiveDiscovering = false
            return
        }
        passiveRetryCount = 0
        ensurePassiveListening()
    }

    private fun ensurePassiveListening() {
        if (!passiveListeningRequested || activeEndpointId != null ||
            _sharingState.value == SharingState.CONNECTED ||
            _sharingState.value == SharingState.TRANSFERRING ||
            // Always block re-entry on COMPLETED regardless of showState — without this, the passive
            // session restarts before the previous Nearby session finishes tearing down, causing a
            // silent ALREADY_ADVERTISING / ALREADY_DISCOVERING failure on the next tap.
            _sharingState.value == SharingState.COMPLETED) return
        if ((passiveAdvertising && passiveDiscovering) || passiveSessionStarting) return

        // Start both sides before waiting for callbacks; a failure in either side retries the pair.
        isInitiator = false
        passiveSessionStarting = true
        startAdvertising(updateState = false)
        startDiscovery(updateState = false)
        passiveRetryJob?.cancel()
        passiveRetryJob = coroutineScope.launch {
            delay(1_500)
            if (passiveListeningRequested && (!passiveAdvertising || !passiveDiscovering)) {
                passiveSessionStarting = false
                stopAdvertising()
                stopDiscovery()
                passiveAdvertising = false
                passiveDiscovering = false
                if (passiveRetryCount < 5) {
                    val backoffMs = minOf(30_000L, 1_500L shl passiveRetryCount)
                    passiveRetryCount++
                    delay(backoffMs)
                    ensurePassiveListening()
                }
            } else {
                passiveRetryCount = 0
                passiveSessionStarting = false
                if (passiveListeningShowsState && _sharingState.value == SharingState.IDLE) {
                    _sharingState.value = SharingState.DISCOVERING
                }
            }
        }
    }

    // Store expected metadata by Payload ID (for receiving)
    private val expectedMetadata = java.util.concurrent.ConcurrentHashMap<Long, JSONObject>()
    // Store completed files whose metadata arrived slightly later
    private val pendingCompletedFiles = java.util.concurrent.ConcurrentHashMap<Long, Pair<android.net.Uri?, File?>>()
    // Store sent payloads to track when to delete temp files
    private val sentFiles = java.util.concurrent.ConcurrentHashMap<Long, File>()

    @Volatile
    private var expectedNfcToken: String? = null
    
    private val discoveredNfcTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    
    fun connectViaNfcToken(token: String) {
        expectedNfcToken = token

        // Only match against endpoints that are currently live in the discovery list.
        // discoveredNfcTokens is intentionally not cleared on session restart (Fix 2), so it can
        // hold entries from a previous Nearby session whose endpoint IDs are no longer valid.
        // Cross-referencing with _discoveredEndpoints filters those stale entries out.
        val activeIds = _discoveredEndpoints.value.map { it.id }.toSet()
        val match = discoveredNfcTokens.entries.find { it.key in activeIds && it.value == token }
        if (match != null) {
            requestConnection(match.key)
        }
    }

    fun setPayload(payload: SharePayload) {
        currentPayload = payload
    }

    /** Call before opening ShareScreen to ensure a clean state for a new session. */
    fun reset() {
        activeEndpointId?.let { connectionsClient.disconnectFromEndpoint(it) }
        activeEndpointId = null
        currentPayload = null
        payloadQueue.clear()
        activePayloads.clear()
        sentFiles.values.forEach { if (it.exists()) runCatching { it.delete() } }
        sentFiles.clear()
        expectedMetadata.clear()
        pendingCompletedFiles.clear()
        incomingFiles.clear()
        incomingUris.clear()
        totalFileCount = 0
        completedFileCount = 0
        filePayloadIds.clear()
        _sharingState.value = SharingState.IDLE
        _transferProgress.value = 0f
        _totalTransferCount.value = 0
        _completedTransferCount.value = 0
        _currentTransferTitle.value = null
        _currentTransferArtworkB64.value = null
        _isReceiving.value = false
        _incomingSenderName.value = null
        _connectionRequest.value = null
        expectedNfcToken = null
        updateTransferService(SharingState.IDLE)
        ensurePassiveListening()
    }

    private val payloadQueue = java.util.Collections.synchronizedList(mutableListOf<com.aeswox.arcmusic.db.entities.Track>())
    @Volatile
    private var activeEndpointId: String? = null

    // Unified progress tracking across all files in a batch
    @Volatile private var totalFileCount = 0
    @Volatile private var completedFileCount = 0
    private val filePayloadIds: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet() // only actual file payloads, not metadata bytes

    private fun processNextInQueue() {
        val endpointId = activeEndpointId ?: return
        val nextTrack = synchronized(payloadQueue) {
            if (payloadQueue.isEmpty()) null else payloadQueue.removeAt(0)
        }
        if (nextTrack == null) {
            // All tracks sent — switch to COMPLETED and disconnect
            _sharingState.value = SharingState.COMPLETED
            updateTransferService(SharingState.IDLE)
            connectionsClient.disconnectFromEndpoint(endpointId)
            activeEndpointId = null
            currentPayload = null
            totalFileCount = 0
            completedFileCount = 0
            filePayloadIds.clear()
            coroutineScope.launch {
                delay(3_000)
                if (_sharingState.value == SharingState.COMPLETED) {
                    _sharingState.value = SharingState.IDLE
                    ensurePassiveListening()
                }
            }
            return
        }
        sendTrackFile(endpointId, nextTrack)
    }

    @Volatile private var lastServiceNotifyTimeMs = 0L
    @Volatile private var lastServiceProgressPct = -1
    @Volatile private var lastServiceWasTransferring = false

    private fun updateTransferService(state: SharingState, progress: Float = 0f) {
        val intent = Intent(context, NearbyTransferService::class.java)
        if (state == SharingState.TRANSFERRING) {
            val pct = (progress * 100).toInt().coerceIn(0, 100)
            val now = android.os.SystemClock.elapsedRealtime()
            val shouldSend = !lastServiceWasTransferring || pct >= 100 ||
                (pct != lastServiceProgressPct && now - lastServiceNotifyTimeMs >= 500L)
            if (!shouldSend) return
            intent.putExtra("PROGRESS", pct)
            val started = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.isSuccess
            if (started) {
                lastServiceWasTransferring = true
                lastServiceProgressPct = pct
                lastServiceNotifyTimeMs = now
            }
        } else if (lastServiceWasTransferring) {
            lastServiceWasTransferring = false
            lastServiceProgressPct = -1
            runCatching { context.stopService(intent) }
        }
    }

    private val incomingFiles = java.util.concurrent.ConcurrentHashMap<Long, File>()
    private val incomingUris = java.util.concurrent.ConcurrentHashMap<Long, android.net.Uri>()
    private val activePayloads: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val actualPayloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            // This callback only runs for payloads received from the remote endpoint.
            // The local device may still have initiated the Nearby connection (NFC tap flow).
            _isReceiving.value = true
            activePayloads.add(payload.id)
            _sharingState.value = SharingState.TRANSFERRING

            if (payload.type == Payload.Type.BYTES) {
                try {
                    val bytes = payload.asBytes() ?: run {
                        activePayloads.remove(payload.id)
                        return
                    }
                    val jsonStr = String(bytes, Charsets.UTF_8)
                    val json = JSONObject(jsonStr)
                    if (json.has("payloadId")) {
                        val targetPayloadId = json.getLong("payloadId")
                        val pendingFile = pendingCompletedFiles.remove(targetPayloadId)
                        if (pendingFile != null) {
                            val job = coroutineScope.launch {
                                importMediaUseCase.processReceivedPayload(pendingFile.first, pendingFile.second, json)
                            }
                            processingJobs.add(job)
                        } else {
                            expectedMetadata[targetPayloadId] = json
                        }
                        val type = json.optString("type")
                        if (json.has("totalCount")) {
                            totalFileCount = json.getInt("totalCount")
                            _totalTransferCount.value = totalFileCount
                        }
                        if (type == "track") {
                            _currentTransferTitle.value = json.optString("title")
                            if (json.has("thumbnailB64")) {
                                _currentTransferArtworkB64.value = json.optString("thumbnailB64")
                            }
                        }
                    } else if (json.optString("type") == "thumbnail_update") {
                        // Artwork delivered asynchronously after the file transfer has already started
                        _currentTransferArtworkB64.value = json.optString("thumbnailB64")
                        // thumbnail_update is a fire-and-forget bytes payload — remove it from
                        // activePayloads so it doesn't block the completion check.
                        activePayloads.remove(payload.id)
                    }
                } catch (e: Exception) {
                    activePayloads.remove(payload.id)
                    e.printStackTrace()
                }
            } else if (payload.type == Payload.Type.FILE) {
                filePayloadIds.add(payload.id)
                updateTransferService(SharingState.TRANSFERRING, 0f)
                payload.asFile()?.asUri()?.let { uri ->
                    incomingUris[payload.id] = uri
                } ?: payload.asFile()?.asJavaFile()?.let { file ->
                    incomingFiles[payload.id] = file
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            if (update.status == PayloadTransferUpdate.Status.IN_PROGRESS) {
                _sharingState.value = SharingState.TRANSFERRING
                // Only update progress for actual file payloads (not tiny metadata bytes-payloads)
                if (update.payloadId in filePayloadIds && update.totalBytes > 0 && totalFileCount > 0) {
                    val fileProgress = update.bytesTransferred.toFloat() / update.totalBytes.toFloat()
                    val unified = (completedFileCount + fileProgress) / totalFileCount
                    _transferProgress.value = unified
                    updateTransferService(SharingState.TRANSFERRING, unified)
                }
            } else if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                activePayloads.remove(update.payloadId)
                if (update.payloadId in filePayloadIds) {
                    filePayloadIds.remove(update.payloadId)
                    completedFileCount++
                    _completedTransferCount.value = completedFileCount
                    if (totalFileCount > 0) {
                        val unified = completedFileCount.toFloat() / totalFileCount
                        _transferProgress.value = unified
                        updateTransferService(SharingState.TRANSFERRING, unified)
                    }
                }
                
                val receivedUri = incomingUris.remove(update.payloadId)
                val receivedFile = incomingFiles.remove(update.payloadId)
                
                if (receivedUri != null || receivedFile != null) {
                    val metadata = expectedMetadata.remove(update.payloadId)
                    if (metadata != null) {
                        val job = coroutineScope.launch {
                            importMediaUseCase.processReceivedPayload(receivedUri, receivedFile, metadata)
                        }
                        processingJobs.add(job)
                    } else {
                        pendingCompletedFiles[update.payloadId] = receivedUri to receivedFile
                    }
                }

                if (activePayloads.isEmpty()) {
                    if (payloadQueue.isNotEmpty()) {
                        processNextInQueue()
                    } else if (totalFileCount > 0 && completedFileCount < totalFileCount) {
                        // Receiver side: batch is incomplete, wait for the next payload
                    } else {
                        // All payloads processed — finalize and reset connection
                        coroutineScope.launch {
                            val jobsSnapshot = synchronized(processingJobs) { processingJobs.toList().also { processingJobs.clear() } }
                            kotlinx.coroutines.joinAll(*jobsSnapshot.toTypedArray())
                            importMediaUseCase.finalizeImport()
                            _sharingState.value = SharingState.COMPLETED
                            activeEndpointId?.let { connectionsClient.disconnectFromEndpoint(it) }
                            activeEndpointId = null
                            updateTransferService(SharingState.IDLE)
                            delay(3_000)
                            if (_sharingState.value == SharingState.COMPLETED) {
                                _sharingState.value = SharingState.IDLE
                                ensurePassiveListening()
                            }
                        }
                    }
                }
                
                sentFiles.remove(update.payloadId)?.let { file ->
                    if (file.exists() && (file.name.endsWith(".zip") || file.name.endsWith(".m3u"))) {
                        runCatching { file.delete() }
                    }
                }
            } else if (update.status == PayloadTransferUpdate.Status.FAILURE || update.status == PayloadTransferUpdate.Status.CANCELED) {
                incomingUris.remove(update.payloadId)
                incomingFiles.remove(update.payloadId)?.let { file ->
                    if (file.exists()) runCatching { file.delete() }
                }
                pendingCompletedFiles.remove(update.payloadId)
                
                sentFiles.remove(update.payloadId)?.let { file ->
                    if (file.exists() && (file.name.endsWith(".zip") || file.name.endsWith(".m3u"))) {
                        runCatching { file.delete() }
                    }
                }
                
                activePayloads.remove(update.payloadId)
                if (activePayloads.isEmpty()) {
                    _sharingState.value = SharingState.IDLE
                    _isReceiving.value = false
                    updateTransferService(SharingState.IDLE)
                    activeEndpointId?.let { connectionsClient.disconnectFromEndpoint(it) }
                    activeEndpointId = null
                    ensurePassiveListening()
                }
            }
        }
    }



    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (isInitiator) {
                _incomingSenderName.value = info.endpointName.substringBefore("|")
                acceptConnection(endpointId)
            } else {
                // Sender side logic: Check if the receiver passed back our exact token in their name
                val parts = if (info.endpointName.contains("|")) info.endpointName.split("|") else null
                val receiverToken = parts?.getOrNull(1)?.takeIf { it.isNotEmpty() }
                val currentToken = com.aeswox.arcmusic.sharing.NfcShareService.currentToken
                val cleanName = parts?.getOrNull(0) ?: info.endpointName
                _incomingSenderName.value = cleanName

                if (receiverToken != null && currentToken != null && receiverToken == currentToken) {
                    acceptConnection(endpointId) // Seamless tap-to-share!
                } else {
                    _connectionRequest.value = ConnectionRequest(endpointId, cleanName, info.authenticationToken)
                }
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingEndpointId = null
            if (result.status.isSuccess) {
                // Token has served its purpose — clear it now that we're connected.
                // Deliberately NOT cleared in requestConnection() so that a failed attempt
                // leaves expectedNfcToken intact for onEndpointFound to auto-retry.
                expectedNfcToken = null
                activeEndpointId = endpointId
                resetTransferPresentationForNewConnection()
                _sharingState.value = SharingState.CONNECTED
                passiveAdvertising = false
                passiveDiscovering = false
                stopDiscovery()
                stopAdvertising()

                // If we have a payload to send, start preparing and sending it
                currentPayload?.let { payload ->
                    sendPayloadPackage(endpointId, payload)
                }
            } else {
                activeEndpointId = null
                _sharingState.value = SharingState.ERROR
                NfcShareService.markConnectionFailed()
                updateTransferService(SharingState.ERROR)
                ensurePassiveListening()
            }
        }

        override fun onDisconnected(endpointId: String) {
            if (pendingEndpointId == endpointId) pendingEndpointId = null
            isInitiator = false
            if (_sharingState.value != SharingState.COMPLETED) {
                _sharingState.value = SharingState.IDLE
                _transferProgress.value = 0f
                _isReceiving.value = false
                updateTransferService(SharingState.IDLE)
                activeEndpointId = null
                ensurePassiveListening()
            } else {
                // Transfer completed — leave state as COMPLETED so the UI completion card stays
                // visible, then resume passive listening after a short grace period.
                // ensurePassiveListening() would be blocked on COMPLETED immediately, so we
                // schedule it after clearing the state ourselves.
                coroutineScope.launch {
                    delay(3_000)
                    if (_sharingState.value == SharingState.COMPLETED) {
                        _sharingState.value = SharingState.IDLE
                    }
                    ensurePassiveListening()
                }
            }
        }
    }

    private fun sendPayloadPackage(endpointId: String, payload: SharePayload) {
        coroutineScope.launch {
            activeEndpointId = endpointId
            payloadQueue.clear()
            try {
                when (payload) {
                    is SharePayload.SingleTrack -> {
                        val track = repository.getTrackById(payload.trackId)
                        if (track != null) {
                            payloadQueue.add(track)
                        }
                    }
                    is SharePayload.MultipleTracks -> {
                        for (id in payload.trackIds) {
                            val track = repository.getTrackById(id)
                            if (track != null) {
                                payloadQueue.add(track)
                            }
                        }
                    }
                    is SharePayload.Artist -> {
                        val artist = repository.getArtistById(payload.artistId).first()
                        if (artist != null) {
                            val tracks = repository.getTracksByArtist(artist.name).first()
                            payloadQueue.addAll(tracks)
                        }
                    }
                    is SharePayload.Album -> {
                        val album = repository.getAlbumById(payload.albumId).first()
                        if (album != null) {
                            val tracks = repository.getTracksByAlbum(album.title).first()
                            payloadQueue.addAll(tracks)
                        }
                    }
                    is SharePayload.Playlist -> {
                        val tracks = repository.getTracksForPlaylist(payload.playlistId).first()
                        if (tracks.isNotEmpty()) {
                            val sb = StringBuilder()
                            sb.append("#EXTM3U\n")
                            sb.append("#PLAYLIST:${payload.playlistId}\n")
                            for (track in tracks) {
                                val durationSec = track.durationMs / 1000
                                sb.append("#EXTINF:${durationSec},${track.artist} - ${track.title}\n")
                                val file = File(track.filePath)
                                sb.append("${file.name}\n")
                            }
                            
                            val m3uFile = File(context.cacheDir, "playlist_${System.currentTimeMillis()}.m3u")
                            m3uFile.writeText(sb.toString())
                            val m3uPayload = Payload.fromFile(m3uFile)
                            sentFiles[m3uPayload.id] = m3uFile
                            
                            val m3uMetadata = JSONObject().apply {
                                put("type", "playlist_m3u")
                                put("payloadId", m3uPayload.id)
                                put("playlistName", payload.playlistId)
                                put("totalCount", tracks.size + 1)
                            }
                            
                            val metadataPayload = Payload.fromBytes(m3uMetadata.toString().toByteArray(Charsets.UTF_8))
                            activePayloads.add(metadataPayload.id)
                            activePayloads.add(m3uPayload.id)
                            _sharingState.value = SharingState.TRANSFERRING
                            
                            connectionsClient.sendPayload(endpointId, metadataPayload)
                            connectionsClient.sendPayload(endpointId, m3uPayload)
                            
                            payloadQueue.addAll(tracks)
                            
                            totalFileCount = tracks.size + 1
                            completedFileCount = 0
                            _totalTransferCount.value = totalFileCount
                            _completedTransferCount.value = completedFileCount
                            filePayloadIds.clear()
                            filePayloadIds.add(m3uPayload.id)
                        } else {
                            totalFileCount = 0
                            completedFileCount = 0
                            _totalTransferCount.value = totalFileCount
                            _completedTransferCount.value = completedFileCount
                            filePayloadIds.clear()
                        }
                    }
                }
                
                if (payload !is SharePayload.Playlist) {
                    // Initialise unified progress counters now that we know the full batch size
                    totalFileCount = payloadQueue.size
                    completedFileCount = 0
                    _totalTransferCount.value = totalFileCount
                    _completedTransferCount.value = completedFileCount
                    filePayloadIds.clear()
                }

                if (activePayloads.isEmpty() && payloadQueue.isNotEmpty()) {
                    processNextInQueue()
                }
            } catch (e: Exception) {
                Log.e("NearbySharingManager", "Failed to send payload", e)
            }
        }
    }

    private fun sendTrackFile(endpointId: String, track: com.aeswox.arcmusic.db.entities.Track) {
        val file = File(track.filePath)
        if (!file.exists()) {
            totalFileCount = (totalFileCount - 1).coerceAtLeast(0)
            _totalTransferCount.value = totalFileCount
            processNextInQueue()
            return
        }

        // This field is also used by the global progress pill; publish the active sender-side track.
        _currentTransferTitle.value = track.title

        val filePayload = Payload.fromFile(file)
        filePayloadIds.add(filePayload.id)

        // Send metadata (no thumbnail) + the file payload right away so Nearby starts
        // the actual transfer immediately. MediaMetadataRetriever.setDataSource() can block
        // 3-6 s on large FLAC/ALAC files — running it here used to delay the visible transfer
        // start by that entire amount on top of the 2-3 s Nearby handshake.
        val metadata = JSONObject().apply {
            put("payloadId", filePayload.id)
            put("type", "track")
            put("title", track.title)
            put("ext", file.extension)
            put("filename", file.name)
            put("totalCount", totalFileCount)
        }
        val metadataPayload = Payload.fromBytes(metadata.toString().toByteArray(Charsets.UTF_8))
        activePayloads.add(metadataPayload.id)
        activePayloads.add(filePayload.id)
        _sharingState.value = SharingState.TRANSFERRING

        connectionsClient.sendPayload(endpointId, metadataPayload)
        connectionsClient.sendPayload(endpointId, filePayload)

        // Extract artwork in the background and deliver it as a supplemental payload.
        // The receiver handles "thumbnail_update" to update its UI without affecting transfer
        // bookkeeping (it is not tracked in activePayloads / filePayloadIds).
        coroutineScope.launch {
            try {
                val mmr = android.media.MediaMetadataRetriever()
                mmr.setDataSource(file.absolutePath)
                val picture = mmr.embeddedPicture
                mmr.release()
                if (picture != null && activeEndpointId == endpointId) {
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(picture, 0, picture.size)
                    val scaled = android.graphics.Bitmap.createScaledBitmap(bmp, 400, 400, true)
                    val out = java.io.ByteArrayOutputStream()
                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 65, out)
                    val thumbnailB64 = if (out.size() < 24000) {
                        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    } else {
                        out.reset()
                        val smaller = android.graphics.Bitmap.createScaledBitmap(bmp, 200, 200, true)
                        smaller.compress(android.graphics.Bitmap.CompressFormat.JPEG, 50, out)
                        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    }
                    val thumbUpdate = JSONObject().apply {
                        put("type", "thumbnail_update")
                        put("thumbnailB64", thumbnailB64)
                    }
                    connectionsClient.sendPayload(
                        endpointId,
                        Payload.fromBytes(thumbUpdate.toString().toByteArray(Charsets.UTF_8))
                    )
                }
            } catch (e: Exception) {
                // Artwork is optional — ignore extraction failures silently
            }
        }
    }

    /** Reset display-only fields at the start of a new session without changing transfer bookkeeping. */
    private fun resetTransferPresentationForNewConnection() {
        _transferProgress.value = 0f
        _completedTransferCount.value = 0
        _totalTransferCount.value = 0
        _currentTransferTitle.value = null
        _currentTransferArtworkB64.value = null
        _isReceiving.value = false
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            var displayName = info.endpointName
            var token: String? = null
            var remoteDeviceKey = endpointId
            if (displayName.contains("|")) {
                val parts = displayName.split("|")
                displayName = parts.getOrNull(0) ?: info.endpointName
                token = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
                remoteDeviceKey = parts.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: endpointId
            }

            if (token != null) {
                discoveredNfcTokens[endpointId] = token
            }

            // Atomic update: remove any stale entry for this endpoint or device, then add fresh one.
            // This prevents a restarted receiver from appearing twice, and ensures two concurrent
            // discoveries (milliseconds apart) don't overwrite each other via a read-modify-write race.
            _discoveredEndpoints.update { current ->
                val filtered = current.filterNot { it.id == endpointId || it.deviceKey == remoteDeviceKey }
                filtered + DiscoveredEndpoint(id = endpointId, name = displayName, deviceKey = remoteDeviceKey)
            }

            // Auto connect if this endpoint matches our scanned NFC token
            if (token != null && token == expectedNfcToken) {
                requestConnection(endpointId)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            discoveredNfcTokens.remove(endpointId)
            _discoveredEndpoints.update { current ->
                current.filterNot { it.id == endpointId }
            }
        }
    }

    fun startAdvertising(nfcToken: String? = null, updateState: Boolean = true) {
        isInitiator = false
        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(strategy).build()
        val nameToAdvertise = if (nfcToken != null) "$userName|$nfcToken|$deviceUniqueId" else "$userName||$deviceUniqueId"
        connectionsClient.startAdvertising(
            nameToAdvertise, serviceId, connectionLifecycleCallback, advertisingOptions
        ).addOnSuccessListener {
            // Mark passive slot as filled whether this is a tokenless passive ad OR a token-bearing
            // ShareScreen ad. Without this, ensurePassiveListening sees passiveAdvertising==false
            // and restarts advertising without the token, stripping it from the endpoint name and
            // breaking the auto-accept handshake on the receiver side.
            if (!updateState || nfcToken != null) passiveAdvertising = true
            if (!updateState && passiveDiscovering) passiveSessionStarting = false
            if (updateState && nfcToken == null) _sharingState.value = SharingState.ADVERTISING
        }.addOnFailureListener {
            if (!updateState || nfcToken != null) passiveAdvertising = false
            if (!updateState) passiveSessionStarting = false
            if (updateState && nfcToken == null) _sharingState.value = SharingState.ERROR
            Log.e("NearbySharingManager", "Failed to start advertising", it)
        }
    }

    fun stopAdvertising() {
        connectionsClient.stopAdvertising()
        passiveAdvertising = false
        if (_sharingState.value == SharingState.ADVERTISING) {
            _sharingState.value = SharingState.IDLE
        }
    }

    fun startDiscovery(updateState: Boolean = true) {
        // If already discovering, don't wipe the found-devices list and don't call startDiscovery again.
        // Calling startDiscovery() while it's running silently fails and clears our endpoints — which
        // is why only one receiver ever showed when passiveRetryJob fired 1.5 s after discovery began.
        if (passiveDiscovering) {
            if (updateState) _sharingState.value = SharingState.DISCOVERING
            return
        }
        _discoveredEndpoints.value = emptyList()
        // Do NOT clear discoveredNfcTokens here — the cache must survive passive-session restarts
        // so that an NFC tap can immediately match a pre-discovered endpoint instead of waiting
        // for Nearby to rediscover it (which takes 10-20 s). Entries are evicted in onEndpointLost.
        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(strategy).build()
        connectionsClient.startDiscovery(
            serviceId, endpointDiscoveryCallback, discoveryOptions
        ).addOnSuccessListener {
            passiveDiscovering = true
            if (!updateState && passiveAdvertising) passiveSessionStarting = false
            if (updateState) _sharingState.value = SharingState.DISCOVERING
        }.addOnFailureListener { error ->
            val statusCode = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
            if (statusCode == com.google.android.gms.nearby.connection.ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) {
                // Already running — treat as success
                passiveDiscovering = true
                if (!updateState && passiveAdvertising) passiveSessionStarting = false
                if (updateState) _sharingState.value = SharingState.DISCOVERING
            } else {
                if (!updateState) passiveDiscovering = false
                if (!updateState) passiveSessionStarting = false
                if (updateState) _sharingState.value = SharingState.ERROR
                Log.e("NearbySharingManager", "Failed to start discovery", error)
            }
        }
    }

    fun stopDiscovery() {
        connectionsClient.stopDiscovery()
        passiveDiscovering = false
        if (_sharingState.value == SharingState.DISCOVERING) {
            _sharingState.value = SharingState.IDLE
        }
    }

    fun requestConnection(endpointId: String) {
        if (pendingEndpointId == endpointId || activeEndpointId != null ||
            _sharingState.value == SharingState.CONNECTED || _sharingState.value == SharingState.TRANSFERRING) return
        pendingEndpointId = endpointId
        // Stop discovery once the NFC token resolves to a peer; keep advertising for the peer's request.
        stopDiscovery()
        isInitiator = true
        // Send the NFC token back in our name so the sender can auto-accept without a dialog.
        val nameToSend = if (expectedNfcToken != null) "$userName|$expectedNfcToken" else userName
        connectionsClient.requestConnection(nameToSend, endpointId, connectionLifecycleCallback)
            .addOnFailureListener {
                pendingEndpointId = null
                _sharingState.value = SharingState.ERROR
                NfcShareService.markConnectionFailed()
                Log.e("NearbySharingManager", "Failed to request connection", it)
                ensurePassiveListening()
            }
        // Do NOT clear expectedNfcToken here. If this attempt fails, ensurePassiveListening will
        // restart discovery and onEndpointFound will auto-retry when the sender is re-discovered.
        // expectedNfcToken is cleared in onConnectionResult(success) instead.
    }

    fun acceptConnection(endpointId: String) {
        connectionsClient.acceptConnection(endpointId, actualPayloadCallback)
        _connectionRequest.value = null
    }

    fun rejectConnection(endpointId: String) {
        connectionsClient.rejectConnection(endpointId)
        _connectionRequest.value = null
    }

    fun disconnect(endpointId: String) {
        connectionsClient.disconnectFromEndpoint(endpointId)
        _sharingState.value = SharingState.IDLE
        _transferProgress.value = 0f
        updateTransferService(SharingState.IDLE)
        activeEndpointId = null
        ensurePassiveListening()
    }

    fun cancelTransfer() {
        val payloadIds = mutableSetOf<Long>()
        payloadIds.addAll(expectedMetadata.keys)
        payloadIds.addAll(sentFiles.keys)
        payloadIds.addAll(incomingFiles.keys)
        payloadIds.addAll(incomingUris.keys)
        payloadIds.addAll(activePayloads)
        for (id in payloadIds) {
            connectionsClient.cancelPayload(id)
        }
        payloadQueue.clear()
        activePayloads.clear()
        filePayloadIds.clear()
        expectedMetadata.clear()
        pendingCompletedFiles.clear()
        incomingFiles.values.forEach { if (it.exists()) runCatching { it.delete() } }
        incomingFiles.clear()
        incomingUris.clear()
        sentFiles.values.forEach { if (it.exists() && (it.name.endsWith(".zip") || it.name.endsWith(".m3u"))) runCatching { it.delete() } }
        sentFiles.clear()
        totalFileCount = 0
        completedFileCount = 0

        activeEndpointId?.let { connectionsClient.disconnectFromEndpoint(it) }
        activeEndpointId = null
        
        _sharingState.value = SharingState.IDLE
        _transferProgress.value = 0f
        _totalTransferCount.value = 0
        _completedTransferCount.value = 0
        _currentTransferTitle.value = null
        _isReceiving.value = false
        updateTransferService(SharingState.IDLE)
        ensurePassiveListening()
    }


}
