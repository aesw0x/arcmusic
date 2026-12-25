package com.aeswox.arcmusic

import androidx.media3.common.Player
import com.aeswox.arcmusic.playback.PlaybackQueueStore
import com.aeswox.arcmusic.playback.SavedPlaybackQueue
import com.aeswox.arcmusic.playback.resolveRestoredQueue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaybackQueueStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private data class FakeTrack(val id: String, val durationMs: Long, val available: Boolean = true)

    @Test
    fun storeRoundTripSaveLoadAndClear() {
        val file = File(tempFolder.root, "playback_queue.json")
        val store = PlaybackQueueStore(file)

        assertNull(store.load())

        val snapshot = SavedPlaybackQueue(
            version = SavedPlaybackQueue.CURRENT_VERSION,
            trackIds = listOf("a", "b", "a", "c"),
            currentIndex = 2,
            positionMs = 42_500L,
            shuffleEnabled = true,
            shuffleOrder = listOf(2, 0, 3, 1),
            repeatMode = Player.REPEAT_MODE_ALL,
            savedAtMs = 1_700_000_000_000L
        )
        store.save(snapshot)
        assertEquals(snapshot, store.load())
        assertTrue(!File(tempFolder.root, "playback_queue.json.tmp").exists())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun storeHandlesCorruptJsonGracefully() {
        val file = File(tempFolder.root, "playback_queue.json")
        file.writeText("{not valid json", Charsets.UTF_8)
        val store = PlaybackQueueStore(file)

        assertNull(store.load())
    }

    @Test
    fun resolvePreservesDuplicatesAndActivePosition() {
        val tracks = mapOf(
            "a" to FakeTrack("a", 180_000L),
            "b" to FakeTrack("b", 200_000L),
            "c" to FakeTrack("c", 220_000L)
        )
        val saved = SavedPlaybackQueue(
            trackIds = listOf("a", "b", "a", "c"),
            currentIndex = 2,
            positionMs = 65_000L,
            shuffleEnabled = true,
            shuffleOrder = listOf(2, 3, 0, 1),
            repeatMode = Player.REPEAT_MODE_ONE
        )

        val resolved = resolveRestoredQueue(
            saved = saved,
            tracksById = tracks,
            durationOf = { it.durationMs },
            isAvailable = { it.available }
        )

        assertNotNull(resolved)
        resolved!!
        assertEquals(listOf("a", "b", "a", "c"), resolved.items.map { it.id })
        assertEquals(2, resolved.startIndex)
        assertEquals(65_000L, resolved.startPositionMs)
        assertArrayEquals(intArrayOf(2, 3, 0, 1), resolved.shuffleOrder)
        assertEquals(Player.REPEAT_MODE_ONE, resolved.repeatMode)
    }

    @Test
    fun resolveShiftsIndexAndCompactsShuffleOrderWhenEarlierTracksMissing() {
        val tracks = mapOf(
            "b" to FakeTrack("b", 200_000L),
            "c" to FakeTrack("c", 220_000L),
            "e" to FakeTrack("e", 190_000L)
        )
        // Missing "a" (idx 0) and "d" (idx 3)
        val saved = SavedPlaybackQueue(
            trackIds = listOf("a", "b", "c", "d", "e"),
            currentIndex = 2, // "c" -> should shift to index 1
            positionMs = 30_000L,
            shuffleEnabled = true,
            shuffleOrder = listOf(3, 2, 0, 4, 1), // old 2->1, 4->2, 1->0
            repeatMode = Player.REPEAT_MODE_OFF
        )

        val resolved = resolveRestoredQueue(
            saved = saved,
            tracksById = tracks,
            durationOf = { it.durationMs }
        )

        assertNotNull(resolved)
        resolved!!
        assertEquals(listOf("b", "c", "e"), resolved.items.map { it.id })
        assertEquals(1, resolved.startIndex)
        assertEquals(30_000L, resolved.startPositionMs)
        assertArrayEquals(intArrayOf(1, 2, 0), resolved.shuffleOrder)
    }

    @Test
    fun resolveAdvancesToNextOrPreviousAndResetsPositionWhenActiveTrackDeleted() {
        val tracks = mapOf(
            "a" to FakeTrack("a", 180_000L),
            "c" to FakeTrack("c", 220_000L)
        )
        val middleDeleted = SavedPlaybackQueue(
            trackIds = listOf("a", "b", "c"),
            currentIndex = 1,
            positionMs = 55_000L
        )
        val resolvedNext = resolveRestoredQueue(middleDeleted, tracks, { it.durationMs })!!
        assertEquals(1, resolvedNext.startIndex)
        assertEquals("c", resolvedNext.items[resolvedNext.startIndex].id)
        assertEquals(0L, resolvedNext.startPositionMs)

        val lastDeleted = SavedPlaybackQueue(
            trackIds = listOf("a", "c", "z"),
            currentIndex = 2,
            positionMs = 99_000L
        )
        val resolvedFallback = resolveRestoredQueue(lastDeleted, tracks, { it.durationMs })!!
        assertEquals(1, resolvedFallback.startIndex)
        assertEquals("c", resolvedFallback.items[resolvedFallback.startIndex].id)
        assertEquals(0L, resolvedFallback.startPositionMs)
    }

    @Test
    fun resolveClampsNearEndPositionToZero() {
        val tracks = mapOf("a" to FakeTrack("a", 180_000L))
        val saved = SavedPlaybackQueue(
            trackIds = listOf("a"),
            currentIndex = 0,
            positionMs = 179_000L
        )

        val resolved = resolveRestoredQueue(saved, tracks, { it.durationMs })!!
        assertEquals(0L, resolved.startPositionMs)
    }

    @Test
    fun resolveReturnsNullWhenAllTracksUnavailable() {
        val tracks = mapOf("a" to FakeTrack("a", 180_000L, available = false))
        val saved = SavedPlaybackQueue(trackIds = listOf("a", "missing"), currentIndex = 0)

        assertNull(resolveRestoredQueue(saved, tracks, { it.durationMs }, { it.available }))
    }

    @Test
    fun resolveDropsInvalidShuffleOrderAndSanitizesRepeatMode() {
        val tracks = mapOf(
            "a" to FakeTrack("a", 180_000L),
            "b" to FakeTrack("b", 200_000L)
        )
        val saved = SavedPlaybackQueue(
            trackIds = listOf("a", "b"),
            currentIndex = 0,
            shuffleEnabled = true,
            shuffleOrder = listOf(0, 99), // invalid out-of-bounds index
            repeatMode = 42 // invalid repeat mode
        )

        val resolved = resolveRestoredQueue(saved, tracks, { it.durationMs })!!
        assertNull(resolved.shuffleOrder)
        assertEquals(Player.REPEAT_MODE_OFF, resolved.repeatMode)
    }

    @Test
    fun storeDropsOutOfOrderStaleSavesAndClears() {
        val file = File(tempFolder.root, "playback_queue.json")
        val store = PlaybackQueueStore(file)

        val olderSnapshot = SavedPlaybackQueue(trackIds = listOf("a"), currentIndex = 0, positionMs = 1_000L)
        val newerSnapshot = SavedPlaybackQueue(trackIds = listOf("a", "b"), currentIndex = 1, positionMs = 25_000L)

        val seq1 = store.nextWriteSeq()
        val seq2 = store.nextWriteSeq()
        val seq3 = store.nextWriteSeq()

        store.save(newerSnapshot, seq2)
        store.save(olderSnapshot, seq1)
        assertEquals(newerSnapshot, store.load())

        store.clear(seq3)
        store.save(olderSnapshot, seq1)
        assertNull(store.load())
    }

    @Test
    fun storeRoundTripsDismissedFlagAndUpdatesFlow() {
        val file = File(tempFolder.root, "playback_queue.json")
        val store = PlaybackQueueStore(file)

        assertNull(store.savedQueueFlow.value)

        val archived = SavedPlaybackQueue(
            trackIds = listOf("a", "b"),
            currentIndex = 1,
            positionMs = 12_000L,
            dismissed = true
        )
        store.save(archived)
        assertEquals(archived, store.savedQueueFlow.value)

        val reloaded = PlaybackQueueStore(file)
        assertEquals(true, reloaded.load()?.dismissed)
        assertEquals(archived, reloaded.savedQueueFlow.value)

        reloaded.clear()
        assertNull(reloaded.savedQueueFlow.value)
    }

    @Test
    fun storeDefaultsDismissedToFalseForLegacyJson() {
        val file = File(tempFolder.root, "playback_queue.json")
        file.writeText(
            """{"version":1,"trackIds":["a"],"currentIndex":0,"positionMs":5000,"shuffleEnabled":false,"shuffleOrder":[],"repeatMode":0,"savedAtMs":1000}""",
            Charsets.UTF_8
        )
        val store = PlaybackQueueStore(file)
        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals(false, loaded!!.dismissed)
        assertEquals(listOf("a"), loaded.trackIds)
    }
}
