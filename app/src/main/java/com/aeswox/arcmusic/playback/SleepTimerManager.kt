package com.aeswox.arcmusic.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes

class SleepTimerManager(
    private val scope: CoroutineScope,
    private val player: Player,
) : Player.Listener {

    private var sleepTimerJob: Job? = null

    private val _triggerTime = MutableStateFlow(-1L)
    val triggerTime: StateFlow<Long> = _triggerTime.asStateFlow()

    private val _pauseWhenSongEnd = MutableStateFlow(false)
    val pauseWhenSongEnd: StateFlow<Boolean> = _pauseWhenSongEnd.asStateFlow()

    val isActive: Boolean
        get() = _triggerTime.value != -1L || _pauseWhenSongEnd.value

    init {
        player.addListener(this)
    }

    fun start(minute: Int, finishCurrentSong: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minute == -1) {
            _pauseWhenSongEnd.value = true
            _triggerTime.value = -1L
        } else {
            val durationMs = minute.coerceAtLeast(1).minutes.inWholeMilliseconds
            val deadlineElapsed = SystemClock.elapsedRealtime() + durationMs
            _pauseWhenSongEnd.value = false
            _triggerTime.value = System.currentTimeMillis() + durationMs
            sleepTimerJob = scope.launch {
                while (true) {
                    val remaining = deadlineElapsed - SystemClock.elapsedRealtime()
                    if (remaining <= 0L) break
                    // Keep displayed wall-clock target synced in case Doze paused handler uptime
                    _triggerTime.value = System.currentTimeMillis() + remaining
                    delay(minOf(remaining, 15_000L))
                }
                if (finishCurrentSong) {
                    // Let the track that is already playing finish, then pause before
                    // automatic playback advances to the next item.
                    _pauseWhenSongEnd.value = true
                } else {
                    fadeOutAndPause()
                }
                _triggerTime.value = -1L
            }
        }
    }

    private suspend fun fadeOutAndPause() {
        val restoreVolume = player.volume.takeIf { it > 0f } ?: 1f
        val fadeDuration = 3000L
        val steps = 30
        val stepDelay = fadeDuration / steps
        try {
            for (i in steps downTo 0) {
                player.volume = restoreVolume * (i.toFloat() / steps)
                if (i > 0) delay(stepDelay)
            }
            player.pause()
            var waitedMs = 0L
            while (player.isPlaying && waitedMs < 200L) {
                delay(25L)
                waitedMs += 25L
            }
            delay(50L)
        } finally {
            player.volume = restoreVolume
        }
    }

    fun clear() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _pauseWhenSongEnd.value = false
        _triggerTime.value = -1L
    }

    fun release() {
        clear()
        player.removeListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (_pauseWhenSongEnd.value &&
            (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        ) {
            _pauseWhenSongEnd.value = false
            player.pause()
        }
    }

    override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && _pauseWhenSongEnd.value) {
            _pauseWhenSongEnd.value = false
            player.pause()
        }
    }
}
