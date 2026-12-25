package com.aeswox.arcmusic.playback

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

private const val END_CLAMP_THRESHOLD_MS = 1500L

@JsonClass(generateAdapter = true)
data class SavedPlaybackQueue(
    val version: Int = CURRENT_VERSION,
    val trackIds: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val shuffleOrder: List<Int> = emptyList(),
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val savedAtMs: Long = 0L,
    val dismissed: Boolean = false
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

data class ResolvedPlaybackQueue<T>(
    val items: List<T>,
    val startIndex: Int,
    val startPositionMs: Long,
    val shuffleEnabled: Boolean,
    val shuffleOrder: IntArray?,
    val repeatMode: Int
)

fun <T> resolveRestoredQueue(
    saved: SavedPlaybackQueue,
    tracksById: Map<String, T>,
    durationOf: (T) -> Long,
    isAvailable: (T) -> Boolean = { true }
): ResolvedPlaybackQueue<T>? {
    if (saved.trackIds.isEmpty()) return null

    val items = ArrayList<T>(saved.trackIds.size)
    val oldToNewIndex = HashMap<Int, Int>(saved.trackIds.size)

    for (oldIdx in saved.trackIds.indices) {
        val id = saved.trackIds[oldIdx]
        val track = tracksById[id] ?: continue
        if (!isAvailable(track)) continue
        oldToNewIndex[oldIdx] = items.size
        items.add(track)
    }

    if (items.isEmpty()) return null

    val oldStart = saved.currentIndex.coerceIn(0, saved.trackIds.lastIndex)
    val directNewIndex = oldToNewIndex[oldStart]
    val activeSurvived: Boolean
    val newStartIndex: Int
    if (directNewIndex != null) {
        newStartIndex = directNewIndex
        activeSurvived = true
    } else {
        var nextSurviving: Int? = null
        for (oldIdx in (oldStart + 1) until saved.trackIds.size) {
            val mapped = oldToNewIndex[oldIdx]
            if (mapped != null) {
                nextSurviving = mapped
                break
            }
        }
        newStartIndex = nextSurviving ?: items.lastIndex
        activeSurvived = false
    }

    val safePositionMs = if (!activeSurvived) {
        0L
    } else {
        val raw = saved.positionMs.coerceAtLeast(0L)
        val duration = durationOf(items[newStartIndex])
        if (duration > 0L && raw >= (duration - END_CLAMP_THRESHOLD_MS).coerceAtLeast(0L)) {
            0L
        } else {
            raw
        }
    }

    val compactedShuffleOrder: IntArray? = if (saved.shuffleEnabled && saved.shuffleOrder.isNotEmpty()) {
        val seen = BooleanArray(items.size)
        val compacted = ArrayList<Int>(items.size)
        for (oldIdx in saved.shuffleOrder) {
            val mapped = oldToNewIndex[oldIdx] ?: continue
            if (mapped in seen.indices && !seen[mapped]) {
                seen[mapped] = true
                compacted.add(mapped)
            }
        }
        if (compacted.size == items.size) compacted.toIntArray() else null
    } else {
        null
    }

    val safeRepeatMode = when (saved.repeatMode) {
        Player.REPEAT_MODE_OFF,
        Player.REPEAT_MODE_ONE,
        Player.REPEAT_MODE_ALL -> saved.repeatMode
        else -> Player.REPEAT_MODE_OFF
    }

    return ResolvedPlaybackQueue(
        items = items,
        startIndex = newStartIndex,
        startPositionMs = safePositionMs,
        shuffleEnabled = saved.shuffleEnabled,
        shuffleOrder = compactedShuffleOrder,
        repeatMode = safeRepeatMode
    )
}

fun extractShuffleOrder(timeline: Timeline, itemCount: Int): List<Int> {
    if (itemCount <= 0 || timeline.isEmpty) return emptyList()
    if (timeline.windowCount != itemCount) return emptyList()

    val order = ArrayList<Int>(itemCount)
    val seen = BooleanArray(itemCount)
    var index = timeline.getFirstWindowIndex(true)
    while (index != androidx.media3.common.C.INDEX_UNSET && index in 0 until itemCount) {
        if (seen[index]) return emptyList()
        seen[index] = true
        order.add(index)
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
    }
    return if (order.size == itemCount) order else emptyList()
}

@Singleton
class PlaybackQueueStore(private val storageFile: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, FILE_NAME))

    private val ioLock = Any()
    private val writeSeqGenerator = AtomicLong(0L)
    private var lastAppliedSeq: Long = 0L
    private val _savedQueueFlow = MutableStateFlow<SavedPlaybackQueue?>(null)
    val savedQueueFlow: StateFlow<SavedPlaybackQueue?> = _savedQueueFlow.asStateFlow()
    private val adapter = Moshi.Builder()
        .build()
        .adapter(SavedPlaybackQueue::class.java)

    fun nextWriteSeq(): Long = writeSeqGenerator.incrementAndGet()

    fun save(snapshot: SavedPlaybackQueue, writeSeq: Long = nextWriteSeq()) {
        synchronized(ioLock) {
            if (writeSeq < lastAppliedSeq) return
            lastAppliedSeq = writeSeq
            val result = runCatching {
                val parent = storageFile.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                val json = adapter.toJson(snapshot)
                val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
                tempFile.writeText(json, Charsets.UTF_8)
                if (!tempFile.renameTo(storageFile)) {
                    try {
                        storageFile.writeText(json, Charsets.UTF_8)
                    } finally {
                        tempFile.delete()
                    }
                }
            }
            if (result.isSuccess) {
                _savedQueueFlow.value = snapshot
            }
        }
    }

    fun load(): SavedPlaybackQueue? {
        synchronized(ioLock) {
            val loaded = if (!storageFile.exists()) {
                null
            } else {
                runCatching {
                    val json = storageFile.readText(Charsets.UTF_8)
                    if (json.isBlank()) return@runCatching null
                    adapter.fromJson(json)
                }.getOrNull()
            }
            _savedQueueFlow.value = loaded
            return loaded
        }
    }

    fun clear(writeSeq: Long = nextWriteSeq()) {
        synchronized(ioLock) {
            if (writeSeq < lastAppliedSeq) return
            lastAppliedSeq = writeSeq
            runCatching {
                val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
                if (tempFile.exists()) tempFile.delete()
                if (storageFile.exists()) storageFile.delete()
            }
            _savedQueueFlow.value = null
        }
    }

    companion object {
        const val FILE_NAME = "playback_queue.json"
    }
}
