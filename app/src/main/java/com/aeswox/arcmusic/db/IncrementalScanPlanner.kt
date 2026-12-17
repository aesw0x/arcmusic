package com.aeswox.arcmusic.db

import com.aeswox.arcmusic.data.ScannedTrack
import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.TrackSource

const val SYNC_WATERMARK_BUFFER_MS: Long = 5_000L

/**
 * Computes the persisted sync watermark timestamp from the scan start time minus a safety buffer
 * so files added or modified mid-scan are still caught on the subsequent incremental sync.
 */
fun computeSyncWatermarkMs(scanStartMs: Long): Long =
    (scanStartMs - SYNC_WATERMARK_BUFFER_MS).coerceAtLeast(0L)

/**
 * Returns true only when we have both a previous MediaStore generation and sync timestamp and the
 * current MediaStore generation is strictly identical. Any null/zero/unknown value forces a check.
 */
fun shouldSkipStartupSyncForGeneration(
    currentGeneration: Long?,
    lastSyncedGeneration: Long,
    lastSyncTimestampMs: Long
): Boolean =
    currentGeneration != null &&
        currentGeneration > 0L &&
        lastSyncedGeneration > 0L &&
        lastSyncTimestampMs > 0L &&
        currentGeneration == lastSyncedGeneration

/**
 * Computes local DB track IDs missing from MediaStore.
 * Returns empty when [mediaStoreIds] is null (cursor failure / permission issue) so transient
 * query errors never wipe the user's library.
 */
fun computeStaleLocalTrackIds(
    existingLocalIds: Set<String>,
    mediaStoreIds: Set<Long>?
): Set<String> {
    if (mediaStoreIds == null) return emptySet()
    val liveIds = mediaStoreIds.mapTo(HashSet(mediaStoreIds.size)) { it.toString() }
    return existingLocalIds - liveIds
}

data class AlbumFilterResult(
    val allowedAlbums: Set<String>,
    val combinedAlbumCounts: Map<String, Int>
)

/**
 * Computes total album track counts and allowed albums for `minTracksPerAlbum` filtering.
 * In incremental/partial scans, counts include existing surviving tracks outside the scanned slice
 * so adding 1 track to an existing album preserves its full count instead of resetting it to 1.
 */
fun computeAllowedAlbumsAndCounts(
    existingTracks: Map<String, Track>,
    staleIds: Set<String>,
    scannedTracks: List<ScannedTrack>,
    minTracksPerAlbum: Int,
    isIncrementalOrPartial: Boolean
): AlbumFilterResult {
    val combinedCounts = if (isIncrementalOrPartial) {
        val scannedIds = scannedTracks.mapTo(HashSet(scannedTracks.size)) { it.id }
        val counts = HashMap<String, Int>()
        existingTracks.forEach { (id, track) ->
            if (id !in staleIds && id !in scannedIds) {
                counts[track.album] = (counts[track.album] ?: 0) + 1
            }
        }
        scannedTracks.forEach { scanned ->
            counts[scanned.album] = (counts[scanned.album] ?: 0) + 1
        }
        counts
    } else {
        scannedTracks.groupingBy { it.album }.eachCount()
    }

    val minRequired = minTracksPerAlbum.coerceAtLeast(1)
    val allowedAlbums = combinedCounts.filterValues { it >= minRequired }.keys
    return AlbumFilterResult(allowedAlbums = allowedAlbums, combinedAlbumCounts = combinedCounts)
}

data class OrphanPruneResult(
    val updatedAlbumTrackCounts: Map<String, Int>,
    val staleAlbumTitles: List<String>,
    val staleArtistNames: List<String>
)

/**
 * Computes post-scan album track counts across all surviving tracks, plus orphaned albums and
 * artists that no longer have any tracks remaining in the library.
 */
fun computePostScanCatalogDiff(
    existingTracks: Map<String, Track>,
    existingAlbums: Map<String, Album>,
    existingArtists: List<Artist>,
    staleTrackIds: Set<String>,
    processedTracks: List<Track>,
    isFullLibraryScan: Boolean,
    shouldPruneOrphans: Boolean,
    splitArtists: (String) -> List<String>
): OrphanPruneResult {
    val postScanTracks = HashMap<String, Track>(existingTracks.size + processedTracks.size)
    if (isFullLibraryScan) {
        existingTracks.forEach { (id, track) ->
            if (track.source != TrackSource.LOCAL) {
                postScanTracks[id] = track
            }
        }
    } else {
        existingTracks.forEach { (id, track) ->
            if (id !in staleTrackIds) {
                postScanTracks[id] = track
            }
        }
    }
    processedTracks.forEach { track ->
        postScanTracks[track.id] = track
    }

    val finalAlbumCounts = postScanTracks.values.groupingBy { it.album }.eachCount()

    if (!shouldPruneOrphans) {
        return OrphanPruneResult(
            updatedAlbumTrackCounts = finalAlbumCounts,
            staleAlbumTitles = emptyList(),
            staleArtistNames = emptyList()
        )
    }

    val staleAlbumTitles = existingAlbums.keys.filter { it !in finalAlbumCounts }
    val liveArtistIds = HashSet<String>()
    postScanTracks.values.forEach { track ->
        splitArtists(track.artist).forEach { name ->
            if (name.isNotEmpty()) liveArtistIds.add(name)
        }
        splitArtists(track.albumArtist.orEmpty()).forEach { name ->
            if (name.isNotEmpty()) liveArtistIds.add(name)
        }
    }
    val staleArtistNames = existingArtists.map { it.name }.filter { it !in liveArtistIds }

    return OrphanPruneResult(
        updatedAlbumTrackCounts = finalAlbumCounts,
        staleAlbumTitles = staleAlbumTitles,
        staleArtistNames = staleArtistNames
    )
}
