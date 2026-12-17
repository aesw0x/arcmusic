package com.aeswox.arcmusic

import com.aeswox.arcmusic.data.ScannedTrack
import com.aeswox.arcmusic.db.computeAllowedAlbumsAndCounts
import com.aeswox.arcmusic.db.computePostScanCatalogDiff
import com.aeswox.arcmusic.db.computeStaleLocalTrackIds
import com.aeswox.arcmusic.db.computeSyncWatermarkMs
import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.TrackSource
import com.aeswox.arcmusic.db.shouldSkipStartupSyncForGeneration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalScanPlannerTest {

    private fun track(
        id: String,
        album: String = "Album A",
        artist: String = "Artist A",
        albumArtist: String = artist,
        source: TrackSource = TrackSource.LOCAL
    ) = Track(
        id = id,
        title = "Title $id",
        artist = artist,
        albumArtist = albumArtist,
        albumId = 1L,
        album = album,
        genre = "",
        composer = "",
        year = 2024,
        trackNumber = 1,
        discNumber = 1,
        durationMs = 180_000L,
        filePath = "/music/$id.flac",
        fileSizeBytes = 10_000_000L,
        bitrate = 1_000_000,
        codec = "audio/flac",
        artworkUri = null,
        sampleRate = 44100,
        bitDepth = 16,
        dateAdded = 1_000L,
        dateModified = 2_000L,
        isFavorite = false,
        playCount = 0,
        lastPlayedAt = null,
        source = source,
        remoteId = null
    )

    private fun scanned(
        id: String,
        album: String = "Album A",
        artist: String = "Artist A"
    ) = ScannedTrack(
        id = id,
        title = "Title $id",
        artist = artist,
        albumArtist = artist,
        albumId = 1L,
        album = album,
        genre = "",
        year = 2024,
        trackNumber = 1,
        discNumber = 1,
        durationMs = 180_000L,
        filePath = "/music/$id.flac",
        fileSizeBytes = 10_000_000L,
        mimeType = "audio/flac",
        bitrate = 1_000_000,
        sampleRate = 44100,
        bitDepth = 16,
        dateAdded = 1_000L,
        dateModified = 3_000L,
        artworkUri = null
    )

    private fun album(title: String, artist: String = "Artist A", trackCount: Int = 1) = Album(
        id = title,
        title = title,
        artist = artist,
        year = 2024,
        artworkUri = null,
        trackCount = trackCount
    )

    private fun artist(name: String) = Artist(
        id = name,
        name = name,
        photoUri = null,
        bioText = null
    )

    @Test
    fun shouldSkipStartupSyncForGeneration_onlySkipsWhenBothSavedAndGenerationMatches() {
        assertTrue(shouldSkipStartupSyncForGeneration(currentGeneration = 42L, lastSyncedGeneration = 42L, lastSyncTimestampMs = 1_000_000L))
        assertFalse(shouldSkipStartupSyncForGeneration(currentGeneration = null, lastSyncedGeneration = 42L, lastSyncTimestampMs = 1_000_000L))
        assertFalse(shouldSkipStartupSyncForGeneration(currentGeneration = 0L, lastSyncedGeneration = 0L, lastSyncTimestampMs = 1_000_000L))
        assertFalse(shouldSkipStartupSyncForGeneration(currentGeneration = 42L, lastSyncedGeneration = 0L, lastSyncTimestampMs = 1_000_000L))
        assertFalse(shouldSkipStartupSyncForGeneration(currentGeneration = 42L, lastSyncedGeneration = 42L, lastSyncTimestampMs = 0L))
        assertFalse(shouldSkipStartupSyncForGeneration(currentGeneration = 43L, lastSyncedGeneration = 42L, lastSyncTimestampMs = 1_000_000L))
    }

    @Test
    fun computeSyncWatermarkMs_subtractsBufferAndClampsAtZero() {
        assertEquals(95_000L, computeSyncWatermarkMs(100_000L))
        assertEquals(0L, computeSyncWatermarkMs(3_000L))
        assertEquals(0L, computeSyncWatermarkMs(0L))
    }

    @Test
    fun computeStaleLocalTrackIds_returnsEmptyOnNullMediaStoreIdsAndExactDiffWhenPresent() {
        val existingIds = setOf("1", "2", "3")
        assertEquals(emptySet<String>(), computeStaleLocalTrackIds(existingIds, null))
        assertEquals(setOf("2"), computeStaleLocalTrackIds(existingIds, setOf(1L, 3L, 4L)))
    }

    @Test
    fun computeAllowedAlbumsAndCounts_preservesFullAlbumCountInIncrementalMode() {
        val existing = (1..12).associate { idx ->
            val id = idx.toString()
            id to track(id, album = "Big Album")
        }
        val newlyAdded = listOf(scanned(id = "13", album = "Big Album"))

        val result = computeAllowedAlbumsAndCounts(
            existingTracks = existing,
            staleIds = emptySet(),
            scannedTracks = newlyAdded,
            minTracksPerAlbum = 2,
            isIncrementalOrPartial = true
        )

        assertEquals(13, result.combinedAlbumCounts["Big Album"])
        assertTrue("Big Album" in result.allowedAlbums)
    }

    @Test
    fun computeAllowedAlbumsAndCounts_doesNotDoubleCountModifiedTrackInIncrementalMode() {
        val existing = mapOf(
            "1" to track("1", album = "Album A"),
            "2" to track("2", album = "Album A")
        )
        val modified = listOf(scanned(id = "2", album = "Album A"))

        val result = computeAllowedAlbumsAndCounts(
            existingTracks = existing,
            staleIds = emptySet(),
            scannedTracks = modified,
            minTracksPerAlbum = 2,
            isIncrementalOrPartial = true
        )

        assertEquals(2, result.combinedAlbumCounts["Album A"])
        assertTrue("Album A" in result.allowedAlbums)
    }

    @Test
    fun computePostScanCatalogDiff_updatesCountsAndPrunesOrphanedAlbumsAndArtists() {
        val t1 = track("1", album = "Duo Album", artist = "Duo Artist")
        val t2 = track("2", album = "Duo Album", artist = "Duo Artist")
        val t3 = track("3", album = "Solo Album", artist = "Solo Artist")
        val existingTracks = mapOf("1" to t1, "2" to t2, "3" to t3)
        val existingAlbums = mapOf(
            "Duo Album" to album("Duo Album", "Duo Artist", trackCount = 2),
            "Solo Album" to album("Solo Album", "Solo Artist", trackCount = 1)
        )
        val existingArtists = listOf(artist("Duo Artist"), artist("Solo Artist"))

        // Delete 1 of 2 tracks from Duo Album, and delete the sole track from Solo Album
        val diff = computePostScanCatalogDiff(
            existingTracks = existingTracks,
            existingAlbums = existingAlbums,
            existingArtists = existingArtists,
            staleTrackIds = setOf("2", "3"),
            processedTracks = emptyList(),
            isFullLibraryScan = false,
            shouldPruneOrphans = true,
            splitArtists = { listOf(it) }
        )

        assertEquals(1, diff.updatedAlbumTrackCounts["Duo Album"])
        assertEquals(null, diff.updatedAlbumTrackCounts["Solo Album"])
        assertEquals(listOf("Solo Album"), diff.staleAlbumTitles)
        assertEquals(listOf("Solo Artist"), diff.staleArtistNames)
    }
}
