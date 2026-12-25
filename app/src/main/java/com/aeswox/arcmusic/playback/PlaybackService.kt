package com.aeswox.arcmusic.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.aeswox.arcmusic.MainActivity
import com.aeswox.arcmusic.db.MusicRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.aeswox.arcmusic.playback.AutoMediaCatalog.toPlaybackMediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import java.io.File
import com.aeswox.arcmusic.data.SettingsRepository

@AndroidEntryPoint
@androidx.media3.common.util.UnstableApi
class PlaybackService : MediaLibraryService() {

    companion object {
        private const val DOLBY_DIAG_TAG = "ArcDolbyDiag"

        /**
         * Set to true while the player is actively playing.
         * Used by MediaScannerService to defer scanning during playback.
         */
        @Volatile var isCurrentlyPlaying: Boolean = false
    }

    @Inject
    lateinit var equalizerManager: EqualizerManager

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var usbDacOutputManager: UsbDacOutputManager

    @Inject
    lateinit var repository: MusicRepository

    @Inject
    lateinit var queueStore: PlaybackQueueStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var mediaSession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private var ffmpegAudioRendererRef: FfmpegAudioRenderer? = null
    private var ffmpegEac3Enabled: Boolean = false
    private val dolbyTrackGainAnalyzer = DolbyTrackGainAnalyzer()
    private var dolbyGainJob: kotlinx.coroutines.Job? = null
    private var hasFinishedInitialRestore: Boolean = false
    private var hadActiveQueueInSession: Boolean = false
    private var pendingResumptionState: PendingResumptionPlaybackState? = null
    private var isRestoringQueue: Boolean = false
    private var clientTouchedQueue: Boolean = false
    private var isReleasing: Boolean = false
    private var saveQueueJob: kotlinx.coroutines.Job? = null
    private var positionCheckpointJob: kotlinx.coroutines.Job? = null
    private var restoreQueueJob: kotlinx.coroutines.Job? = null
    private var audioManager: AudioManager? = null
    private var audioDuckingEnabled: Boolean = true
    private var hasAudioFocus: Boolean = false
    private var resumeOnFocusGain: Boolean = false
    private var changingPlayStateFromFocus: Boolean = false
    private var activeFocusRequest: AudioFocusRequest? = null
    private var resumeOnBluetoothEnabled: Boolean = false
    private val knownBluetoothOutputIds = HashSet<Int>()
    private var btDeviceCallback: AudioDeviceCallback? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    setPlayerPlayingFromFocus(true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                abandonPlaybackAudioFocus()
                setPlayerPlayingFromFocus(false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = player.playWhenReady || player.isPlaying
                setPlayerPlayingFromFocus(false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!audioDuckingEnabled) {
                    resumeOnFocusGain = player.playWhenReady || player.isPlaying
                    setPlayerPlayingFromFocus(false)
                }
            }
        }
    }

    private fun setPlayerPlayingFromFocus(shouldPlay: Boolean) {
        changingPlayStateFromFocus = true
        try {
            if (shouldPlay) player.play() else player.pause()
        } finally {
            changingPlayStateFromFocus = false
        }
    }

    private fun requestPlaybackAudioFocus(): Boolean {
        val am = audioManager ?: return true
        activeFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        val platformAttrs = PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(platformAttrs)
            .setAcceptsDelayedFocusGain(true)
            .setWillPauseWhenDucked(!audioDuckingEnabled)
            .setOnAudioFocusChangeListener(audioFocusListener, Handler(Looper.getMainLooper()))
            .build()
        activeFocusRequest = req
        return when (am.requestAudioFocus(req)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasAudioFocus = true
                true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasAudioFocus = false
                resumeOnFocusGain = true
                false
            }
            else -> {
                hasAudioFocus = false
                false
            }
        }
    }

    private fun abandonPlaybackAudioFocus() {
        val am = audioManager
        activeFocusRequest?.let { req ->
            am?.abandonAudioFocusRequest(req)
        }
        activeFocusRequest = null
        hasAudioFocus = false
    }

    private fun isBluetoothOutputDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            info.type == AudioDeviceInfo.TYPE_HEARING_AID ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                info.type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        usbDacOutputManager.register()
        
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
            .build()
            
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                50000, 
                50000, 
                250, // bufferForPlaybackMs 
                500  // bufferForPlaybackAfterRebufferMs
            )
            .build()
            
        val extractorsFactory = com.aeswox.arcmusic.playback.extractor.CustomExtractorsFactory()
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this, extractorsFactory)
            
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this)
        // NOTE: Audio offload MUST remain disabled when audio effects (EQ, BassBoost, Virtualizer)
        // are in use. Offload routes audio directly to hardware, bypassing the software DSP chain
        // entirely — effects are attached but receive no audio. This caused EQ to silently do
        // nothing on devices like Motorola Edge 60.
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setAudioOffloadPreferences(
                androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                    .build()
            )
            .build()
            
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        player = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setLoadControl(loadControl)
            .setDeviceVolumeControlEnabled(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isCurrentlyPlaying = isPlaying
                positionCheckpointJob?.cancel()
                positionCheckpointJob = null
                if (isPlaying) {
                    if (ffmpegEac3Enabled && dolbyGainJob?.isActive != true) {
                        val currentPath = player.currentMediaItem?.localConfiguration?.uri?.path
                        if (!currentPath.isNullOrBlank() && dolbyTrackGainAnalyzer.getCachedGain(currentPath) == null) {
                            syncDolbyTrackGainForCurrentItem()
                        }
                    }
                    positionCheckpointJob = serviceScope.launch {
                        while (isActive) {
                            delay(15_000L)
                            scheduleQueueSave(0L)
                        }
                    }
                } else {
                    scheduleQueueSave(0L)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (changingPlayStateFromFocus) return
                if (playWhenReady) {
                    if (!requestPlaybackAudioFocus()) {
                        setPlayerPlayingFromFocus(false)
                    } else {
                        syncDolbyTrackGainForCurrentItem()
                    }
                } else {
                    resumeOnFocusGain = false
                    abandonPlaybackAudioFocus()
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (player.mediaItemCount > 0) {
                    hadActiveQueueInSession = true
                    applyPendingResumptionStateIfReady()
                    if (!isRestoringQueue) {
                        clientTouchedQueue = true
                        hasFinishedInitialRestore = true
                    }
                }
                scheduleQueueSave(300L)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshAutoCustomLayout()
                syncDolbyTrackGainForCurrentItem()
                scheduleQueueSave(250L)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                ) {
                    scheduleQueueSave(250L)
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                refreshAutoCustomLayout()
                scheduleQueueSave(200L)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                refreshAutoCustomLayout()
                scheduleQueueSave(200L)
            }
        })

        // Seed connected Bluetooth outputs before registering callback so initial snapshot is ignored.
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.filter(::isBluetoothOutputDevice)
            ?.forEach { knownBluetoothOutputIds.add(it.id) }
        val btCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                var newlyAddedBt = false
                for (device in addedDevices) {
                    if (isBluetoothOutputDevice(device) && knownBluetoothOutputIds.add(device.id)) {
                        newlyAddedBt = true
                    }
                }
                if (newlyAddedBt &&
                    resumeOnBluetoothEnabled &&
                    player.mediaItemCount > 0 &&
                    !player.isPlaying &&
                    player.playbackState != Player.STATE_ENDED
                ) {
                    player.play()
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                for (device in removedDevices) {
                    knownBluetoothOutputIds.remove(device.id)
                }
            }
        }
        btDeviceCallback = btCallback
        audioManager?.registerAudioDeviceCallback(btCallback, Handler(Looper.getMainLooper()))

        usbDacOutputManager.attachPlayer(player)

        val ffmpegAudioRendererIndex = (0 until player.rendererCount).firstOrNull { index ->
            player.getRenderer(index) is FfmpegAudioRenderer
        }
        val ffmpegAudioRenderer = ffmpegAudioRendererIndex?.let { index ->
            player.getRenderer(index) as? FfmpegAudioRenderer
        }
        ffmpegAudioRendererRef = ffmpegAudioRenderer
        // Keep the software path inert until the user explicitly enables it.
        // DefaultRenderersFactory(PREFER) places FfmpegAudioRenderer ahead of MediaCodecAudioRenderer,
        // so disabling it only via TrackSelector leaves MappingTrackSelector assigning Dolby tracks to
        // FFmpeg first and then dropping them to silence. Gate format support directly as well.
        ffmpegAudioRenderer?.setFormatSupportEnabled(false)
        ffmpegAudioRendererIndex?.let { rendererIndex ->
            trackSelector.parameters = trackSelector.buildUponParameters()
                .setRendererDisabled(rendererIndex, true)
                .build()
        }

        if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
            val dolbyDecoderSummary = runCatching {
                MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                    .filter { codecInfo ->
                        !codecInfo.isEncoder && codecInfo.supportedTypes.any { mime ->
                            mime.equals("audio/eac3", ignoreCase = true) ||
                                mime.equals("audio/eac3-joc", ignoreCase = true) ||
                                mime.equals("audio/ac3", ignoreCase = true)
                        }
                    }
                    .joinToString { codecInfo ->
                        "${codecInfo.name}[${codecInfo.supportedTypes.joinToString()}]"
                    }
                    .ifEmpty { "none" }
            }.getOrElse { "queryFailed:${it.javaClass.simpleName}:${it.message}" }
            Log.i(DOLBY_DIAG_TAG, "platformDolbyDecoders=$dolbyDecoderSummary")
        }
            
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(
                eventTime: AnalyticsListener.EventTime,
                audioSessionId: Int
            ) {
                equalizerManager.attachToAudioSession(audioSessionId)
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                    Log.i(
                        DOLBY_DIAG_TAG,
                        "audioInput eventWindow=${eventTime.windowIndex}/${eventTime.currentWindowIndex} " +
                            "currentId=${player.currentMediaItem?.mediaId} " +
                            "uri=${player.currentMediaItem?.localConfiguration?.uri} " +
                            "mime=${format.sampleMimeType} codecs=${format.codecs} " +
                            "channels=${format.channelCount} sampleRate=${format.sampleRate} " +
                            "bitrate=${format.averageBitrate}"
                    )
                }
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                    Log.i(
                        DOLBY_DIAG_TAG,
                        "audioDecoder eventWindow=${eventTime.windowIndex}/${eventTime.currentWindowIndex} " +
                            "currentId=${player.currentMediaItem?.mediaId} " +
                            "uri=${player.currentMediaItem?.localConfiguration?.uri} " +
                            "name=$decoderName initMs=$initializationDurationMs"
                    )
                }
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception
            ) {
                if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                    Log.e(
                        DOLBY_DIAG_TAG,
                        "audioSinkError eventWindow=${eventTime.windowIndex}/${eventTime.currentWindowIndex} " +
                            "currentId=${player.currentMediaItem?.mediaId} " +
                            "uri=${player.currentMediaItem?.localConfiguration?.uri}",
                        audioSinkError
                    )
                }
            }
        })

        if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    Log.i(
                        DOLBY_DIAG_TAG,
                        "mediaItemTransition id=${mediaItem?.mediaId} " +
                            "uri=${mediaItem?.localConfiguration?.uri} " +
                            "title=${mediaItem?.mediaMetadata?.title} " +
                            "artist=${mediaItem?.mediaMetadata?.artist} reason=$reason"
                    )
                }

                override fun onTracksChanged(tracks: Tracks) {
                    tracks.groups.forEach { group ->
                        if (group.type == C.TRACK_TYPE_AUDIO) {
                            for (trackIndex in 0 until group.length) {
                                val format = group.getTrackFormat(trackIndex)
                                Log.i(
                                    DOLBY_DIAG_TAG,
                                    "audioTrack supported=${group.isTrackSupported(trackIndex)} " +
                                        "selected=${group.isTrackSelected(trackIndex)} " +
                                        "mime=${format.sampleMimeType} codecs=${format.codecs} " +
                                        "channels=${format.channelCount} sampleRate=${format.sampleRate} " +
                                        "bitrate=${format.averageBitrate}"
                                )
                            }
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e(
                        DOLBY_DIAG_TAG,
                        "playerError code=${error.errorCodeName} message=${error.message} " +
                            "uri=${player.currentMediaItem?.localConfiguration?.uri}",
                        error
                    )
                }
            })
        }
        
        // Attach immediately in case the session ID is already assigned before the listener is added
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId != 0) {
            equalizerManager.attachToAudioSession(player.audioSessionId)
        }
            
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val libraryCallback = AutoMediaLibraryCallback(
            context = this,
            repository = repository,
            serviceScope = serviceScope,
            queueStore = queueStore,
            onCustomLayoutInvalidated = { refreshAutoCustomLayout() },
            onClientTouchedQueue = {
                clientTouchedQueue = true
                restoreQueueJob?.cancel()
            },
            onPendingResumptionState = { state ->
                pendingResumptionState = state
                applyPendingResumptionStateIfReady()
            },
            onDismissMiniPlayer = { dismissQueueToPrevious() },
            onResumePreviousQueue = { resumePreviousQueueAsync() }
        )

        mediaSession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
        refreshAutoCustomLayout()

        val notificationProvider = androidx.media3.session.DefaultMediaNotificationProvider.Builder(this).build()
        notificationProvider.setSmallIcon(com.aeswox.arcmusic.R.drawable.ic_notification)
        setMediaNotificationProvider(notificationProvider)

        restoreSavedQueueAsync()

        serviceScope.launch {
            settingsRepository.skipSilenceEnabled.collectLatest { enabled ->
                player.skipSilenceEnabled = enabled
            }
        }

        serviceScope.launch {
            settingsRepository.audioDuckingEnabled.collectLatest { enabled ->
                if (audioDuckingEnabled != enabled) {
                    audioDuckingEnabled = enabled
                    if (hasAudioFocus) {
                        requestPlaybackAudioFocus()
                    }
                }
            }
        }

        serviceScope.launch {
            settingsRepository.resumeOnBluetoothEnabled.collectLatest { enabled ->
                resumeOnBluetoothEnabled = enabled
            }
        }

        serviceScope.launch {
            settingsRepository.usbDacEnabled.collectLatest { enabled ->
                usbDacOutputManager.setEnabled(enabled)
            }
        }

        serviceScope.launch {
            usbDacOutputManager.state.collectLatest { usbState ->
                equalizerManager.setOutputDisabledByUsb(usbState == UsbDacOutputManager.State.CONNECTED)
            }
        }

        serviceScope.launch {
            settingsRepository.ffmpegEac3Enabled.collectLatest { enabled ->
                ffmpegEac3Enabled = enabled
                if (ffmpegAudioRendererIndex != null && ffmpegAudioRenderer != null) {
                    ffmpegAudioRenderer.setFormatSupportEnabled(enabled)
                    trackSelector.parameters = trackSelector.buildUponParameters()
                        .setRendererDisabled(ffmpegAudioRendererIndex, !enabled)
                        .build()
                    if (enabled) {
                        syncDolbyTrackGainForCurrentItem()
                    } else {
                        dolbyGainJob?.cancel()
                        dolbyGainJob = null
                    }
                    if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                        Log.i(
                            DOLBY_DIAG_TAG,
                            "ffmpegEac3FallbackEnabled=$enabled rendererIndex=$ffmpegAudioRendererIndex"
                        )
                    }
                } else if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                    Log.e(DOLBY_DIAG_TAG, "ffmpegEac3FallbackUnavailable enabled=$enabled")
                }
            }
        }
    }

    private fun syncDolbyTrackGainForCurrentItem() {
        if (!ffmpegEac3Enabled) {
            dolbyGainJob?.cancel()
            dolbyGainJob = null
            return
        }
        val renderer = ffmpegAudioRendererRef ?: return
        val currentPath = player.currentMediaItem?.localConfiguration?.uri?.path
        val nextIndex = player.nextMediaItemIndex
        val nextPath = if (nextIndex != C.INDEX_UNSET && nextIndex in 0 until player.mediaItemCount) {
            player.getMediaItemAt(nextIndex).localConfiguration?.uri?.path
        } else {
            null
        }

        dolbyGainJob?.cancel()
        val cached = dolbyTrackGainAnalyzer.getCachedGain(currentPath)
        if (cached != null) {
            renderer.setDolbyTrackGain(cached)
        } else {
            renderer.setDolbyTrackGain(DEFAULT_DOLBY_TRACK_GAIN)
        }

        if (!player.playWhenReady && !player.isPlaying) {
            return
        }

        dolbyGainJob = serviceScope.launch(Dispatchers.IO) {
            if (!currentPath.isNullOrBlank() && cached == null) {
                val gain = dolbyTrackGainAnalyzer.analyzeTrackGain(currentPath)
                withContext(Dispatchers.Main) {
                    if (ffmpegEac3Enabled &&
                        player.currentMediaItem?.localConfiguration?.uri?.path == currentPath
                    ) {
                        renderer.setDolbyTrackGain(gain)
                    }
                }
            }
            if (!nextPath.isNullOrBlank() && dolbyTrackGainAnalyzer.getCachedGain(nextPath) == null) {
                dolbyTrackGainAnalyzer.analyzeTrackGain(nextPath)
            }
        }
    }

    private fun refreshAutoCustomLayout() {
        val session = mediaSession ?: return
        val currentTrackId = player.currentMediaItem?.mediaId
        val shuffleEnabled = player.shuffleModeEnabled
        val repeatMode = player.repeatMode
        serviceScope.launch(Dispatchers.Main) {
            val isFavorite = if (!currentTrackId.isNullOrBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching { repository.getTrackById(currentTrackId)?.isFavorite == true }
                        .getOrDefault(false)
                }
            } else {
                false
            }
            if (mediaSession === session) {
                session.setCustomLayout(
                    AutoMediaLibraryCallback.buildCustomLayout(
                        isFavorite = isFavorite,
                        shuffleEnabled = shuffleEnabled,
                        repeatMode = repeatMode
                    )
                )
            }
        }
    }

    private fun applyPendingResumptionStateIfReady() {
        val pending = pendingResumptionState ?: return
        if (player.mediaItemCount != pending.expectedItemCount) return
        pendingResumptionState = null
        val order = pending.shuffleOrder
        if (order != null && order.size == player.mediaItemCount) {
            player.setShuffleOrder(
                androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(
                    order,
                    System.currentTimeMillis()
                )
            )
        }
        player.shuffleModeEnabled = pending.shuffleEnabled
        player.repeatMode = pending.repeatMode
    }

    private fun resolveQueueWithFastAvailabilityCheck(
        saved: SavedPlaybackQueue,
        tracksById: Map<String, com.aeswox.arcmusic.db.entities.Track>
    ): ResolvedPlaybackQueue<com.aeswox.arcmusic.db.entities.Track>? {
        val fastResolved = resolveRestoredQueue(
            saved = saved,
            tracksById = tracksById,
            durationOf = { it.durationMs },
            isAvailable = { it.filePath.isNotBlank() }
        ) ?: return null
        val activePath = fastResolved.items[fastResolved.startIndex].filePath
        if (File(activePath).exists()) {
            return fastResolved
        }
        return resolveRestoredQueue(
            saved = saved,
            tracksById = tracksById,
            durationOf = { it.durationMs },
            isAvailable = { it.filePath.isNotBlank() && File(it.filePath).exists() }
        )
    }

    private fun restoreSavedQueueAsync() {
        restoreQueueJob = serviceScope.launch {
            try {
                // Yield past frame 0 so initial Activity + splash animation start uncontended
                delay(250L)
                val restored = withContext(Dispatchers.IO) {
                    val saved = queueStore.load() ?: return@withContext null
                    if (saved.dismissed || saved.trackIds.isEmpty()) return@withContext null
                    val tracksById = repository.getTracksByIds(saved.trackIds).associateBy { it.id }
                    val resolved = resolveQueueWithFastAvailabilityCheck(saved, tracksById)
                        ?: return@withContext null
                    val mediaItems = resolved.items.map { it.toPlaybackMediaItem() }
                    resolved to mediaItems
                }

                if (isReleasing || clientTouchedQueue || player.mediaItemCount > 0) {
                    return@launch
                }

                if (restored != null) {
                    val (resolved, mediaItems) = restored
                    if (mediaItems.isNotEmpty()) {
                        isRestoringQueue = true
                        try {
                            player.setMediaItems(mediaItems, resolved.startIndex, resolved.startPositionMs)
                            hadActiveQueueInSession = true
                            val shuffleOrder = resolved.shuffleOrder
                            if (shuffleOrder != null && shuffleOrder.size == mediaItems.size) {
                                player.setShuffleOrder(
                                    androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(
                                        shuffleOrder,
                                        System.currentTimeMillis()
                                    )
                                )
                            }
                            player.shuffleModeEnabled = resolved.shuffleEnabled
                            player.repeatMode = resolved.repeatMode
                            player.prepare()
                            refreshAutoCustomLayout()
                        } finally {
                            isRestoringQueue = false
                        }
                    }
                }
                if (!isReleasing) {
                    hasFinishedInitialRestore = true
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("PlaybackService", "Failed to restore saved playback queue", e)
            }
        }
    }

    private fun dismissQueueToPrevious() {
        if (isReleasing || player.mediaItemCount == 0) return
        restoreQueueJob?.cancel()
        restoreQueueJob = null
        saveQueueJob?.cancel()
        saveQueueJob = null
        positionCheckpointJob?.cancel()
        positionCheckpointJob = null

        val snapshot = captureCurrentQueueSnapshot(dismissed = true)
        hadActiveQueueInSession = false
        pendingResumptionState = null
        hasFinishedInitialRestore = true

        player.pause()
        player.stop()
        player.clearMediaItems()

        if (snapshot != null) {
            val seq = queueStore.nextWriteSeq()
            serviceScope.launch(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                queueStore.save(snapshot, seq)
            }
        }
        refreshAutoCustomLayout()
    }

    private fun resumePreviousQueueAsync() {
        if (isReleasing) return
        restoreQueueJob?.cancel()
        restoreQueueJob = null
        saveQueueJob?.cancel()
        saveQueueJob = null
        clientTouchedQueue = true

        restoreQueueJob = serviceScope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    val saved = queueStore.load() ?: return@withContext null
                    if (saved.trackIds.isEmpty()) return@withContext null
                    val tracksById = repository.getTracksByIds(saved.trackIds).associateBy { it.id }
                    val resolved = resolveQueueWithFastAvailabilityCheck(saved, tracksById)
                        ?: return@withContext null
                    val mediaItems = resolved.items.map { it.toPlaybackMediaItem() }
                    resolved to mediaItems
                }

                if (isReleasing) return@launch
                if (restored != null) {
                    val (resolved, mediaItems) = restored
                    if (mediaItems.isNotEmpty()) {
                        isRestoringQueue = true
                        try {
                            player.setMediaItems(mediaItems, resolved.startIndex, resolved.startPositionMs)
                            hadActiveQueueInSession = true
                            hasFinishedInitialRestore = true
                            val shuffleOrder = resolved.shuffleOrder
                            if (shuffleOrder != null && shuffleOrder.size == mediaItems.size) {
                                player.setShuffleOrder(
                                    androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(
                                        shuffleOrder,
                                        System.currentTimeMillis()
                                    )
                                )
                            }
                            player.shuffleModeEnabled = resolved.shuffleEnabled
                            player.repeatMode = resolved.repeatMode
                            player.prepare()
                            player.play()
                            refreshAutoCustomLayout()
                        } finally {
                            isRestoringQueue = false
                        }
                        scheduleQueueSave(0L)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("PlaybackService", "Failed to resume previous playback queue", e)
            }
        }
    }

    private fun captureCurrentQueueSnapshot(dismissed: Boolean = false): SavedPlaybackQueue? {
        val count = player.mediaItemCount
        if (count == 0) return null
        val trackIds = ArrayList<String>(count)
        for (i in 0 until count) {
            val id = player.getMediaItemAt(i).mediaId
            if (id.isNotBlank()) trackIds.add(id)
        }
        if (trackIds.isEmpty()) return null
        val currentIndex = player.currentMediaItemIndex.coerceIn(0, trackIds.lastIndex)
        val positionMs = if (player.playbackState == Player.STATE_ENDED) {
            0L
        } else {
            player.currentPosition.coerceAtLeast(0L)
        }
        val shuffleEnabled = player.shuffleModeEnabled
        val shuffleOrder = if (shuffleEnabled && trackIds.size == count) {
            extractShuffleOrder(player.currentTimeline, count)
        } else {
            emptyList()
        }
        return SavedPlaybackQueue(
            version = SavedPlaybackQueue.CURRENT_VERSION,
            trackIds = trackIds,
            currentIndex = currentIndex,
            positionMs = positionMs,
            shuffleEnabled = shuffleEnabled,
            shuffleOrder = shuffleOrder,
            repeatMode = player.repeatMode,
            savedAtMs = System.currentTimeMillis(),
            dismissed = dismissed
        )
    }

    private fun scheduleQueueSave(debounceMs: Long = 300L) {
        if (!hasFinishedInitialRestore || isRestoringQueue || isReleasing) return
        saveQueueJob?.cancel()
        saveQueueJob = serviceScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (!hasFinishedInitialRestore || isRestoringQueue || isReleasing) return@launch
            val snapshot = captureCurrentQueueSnapshot()
            val shouldClear = snapshot == null && hadActiveQueueInSession
            if (shouldClear) hadActiveQueueInSession = false
            if (snapshot == null && !shouldClear) return@launch
            val seq = queueStore.nextWriteSeq()
            withContext(Dispatchers.IO) {
                if (snapshot == null) {
                    queueStore.clear(seq)
                } else {
                    queueStore.save(snapshot, seq)
                }
            }
        }
    }

    private fun flushQueueSaveSync() {
        if (!hasFinishedInitialRestore || isRestoringQueue) return
        saveQueueJob?.cancel()
        saveQueueJob = null
        val snapshot = captureCurrentQueueSnapshot()
        val shouldClear = snapshot == null && hadActiveQueueInSession
        if (shouldClear) hadActiveQueueInSession = false
        if (snapshot == null && !shouldClear) return
        val seq = queueStore.nextWriteSeq()
        if (snapshot == null) {
            queueStore.clear(seq)
        } else {
            queueStore.save(snapshot, seq)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        flushQueueSaveSync()
        super.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaSession
    }

    override fun onDestroy() {
        flushQueueSaveSync()
        isReleasing = true
        pendingResumptionState = null
        restoreQueueJob?.cancel()
        restoreQueueJob = null
        saveQueueJob?.cancel()
        saveQueueJob = null
        positionCheckpointJob?.cancel()
        positionCheckpointJob = null
        isCurrentlyPlaying = false
        dolbyGainJob?.cancel()
        dolbyGainJob = null
        usbDacOutputManager.detachPlayer()
        btDeviceCallback?.let { audioManager?.unregisterAudioDeviceCallback(it) }
        btDeviceCallback = null
        knownBluetoothOutputIds.clear()
        abandonPlaybackAudioFocus()
        serviceScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        equalizerManager.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
