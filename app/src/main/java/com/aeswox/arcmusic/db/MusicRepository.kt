package com.aeswox.arcmusic.db

import com.aeswox.arcmusic.db.daos.*
import com.aeswox.arcmusic.db.entities.*
import com.aeswox.arcmusic.data.MediaStoreScanner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import com.aeswox.arcmusic.utils.ArtistUtils
import coil.imageLoader
import coil.request.ImageRequest

class MusicRepository(
    private val context: android.content.Context,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val playHistoryDao: PlayHistoryDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val missingContentDao: MissingContentDao,
    private val newReleaseDao: NewReleaseDao,
    private val dismissedCardDao: DismissedCardDao,
    private val discoveryDao: DiscoveryDao,
    private val newSongDao: NewSongDao,
    private val trendingDao: TrendingDao,
    private val mediaStoreScanner: MediaStoreScanner,
    private val artworkRepository: com.aeswox.arcmusic.data.network.ArtworkRepository,
    private val lyricsRepository: com.aeswox.arcmusic.data.repository.LyricsRepository,
    private val deezerService: com.aeswox.arcmusic.data.network.DeezerService
) {
    // Dedicated scope for background tasks — survives ViewModel but is still structured
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    private val inFlightGapsFetches = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Triple<List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>>?>>()
    private val fetchMissingArtworkMutex = Mutex()
    private val scanMutex = Mutex()
    private var lastFmApiKeyCache: String? = null
    
    // Extracted to avoid severe reflection penalty in loops
    private val moshiListStringAdapter by lazy {
        com.squareup.moshi.Moshi.Builder().build().adapter<List<String>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, String::class.java)
        )
    }

    init {
        // Run a one-time background backfill for Collection Growth caches if needed
        backgroundScope.launch {
            try {
                // We don't have the lastFmApiKey directly here without SettingsRepository, 
                // but we can at least fetch New Releases. 
                // Wait, lastFmApiKey is passed to loadCollectionGrowthData. 
                // A better place for backfill that requires API keys might be in MusicViewModel, 
                // or we can just fetch what we can here, and Discovery later.
                // For now, let's just initialize the variable and we will trigger the actual backfill from a method.
            } catch (e: Exception) {}
        }
    }
    
    // 7 days in milliseconds — staleness policy for cached missing content
    private val CACHE_STALE_MS = 7L * 24 * 60 * 60 * 1000
    fun getAllTracks(): Flow<List<Track>> = trackDao.getAllTracks()
    suspend fun getTrackById(id: String): Track? = trackDao.getTrackById(id)

    suspend fun getTracksByIds(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        val uniqueIds = ids.distinct()
        if (uniqueIds.size <= 500) return trackDao.getTracksByIds(uniqueIds)
        return uniqueIds.chunked(500).flatMap { chunk -> trackDao.getTracksByIds(chunk) }
    }
    suspend fun getTracksMissingDeepMetadata(): List<Track> = trackDao.getTracksMissingDeepMetadata()
    suspend fun updateTrackDeepMetadata(trackId: String, durationMs: Long, sampleRate: Int?, bitDepth: Int?, bitrate: Int?, codec: String?, year: Int?, composer: String?, trackNumber: Int?, discNumber: Int?, hasLyrics: Boolean, isExplicit: Boolean) {
        trackDao.updateTrackDeepMetadata(trackId, durationMs, sampleRate, bitDepth, bitrate, codec, year, composer, trackNumber, discNumber, hasLyrics, isExplicit)
    }
    fun getAllAlbums(): Flow<List<Album>> = albumDao.getAllAlbums()
    fun getAllArtists(): Flow<List<Artist>> = artistDao.getAllArtists()
    fun getRecentlyPlayedTracks(limit: Int): Flow<List<Track>> = trackDao.getRecentlyPlayedTracks(limit)
    fun getRandomTracks(limit: Int): Flow<List<Track>> = trackDao.getRandomTracks(limit)
    suspend fun updateLyricsSyncOffset(trackId: String, offsetMs: Int) = trackDao.updateLyricsSyncOffset(trackId, offsetMs)

    suspend fun getRandomTracksWithArtwork(limit: Int): List<Track> = trackDao.getRandomTracksWithArtwork(limit)
    suspend fun getRandomAlbumsWithArtwork(limit: Int): List<Album> = albumDao.getRandomAlbumsWithArtwork(limit)
    suspend fun getRandomArtistsWithArtwork(limit: Int): List<Artist> = artistDao.getRandomArtistsWithArtwork(limit)
    fun getFullPlayHistory(): Flow<List<PlayHistory>> = playHistoryDao.getFullPlayHistory()

    /**
     * Returns up to [limit] Artist entities ranked by accumulated listening time (minutes).
     * Uses the same aggregation as the Listening Stats "Top Artists" computation.
     * Artists whose names aren't in the artists table are silently excluded.
     */
    suspend fun getTopListenedArtists(limit: Int = 10): List<Artist> = withContext(Dispatchers.IO) {
        val history = playHistoryDao.getFullPlayHistory().first()
        if (history.isEmpty()) return@withContext emptyList()

        val trackById = trackDao.getAllTracks().first().associateBy { it.id }
        val artistMinutes = mutableMapOf<String, Long>()
        history.forEach { ph ->
            val track = trackById[ph.trackId] ?: return@forEach
            val artist = track.artist.ifBlank { return@forEach }
            val playedMin = when {
                ph.playedMs > 0L -> ph.playedMs
                ph.playedMs == -1L -> 0L
                else -> track.durationMs
            } / 60_000L
            artistMinutes[artist] = (artistMinutes[artist] ?: 0L) + playedMin
        }

        val topNames = artistMinutes.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
            .toSet()

        if (topNames.isEmpty()) return@withContext emptyList()

        artistDao.getAllArtists().first().filter { it.name in topNames }
    }

    fun getAlbumById(id: String): Flow<Album?> = albumDao.getAlbumById(id)
    fun getTracksByAlbum(albumTitle: String): Flow<List<Track>> = trackDao.getTracksByAlbum(albumTitle)
    fun getAlbumsByArtist(artistName: String): Flow<List<Album>> = albumDao.getAlbumsByArtist(artistName).map { albums ->
        albums.filter { album ->
            ArtistUtils.splitArtists(album.artist).contains(artistName)
        }
    }
    
    fun getArtistById(id: String): Flow<Artist?> = artistDao.getArtistById(id)
    fun getTracksByArtist(artistName: String): Flow<List<Track>> = trackDao.getTracksByArtist(artistName).map { tracks ->
        tracks.filter { track ->
            ArtistUtils.splitArtists(track.artist).contains(artistName) ||
            ArtistUtils.splitArtists(track.albumArtist).contains(artistName)
        }
    }

    fun getPlaylist(playlistName: String): Flow<Playlist?> = playlistDao.getPlaylist(playlistName)
    fun getTracksForPlaylist(playlistName: String): Flow<List<Track>> = playlistDao.getTracksForPlaylist(playlistName)
    fun getTracksForPlaylistById(playlistId: String): Flow<List<Track>> = playlistDao.getTracksForPlaylistById(playlistId)


    fun getFoldersContainingAudio(): List<String> {
        return mediaStoreScanner.getFoldersContainingAudio()
    }

    fun getExternalMediaStoreGeneration(): Long? = mediaStoreScanner.getExternalGeneration()

    suspend fun getLocalTrackCount(): Int = withContext(Dispatchers.IO) {
        trackDao.getAllTracks().first().count { it.source == TrackSource.LOCAL }
    }

    suspend fun scanMediaStore(
        minDurationMs: Long = 0L,
        minTracksPerAlbum: Int = 1,
        excludedFolders: List<String> = emptyList(),
        targetFolder: String? = null,
        sinceTimestampSec: Long = 0L,
        minBitrateKbps: Int = 0,
        augmentMetadata: Boolean = true,
        checkDeletions: Boolean = (targetFolder == null),
        onProgress: (ScanPhase, Int, Int) -> Unit = { _, _, _ -> }
    ): ScanResult = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            scanMediaStoreUnlocked(
                minDurationMs = minDurationMs,
                minTracksPerAlbum = minTracksPerAlbum,
                excludedFolders = excludedFolders,
                targetFolder = targetFolder,
                sinceTimestampSec = sinceTimestampSec,
                minBitrateKbps = minBitrateKbps,
                augmentMetadata = augmentMetadata,
                checkDeletions = checkDeletions,
                onProgress = onProgress
            )
        }
    }

    /**
     * Runs a silent incremental + deletion sync for app startup without touching foreground
     * service notifications or progress UI. Returns null immediately if a scan is already running.
     */
    suspend fun runSilentStartupSync(
        minDurationMs: Long = 0L,
        minTracksPerAlbum: Int = 1,
        excludedFolders: List<String> = emptyList(),
        sinceTimestampSec: Long = 0L,
        minBitrateKbps: Int = 0,
        augmentMetadata: Boolean = true
    ): ScanResult? = withContext(Dispatchers.IO) {
        if (!scanMutex.tryLock()) return@withContext null
        try {
            scanMediaStoreUnlocked(
                minDurationMs = minDurationMs,
                minTracksPerAlbum = minTracksPerAlbum,
                excludedFolders = excludedFolders,
                targetFolder = null,
                sinceTimestampSec = sinceTimestampSec,
                minBitrateKbps = minBitrateKbps,
                augmentMetadata = augmentMetadata,
                checkDeletions = true,
                onProgress = { _, _, _ -> }
            )
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun scanMediaStoreUnlocked(
        minDurationMs: Long = 0L,
        minTracksPerAlbum: Int = 1,
        excludedFolders: List<String> = emptyList(),
        targetFolder: String? = null,
        sinceTimestampSec: Long = 0L,
        minBitrateKbps: Int = 0,
        augmentMetadata: Boolean = true,
        checkDeletions: Boolean = (targetFolder == null),
        onProgress: (ScanPhase, Int, Int) -> Unit = { _, _, _ -> }
    ): ScanResult {
        val processingSemaphore = Semaphore(4)
        val isIncremental = sinceTimestampSec > 0L
        val isFullLibraryScan = !isIncremental && targetFolder == null

        // Load existing tracks once upfront for deletion diffing, album counts, and unchanged checks.
        val existingTracks = trackDao.getAllTracks().first().associateBy { it.id }

        // ── PHASE 0: Deletion diff ─────────────────────────────────────────────
        val staleIds = if (checkDeletions && targetFolder == null) {
            onProgress(ScanPhase.FETCHING_MEDIASTORE, 0, 0)
            val mediaStoreIds = mediaStoreScanner.getAllMediaStoreIds()
            val dbLocalIds = existingTracks.values
                .filter { it.source == TrackSource.LOCAL }
                .map { it.id }
                .toSet()
            computeStaleLocalTrackIds(dbLocalIds, mediaStoreIds).also { stale ->
                if (stale.isNotEmpty()) {
                    stale.chunked(500).forEach { batch ->
                        trackDao.deleteTracks(batch)
                    }
                }
            }
        } else {
            emptySet()
        }

        // ── PHASE 1: Fetch from MediaStore ─────────────────────────────────────
        onProgress(ScanPhase.FETCHING_MEDIASTORE, 0, 0)
        val allScanned = mediaStoreScanner.scanAudioFiles(
            targetFolder       = targetFolder,
            sinceTimestampSec  = sinceTimestampSec,
            minDurationMs      = minDurationMs,
            minBitrateKbps     = minBitrateKbps
        )

        // Apply exclusion filter
        val scannedTracks = allScanned.filter { scanned ->
            excludedFolders.none { excluded ->
                scanned.filePath.contains(excluded, ignoreCase = true)
            }
        }

        // Fast no-op exit for incremental syncs when nothing was added, modified, or deleted
        if (isIncremental && scannedTracks.isEmpty() && staleIds.isEmpty()) {
            onProgress(ScanPhase.COMPLETING, 0, 0)
            return ScanResult(0, 0, 0, 0)
        }

        // Build full-library album track counts for minTracksPerAlbum filtering
        val filterResult = computeAllowedAlbumsAndCounts(
            existingTracks = existingTracks,
            staleIds = staleIds,
            scannedTracks = scannedTracks,
            minTracksPerAlbum = minTracksPerAlbum,
            isIncrementalOrPartial = isIncremental || targetFolder != null
        )

        val filteredTracks = if (minTracksPerAlbum > 1) {
            scannedTracks.filter { it.album in filterResult.allowedAlbums }
        } else {
            scannedTracks
        }

        if (isIncremental && filteredTracks.isEmpty() && staleIds.isEmpty()) {
            onProgress(ScanPhase.COMPLETING, 0, 0)
            return ScanResult(0, 0, 0, 0)
        }

        val existingAlbums  = albumDao.getAllAlbums().first().associateBy { it.title }
        val existingArtists = artistDao.getAllArtists().first()
        val existingArtistsById = existingArtists.associateBy { it.id }

        // ── PHASE 2: Process tracks in parallel ────────────────────────────────
        val filteredTotal = filteredTracks.size
        onProgress(ScanPhase.PROCESSING_FILES, 0, filteredTotal)

        val processedCounter = java.util.concurrent.atomic.AtomicInteger(0)
        val tracks = coroutineScope {
            filteredTracks.chunked(200).flatMap { chunk ->
                chunk.map { scanned ->
                    async {
                        processingSemaphore.withPermit {
                            val cnt = processedCounter.incrementAndGet()
                            if (cnt % 50 == 0) onProgress(ScanPhase.PROCESSING_FILES, cnt, filteredTotal)

                            val existing = existingTracks[scanned.id]

                            // Unchanged detection: if the file hasn't been modified and we
                            // already have it in the DB, skip expensive re-processing and
                            // just return the existing entity (preserving all user data).
                            if (existing != null &&
                                scanned.dateModified > 0L &&
                                existing.dateModified == scanned.dateModified) {
                                return@withPermit existing
                            }

                            // If the track is new or modified, and augmentMetadata is enabled, deep scan it
                            val deepScan = if (augmentMetadata) {
                                com.aeswox.arcmusic.data.DeepTagScanner.scanFile(scanned.filePath)
                            } else null

                            Track(
                                id            = scanned.id,
                                title         = scanned.title,
                                artist        = scanned.artist,
                                albumArtist   = scanned.albumArtist,
                                albumId       = scanned.albumId,
                                album         = scanned.album,
                                genre         = scanned.genre.ifBlank { existing?.genre ?: "" },
                                composer      = deepScan?.composer ?: existing?.composer ?: "",
                                year          = deepScan?.year ?: scanned.year ?: existing?.year,
                                trackNumber   = deepScan?.trackNumber?.takeIf { it > 0 } ?: scanned.trackNumber.takeIf { it > 0 } ?: existing?.trackNumber,
                                discNumber    = deepScan?.discNumber?.takeIf { it > 0 } ?: scanned.discNumber.takeIf { it > 0 } ?: existing?.discNumber,
                                durationMs    = scanned.durationMs,
                                filePath      = scanned.filePath,
                                fileSizeBytes = scanned.fileSizeBytes,
                                bitrate       = deepScan?.bitrate?.takeIf { it > 0 } ?: scanned.bitrate.takeIf { it > 0 } ?: existing?.bitrate,
                                codec         = deepScan?.codec ?: scanned.mimeType.ifBlank { existing?.codec },
                                sampleRate    = deepScan?.sampleRate ?: scanned.sampleRate ?: existing?.sampleRate,
                                bitDepth      = deepScan?.bitDepth ?: scanned.bitDepth ?: existing?.bitDepth,
                                dateAdded     = scanned.dateAdded,
                                dateModified  = scanned.dateModified,
                                // ── Preserve user data ─────────────────────────
                                isFavorite    = existing?.isFavorite ?: false,
                                playCount     = existing?.playCount ?: 0,
                                lastPlayedAt  = existing?.lastPlayedAt,
                                source        = TrackSource.LOCAL,
                                remoteId      = existing?.remoteId,
                                artworkUri    = existing?.artworkUri ?: scanned.artworkUri,
                                hasLyrics     = existing?.hasLyrics ?: deepScan?.hasLyrics ?: false,
                                lyricsSyncedAt = existing?.lyricsSyncedAt ?: 0L,
                                canvasUrl     = existing?.canvasUrl,
                                canvasSyncedAt = existing?.canvasSyncedAt ?: 0L,
                                // ── Explicit: Deep scan first, then existing DB, then MediaStore hint ──
                                isExplicit    = deepScan?.isExplicit?.takeIf { it }
                                    ?: existing?.isExplicit
                                    ?: if (scanned.isExplicit == true) true else null
                            )
                        }
                    }
                }.awaitAll()
            }
        }

        val catalogDiff = computePostScanCatalogDiff(
            existingTracks = existingTracks,
            existingAlbums = existingAlbums,
            existingArtists = existingArtists,
            staleTrackIds = staleIds,
            processedTracks = tracks,
            isFullLibraryScan = isFullLibraryScan,
            shouldPruneOrphans = isFullLibraryScan || staleIds.isNotEmpty(),
            splitArtists = ArtistUtils::splitArtists
        )

        val scannedAlbumsByTitle = filteredTracks.distinctBy { it.album }.map { scanned ->
            val existing = existingAlbums[scanned.album]
            Album(
                id         = scanned.album,
                title      = scanned.album,
                artist     = scanned.albumArtist,
                year       = 0,
                artworkUri = existing?.artworkUri ?: scanned.artworkUri,
                trackCount = catalogDiff.updatedAlbumTrackCounts[scanned.album] ?: 0,
                isFavorite = existing?.isFavorite ?: false
            )
        }

        val upsertedAlbumTitles = scannedAlbumsByTitle.mapTo(HashSet()) { it.title }
        val affectedAlbumTitles = buildSet {
            staleIds.forEach { staleId -> existingTracks[staleId]?.album?.let(::add) }
            tracks.forEach { track ->
                existingTracks[track.id]?.album?.let { oldAlbum ->
                    if (oldAlbum != track.album) add(oldAlbum)
                }
            }
        }
        val decrementedAlbums = affectedAlbumTitles.mapNotNull { albumTitle ->
            if (albumTitle in upsertedAlbumTitles) return@mapNotNull null
            val existing = existingAlbums[albumTitle] ?: return@mapNotNull null
            val newCount = catalogDiff.updatedAlbumTrackCounts[albumTitle] ?: 0
            if (newCount <= 0 || existing.trackCount == newCount) null else existing.copy(trackCount = newCount)
        }
        val albumsToUpsert = scannedAlbumsByTitle + decrementedAlbums

        val artists = filteredTracks.flatMap {
            ArtistUtils.splitArtists(it.artist) + ArtistUtils.splitArtists(it.albumArtist)
        }
            .filter { it.isNotEmpty() }
            .distinct()
            .map {
                val existing = existingArtistsById[it]
                Artist(
                    id                        = it,
                    name                      = it,
                    photoUri                  = existing?.photoUri,
                    bioText                   = existing?.bioText,
                    isFavorite                = existing?.isFavorite ?: false,
                    missingTracksCount        = existing?.missingTracksCount,
                    missingAlbumsCount        = existing?.missingAlbumsCount,
                    hasScannedMissingContent  = existing?.hasScannedMissingContent ?: false
                )
            }

        onProgress(ScanPhase.SAVING_TO_DATABASE, filteredTotal, filteredTotal)
        if (tracks.isNotEmpty()) {
            trackDao.insertTracks(tracks)
        }
        if (albumsToUpsert.isNotEmpty()) {
            albumDao.insertAlbums(albumsToUpsert)
        }
        if (artists.isNotEmpty()) {
            artistDao.insertArtists(artists)
        }

        // ── Prune orphaned albums & artists ────────────────────────────────────
        if (catalogDiff.staleAlbumTitles.isNotEmpty()) {
            catalogDiff.staleAlbumTitles.chunked(500).forEach { albumDao.deleteAlbums(it) }
        }
        if (catalogDiff.staleArtistNames.isNotEmpty()) {
            catalogDiff.staleArtistNames.chunked(500).forEach { artistDao.deleteArtists(it) }
        }

        // ── PHASE 3: Embedded lyrics scan ─────────────────────────────────────
        if (isIncremental) {
            val newTracksMissingLyrics = tracks.filter { !it.hasLyrics }
            if (newTracksMissingLyrics.isNotEmpty()) {
                onProgress(ScanPhase.SCANNING_LYRICS, 0, newTracksMissingLyrics.size)
                newTracksMissingLyrics.forEachIndexed { i, track ->
                    if (i % 10 == 0) onProgress(ScanPhase.SCANNING_LYRICS, i, newTracksMissingLyrics.size)
                    val hasLocal = lyricsRepository.hasLocalOrEmbeddedLyrics(track)
                    if (hasLocal) {
                        trackDao.updateLyricsStatus(track.id, true, System.currentTimeMillis())
                    }
                }
            }
        } else {
            onProgress(ScanPhase.SCANNING_LYRICS, 0, tracks.size)
            val missingLyricsTracks = trackDao.getTracksMissingLyrics().first()
            missingLyricsTracks.forEachIndexed { i, track ->
                if (i % 10 == 0) onProgress(ScanPhase.SCANNING_LYRICS, i, missingLyricsTracks.size)
                val hasLocal = lyricsRepository.hasLocalOrEmbeddedLyrics(track)
                if (hasLocal) {
                    trackDao.updateLyricsStatus(track.id, true, System.currentTimeMillis())
                }
            }
        }

        // ── PHASE 4: Missing artwork (background) ─────────────────────────────
        if (!isIncremental || tracks.isNotEmpty()) {
            backgroundScope.launch {
                try { fetchMissingArtwork() } catch (e: Exception) { /* non-fatal */ }
            }
        }

        onProgress(ScanPhase.COMPLETING, filteredTotal, filteredTotal)
        return ScanResult(tracks.size, albumsToUpsert.size, artists.size, staleIds.size)
    }

    /**
     * Wipes all local tracks, albums, and artists then runs a fresh scan from scratch.
     * User's favorites, play counts, lyrics sync status are permanently lost.
     */
    suspend fun rebuildDatabase(
        minDurationMs: Long = 0L,
        minTracksPerAlbum: Int = 1,
        excludedFolders: List<String> = emptyList(),
        minBitrateKbps: Int = 0,
        onProgress: (ScanPhase, Int, Int) -> Unit = { _, _, _ -> }
    ): ScanResult = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            onProgress(ScanPhase.CLEARING_DATABASE, 0, 0)

            // Backup playlist tracks before wiping to preserve them
            val playlistTracksBackup = playlistDao.getAllPlaylistTracks()

            trackDao.deleteAllTracks()
            albumDao.deleteAllAlbums()
            artistDao.deleteAllArtists()

            val result = scanMediaStoreUnlocked(
                minDurationMs      = minDurationMs,
                minTracksPerAlbum  = minTracksPerAlbum,
                excludedFolders    = excludedFolders,
                minBitrateKbps     = minBitrateKbps,
                sinceTimestampSec  = 0L, // Always full scan on rebuild
                checkDeletions     = false, // Tables were just cleared
                onProgress         = onProgress
            )

            // Restore playlist tracks for tracks that still exist
            if (playlistTracksBackup.isNotEmpty()) {
                val currentTracks = trackDao.getAllTracks().first().map { it.id }.toSet()
                val validPlaylistTracks = playlistTracksBackup.filter { it.trackId in currentTracks }
                if (validPlaylistTracks.isNotEmpty()) {
                    playlistDao.insertPlaylistTracks(validPlaylistTracks)
                }
            }

            result
        }
    }
    
    suspend fun logPlayStart(trackId: String): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        try {
            val id = playHistoryDao.insertPlayHistory(
                PlayHistory(
                    trackId = trackId,
                    timestamp = now,
                    playedMs = -1L,
                    completed = false,
                    skipReason = null
                )
            )
            trackDao.incrementPlayCountAndUpdateLastPlayed(trackId, now)
            id
        } catch (e: Exception) {
            android.util.Log.e("MusicRepository", "Failed to log play start for track $trackId (maybe external track)", e)
            -1L
        }
    }

    suspend fun markPlayCompleted(trackId: String, playedMs: Long) = withContext(Dispatchers.IO) {
        playHistoryDao.markMostRecentCompleted(trackId, playedMs)
    }

    suspend fun markPlayCompletedById(id: Long, playedMs: Long) = withContext(Dispatchers.IO) {
        playHistoryDao.markCompletedById(id, playedMs)
    }

    suspend fun updatePlayedMs(trackId: String, playedMs: Long) = withContext(Dispatchers.IO) {
        playHistoryDao.updatePlayedMs(trackId, playedMs)
    }

    suspend fun updatePlayedMsById(id: Long, playedMs: Long) = withContext(Dispatchers.IO) {
        playHistoryDao.updatePlayedMsById(id, playedMs)
    }

    suspend fun deleteTracks(trackIds: List<String>) = withContext(Dispatchers.IO) {
        trackDao.deleteTracks(trackIds)
    }

    suspend fun deleteAlbums(albumTitles: List<String>) = withContext(Dispatchers.IO) {
        albumDao.deleteAlbums(albumTitles)
    }

    suspend fun deleteArtists(artistNames: List<String>) = withContext(Dispatchers.IO) {
        artistDao.deleteArtists(artistNames)
    }
    
    suspend fun toggleFavorite(trackId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        trackDao.updateTrackFavoriteStatus(trackId, isFavorite)
    }

    suspend fun toggleAlbumFavorite(albumId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        albumDao.updateAlbumFavoriteStatus(albumId, isFavorite)
    }

    suspend fun toggleArtistFavorite(artistId: String, isFavorite: Boolean, lastFmApiKey: String? = null) = withContext(Dispatchers.IO) {
        artistDao.updateArtistFavoriteStatus(artistId, isFavorite)
        if (isFavorite) {
            val artist = artistDao.getArtistById(artistId).first()
            if (artist != null) {
                // Always force a fresh scan when an artist is (re)favorited.
                // This ensures bad cached data gets cleared immediately.
                backgroundScope.launch {
                    try {
                        android.util.Log.i("MusicRepository", "Background scan started for ${artist.name}")
                        refreshArtistGrowthData(artist, lastFmApiKey, forceRefresh = true)
                        android.util.Log.i("MusicRepository", "Background scan complete for ${artist.name}")
                    } catch (e: Exception) {
                        android.util.Log.e("MusicRepository", "Background missing content scan failed for ${artist.name}", e)
                    }
                }
            }
        }
    }

    suspend fun updateArtistGaps(artistId: String, missingTracks: Int, missingAlbums: Int) = withContext(Dispatchers.IO) {
        artistDao.updateArtistGaps(artistId, missingTracks, missingAlbums)
    }

    suspend fun fetchDiscographyGaps(artistName: String, localAlbums: Map<String, Int>): Pair<Int, Int>? {
        return artworkRepository.fetchDiscographyGaps(artistName, localAlbums)
    }

    suspend fun refreshArtistGrowthData(artist: Artist, lastFmApiKey: String?, forceRefresh: Boolean = false) {
        // 1. Discography Gaps
        getDetailedDiscographyGaps(artist, forceRefresh)

        // 2. Resolve MBID once — shared by New Releases and New Songs to avoid a double lookup.
        val localAlbumTitles = albumDao.getAllAlbums().first()
            .filter { ArtistUtils.splitArtists(it.artist).contains(artist.name) }
            .map { it.title.lowercase() }.toSet()

        val newReleaseCachedAt = newReleaseDao.getOldestCachedAt(artist.name) ?: 0L
        val newReleaseIsStale = (System.currentTimeMillis() - newReleaseCachedAt) > CACHE_STALE_MS
        val newSongCachedAt = newSongDao.getOldestCachedAt(artist.name) ?: 0L
        val newSongIsStale = (System.currentTimeMillis() - newSongCachedAt) > CACHE_STALE_MS

        val needsMbid = (forceRefresh || newReleaseIsStale) || (forceRefresh || newSongIsStale)
        val resolvedMbid: String? = if (needsMbid) {
            try {
                artworkRepository.resolveArtistMbidPublic(artist.name, localAlbumTitles)
            } catch (e: Exception) {
                android.util.Log.w("MusicRepository", "MBID resolution failed for ${artist.name}", e)
                null
            }
        } else null

        // 3. New Releases
        if (forceRefresh || newReleaseIsStale) {
            if (resolvedMbid != null) {
                try {
                    kotlinx.coroutines.delay(1200)
                    val newItems = artworkRepository.fetchNewReleases(
                        artistName = artist.name,
                        mbid = resolvedMbid,
                        localTitles = localAlbumTitles
                    )
                    newReleaseDao.deleteAllByArtist(artist.name)
                    newReleaseDao.insertAll(newItems.map { item ->
                        com.aeswox.arcmusic.db.entities.CachedNewRelease(
                            title = item.title,
                            artistName = item.artistName,
                            releaseType = item.releaseType,
                            releaseDateStr = item.releaseDateStr,
                            imageUrl = item.imageUrl
                        )
                    })
                } catch (e: Exception) {
                    android.util.Log.w("MusicRepository", "New release fetch failed for ${artist.name}", e)
                }
            }
        }

        // 4. New Songs — individual recordings released in the last 90 days
        if (forceRefresh || newSongIsStale) {
            if (resolvedMbid != null) {
                try {
                    kotlinx.coroutines.delay(1200)
                    val localTrackTitles = trackDao.getAllTracks().first()
                        .filter { ArtistUtils.splitArtists(it.artist).contains(artist.name) }
                        .map { it.title.lowercase() }.toSet()
                    val songItems = artworkRepository.fetchNewSongs(
                        artistName = artist.name,
                        mbid = resolvedMbid,
                        localTrackTitles = localTrackTitles
                    )
                    newSongDao.deleteAllByArtist(artist.name)
                    newSongDao.insertAll(songItems.map { item ->
                        com.aeswox.arcmusic.db.entities.CachedNewSong(
                            trackTitle = item.trackTitle,
                            artistName = item.artistName,
                            mbid = item.mbid,
                            releaseDateStr = item.releaseDateStr,
                            imageUrl = item.imageUrl
                        )
                    })
                    android.util.Log.d("MusicRepository", "New songs fetch for ${artist.name}: ${songItems.size} songs")
                } catch (e: Exception) {
                    android.util.Log.w("MusicRepository", "New songs fetch failed for ${artist.name}", e)
                }
            }
        }

        // 5. Discovery
        if (!lastFmApiKey.isNullOrBlank()) {
            val discoveryCachedAt = discoveryDao.getOldestCachedAt(artist.name) ?: 0L
            val discoveryIsStale = (System.currentTimeMillis() - discoveryCachedAt) > CACHE_STALE_MS
            if (forceRefresh || discoveryIsStale) {
                try {
                    val allAlbums = albumDao.getAllAlbums().first()
                    val allTracks = trackDao.getAllTracks().first()
                    val favoritedArtists = artistDao.getAllArtists().first().filter { it.isFavorite }
                    val localArtistNamesLower = allTracks.map { it.artist.lowercase() }.toSet() +
                        allAlbums.map { it.artist.lowercase() }.toSet() +
                        favoritedArtists.map { it.name.lowercase() }.toSet()

                    val similar = artworkRepository.fetchSimilarArtists(
                        artistName = artist.name,
                        apiKey = lastFmApiKey,
                        localArtistNames = localArtistNamesLower,
                        maxResults = 2
                    )
                    discoveryDao.deleteAllByBecauseOfArtist(artist.name)
                    discoveryDao.insertAll(similar.map { item ->
                        com.aeswox.arcmusic.db.entities.CachedDiscovery(
                            suggestedArtistName = item.suggestedArtistName,
                            becauseOfArtist = item.becauseOfArtist,
                            sharedGenre = item.sharedGenre,
                            imageUrl = item.imageUrl
                        )
                    })
                } catch (e: Exception) {
                    android.util.Log.w("MusicRepository", "Discovery fetch failed for ${artist.name}", e)
                }
            }
        }
    }

    /**
     * Fetches and caches globally-trending tracks biased toward [userGenres].
     * Gated on [lastFmApiKey] — silently skips if key is null/blank.
     * Enforces the same 7-day staleness policy as other growth data.
     */
    suspend fun refreshTrendingData(lastFmApiKey: String?, userGenres: List<String>) {
        if (lastFmApiKey.isNullOrBlank()) return
        val cachedAt = trendingDao.getOldestCachedAt() ?: 0L
        val isStale = (System.currentTimeMillis() - cachedAt) > CACHE_STALE_MS
        if (!isStale) return

        try {
            val allTracks = trackDao.getAllTracks().first()
            val allAlbums = albumDao.getAllAlbums().first()
            val localTrackTitles = allTracks.map { it.title.lowercase() }.toSet()
            val localArtistNames = (allTracks.map { it.artist.lowercase() } +
                allAlbums.map { it.artist.lowercase() }).toSet()

            val items = artworkRepository.fetchTrendingTracks(
                apiKey = lastFmApiKey,
                localTrackTitles = localTrackTitles,
                localArtistNames = localArtistNames,
                userGenres = userGenres
            )
            trendingDao.clearAll()
            trendingDao.insertAll(items.map { item ->
                com.aeswox.arcmusic.db.entities.CachedTrending(
                    trackTitle = item.trackTitle,
                    artistName = item.artistName,
                    imageUrl = item.imageUrl,
                    matchedGenre = item.matchedGenre
                )
            })
            android.util.Log.d("MusicRepository", "Trending refresh: ${items.size} tracks (genres=${userGenres.take(3)})")
        } catch (e: Exception) {
            android.util.Log.w("MusicRepository", "Trending fetch failed", e)
        }
    }

    suspend fun getDetailedDiscographyGaps(artist: Artist, forceRefresh: Boolean = false): Triple<List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>>? {
        val currentArtist = artistDao.getArtistById(artist.id).first() ?: artist
        if (!forceRefresh && currentArtist.hasScannedMissingContent) {
            // Check staleness — if cache is older than 7 days, re-fetch
            val oldestCachedAt = missingContentDao.getOldestCachedAt(currentArtist.name) ?: 0L
            val isStale = (System.currentTimeMillis() - oldestCachedAt) > CACHE_STALE_MS
            if (!isStale) {
                android.util.Log.d("MusicRepository", "Serving ${currentArtist.name} missing content from cache")
                return serveCachedMissingContent(currentArtist.name)
            }
            // Cache is stale — fall through to re-fetch
            android.util.Log.i("MusicRepository", "Cache stale for ${currentArtist.name}, re-fetching")
        }

        val deferred = inFlightGapsFetches.computeIfAbsent(currentArtist.id) {
            backgroundScope.async {
                try {
                    val localAlbumObjects = albumDao.getAllAlbums().first().filter { a ->
                        ArtistUtils.splitArtists(a.artist).contains(currentArtist.name)
                    }
                    val localAlbums = localAlbumObjects.associate { it.title to it.trackCount }
                    val localAlbumCovers = localAlbumObjects.associate { it.title to it.artworkUri }

                    val localTracks = trackDao.getAllTracks().first().filter { t ->
                        ArtistUtils.splitArtists(t.artist).contains(currentArtist.name) ||
                        ArtistUtils.splitArtists(t.albumArtist).contains(currentArtist.name)
                    }.groupBy { it.album }.mapValues { entry -> entry.value.map { it.title } }
                    
                    val result = artworkRepository.getDetailedDiscographyGaps(currentArtist.name, localAlbums, localTracks, localAlbumCovers)
                    if (result != null) {
                        persistMissingContent(currentArtist.id, currentArtist.name, result)
                    }
                    result
                } finally {
                    inFlightGapsFetches.remove(currentArtist.id)
                }
            }
        }
        return deferred.await()
    }

    private suspend fun serveCachedMissingContent(artistName: String): Triple<List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>> {
        val cached = missingContentDao.getByArtistName(artistName)
        val missingTracks = cached.filter { !it.isAlbum && !it.isSingle }.map { 
            val trackNames = it.missingTrackNamesJson?.let { json -> moshiListStringAdapter.fromJson(json) } ?: emptyList()
            com.aeswox.arcmusic.MissingContentItem(it.title, it.artistName, it.isAlbum, it.isSingle, it.imageUrl, it.missingCount, trackNames)
        }
        val missingAlbums = cached.filter { it.isAlbum && !it.isSingle }.map { 
            com.aeswox.arcmusic.MissingContentItem(it.title, it.artistName, it.isAlbum, it.isSingle, it.imageUrl, it.missingCount)
        }
        val missingSingles = cached.filter { it.isSingle }.map { 
            val trackNames = it.missingTrackNamesJson?.let { json -> moshiListStringAdapter.fromJson(json) } ?: emptyList()
            com.aeswox.arcmusic.MissingContentItem(it.title, it.artistName, it.isAlbum, it.isSingle, it.imageUrl, it.missingCount, trackNames)
        }
        return Triple(missingTracks, missingAlbums, missingSingles)
    }

    private suspend fun persistMissingContent(
        artistId: String,
        artistName: String,
        result: Triple<List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>, List<com.aeswox.arcmusic.MissingContentItem>>
    ) {
        val (missingTracks, missingAlbums, missingSingles) = result
        val cachedItems = (missingTracks + missingAlbums + missingSingles).map { 
            com.aeswox.arcmusic.db.entities.CachedMissingContent(
                title = it.title,
                artistName = it.artistName,
                isAlbum = it.isAlbum,
                isSingle = it.isSingle,
                imageUrl = it.imageUrl,
                missingCount = it.missingCount,
                missingTrackNamesJson = if (it.missingTrackNames.isNotEmpty()) moshiListStringAdapter.toJson(it.missingTrackNames) else null
            )
        }
        // Delete old entries first to prevent duplication on re-fetch
        missingContentDao.deleteAllByArtist(artistName)
        missingContentDao.insertAll(cachedItems)
        artistDao.updateHasScannedMissingContent(artistId, true)
    }

    fun getAllPlaylists(): Flow<List<Playlist>> = playlistDao.getAllPlaylists()

    fun getPlaylistsContainingTracks(trackIds: List<String>): Flow<List<String>> = playlistDao.getPlaylistsContainingTracks(trackIds)

    suspend fun deletePlaylists(playlistTitles: List<String>) = withContext(Dispatchers.IO) {
        val playlists = playlistDao.getRawPlaylistsByNames(playlistTitles)
        val coversDirCanonical = runCatching {
            java.io.File(context.filesDir, "playlist_covers").canonicalPath + java.io.File.separator
        }.getOrNull()
        playlists.forEach { playlist ->
            val uriStr = playlist.coverArtUri
            if (uriStr != null && uriStr.startsWith("file://") && coversDirCanonical != null) {
                try {
                    val uri = java.net.URI(uriStr)
                    val file = java.io.File(uri)
                    if (file.canonicalPath.startsWith(coversDirCanonical) && file.exists()) {
                        file.delete()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        playlistDao.deletePlaylists(playlistTitles)
    }

    suspend fun getRawPlaylistByName(playlistName: String): Playlist? = withContext(Dispatchers.IO) {
        playlistDao.getRawPlaylistByName(playlistName)
    }

    suspend fun createPlaylist(
        name: String,
        description: String?,
        coverArtUri: String?,
        trackIds: List<String>,
        idOverride: String? = null
    ) = withContext(Dispatchers.IO) {
        val playlistId = idOverride ?: java.util.UUID.randomUUID().toString()
        val playlist = Playlist(
            id = playlistId,
            name = name,
            dateCreated = System.currentTimeMillis(),
            coverArtUri = coverArtUri,
            description = description
        )
        playlistDao.insertPlaylist(playlist)
        
        val playlistTracks = trackIds.mapIndexed { index, trackId ->
            PlaylistTrack(
                playlistId = playlistId,
                trackId = trackId,
                position = index
            )
        }
        playlistDao.insertPlaylistTracks(playlistTracks)
    }

    suspend fun getPlaylistByName(playlistName: String): Playlist? = withContext(Dispatchers.IO) {
        playlistDao.getPlaylistByName(playlistName)
    }

    suspend fun updatePlaylist(playlist: Playlist) = withContext(Dispatchers.IO) {
        playlistDao.updatePlaylist(playlist)
    }

    suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) = withContext(Dispatchers.IO) {
        val currentTracks = playlistDao.getTracksForPlaylistById(playlistId).first()
        val existingIds = currentTracks.mapTo(HashSet(currentTracks.size)) { it.id }
        val newTrackIds = trackIds.distinct().filter { it !in existingIds }
        if (newTrackIds.isEmpty()) return@withContext
        val startPosition = currentTracks.size
        val playlistTracks = newTrackIds.mapIndexed { index, trackId ->
            PlaylistTrack(
                playlistId = playlistId,
                trackId = trackId,
                position = startPosition + index
            )
        }
        playlistDao.insertPlaylistTracks(playlistTracks)
    }

    suspend fun replacePlaylistTracks(playlistId: String, trackIds: List<String>) = withContext(Dispatchers.IO) {
        playlistDao.deleteTracksForPlaylist(playlistId)
        val playlistTracks = trackIds.distinct().mapIndexed { index, trackId ->
            PlaylistTrack(
                playlistId = playlistId,
                trackId = trackId,
                position = index
            )
        }
        if (playlistTracks.isNotEmpty()) {
            playlistDao.insertPlaylistTracks(playlistTracks)
        }
    }

    suspend fun getEac3Track(): Track? {
        return trackDao.getEac3Track()
    }

    suspend fun searchArtistImages(artistName: String): List<String> {
        return artworkRepository.searchAllArtistImages(artistName)
    }

    suspend fun updateArtistPhoto(artistId: String, photoUri: String) {
        artistDao.updateArtistPhoto(artistId, photoUri)
    }

    suspend fun updateArtistBio(artistId: String, bio: String) {
        artistDao.updateArtistBio(artistId, bio)
    }

    suspend fun fetchMissingArtwork() = withContext(Dispatchers.IO) {
        if (!fetchMissingArtworkMutex.tryLock()) return@withContext
        try {
        // Fetch missing artist photos
        val artists = artistDao.getAllArtists().first()
        for (artist in artists) {
            if (artist.photoUri == null) {
                // We need a track to do the precision fetch
                val track = trackDao.getTracksByArtist(artist.name).first().firstOrNull()
                val photoUrl = artworkRepository.fetchBestArtistImage(artist.name, track?.title)
                if (photoUrl != null) {
                    artistDao.updateArtistPhoto(artist.id, photoUrl)
                }
            }
            if (artist.bioText == null) {
                val bio = artworkRepository.fetchArtistBio(artist.name)
                if (bio != null) {
                    artistDao.updateArtistBio(artist.id, bio)
                }
            }
        }

        // Fetch missing album artwork
        val albums = albumDao.getAllAlbums().first()
        for (album in albums) {
            if (album.artworkUri == null) {
                val coverUrl = artworkRepository.fetchAlbumCover(album.title, album.artist)
                if (coverUrl != null) {
                    albumDao.updateAlbumArtwork(album.id, coverUrl)
                    
                    val tracks = trackDao.getTracksByAlbum(album.title).first()
                    for (track in tracks) {
                        trackDao.updateTrackArtwork(track.id, coverUrl)
                    }
                }
            }
        }
        
        // Fetch missing track artwork for tracks that still don't have it (no album)
        val allTracks = trackDao.getAllTracks().first()
        for (track in allTracks) {
            if (track.artworkUri == null) {
                val artworkUrl = artworkRepository.fetchTrackArtwork(track.title, track.artist)
                if (artworkUrl != null) {
                    trackDao.updateTrackArtwork(track.id, artworkUrl)
                }
            }
        }
        
        // Fetch explicit status for tracks that haven't been checked yet
        val tracksMissingExplicit = trackDao.getTracksMissingExplicitStatus().first()
        for (track in tracksMissingExplicit) {
            val query = "track:\"${track.title}\" artist:\"${track.artist}\""
            val response = try { deezerService.searchTrack(query) } catch (e: Exception) { null }
            if (response != null) {
                val deezerMatch = response.data?.firstOrNull()
                // If no match found, or if not explicit, mark as false so we don't retry forever.
                val isExplicit = deezerMatch?.explicitLyrics ?: false
                trackDao.updateExplicitStatus(track.id, isExplicit)
            }
            delay(800)
        }
        } finally {
            fetchMissingArtworkMutex.unlock()
        }
    }
    fun searchTracks(query: String): Flow<List<Track>> = trackDao.searchTracks(query)
    fun searchAlbums(query: String): Flow<List<Album>> = albumDao.searchAlbums(query)
    fun searchArtists(query: String): Flow<List<Artist>> = artistDao.searchArtists(query)
    fun searchPlaylists(query: String): Flow<List<Playlist>> = playlistDao.searchPlaylists(query)
    
    fun getAllGenres(): Flow<List<String>> = trackDao.getAllGenres()

    /**
     * Returns the top [limit] genre strings by track count in the local library.
     * Safe to call from any context — does not depend on StateFlow initialization order.
     */
    suspend fun getTopGenresFromLibrary(limit: Int = 5): List<String> = withContext(Dispatchers.IO) {
        trackDao.getAllTracks().first()
            .mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    // Collection Health
    fun getTracksMissingArtwork(): Flow<List<Track>> = trackDao.getTracksMissingArtwork()
    fun getTracksMissingMetadata(): Flow<List<Track>> = trackDao.getTracksMissingMetadata()
    fun getLowQualityTracks(): Flow<List<Track>> = trackDao.getLowQualityTracks()
    fun getCorruptedTracks(): Flow<List<Track>> = trackDao.getCorruptedTracks()
    fun getTracksMissingLyrics(): Flow<List<Track>> = trackDao.getTracksMissingLyrics()
    fun getRecentlySyncedLyrics(limit: Int = 20): Flow<List<Track>> = trackDao.getRecentlySyncedLyrics(limit)

    suspend fun updateLyricsStatus(trackId: String, hasLyrics: Boolean, syncedAt: Long) = withContext(Dispatchers.IO) {
        trackDao.updateLyricsStatus(trackId, hasLyrics, syncedAt)
    }
    suspend fun updateTrackArtwork(trackId: String, artworkUri: String?) = trackDao.updateTrackArtwork(trackId, artworkUri)
    suspend fun updateCanvasUrl(trackId: String, canvasUrl: String?, syncedAt: Long) = trackDao.updateCanvasUrl(trackId, canvasUrl, syncedAt)
    suspend fun updateTrackMetadata(trackId: String, title: String?, artist: String?, album: String?, genre: String?, year: Int?, trackNumber: Int?) = withContext(Dispatchers.IO) {
        trackDao.updateTrackMetadata(trackId, title, artist, album, genre, year, trackNumber)
    }


    // Search History
    fun getRecentSearches(limit: Int = 4): Flow<List<SearchHistory>> = searchHistoryDao.getRecentSearches(limit)
    suspend fun addRecentSearch(query: String) = searchHistoryDao.insertSearch(SearchHistory(query = query))
    suspend fun deleteRecentSearch(query: String) = searchHistoryDao.deleteSearch(query)
    suspend fun clearRecentSearches() = searchHistoryDao.clearAll()

    // ---------------------------------------------------------------------------
    // Collection Growth data loading
    // ---------------------------------------------------------------------------

    suspend fun forceRefreshCollectionGrowthData(lastFmApiKey: String?) = withContext(Dispatchers.IO) {
        val favoritedArtists = artistDao.getAllArtists().first().filter { it.isFavorite }
        val topListenedArtists = getTopListenedArtists(10)
        val qualifyingArtists = (favoritedArtists + topListenedArtists).distinctBy { it.id }
        
        for (artist in qualifyingArtists) {
            refreshArtistGrowthData(artist, lastFmApiKey, forceRefresh = true)
        }
    }

    /** Loads all four growth card types, using cached data where possible. */
    suspend fun loadCollectionGrowthData(
        lastFmApiKey: String?
    ): com.aeswox.arcmusic.CollectionGrowthData = withContext(Dispatchers.IO) {
        val favoritedArtists = artistDao.getAllArtists().first().filter { it.isFavorite }
        // Merge with top-listened artists so both sources feed the same pipeline.
        // Deduplication by id prevents double-fetching when an artist is both favorited and top-listened.
        val topListenedArtists = getTopListenedArtists(10)
        val qualifyingArtists = (favoritedArtists + topListenedArtists).distinctBy { it.id }
        android.util.Log.d("MusicRepository",
            "Growth pipeline: ${favoritedArtists.size} favorited, ${topListenedArtists.size} top-listened, " +
            "${qualifyingArtists.size} qualifying (after dedup)")

        val allAlbums = albumDao.getAllAlbums().first()
        val allTracks = trackDao.getAllTracks().first()
        val localAlbumTitles = allAlbums.map { it.title.lowercase() }.toSet()
        val localArtistNames = allTracks.map { it.artist.lowercase() }.toSet() +
            allAlbums.map { it.artist.lowercase() }.toSet()

        // Dismissed cards: load once for filtering
        val dismissed = dismissedCardDao.getAll().map {
            Triple(it.cardType, it.title.lowercase(), it.artistName.lowercase())
        }.toSet()

        fun isDismissed(cardType: String, title: String, artistName: String) =
            Triple(cardType, title.lowercase(), artistName.lowercase()) in dismissed

        val completeCollectionCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.CompleteCollection>()
        val newReleaseCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.NewRelease>()
        val discoveryCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.Discovery>()
        val missingTracksCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.MissingTracks>()

        val newSongCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.NewSong>()
        val trendingCards = mutableListOf<com.aeswox.arcmusic.GrowthCard.Trending>()

        for (artist in qualifyingArtists) {
            // --- Complete Collection + Missing Tracks: from CachedMissingContent ---
            val cached = missingContentDao.getByArtistName(artist.name)

            // Total official albums = local albums for this artist + missing album count
            val artistLocalAlbumCount = allAlbums.count { album ->
                ArtistUtils.splitArtists(album.artist).contains(artist.name)
            }
            val missingAlbumItems = cached.filter { it.isAlbum && !it.isSingle }
            val totalAlbumCount = artistLocalAlbumCount + missingAlbumItems.size

            // Complete Collection card: show if artist is "almost complete"
            // Threshold: missing ≤ 2 albums AND local owns at least 50% of discography
            if (missingAlbumItems.isNotEmpty() &&
                missingAlbumItems.size <= 2 &&
                artistLocalAlbumCount > 0 &&
                artistLocalAlbumCount.toFloat() / totalAlbumCount.toFloat() >= 0.5f
            ) {
                val firstMissing = missingAlbumItems.first()
                if (!isDismissed("complete_collection", firstMissing.title, artist.name)) {
                    completeCollectionCards.add(
                        com.aeswox.arcmusic.GrowthCard.CompleteCollection(
                            missingAlbumTitle = firstMissing.title,
                            artistName = artist.name,
                            ownedCount = artistLocalAlbumCount,
                            totalCount = totalAlbumCount,
                            imageUrl = firstMissing.imageUrl
                        )
                    )
                }
            }

            // Missing Tracks cards: partial albums (not entirely missing, not single)
            val partialAlbumItems = cached.filter { !it.isAlbum && !it.isSingle && it.missingCount > 0 }
            for (partial in partialAlbumItems.take(2)) { // max 2 per artist to avoid flooding
                if (!isDismissed("missing_tracks", partial.title, artist.name)) {
                    val artistAlbum = allAlbums.find {
                        it.title.lowercase() == partial.title.lowercase() ||
                        partial.title.lowercase().contains(it.title.lowercase())
                    }
                    val totalTracks = artistAlbum?.trackCount?.let { it + partial.missingCount } ?: partial.missingCount
                    val ownedTracks = totalTracks - partial.missingCount
                    missingTracksCards.add(
                        com.aeswox.arcmusic.GrowthCard.MissingTracks(
                            albumTitle = partial.title,
                            artistName = artist.name,
                            missingCount = partial.missingCount,
                            ownedCount = ownedTracks,
                            totalCount = totalTracks,
                            imageUrl = partial.imageUrl
                        )
                    )
                }
            }

            // --- New Releases: MusicBrainz release-groups (from cache) ---
            val cachedReleases = newReleaseDao.getByArtistName(artist.name)
            for (release in cachedReleases.take(2)) {
                if (!isDismissed("new_release", release.title, artist.name)) {
                    newReleaseCards.add(
                        com.aeswox.arcmusic.GrowthCard.NewRelease(
                            albumTitle = release.title,
                            artistName = release.artistName,
                            releaseType = release.releaseType,
                            releaseDateStr = release.releaseDateStr,
                            imageUrl = release.imageUrl
                        )
                    )
                }
            }

            // --- New Songs: MusicBrainz recent recordings (from cache) ---
            val cachedSongs = newSongDao.getByArtistName(artist.name)
            for (song in cachedSongs.take(3)) {
                if (!isDismissed("new_song", song.trackTitle, artist.name)) {
                    newSongCards.add(
                        com.aeswox.arcmusic.GrowthCard.NewSong(
                            trackTitle = song.trackTitle,
                            artistName = song.artistName,
                            releaseDateStr = song.releaseDateStr,
                            imageUrl = song.imageUrl
                        )
                    )
                }
            }
        }

        // --- Discovery: Last.fm artist.getSimilar (from cache) ---
        // Cap at 3 sources to limit the Discovery section size, drawing from qualifying artists.
        for (artist in qualifyingArtists.take(3)) {
            val cachedDiscoveries = discoveryDao.getByBecauseOfArtist(artist.name)
            for (item in cachedDiscoveries) {
                if (!isDismissed("discovery", item.suggestedArtistName, item.becauseOfArtist)) {
                    discoveryCards.add(
                        com.aeswox.arcmusic.GrowthCard.Discovery(
                            suggestedArtistName = item.suggestedArtistName,
                            becauseOfArtist = item.becauseOfArtist,
                            sharedGenre = item.sharedGenre,
                            imageUrl = item.imageUrl
                        )
                    )
                }
            }
        }

        // --- Trending: Last.fm chart.getTopTracks, genre-biased (from cache) ---
        val cachedTrendingItems = trendingDao.getAll()
        for (item in cachedTrendingItems) {
            if (!isDismissed("trending", item.trackTitle, item.artistName)) {
                trendingCards.add(
                    com.aeswox.arcmusic.GrowthCard.Trending(
                        trackTitle = item.trackTitle,
                        artistName = item.artistName,
                        matchedGenre = item.matchedGenre,
                        imageUrl = item.imageUrl
                    )
                )
            }
        }

        com.aeswox.arcmusic.CollectionGrowthData(
            completeCollectionCards = completeCollectionCards,
            newReleaseCards = newReleaseCards,
            discoveryCards = discoveryCards,
            missingTracksCards = missingTracksCards,
            newSongCards = newSongCards,
            trendingCards = trendingCards,
            hasQualifyingArtists = qualifyingArtists.isNotEmpty()
        )
    }

    suspend fun dismissGrowthCard(
        cardType: String,
        title: String,
        artistName: String
    ) = withContext(Dispatchers.IO) {
        dismissedCardDao.dismiss(
            com.aeswox.arcmusic.db.entities.DismissedGrowthCard(
                cardType = cardType,
                title = title,
                artistName = artistName
            )
        )
    }


    suspend fun syncLocalLyricsStatus() = withContext(Dispatchers.IO) {
        val tracksToCheck = trackDao.getTracksMissingLyrics().first()
        for (track in tracksToCheck) {
            val hasLocal = lyricsRepository.hasLocalOrEmbeddedLyrics(track)
            if (hasLocal) {
                trackDao.updateLyricsStatus(track.id, true, System.currentTimeMillis())
            }
        }
    }
    suspend fun fetchAndSaveMissingMetadata(context: android.content.Context, track: Track, lastFmApiKey: String? = null): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val queryTitle = track.title.takeIf { it.isNotBlank() && it != "Unknown Title" && it != "<unknown>" } ?: track.filePath.substringAfterLast("/").substringBeforeLast(".")
            val queryArtist = track.artist.takeIf { it.isNotBlank() && it != "Unknown Artist" && it != "<unknown>" } ?: ""
            val query = "$queryTitle $queryArtist".trim()

            val response = try { deezerService.searchTrack(query) } catch (e: Exception) { null }
            val deezerMatch = response?.data?.firstOrNull()
            
            var newTitle: String? = null
            var newArtist: String? = null
            var newAlbum: String? = null
            var newTrackNo: Int? = null
            var newGenre: String? = null
            var newYear: Int? = null

            if (deezerMatch != null) {
                newTitle = deezerMatch.title
                newArtist = deezerMatch.artist?.name
                newAlbum = deezerMatch.album?.title
                newTrackNo = deezerMatch.trackPosition
                if (deezerMatch.album?.id != null) {
                    try {
                        val albumDetail = deezerService.getAlbumDetails(deezerMatch.album.id)
                        newGenre = albumDetail.genres?.data?.firstOrNull()?.name
                        newYear = albumDetail.releaseDate?.substringBefore("-")?.toIntOrNull()
                    } catch (e: Exception) { }
                }
            } else {
                var itunesMatched = false
                var itunesConn: java.net.HttpURLConnection? = null
                try {
                    val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
                    val itunesUrl = "https://itunes.apple.com/search?term=$encodedQuery&entity=song&limit=1"
                    itunesConn = java.net.URL(itunesUrl).openConnection() as java.net.HttpURLConnection
                    itunesConn.requestMethod = "GET"
                    itunesConn.connectTimeout = 5000
                    itunesConn.readTimeout = 5000
                    val itunesResponse = itunesConn.inputStream.bufferedReader().use { it.readText() }
                    val jsonResponse = org.json.JSONObject(itunesResponse)
                    val results = jsonResponse.optJSONArray("results")
                    if (results != null && results.length() > 0) {
                        val match = results.getJSONObject(0)
                        newTitle = match.optString("trackName")
                        newArtist = match.optString("artistName")
                        newAlbum = match.optString("collectionName")
                        newTrackNo = match.optInt("trackNumber", 0).takeIf { it > 0 }
                        newGenre = match.optString("primaryGenreName")
                        newYear = match.optString("releaseDate", "").substringBefore("-").toIntOrNull()
                        itunesMatched = true
                    }
                } catch (e: Exception) {
                } finally {
                    itunesConn?.disconnect()
                }

                var lastFmMatched = false
                if (!itunesMatched && !lastFmApiKey.isNullOrBlank()) {
                    var lfmConn: java.net.HttpURLConnection? = null
                    try {
                        val encodedTrack = java.net.URLEncoder.encode(queryTitle, "UTF-8")
                        val encodedArtist = java.net.URLEncoder.encode(queryArtist, "UTF-8")
                        val lfmUrl = if (queryArtist.isNotBlank()) {
                            "https://ws.audioscrobbler.com/2.0/?method=track.getInfo&track=$encodedTrack&artist=$encodedArtist&api_key=$lastFmApiKey&format=json"
                        } else {
                            "https://ws.audioscrobbler.com/2.0/?method=track.search&track=$encodedTrack&api_key=$lastFmApiKey&format=json&limit=1"
                        }
                        
                        lfmConn = java.net.URL(lfmUrl).openConnection() as java.net.HttpURLConnection
                        lfmConn.requestMethod = "GET"
                        lfmConn.connectTimeout = 5000
                        lfmConn.readTimeout = 5000
                        val lfmResponse = lfmConn.inputStream.bufferedReader().use { it.readText() }
                        val jsonResponse = org.json.JSONObject(lfmResponse)
                        
                        if (queryArtist.isNotBlank()) {
                            val trackObj = jsonResponse.optJSONObject("track")
                            if (trackObj != null && trackObj.has("name")) {
                                newTitle = trackObj.optString("name")
                                newArtist = trackObj.optJSONObject("artist")?.optString("name")
                                newAlbum = trackObj.optJSONObject("album")?.optString("title")
                                val tags = trackObj.optJSONObject("toptags")?.optJSONArray("tag")
                                if (tags != null && tags.length() > 0) {
                                    newGenre = tags.getJSONObject(0).optString("name")
                                }
                                lastFmMatched = true
                            }
                        } else {
                            val trackMatches = jsonResponse.optJSONObject("results")?.optJSONObject("trackmatches")?.optJSONArray("track")
                            if (trackMatches != null && trackMatches.length() > 0) {
                                val matchObj = trackMatches.getJSONObject(0)
                                newTitle = matchObj.optString("name")
                                newArtist = matchObj.optString("artist")
                                lastFmMatched = true
                            }
                        }
                    } catch (e: Exception) {
                    } finally {
                        lfmConn?.disconnect()
                    }
                }

                if (!itunesMatched && !lastFmMatched) {
                    return@withContext Result.failure(Exception("No match found for '$query'"))
                }
            }

            val metadataMap = mutableMapOf<org.jaudiotagger.tag.FieldKey, String>()
            if (track.title.isNullOrBlank() || track.title == "Unknown Title" || track.title == "<unknown>") {
                newTitle?.let { metadataMap[org.jaudiotagger.tag.FieldKey.TITLE] = it }
            }
            if (track.artist.isNullOrBlank() || track.artist == "Unknown Artist" || track.artist == "<unknown>") {
                newArtist?.takeIf { it.isNotBlank() }?.let { metadataMap[org.jaudiotagger.tag.FieldKey.ARTIST] = it }
            }
            if (track.album.isNullOrBlank() || track.album == "Unknown Album" || track.album == "<unknown>") {
                newAlbum?.takeIf { it.isNotBlank() }?.let { metadataMap[org.jaudiotagger.tag.FieldKey.ALBUM] = it }
            }
            if (track.genre.isNullOrBlank()) {
                newGenre?.takeIf { it.isNotBlank() }?.let { metadataMap[org.jaudiotagger.tag.FieldKey.GENRE] = it }
            }
            if (track.year == null || track.year == 0) {
                newYear?.let { metadataMap[org.jaudiotagger.tag.FieldKey.YEAR] = it.toString() }
            }
            if (track.trackNumber == null || track.trackNumber == 0) {
                newTrackNo?.let { metadataMap[org.jaudiotagger.tag.FieldKey.TRACK] = it.toString() }
            }

            if (metadataMap.isNotEmpty()) {
                val success = com.aeswox.arcmusic.utils.TaggingHelper.updateMetadata(context, track.filePath, metadataMap)
                if (success) {
                    val finalTitle = track.title.takeIf { it.isNotBlank() && it != "Unknown Title" && it != "<unknown>" } ?: newTitle ?: track.title
                    val finalArtist = track.artist.takeIf { it.isNotBlank() && it != "Unknown Artist" && it != "<unknown>" } ?: newArtist ?: track.artist
                    val finalAlbum = track.album.takeIf { it.isNotBlank() && it != "Unknown Album" && it != "<unknown>" } ?: newAlbum ?: track.album
                    val finalGenre = track.genre.takeIf { !it.isNullOrBlank() } ?: newGenre ?: track.genre
                    val finalYear = if (track.year != null && track.year != 0) track.year else newYear
                    val finalTrackNo = if (track.trackNumber != null && track.trackNumber != 0) track.trackNumber else newTrackNo

                    trackDao.updateTrackMetadata(track.id, finalTitle ?: "", finalArtist ?: "", finalAlbum ?: "", finalGenre ?: "", finalYear, finalTrackNo)
                    Result.success(true)
                } else {
                    Result.failure(Exception("Failed to write tags to file"))
                }
            } else {
                Result.failure(Exception("No missing metadata to update"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(Exception(e.localizedMessage ?: "Unknown error occurred"))
        }
    }

    suspend fun runDeepScanBackground(onProgress: (Int, Int) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        val tracks = trackDao.getAllTracks().first()
        val total = tracks.size

        tracks.forEachIndexed { index, track ->
            val result = com.aeswox.arcmusic.data.DeepTagScanner.scanFile(track.filePath)
            var changed = false
            var updatedTrack = track

            if (result.isExplicit && track.isExplicit != true) {
                updatedTrack = updatedTrack.copy(isExplicit = true)
                changed = true
            }

            if (result.codec != null && result.codec != track.codec) {
                updatedTrack = updatedTrack.copy(codec = result.codec)
                changed = true
            }

            if (result.bitDepth != null && result.bitDepth != track.bitDepth) {
                updatedTrack = updatedTrack.copy(bitDepth = result.bitDepth)
                changed = true
            }

            if (result.sampleRate != null && result.sampleRate != track.sampleRate) {
                updatedTrack = updatedTrack.copy(sampleRate = result.sampleRate)
                changed = true
            }
            
            if (result.year != null && result.year != track.year && result.year > 0) {
                updatedTrack = updatedTrack.copy(year = result.year)
                changed = true
            }
            
            if (result.composer != null && result.composer != track.composer) {
                updatedTrack = updatedTrack.copy(composer = result.composer)
                changed = true
            }
            
            if (result.trackNumber != null && result.trackNumber != track.trackNumber && result.trackNumber > 0) {
                updatedTrack = updatedTrack.copy(trackNumber = result.trackNumber)
                changed = true
            }
            
            if (result.discNumber != null && result.discNumber != track.discNumber && result.discNumber > 0) {
                updatedTrack = updatedTrack.copy(discNumber = result.discNumber)
                changed = true
            }
            
            if (result.bitrate != null && result.bitrate != track.bitrate) {
                updatedTrack = updatedTrack.copy(bitrate = result.bitrate)
                changed = true
            }
            
            if (result.hasLyrics && !track.hasLyrics) {
                updatedTrack = updatedTrack.copy(hasLyrics = true, lyricsSyncedAt = System.currentTimeMillis())
                changed = true
            }
            
            // Note: Channel count could be added to DB in future if needed

            if (changed) {
                trackDao.updateTrack(updatedTrack)
            }

            if (index % 5 == 0) {
                onProgress(index, total)
            }
        }
        onProgress(total, total)
    }
}

data class ScanResult(val trackCount: Int, val albumCount: Int, val artistCount: Int, val deletedCount: Int = 0)

enum class ScanPhase {
    CLEARING_DATABASE,
    FETCHING_MEDIASTORE,
    PROCESSING_FILES,
    SAVING_TO_DATABASE,
    SCANNING_LYRICS,
    FETCHING_ARTWORK,
    COMPLETING;

    val label: String get() = when (this) {
        CLEARING_DATABASE -> "Clearing database…"
        FETCHING_MEDIASTORE -> "Scanning device for audio files…"
        PROCESSING_FILES -> "Processing tracks…"
        SAVING_TO_DATABASE -> "Saving to library…"
        SCANNING_LYRICS -> "Checking for local lyrics…"
        FETCHING_ARTWORK -> "Fetching missing artwork…"
        COMPLETING -> "Done!"
    }
}
