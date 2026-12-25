package com.aeswox.arcmusic.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.aeswox.arcmusic.db.MusicRepository
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicPlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository
) {
    private var controllerFuture: ListenableFuture<MediaController>
    private var mediaController: MediaController? = null

    var sleepTimerManager: SleepTimerManager? = null
        private set

    private val _playbackState = MutableStateFlow(PlaybackState.IDLE)
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _currentlyPlayingItem = MutableStateFlow<MediaItem?>(null)
    val currentlyPlayingItem: StateFlow<MediaItem?> = _currentlyPlayingItem.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _shuffleModeEnabled = MutableStateFlow(false)
    val shuffleModeEnabled: StateFlow<Boolean> = _shuffleModeEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<MediaItem>>(emptyList())
    val currentQueue: StateFlow<List<MediaItem>> = _currentQueue.asStateFlow()

    private val _currentMediaItemIndex = MutableStateFlow(-1)
    val currentMediaItemIndex: StateFlow<Int> = _currentMediaItemIndex.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _sleepTimerTriggerTime = MutableStateFlow(-1L)
    val sleepTimerTriggerTime: StateFlow<Long> = _sleepTimerTriggerTime.asStateFlow()

    private val _sleepTimerPauseWhenSongEnd = MutableStateFlow(false)
    val sleepTimerPauseWhenSongEnd: StateFlow<Boolean> = _sleepTimerPauseWhenSongEnd.asStateFlow()

    private val _deviceVolume = MutableStateFlow(0)
    val deviceVolume: StateFlow<Int> = _deviceVolume.asStateFlow()

    private val _deviceMaxVolume = MutableStateFlow(15)
    val deviceMaxVolume: StateFlow<Int> = _deviceMaxVolume.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Tracks the media ID we last logged a play-start for, to avoid double-logging
    private var lastLoggedMediaId: String? = null
    // Wall-clock ms when the track last entered the PLAYING state
    private var lastPlayStateChangeTimeMs: Long = 0L
    // Accumulated listening time across pauses and seeks for the current track
    private var accumulatedPlayTimeMs: Long = 0L
    // Database ID of the current play session's row
    private var lastLoggedHistoryId: Long = -1L
    private val playerListener = PlayerListener()

    init {
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener({
            val controller = try {
                controllerFuture.get()
            } catch (e: Exception) {
                Log.e("MusicPlayerConnection", "Failed to bind MediaController", e)
                return@addListener
            }
            mediaController = controller
            controller.addListener(playerListener)
            
            val timerManager = SleepTimerManager(scope, controller)
            sleepTimerManager = timerManager
            
            // Wire state flows
            scope.launch {
                timerManager.triggerTime.collect { _sleepTimerTriggerTime.value = it }
            }
            scope.launch {
                timerManager.pauseWhenSongEnd.collect { _sleepTimerPauseWhenSongEnd.value = it }
            }

            // Sync initial state
            controller.let {
                _isPlaying.value = it.isPlaying
                _shuffleModeEnabled.value = it.shuffleModeEnabled
                _repeatMode.value = it.repeatMode
                _currentlyPlayingItem.value = it.currentMediaItem
                _currentMediaItemIndex.value = it.currentMediaItemIndex
                _currentPosition.value = it.currentPosition.coerceAtLeast(0L)
                val initialDur = it.duration
                if (initialDur > 0) {
                    _duration.value = initialDur
                } else if (it.currentMediaItem != null) {
                    _duration.value = it.currentMediaItem?.mediaMetadata?.extras?.getLong("durationMs") ?: 0L
                }
                val items = mutableListOf<MediaItem>()
                for (i in 0 until it.mediaItemCount) {
                    items.add(it.getMediaItemAt(i))
                }
                _currentQueue.value = items
                
                _deviceMaxVolume.value = it.deviceInfo.maxVolume
                _deviceVolume.value = it.deviceVolume
                lastLoggedMediaId = if (it.isPlaying) it.currentMediaItem?.mediaId else null
            }
            // Poll playback position ONLY while actively playing (5Hz); lyric clock interpolates frames smoothly
            scope.launch {
                _isPlaying.collectLatest { playing ->
                    if (!playing) return@collectLatest
                    while (isActive) {
                        mediaController?.let { c ->
                            val dur = c.duration
                            if (dur > 0) {
                                _duration.value = dur
                            }
                            if (c.isPlaying) {
                                _currentPosition.value = c.currentPosition
                            }
                        }
                        delay(200)
                    }
                }
            }

        }, ContextCompat.getMainExecutor(context))
    }

    private fun logPlayStartIfNeeded(mediaItem: MediaItem?, forceRepeat: Boolean = false) {
        val trackId = mediaItem?.mediaId
        if (!trackId.isNullOrEmpty() && (trackId != lastLoggedMediaId || forceRepeat)) {
            lastLoggedMediaId = trackId
            accumulatedPlayTimeMs = 0L
            lastPlayStateChangeTimeMs = if (_isPlaying.value) System.currentTimeMillis() else 0L
            lastLoggedHistoryId = -1L
            Log.d("PlayHistory", "Logging play start: trackId=$trackId, forceRepeat=$forceRepeat")
            val targetTrackId = trackId
            scope.launch(Dispatchers.IO) {
                val newId = repository.logPlayStart(targetTrackId)
                withContext(Dispatchers.Main) {
                    if (lastLoggedMediaId == targetTrackId) {
                        lastLoggedHistoryId = newId
                    }
                }
            }
        }
    }

    private inner class PlayerListener : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _playbackState.value = when (playbackState) {
                Player.STATE_IDLE -> PlaybackState.IDLE
                Player.STATE_BUFFERING -> PlaybackState.BUFFERING
                Player.STATE_READY -> PlaybackState.READY
                Player.STATE_ENDED -> PlaybackState.ENDED
                else -> PlaybackState.IDLE
            }

            if (playbackState == Player.STATE_READY) {
                mediaController?.let { controller ->
                    val dur = controller.duration
                    if (dur > 0) {
                        _duration.value = dur
                    }
                    if (!controller.isPlaying) {
                        _currentPosition.value = controller.currentPosition.coerceAtLeast(0L)
                    }
                }
            }

            // Natural track completion — mark the most recent history row as completed
            if (playbackState == Player.STATE_ENDED) {
                val trackId = mediaController?.currentMediaItem?.mediaId
                if (!trackId.isNullOrEmpty()) {
                    // Stop accumulating if we were playing
                    if (_isPlaying.value && lastPlayStateChangeTimeMs > 0L) {
                        val now = System.currentTimeMillis()
                        accumulatedPlayTimeMs += (now - lastPlayStateChangeTimeMs)
                        lastPlayStateChangeTimeMs = now
                    }
                    val playedMs = if (accumulatedPlayTimeMs > 0L)
                        accumulatedPlayTimeMs
                    else
                        (mediaController?.duration?.takeIf { it > 0 } ?: 0L)
                    Log.d("PlayHistory", "Track ended naturally, marking completed: $trackId, playedMs=$playedMs")
                    
                    val historyId = lastLoggedHistoryId
                    if (historyId != -1L) {
                        scope.launch(Dispatchers.IO) {
                            repository.markPlayCompletedById(historyId, playedMs)
                        }
                    } else {
                        scope.launch(Dispatchers.IO) {
                            repository.markPlayCompleted(trackId, playedMs)
                        }
                    }
                    
                    accumulatedPlayTimeMs = 0L
                    lastPlayStateChangeTimeMs = 0L
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val now = System.currentTimeMillis()
            if (isPlaying && !_isPlaying.value) {
                // Playback resumed or started
                lastPlayStateChangeTimeMs = now
            } else if (!isPlaying && _isPlaying.value) {
                // Playback paused
                if (lastPlayStateChangeTimeMs > 0L) {
                    accumulatedPlayTimeMs += (now - lastPlayStateChangeTimeMs)
                }
            }
            _isPlaying.value = isPlaying
            // Mirror to companion so MediaScannerService can check without binding
            PlaybackService.isCurrentlyPlaying = isPlaying
            if (isPlaying) {
                logPlayStartIfNeeded(mediaController?.currentMediaItem)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            _currentlyPlayingItem.value = mediaItem
            _currentMediaItemIndex.value = mediaController?.currentMediaItemIndex ?: -1
            _currentPosition.value = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L
            val dur = mediaController?.duration ?: 0L
            if (dur > 0) {
                _duration.value = dur
            } else {
                _duration.value = mediaItem?.mediaMetadata?.extras?.getLong("durationMs") ?: 0L
            }

            // Persist actual played time for the track we're leaving (skip / auto-advance before STATE_ENDED)
            val previousId = lastLoggedMediaId
            if (!previousId.isNullOrEmpty()) {
                // If we were playing right before the transition, add the final slice of time
                if (_isPlaying.value && lastPlayStateChangeTimeMs > 0L) {
                    accumulatedPlayTimeMs += (System.currentTimeMillis() - lastPlayStateChangeTimeMs)
                }
                if (accumulatedPlayTimeMs > 0L) {
                    val timeToSave = accumulatedPlayTimeMs
                    val historyId = lastLoggedHistoryId
                    val isNaturalAdvance = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT

                    if (historyId != -1L) {
                        scope.launch(Dispatchers.IO) {
                            if (isNaturalAdvance) {
                                repository.markPlayCompletedById(historyId, timeToSave)
                            } else {
                                repository.updatePlayedMsById(historyId, timeToSave)
                            }
                        }
                    } else {
                        scope.launch(Dispatchers.IO) {
                            if (isNaturalAdvance) {
                                repository.markPlayCompleted(previousId, timeToSave)
                            } else {
                                repository.updatePlayedMs(previousId, timeToSave)
                            }
                        }
                    }
                }
            }

            // Reset session accumulators; only log play-start when actually playing or intending to play
            // so restoring a paused queue on cold launch never creates phantom PlayHistory entries.
            accumulatedPlayTimeMs = 0L
            lastLoggedHistoryId = -1L
            lastPlayStateChangeTimeMs = if (_isPlaying.value) System.currentTimeMillis() else 0L
            val controller = mediaController
            if (controller?.isPlaying == true || controller?.playWhenReady == true) {
                logPlayStartIfNeeded(
                    mediaItem = mediaItem,
                    forceRepeat = (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                )
            } else {
                lastLoggedMediaId = null
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            _currentPosition.value = newPosition.positionMs.coerceAtLeast(0L)
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            _deviceVolume.value = volume
        }

        override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) {
            _deviceMaxVolume.value = deviceInfo.maxVolume
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _shuffleModeEnabled.value = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _repeatMode.value = repeatMode
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            mediaController?.let { controller ->
                val items = mutableListOf<MediaItem>()
                for (i in 0 until controller.mediaItemCount) {
                    items.add(controller.getMediaItemAt(i))
                }
                _currentQueue.value = items
                _currentMediaItemIndex.value = controller.currentMediaItemIndex
                if (!controller.isPlaying) {
                    _currentPosition.value = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration
                    if (dur > 0) {
                        _duration.value = dur
                    } else if (controller.currentMediaItem != null) {
                        _duration.value = controller.currentMediaItem?.mediaMetadata?.extras?.getLong("durationMs") ?: 0L
                    }
                }
            }
        }
    }

    fun playTrack(mediaItem: MediaItem) {
        mediaController?.setMediaItem(mediaItem)
        mediaController?.prepare()
        mediaController?.play()
    }

    fun playQueue(mediaItems: List<MediaItem>, startIndex: Int = 0) {
        mediaController?.setMediaItems(mediaItems, startIndex, 0)
        mediaController?.prepare()
        mediaController?.play()
    }
    
    fun addNext(mediaItems: List<MediaItem>) {
        mediaController?.let { controller ->
            val currentIndex = controller.currentMediaItemIndex
            val insertIndex = if (currentIndex >= 0) currentIndex + 1 else 0
            controller.addMediaItems(insertIndex, mediaItems)
            if (!controller.isPlaying && controller.playbackState == Player.STATE_IDLE) {
                controller.prepare()
                controller.play()
            }
        }
    }
    
    fun addLater(mediaItems: List<MediaItem>) {
        mediaController?.let { controller ->
            controller.addMediaItems(mediaItems)
            if (!controller.isPlaying && controller.playbackState == Player.STATE_IDLE) {
                controller.prepare()
                controller.play()
            }
        }
    }
    
    fun appendToQueue(mediaItem: MediaItem) {
        mediaController?.addMediaItem(mediaItem)
    }

    fun removeQueueItem(index: Int) {
        mediaController?.removeMediaItem(index)
    }
    
    fun getMediaItemCount(): Int {
        return mediaController?.mediaItemCount ?: 0
    }
    
    private fun sendSessionCustomCommand(action: String) {
        val command = SessionCommand(action, Bundle.EMPTY)
        val controller = mediaController
        if (controller != null) {
            controller.sendCustomCommand(command, Bundle.EMPTY)
        } else {
            controllerFuture.addListener({
                mediaController?.sendCustomCommand(command, Bundle.EMPTY)
            }, ContextCompat.getMainExecutor(context))
        }
    }

    fun dismissMiniPlayerToPreviousQueue() {
        sendSessionCustomCommand(AutoMediaLibraryCallback.ACTION_DISMISS_MINI_PLAYER)
    }

    fun resumePreviousQueue() {
        sendSessionCustomCommand(AutoMediaLibraryCallback.ACTION_RESUME_PREVIOUS_QUEUE)
    }

    fun clearQueue() {
        mediaController?.clearMediaItems()
        _currentQueue.value = emptyList()
    }
    
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        mediaController?.moveMediaItem(fromIndex, toIndex)
    }

    fun play() {
        mediaController?.play()
    }

    fun pause() {
        mediaController?.pause()
    }
    
    fun toggleShuffleMode() {
        mediaController?.let {
            it.shuffleModeEnabled = !it.shuffleModeEnabled
        }
    }

    fun setShuffleModeEnabled(enabled: Boolean) {
        mediaController?.let {
            if (it.shuffleModeEnabled != enabled) {
                it.shuffleModeEnabled = enabled
            }
        }
    }

    fun toggleRepeatMode() {
        mediaController?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun skipToNext() {
        mediaController?.seekToNext()
    }

    fun skipToPrevious() {
        mediaController?.seekToPrevious()
    }
    
    fun skipToQueueItem(index: Int) {
        mediaController?.seekToDefaultPosition(index)
    }

    fun seekTo(positionMs: Long) {
        _currentPosition.value = positionMs
        mediaController?.seekTo(positionMs)
    }

    fun setDeviceVolume(volume: Int) {
        mediaController?.deviceVolume = volume
        _deviceVolume.value = volume
    }

    fun release() {
        sleepTimerManager?.release()
        sleepTimerManager = null
        mediaController?.removeListener(playerListener)
        mediaController?.release()
        mediaController = null
        MediaController.releaseFuture(controllerFuture)
        scope.cancel()
    }
}

enum class PlaybackState {
    IDLE, BUFFERING, READY, ENDED
}

