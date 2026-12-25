package com.aeswox.arcmusic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import com.aeswox.arcmusic.data.model.LyricsDisplayStyle
import com.aeswox.arcmusic.data.model.NowPlayingStyle
import com.aeswox.arcmusic.db.MusicRepository
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.PlayHistory
import com.aeswox.arcmusic.db.entities.Playlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

sealed class SearchResultsUiState {
    object Empty : SearchResultsUiState()
    data class Success(
        val tracks: List<Track>,
        val albums: List<Album>,
        val artists: List<Artist>,
        val playlists: List<Playlist>
    ) : SearchResultsUiState()
}

sealed class AiSearchUiState {
    object Idle : AiSearchUiState()
    object Loading : AiSearchUiState()
    object Empty : AiSearchUiState()
    data class Success(val tracks: List<Track>) : AiSearchUiState()
    data class Error(val message: String) : AiSearchUiState()
}

// --- Listening Stats data model ---

data class ArtistStatEntry(
    val artistName: String,
    val photoUri: String?,
    val totalMinutes: Long
)

data class GenreStatEntry(
    val genre: String,
    val totalMinutes: Long
)

/**
 * All values pre-computed from PlayHistory + Track on the ViewModel side.
 * @param totalMinutes  Approximate total (each play = full track duration, skipped or not).
 * @param weekOverWeekPct  Non-null only when there is enough prior-week data for a meaningful comparison.
 * @param weeklyMinutesByDay  7 entries (Mon..Sun of current week), 0 if no plays that day.
 * @param topArtists  Ranked by approximate listening time.
 * @param topGenres  Ranked by library track count (not listening time).
 * @param nightOwlMinutesByHour  24 values of total minutes per hour-of-day â€” null if < 30 play events.
 */
enum class TimeRange(val title: String) {
    DAILY("Daily"), 
    WEEKLY("Weekly"), 
    MONTHLY("Monthly"), 
    YEARLY("Yearly"), 
    ALL_TIME("All Time")
}

data class ChartDataEntry(
    val label: String,
    val value: Long
)

data class ListeningStatsData(
    val timeRange: TimeRange = TimeRange.WEEKLY,
    val totalMinutes: Long = 0L,
    val lifetimeTotalMinutes: Long = 0L,
    val totalPlays: Int = 0,
    val weekOverWeekPct: Int? = null,
    val chartData: List<ChartDataEntry> = emptyList(),
    val topArtists: List<ArtistStatEntry> = emptyList(),
    val topGenres: List<GenreStatEntry> = emptyList(),
    val nightOwlMinutesByHour: List<Long> = emptyList()
)

// --- Collection Health data model ---
data class DuplicateGroup(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val artist: String,
    val tracks: List<Track>
)

data class CollectionHealthState(
    val healthScore: Int = 100,
    val missingArtworkCount: Int = 0,
    val missingMetadataCount: Int = 0,
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val corruptedTagsCount: Int = 0,
    val lowQualityCount: Int = 0,
    val missingTracksFromOwnedArtists: Int = 0,
    val missingAlbumsFromOwnedArtists: Int = 0,
    val favoritedArtistsCount: Int = 0,
    val missingArtworkTracks: List<Track> = emptyList()
)

data class MissingContentItem(
    val title: String,
    val artistName: String,
    val isAlbum: Boolean,
    val isSingle: Boolean = false,
    val imageUrl: String? = null,
    val missingCount: Int = 0,
    val missingTrackNames: List<String> = emptyList()
)

sealed class MissingContentUiState {
    object Loading : MissingContentUiState()
    data class Success(
        val missingAlbums: Map<String, List<MissingContentItem>>,
        val missingTracks: Map<String, List<MissingContentItem>>,
        val missingSingles: Map<String, List<MissingContentItem>> = emptyMap()
    ) : MissingContentUiState()
    data class Empty(val message: String = "Nothing missing! Favorite more artists to track gaps.") : MissingContentUiState()
}

// ---------------------------------------------------------------------------
// Collection Growth data models
// ---------------------------------------------------------------------------

sealed class GrowthCard {
    abstract val imageUrl: String?

    data class CompleteCollection(
        val missingAlbumTitle: String,
        val artistName: String,
        val ownedCount: Int,
        val totalCount: Int,
        override val imageUrl: String?
    ) : GrowthCard()

    data class NewRelease(
        val albumTitle: String,
        val artistName: String,
        val releaseType: String,
        val releaseDateStr: String,
        override val imageUrl: String?
    ) : GrowthCard()

    data class Discovery(
        val suggestedArtistName: String,
        val becauseOfArtist: String,
        val sharedGenre: String?,
        override val imageUrl: String?
    ) : GrowthCard()

    data class MissingTracks(
        val albumTitle: String,
        val artistName: String,
        val missingCount: Int,
        val ownedCount: Int,
        val totalCount: Int,
        override val imageUrl: String?
    ) : GrowthCard()

    data class NewSong(
        val trackTitle: String,
        val artistName: String,
        val releaseDateStr: String,
        override val imageUrl: String?
    ) : GrowthCard()

    data class Trending(
        val trackTitle: String,
        val artistName: String,
        val matchedGenre: String?,
        override val imageUrl: String?
    ) : GrowthCard()
}

data class CollectionGrowthData(
    val completeCollectionCards: List<GrowthCard.CompleteCollection>,
    val newReleaseCards: List<GrowthCard.NewRelease>,
    val discoveryCards: List<GrowthCard.Discovery>,
    val missingTracksCards: List<GrowthCard.MissingTracks>,
    val newSongCards: List<GrowthCard.NewSong>,
    val trendingCards: List<GrowthCard.Trending>,
    /** True when at least one artist qualifies â€” either favorited or in the top-listened set. */
    val hasQualifyingArtists: Boolean
)

sealed class CollectionGrowthUiState {
    object Loading : CollectionGrowthUiState()
    data class Success(val cards: List<GrowthCard>) : CollectionGrowthUiState()
    object Empty : CollectionGrowthUiState()
}

enum class ThemeMode { System, Light, Dark }

data class PreviousQueueSummary(
    val currentTrackTitle: String,
    val currentTrackArtist: String,
    val artworkUrl: String?,
    val trackCount: Int,
    val positionMs: Long,
    val durationMs: Long
)

@HiltViewModel
class MusicViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val repository: MusicRepository,
    private val musicPlayerConnection: com.aeswox.arcmusic.playback.MusicPlayerConnection,
    private val queueStore: com.aeswox.arcmusic.playback.PlaybackQueueStore,
    private val lyricsRepository: com.aeswox.arcmusic.data.repository.LyricsRepository,
    private val settingsRepository: com.aeswox.arcmusic.data.SettingsRepository,
    private val artworkRepository: com.aeswox.arcmusic.data.network.ArtworkRepository,
    private val deezerRepository: com.aeswox.arcmusic.data.network.DeezerRepository,
    private val itunesService: com.aeswox.arcmusic.data.network.ItunesService,
    private val odesliService: com.aeswox.arcmusic.data.network.OdesliService,
    private val musicBrainzService: com.aeswox.arcmusic.data.network.MusicBrainzService,
    private val mediaScannerManager: com.aeswox.arcmusic.db.MediaScannerManager,
    private val canvasProvider: com.aeswox.arcmusic.network.AppleMusicCanvasProvider,
    val canvasCacheManager: com.aeswox.arcmusic.network.CanvasCacheManager,
    private val scanLogger: com.aeswox.arcmusic.data.ScanLogger,
    private val usbDacOutputManager: com.aeswox.arcmusic.playback.UsbDacOutputManager,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    val randomPicks: StateFlow<List<Track>>
    val recentlyPlayed: StateFlow<List<Track>>
    val previousQueueSummary: StateFlow<PreviousQueueSummary?>
    val homescreenRecommendations: StateFlow<List<GrowthCard>>

    // ── Autoplay state (class-level so skipToNext() can access resolveAutoplay) ──
    private var isResolvingAutoplay = false
    private val recentAutoplayArtists = mutableListOf<String>()
    private val MAX_AUTOPLAY_QUEUE_SIZE = 40
    
    val heroCardPlayingStateEnabled: StateFlow<Boolean> = settingsRepository.heroCardPlayingStateEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    
    val heroCardIncludeArtistsAndAlbums: StateFlow<Boolean> = settingsRepository.heroCardIncludeArtistsAndAlbums
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val dynamicColorsEnabled: StateFlow<Boolean> = settingsRepository.dynamicColorsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val developerOptionsUnlocked: StateFlow<Boolean> = settingsRepository.developerOptionsUnlocked
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val nfcAlwaysListen: StateFlow<Boolean> = settingsRepository.nfcAlwaysListen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setNfcAlwaysListen(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setNfcAlwaysListen(enabled)
        }
    }

    val autoUpdateEnabled: StateFlow<Boolean> = settingsRepository.autoUpdateEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val libraryAlbums: StateFlow<List<Album>>
    val libraryArtists: StateFlow<List<Artist>>
    val libraryTracks: StateFlow<List<Track>>
    val libraryPlaylists: StateFlow<List<Playlist>>
    val favoriteTracks: StateFlow<List<Track>>
    val favoriteAlbums: StateFlow<List<Album>>
    val favoriteArtists: StateFlow<List<Artist>>
    
    val allGenres: StateFlow<List<String>>
    val recentSearches: StateFlow<List<com.aeswox.arcmusic.db.entities.SearchHistory>>
    
    data class GenreCount(val genre: String, val count: Int)
    val genreCounts: StateFlow<List<GenreCount>>
    
    val genreTopTracks: StateFlow<List<Track>>

    
    val healthState: StateFlow<CollectionHealthState>
    
    private val _showWelcomeOverlay = MutableStateFlow(false)
    val showWelcomeOverlay: StateFlow<Boolean> = _showWelcomeOverlay.asStateFlow()
    
    fun setImmersiveModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setImmersiveModeEnabled(enabled)
        }
    }

    val immersiveModeEnabled: StateFlow<Boolean> = settingsRepository.immersiveModeEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val hapticsEnabled: StateFlow<Boolean> = settingsRepository.hapticsEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHapticsEnabled(enabled)
        }
    }

    val hapticIntensity: StateFlow<com.aeswox.arcmusic.ui.haptics.HapticIntensity> = settingsRepository.hapticIntensity
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.aeswox.arcmusic.ui.haptics.HapticIntensity.MEDIUM)

    fun setHapticIntensity(intensity: com.aeswox.arcmusic.ui.haptics.HapticIntensity) {
        viewModelScope.launch {
            settingsRepository.setHapticIntensity(intensity)
        }
    }

    // Published by immersive detail screens (artist/album/playlist) so the bottom-chrome
    // scrim in MainActivity can tint itself to match the page background. Null when not
    // on an immersive detail page. Gated in MainActivity by route + immersiveModeEnabled.
    private val _immersiveScrimColor = MutableStateFlow<androidx.compose.ui.graphics.Color?>(null)
    val immersiveScrimColor: StateFlow<androidx.compose.ui.graphics.Color?> = _immersiveScrimColor.asStateFlow()
    fun setImmersiveScrimColor(color: androidx.compose.ui.graphics.Color?) {
        _immersiveScrimColor.value = color
    }

    fun setShowWelcomeOverlay(show: Boolean) {
        _showWelcomeOverlay.value = show
    }
    fun setHeroCardPlayingStateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHeroCardPlayingStateEnabled(enabled)
        }
    }

    fun setHeroCardIncludeArtistsAndAlbums(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHeroCardIncludeArtistsAndAlbums(enabled)
        }
    }

    fun setDeveloperOptionsUnlocked(unlocked: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDeveloperOptionsUnlocked(unlocked)
        }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoUpdateEnabled(enabled)
        }
    }

    fun setDynamicColorsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDynamicColorsEnabled(enabled)
        }
    }

    private val _missingContentUiState = MutableStateFlow<MissingContentUiState>(MissingContentUiState.Loading)
    val missingContentUiState: StateFlow<MissingContentUiState> = _missingContentUiState.asStateFlow()

    private val _growthState = MutableStateFlow<CollectionGrowthUiState>(CollectionGrowthUiState.Loading)
    val growthState: StateFlow<CollectionGrowthUiState> = _growthState.asStateFlow()
    
    val missingLyricsTracks: StateFlow<List<Track>> = repository.getTracksMissingLyrics()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        
    val missingMetadataTracks: StateFlow<List<Track>> = repository.getTracksMissingMetadata()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        
    val corruptedTracks: StateFlow<List<Track>> = repository.getCorruptedTracks()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        
    val lowQualityTracks: StateFlow<List<Track>> = repository.getLowQualityTracks()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        
    val recentlySyncedLyrics: StateFlow<List<Track>> = repository.getRecentlySyncedLyrics()

        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        
    private val _isSyncingLyrics = MutableStateFlow(false)
    val isSyncingLyrics: StateFlow<Boolean> = _isSyncingLyrics.asStateFlow()

    private val _isRefreshingLocalLyrics = MutableStateFlow(false)
    val isRefreshingLocalLyrics: StateFlow<Boolean> = _isRefreshingLocalLyrics.asStateFlow()

    private val _isFetchingMetadata = MutableStateFlow(false)
    val isFetchingMetadata: StateFlow<Boolean> = _isFetchingMetadata.asStateFlow()

    val hasCompletedOnboarding: StateFlow<Boolean?> = settingsRepository.hasCompletedOnboarding
        .map { it as Boolean? }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)



    private val _availableAudioFolders = MutableStateFlow<List<String>>(emptyList())
    val availableAudioFolders: StateFlow<List<String>> = _availableAudioFolders.asStateFlow()

    fun loadAvailableAudioFolders() {
        viewModelScope.launch(Dispatchers.IO) {
            _availableAudioFolders.value = repository.getFoldersContainingAudio()
        }
    }

    fun setHasCompletedOnboarding(completed: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHasCompletedOnboarding(completed)
        }
    }

    fun setExcludedFolders(folders: List<String>) {
        viewModelScope.launch {
            settingsRepository.setExcludedFolders(folders)
        }
    }



    
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    fun getTrackById(trackId: String): Flow<Track?> = flow {
        val track = repository.getTracksByAlbum("").first().firstOrNull() // Dummy to satisfy flow, wait, better use trackDao directly. Let's just use libraryTracks
        emit(null) // We will fetch it dynamically from libraryTracks below instead
    }
    
    fun getTrackFromLibrary(trackId: String): Track? {
        return libraryTracks.value.find { it.id == trackId }
    }
    
    fun updateTrackMetadata(trackId: String, title: String?, artist: String?, album: String?, genre: String?, year: Int?, trackNumber: Int?) {
        viewModelScope.launch {
            repository.updateTrackMetadata(trackId, title, artist, album, genre, year, trackNumber)
        }
    }

    fun setLyricsSyncOffset(trackId: String, offsetMs: Int) {
        viewModelScope.launch {
            repository.updateLyricsSyncOffset(trackId, offsetMs)
            // Optionally update the current playing track in memory so it persists across screen re-compositions
            val current = _currentlyPlaying.value
            if (current != null && current.id == trackId) {
                _currentlyPlaying.value = current.copy(lyricsSyncOffsetMs = offsetMs)
            }
        }
    }

    private val _lyricsUiState = MutableStateFlow<com.aeswox.arcmusic.data.model.Lyrics?>(null)
    val lyricsUiState: StateFlow<com.aeswox.arcmusic.data.model.Lyrics?> = _lyricsUiState.asStateFlow()
    val currentPlaybackPosition: StateFlow<Long> = musicPlayerConnection.currentPosition

    private val _currentlyPlaying = MutableStateFlow<Track?>(null)
    val currentlyPlaying: StateFlow<Track?> = _currentlyPlaying.asStateFlow()

    init {
        viewModelScope.launch {
            currentlyPlaying.collectLatest { track ->
                if (track != null) {
                    _lyricsUiState.value = null // Reset while fetching
                    _lyricsUiState.value = lyricsRepository.getLyrics(track)
                } else {
                    _lyricsUiState.value = null
                }
            }
        }
        
        // One-time background backfill for Collection Growth caches
        viewModelScope.launch(Dispatchers.IO) {
            val apiKey = settingsRepository.lastFmApiKey.first()
            val favoritedArtists = repository.getAllArtists().first().filter { it.isFavorite }
            // Extend the backfill to top-listened artists as well so the pipeline covers
            // artists the user listens to a lot, not just those they have explicitly favorited.
            val topListenedArtists = repository.getTopListenedArtists(10)
            val qualifyingArtists = (favoritedArtists + topListenedArtists).distinctBy { it.id }
            android.util.Log.d("MusicViewModel",
                "Growth backfill: ${favoritedArtists.size} favorited, ${topListenedArtists.size} top-listened, " +
                "${qualifyingArtists.size} qualifying")
            for (artist in qualifyingArtists) {
                // refreshArtistGrowthData handles staleness checks internally, so we don't forceRefresh here
                repository.refreshArtistGrowthData(artist, apiKey, forceRefresh = false)
            }
            // Trending: genre-biased chart tracks â€” gated on Last.fm key, same staleness policy
            if (!apiKey.isNullOrBlank()) {
                // Derive user top genres from the track library directly â€” listeningStats is
                // not yet initialized at this point in the first init block.
                val userGenres = repository.getTopGenresFromLibrary(limit = 5)
                repository.refreshTrendingData(apiKey, userGenres)
            }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val searchResults: StateFlow<SearchResultsUiState> = _searchQuery
        .debounce(300L)
        .flatMapLatest { query ->
            if (query.isBlank()) {
                kotlinx.coroutines.flow.flowOf(SearchResultsUiState.Empty)
            } else {
                kotlinx.coroutines.flow.combine(
                    repository.searchTracks(query),
                    repository.searchAlbums(query),
                    repository.searchArtists(query),
                    repository.searchPlaylists(query)
                ) { tracks, albums, artists, playlists ->
                    SearchResultsUiState.Success(tracks, albums, artists, playlists)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResultsUiState.Empty)

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun saveRecentSearch(query: String) {
        if (query.isNotBlank()) {
            viewModelScope.launch {
                repository.addRecentSearch(query.trim())
            }
        }
    }

    fun deleteRecentSearch(query: String) {
        viewModelScope.launch {
            repository.deleteRecentSearch(query)
        }
    }

    fun clearAllRecentSearches() {
        viewModelScope.launch {
            repository.clearRecentSearches()
        }
    }
    
    val isPlaying: StateFlow<Boolean> = musicPlayerConnection.isPlaying
    
    val shuffleModeEnabled: StateFlow<Boolean> = musicPlayerConnection.shuffleModeEnabled
    val repeatMode: StateFlow<Int> = musicPlayerConnection.repeatMode

    fun toggleShuffleMode() = musicPlayerConnection.toggleShuffleMode()
    fun toggleRepeatMode() = musicPlayerConnection.toggleRepeatMode()

    val deviceVolume = musicPlayerConnection.deviceVolume
    val deviceMaxVolume = musicPlayerConnection.deviceMaxVolume

    val sleepTimerTriggerTime: StateFlow<Long> = musicPlayerConnection.sleepTimerTriggerTime
    val sleepTimerPauseWhenSongEnd: StateFlow<Boolean> = musicPlayerConnection.sleepTimerPauseWhenSongEnd

    val currentQueueIndex: StateFlow<Int> = musicPlayerConnection.currentMediaItemIndex

    val currentQueue: StateFlow<List<Track>> = musicPlayerConnection.currentQueue.map { mediaItems ->
        mediaItems.mapNotNull { mediaItem ->
            val artworkUriStr = mediaItem.mediaMetadata.artworkUri?.toString()
            val extras = mediaItem.mediaMetadata.extras
            Track(
                id = mediaItem.mediaId,
                title = mediaItem.mediaMetadata.title?.toString() ?: "Unknown",
                artist = mediaItem.mediaMetadata.artist?.toString() ?: "Unknown",
                albumArtist = null,
                albumId = null,
                album = "",
                genre = null,
                composer = null,
                year = null,
                trackNumber = null,
                discNumber = null,
                durationMs = extras?.getLong("durationMs") ?: 0L,
                filePath = "",
                fileSizeBytes = 0L,
                bitrate = null,
                codec = null,
                artworkUri = artworkUriStr,
                sampleRate = null,
                bitDepth = null,
                dateAdded = 0L,
                dateModified = 0L,
                source = com.aeswox.arcmusic.db.entities.TrackSource.LOCAL,
                isFavorite = false,
                playCount = 0,
                lastPlayedAt = null,
                remoteId = null
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    
    val scanResult: StateFlow<com.aeswox.arcmusic.db.ScanResult?> = mediaScannerManager.scanResult

    val scanProgress: StateFlow<com.aeswox.arcmusic.db.ScanProgress> = mediaScannerManager.scanProgress

    private val _isLibraryLoaded = MutableStateFlow(false)
    val isLibraryLoaded: StateFlow<Boolean> = _isLibraryLoaded.asStateFlow()

    private val _isMiniPlayerVisible = MutableStateFlow(true)
    val isMiniPlayerVisible: StateFlow<Boolean> = _isMiniPlayerVisible.asStateFlow()
    
    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _isNavBarVisible = MutableStateFlow(true)
    val isNavBarVisible: StateFlow<Boolean> = _isNavBarVisible.asStateFlow()

    private val _navBarHeight = MutableStateFlow(androidx.compose.ui.unit.Dp(0f))
    val navBarHeight: StateFlow<androidx.compose.ui.unit.Dp> = _navBarHeight.asStateFlow()

    fun setMiniPlayerVisible(visible: Boolean) {
        _isMiniPlayerVisible.value = visible
    }
    
    fun setPlayerExpanded(expanded: Boolean) {
        _isPlayerExpanded.value = expanded
    }

    fun setNavBarVisible(visible: Boolean) {
        _isNavBarVisible.value = visible
    }

    fun setNavBarHeight(height: androidx.compose.ui.unit.Dp) {
        _navBarHeight.value = height
    }

    // Keep backwards-compat property
    val isScanning: StateFlow<Boolean> = mediaScannerManager.scanProgress
        .map { it.isRunning }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun scanMediaStore() {
        if (mediaScannerManager.scanProgress.value.isRunning) return
        val intent = android.content.Intent(context, com.aeswox.arcmusic.playback.MediaScannerService::class.java).apply {
            action = com.aeswox.arcmusic.playback.MediaScannerService.ACTION_SCAN
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun rebuildDatabase() {
        if (mediaScannerManager.scanProgress.value.isRunning) return
        val intent = android.content.Intent(context, com.aeswox.arcmusic.playback.MediaScannerService::class.java).apply {
            action = com.aeswox.arcmusic.playback.MediaScannerService.ACTION_REBUILD
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    /** Clears the in-app ARC_SCAN_DIAG log file. */
    fun clearScanLog() {
        viewModelScope.launch(Dispatchers.IO) {
            scanLogger.clear()
        }
    }

    /**
     * Shares the ARC_SCAN_DIAG log file via the system share sheet.
     * Uses FileProvider so no extra permissions are needed.
     */
    fun exportScanLog(ctx: android.content.Context) {
        val file = scanLogger.getLogFile()
        if (file == null) {
            android.widget.Toast.makeText(ctx, "No scan log found. Run a scan first.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            ctx,
            "${ctx.packageName}.fileprovider",
            file
        )
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Arc Music Scan Diagnostics Log")
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(android.content.Intent.createChooser(intent, "Share scan log via"))
    }

    fun getAlbumById(id: String): Flow<Album?> = repository.getAlbumById(id)
    fun getTracksByAlbum(albumTitle: String): Flow<List<Track>> = repository.getTracksByAlbum(albumTitle)
    fun getAlbumsByArtist(artistName: String): Flow<List<Album>> = repository.getAlbumsByArtist(artistName)
    
    fun getPlaylist(playlistName: String): Flow<Playlist?> {
        return repository.getPlaylist(playlistName)
    }

    fun getTracksForPlaylist(playlistName: String): Flow<List<Track>> {
        return repository.getTracksForPlaylist(playlistName)
    }

    fun getPlaylistsContainingTracks(trackIds: List<String>): Flow<List<String>> {
        return repository.getPlaylistsContainingTracks(trackIds)
    }

    fun getArtistById(id: String): Flow<Artist?> = repository.getArtistById(id)
    fun getTracksByArtist(artistName: String): Flow<List<Track>> = repository.getTracksByArtist(artistName)

    fun searchArtistImagesOnInternet(artistName: String): Flow<List<String>> = flow {
        emit(repository.searchArtistImages(artistName))
    }

    fun updateArtistImage(artistId: String, newUri: String) {
        viewModelScope.launch {
            repository.updateArtistPhoto(artistId, newUri)
        }
    }

    fun refetchArtistDetails(artistId: String, artistName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            // Instantly clear the image and show loading state
            repository.updateArtistPhoto(artistId, "")
            repository.updateArtistBio(artistId, "Loading...")
            
            // Get any track by this artist to help with disambiguation
            val track = repository.getTracksByArtist(artistName).first().firstOrNull()
            
            // Re-fetch image using the updated Deezer-first logic
            val photoUrl = artworkRepository.fetchBestArtistImage(artistName, track?.title)
            if (photoUrl != null) {
                repository.updateArtistPhoto(artistId, photoUrl)
            } else {
                repository.updateArtistPhoto(artistId, "")
            }
            
            // Re-fetch bio using the updated Last.fm prioritized logic
            val bio = artworkRepository.fetchArtistBio(artistName)
            if (bio != null) {
                repository.updateArtistBio(artistId, bio)
            } else {
                repository.updateArtistBio(artistId, "No artist info available yet.")
            }
        }
    }

    fun refetchAllArtistsDetails() {
        viewModelScope.launch(Dispatchers.IO) {
            val artists = libraryArtists.value
            for (artist in artists) {
                // Instantly clear the image and show loading state
                repository.updateArtistPhoto(artist.id, "")
                repository.updateArtistBio(artist.id, "Loading...")
                
                // Get any track by this artist to help with disambiguation
                val track = repository.getTracksByArtist(artist.name).first().firstOrNull()
                
                // Re-fetch image using the updated Deezer-first logic
                val photoUrl = artworkRepository.fetchBestArtistImage(artist.name, track?.title)
                if (photoUrl != null) {
                    repository.updateArtistPhoto(artist.id, photoUrl)
                } else {
                    repository.updateArtistPhoto(artist.id, "")
                }
                
                // Re-fetch bio using the updated Last.fm prioritized logic
                val bio = artworkRepository.fetchArtistBio(artist.name)
                if (bio != null) {
                    repository.updateArtistBio(artist.id, bio)
                } else {
                    repository.updateArtistBio(artist.id, "No artist info available yet.")
                }
            }
        }
    }
    
    // Temporary EAC3 test
    private var testPlayer: androidx.media3.exoplayer.ExoPlayer? = null
    fun testEac3Playback(@Suppress("UNUSED_PARAMETER") callerContext: android.content.Context) {
        viewModelScope.launch {
            try {
                // Find an EAC3 file in the database
                val eac3Track = repository.getEac3Track()
                val testFilePath = eac3Track?.filePath ?: "/sdcard/Android/data/com.aeswox.arcmusic/files/sample.eac3"
                android.util.Log.d("EAC3_TEST", "Attempting playback on: $testFilePath")
                testPlayer?.release()
                testPlayer = androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
                    setMediaItem(androidx.media3.common.MediaItem.fromUri(testFilePath))
                    prepare()
                    play()
                    addListener(object : androidx.media3.common.Player.Listener {
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            android.util.Log.e("EAC3_TEST", "Player Error: ${error.message}", error)
                        }
                    })
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onCleared() {
        testPlayer?.release()
        testPlayer = null
        super.onCleared()
    }
    
    fun playAlbum(albumTitle: String) {
        viewModelScope.launch {
            val tracks = repository.getTracksByAlbum(albumTitle).first()
            if (tracks.isNotEmpty()) {
                setCurrentlyPlaying(tracks.first(), tracks)
            }
        }
    }
    
    fun playArtist(artistName: String) {
        viewModelScope.launch {
            val tracks = repository.getTracksByArtist(artistName).first()
            if (tracks.isNotEmpty()) {
                setCurrentlyPlaying(tracks.first(), tracks)
            }
        }
    }

    fun addSelectedItemsToQueue(selectedItems: List<String>, playNext: Boolean) {
        viewModelScope.launch {
            val tracksToAdd = mutableListOf<Track>()
            
            // Handle Tracks
            val trackIds = selectedItems.mapNotNull { if (it.startsWith("track_")) it.removePrefix("track_") else null }
            if (trackIds.isNotEmpty()) {
                val tracks = libraryTracks.value.filter { trackIds.contains(it.id) }
                tracksToAdd.addAll(tracks)
            }
            
            // Handle Albums
            val albumIds = selectedItems.mapNotNull { if (it.startsWith("album_")) it.removePrefix("album_") else null }
            if (albumIds.isNotEmpty()) {
                val albums = libraryAlbums.value.filter { albumIds.contains(it.id) }
                for (album in albums) {
                    val albumTracks = repository.getTracksByAlbum(album.title).first()
                    tracksToAdd.addAll(albumTracks)
                }
            }
            
            // Handle Artists
            val artistIds = selectedItems.mapNotNull { if (it.startsWith("artist_")) it.removePrefix("artist_") else null }
            if (artistIds.isNotEmpty()) {
                val artists = libraryArtists.value.filter { artistIds.contains(it.id) }
                for (artist in artists) {
                    val artistTracks = repository.getTracksByArtist(artist.name).first()
                    tracksToAdd.addAll(artistTracks)
                }
            }
            
            // Handle Playlists
            val playlistIds = selectedItems.mapNotNull { if (it.startsWith("playlist_")) it.removePrefix("playlist_") else null }
            if (playlistIds.isNotEmpty()) {
                for (playlistId in playlistIds) {
                    val playlistTracks = repository.getTracksForPlaylistById(playlistId).first()
                    tracksToAdd.addAll(playlistTracks)
                }
            }
            
            if (tracksToAdd.isNotEmpty()) {
                val queue = tracksToAdd.mapNotNull { track ->
                    androidx.media3.common.MediaItem.Builder()
                        .setUri(android.net.Uri.fromFile(java.io.File(track.filePath)))
                        .setMediaId(track.id)
                        .setMediaMetadata(
                            androidx.media3.common.MediaMetadata.Builder()
                                .setTitle(track.title)
                                .setArtist(track.artist)
                                .setAlbumTitle(track.album)
                                .apply {
                                    if ((track.trackNumber ?: 0) > 0) setTrackNumber(track.trackNumber)
                                    if ((track.year ?: 0) > 0) setReleaseYear(track.year)
                                }
                                .setArtworkUri(track.artworkUri?.let { android.net.Uri.parse(it) })
                                .setIsBrowsable(false)
                                .setIsPlayable(true)
                                .setExtras(android.os.Bundle().apply {
                                    putLong("durationMs", track.durationMs)
                                    if (track.isExplicit == true) {
                                        putLong(
                                            com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_KEY_IS_EXPLICIT,
                                            com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_VALUE_ATTRIBUTE_PRESENT
                                        )
                                    }
                                })
                                .build()
                        )
                        .build()
                }
                
                withContext(Dispatchers.Main) {
                    val message = if (playNext) "Playing next" else "Added to queue"
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                }

                if (playNext) {
                    musicPlayerConnection.addNext(queue)
                } else {
                    musicPlayerConnection.addLater(queue)
                }
            }
        }
    }

    fun setCurrentlyPlaying(song: Track?, contextQueue: List<Track>? = null) {
        _currentlyPlaying.value = song
        setMiniPlayerVisible(true)
        song?.filePath?.let { path ->
            val sourceList = if (!contextQueue.isNullOrEmpty()) contextQueue else listOf(song)
            
            // Limit to 300 tracks: keep up to 50 previous tracks, and the rest upcoming
            val originalIndex = sourceList.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
            val startWindow = maxOf(0, originalIndex - 50)
            val endWindow = minOf(sourceList.size, startWindow + 300)
            val limitedSourceList = sourceList.subList(startWindow, endWindow)

            val queue = limitedSourceList.mapNotNull { track ->
                androidx.media3.common.MediaItem.Builder()
                    .setUri(android.net.Uri.fromFile(java.io.File(track.filePath)))
                    .setMediaId(track.id)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setAlbumTitle(track.album)
                            .apply {
                                if ((track.trackNumber ?: 0) > 0) setTrackNumber(track.trackNumber)
                                if ((track.year ?: 0) > 0) setReleaseYear(track.year)
                            }
                            .setArtworkUri(track.artworkUri?.let { android.net.Uri.parse(it) })
                            .setIsBrowsable(false)
                            .setIsPlayable(true)
                            .setExtras(android.os.Bundle().apply {
                                putLong("durationMs", track.durationMs)
                                if (track.isExplicit == true) {
                                    putLong(
                                        com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_KEY_IS_EXPLICIT,
                                        com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_VALUE_ATTRIBUTE_PRESENT
                                    )
                                }
                            })
                            .build()
                    )
                    .build()
            }
            if (queue.isNotEmpty() && queue.any { it.mediaId == song.id }) {
                val startIndex = queue.indexOfFirst { it.mediaId == song.id }.coerceAtLeast(0)
                musicPlayerConnection.playQueue(queue, startIndex)
            } else {
                musicPlayerConnection.playQueue(queue, 0)
            }
        }
    }

    fun playShuffled(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        musicPlayerConnection.setShuffleModeEnabled(false)
        setCurrentlyPlaying(shuffled.first(), shuffled)
    }
    
    fun togglePlayPause() {
        if (musicPlayerConnection.isPlaying.value) {
            musicPlayerConnection.pause()
        } else {
            musicPlayerConnection.play()
        }
    }

    fun pause() {
        musicPlayerConnection.pause()
    }

    fun stop() {
        musicPlayerConnection.pause()
    }
    
    fun setDeviceVolume(volume: Int) {
        musicPlayerConnection.setDeviceVolume(volume)
    }
    
    fun startSleepTimer(minute: Int, finishCurrentSong: Boolean = false) {
        musicPlayerConnection.sleepTimerManager?.start(minute, finishCurrentSong)
    }

    fun fetchLyricsForTrack(context: android.content.Context, track: Track) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val success = lyricsRepository.downloadAndSaveLyrics(track)
                if (success) {
                    repository.updateLyricsStatus(track.id, true, System.currentTimeMillis())
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Successfully fetched lyrics for ${track.title}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                } else {
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Failed to find lyrics for ${track.title}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error fetching lyrics: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun attachLrcFileToTrack(context: android.content.Context, track: Track, uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val lyricsText = inputStream.bufferedReader().use { it.readText() }
                    lyricsRepository.saveLyricsLocally(track, lyricsText)
                    repository.updateLyricsStatus(track.id, true, System.currentTimeMillis())
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Successfully attached LRC file to ${track.title}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error attaching LRC file: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun clearSleepTimer() {
        musicPlayerConnection.sleepTimerManager?.clear()
    }

    fun skipToNext() {
        val currentIndex = musicPlayerConnection.currentMediaItemIndex.value
        val queueSize = musicPlayerConnection.getMediaItemCount()
        // If we're at the end of the queue and autoplay is on, pick a track first then advance
        if (currentIndex >= 0 && currentIndex == queueSize - 1 &&
            autoplayEnabled.value &&
            musicPlayerConnection.repeatMode.value != androidx.media3.common.Player.REPEAT_MODE_ALL
        ) {
            viewModelScope.launch {
                resolveAutoplay(skipAfterAppend = true)
            }
        } else {
            musicPlayerConnection.skipToNext()
        }
    }

    /**
     * Picks the next autoplay candidate, appends it to the queue, and (when
     * [skipAfterAppend] is true) explicitly seeks to it and resumes playback.
     *
     * [skipAfterAppend] must be true whenever ExoPlayer is already in STATE_ENDED
     * or the user pressed Next at the very end of the queue, because ExoPlayer will
     * NOT auto-advance to a newly-appended item in those states.
     */
    private suspend fun resolveAutoplay(skipAfterAppend: Boolean = false) {
        if (isResolvingAutoplay) return
        isResolvingAutoplay = true
        try {
            val currentQueueSize = musicPlayerConnection.getMediaItemCount()

            // Maintain max queue size (Sliding Window)
            if (currentQueueSize >= MAX_AUTOPLAY_QUEUE_SIZE) {
                musicPlayerConnection.removeQueueItem(0)
            }

            val alreadyInQueue = musicPlayerConnection.currentQueue.value
                .map { it.mediaId }
                .toSet()

            val currentTrack = _currentlyPlaying.value
            val currentGenre = currentTrack?.genre?.takeIf { it.isNotBlank() && it != "Unknown" }
            val currentArtist = currentTrack?.artist?.takeIf { it.isNotBlank() && it != "Unknown" }

            val tracks = runCatching { repository.getAllTracks().first() }.getOrNull() ?: emptyList()
            val validTracks = tracks.filter { it.id !in alreadyInQueue && it.filePath.isNotEmpty() }

            var candidate: Track? = null

            // Tier 1: Same Genre, Different Artist (not recently played)
            if (currentGenre != null) {
                val tier1 = validTracks.filter {
                    it.genre == currentGenre &&
                    it.artist != currentArtist &&
                    !recentAutoplayArtists.contains(it.artist)
                }
                candidate = tier1.randomOrNull()
            }

            // Tier 2: Different Artist (not recently played)
            if (candidate == null) {
                val tier2 = validTracks.filter {
                    it.artist != currentArtist &&
                    !recentAutoplayArtists.contains(it.artist)
                }
                candidate = tier2.randomOrNull()
            }

            // Tier 3: Random Track
            if (candidate == null) {
                candidate = validTracks.randomOrNull()
            }

            if (candidate != null) {
                val candidateArtist = candidate.artist ?: "Unknown"
                recentAutoplayArtists.add(candidateArtist)
                if (recentAutoplayArtists.size > 5) {
                    recentAutoplayArtists.removeAt(0)
                }

                val mediaItem = androidx.media3.common.MediaItem.Builder()
                    .setUri(android.net.Uri.fromFile(java.io.File(candidate.filePath)))
                    .setMediaId(candidate.id)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(candidate.title)
                            .setArtist(candidate.artist)
                            .setAlbumTitle(candidate.album)
                            .apply {
                                if ((candidate.trackNumber ?: 0) > 0) setTrackNumber(candidate.trackNumber)
                                if ((candidate.year ?: 0) > 0) setReleaseYear(candidate.year)
                            }
                            .setArtworkUri(candidate.artworkUri?.let { android.net.Uri.parse(it) })
                            .setIsBrowsable(false)
                            .setIsPlayable(true)
                            .setExtras(android.os.Bundle().apply {
                                putLong("durationMs", candidate.durationMs)
                                if (candidate.isExplicit == true) {
                                    putLong(
                                        com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_KEY_IS_EXPLICIT,
                                        com.aeswox.arcmusic.playback.AutoMediaCatalog.EXTRAS_VALUE_ATTRIBUTE_PRESENT
                                    )
                                }
                            })
                            .build()
                    )
                    .build()
                musicPlayerConnection.appendToQueue(mediaItem)

                if (skipAfterAppend) {
                    // Give ExoPlayer a moment to register the new item before seeking
                    kotlinx.coroutines.delay(200)
                    musicPlayerConnection.skipToNext()
                    musicPlayerConnection.play()
                }
            }

            kotlinx.coroutines.delay(500)
        } finally {
            isResolvingAutoplay = false
        }
    }

    fun skipToPrevious() {
        musicPlayerConnection.skipToPrevious()
    }

    fun skipToQueueItem(index: Int) {
        musicPlayerConnection.skipToQueueItem(index)
    }
    
    fun clearQueue() {
        musicPlayerConnection.clearQueue()
    }

    fun dismissMiniPlayer() {
        setMiniPlayerVisible(false)
        setPlayerExpanded(false)
        musicPlayerConnection.dismissMiniPlayerToPreviousQueue()
    }

    fun resumePreviousQueue() {
        setMiniPlayerVisible(true)
        musicPlayerConnection.resumePreviousQueue()
    }
    
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        musicPlayerConnection.moveQueueItem(fromIndex, toIndex)
    }

    val currentPosition: StateFlow<Long> = musicPlayerConnection.currentPosition
    val duration: StateFlow<Long> = musicPlayerConnection.duration

    fun deleteTracks(trackIds: List<String>) {
        viewModelScope.launch {
            repository.deleteTracks(trackIds)
            // No need to manually refresh libraryTracks, Room Flow will emit new list
        }
    }
    
    fun toggleFavorite(trackIds: List<String>, isFavorite: Boolean) {
        viewModelScope.launch {
            trackIds.forEach { id ->
                repository.toggleFavorite(id, isFavorite)
            }
        }
    }

    fun toggleAlbumFavorite(albumIds: List<String>, isFavorite: Boolean) {
        viewModelScope.launch {
            albumIds.forEach { id ->
                repository.toggleAlbumFavorite(id, isFavorite)
            }
        }
    }

    fun toggleArtistFavorite(artistIds: List<String>, isFavorite: Boolean) {
        viewModelScope.launch {
            val apiKey = settingsRepository.lastFmApiKey.first()
            artistIds.forEach { id ->
                repository.toggleArtistFavorite(id, isFavorite, apiKey)
            }
        }
    }

    fun deleteAlbums(albumTitles: List<String>) {
        viewModelScope.launch {
            repository.deleteAlbums(albumTitles)
        }
    }

    fun deleteArtists(artistNames: List<String>) {
        viewModelScope.launch {
            repository.deleteArtists(artistNames)
        }
    }
    fun deletePlaylists(playlistTitles: List<String>) {
        viewModelScope.launch {
            repository.deletePlaylists(playlistTitles)
        }
    }

    suspend fun getTrackDownloadUrl(query: String): String? = withContext(Dispatchers.IO) {
        try {
            val itunesResponse = itunesService.searchTrack(term = query, limit = 1)
            val itunesUrl = itunesResponse.results?.firstOrNull()?.trackViewUrl
            if (itunesUrl.isNullOrBlank()) {
                // Fallback to raw text search if iTunes has no results
                return@withContext query
            }

            // Convert iTunes URL to Tidal/Spotify URL using Odesli
            val odesliResponse = odesliService.getLinks(url = itunesUrl)
            val tidalUrl = odesliResponse.linksByPlatform?.get("tidal")?.url
            val spotifyUrl = odesliResponse.linksByPlatform?.get("spotify")?.url
            
            if (tidalUrl != null) return@withContext tidalUrl
            if (spotifyUrl != null) return@withContext spotifyUrl
            
            // Fallback to raw text search if Odesli has no links
            return@withContext query
        } catch (e: Exception) {
            // Fallback to raw text search on error
            return@withContext query
        }
    }

    suspend fun getAlbumDownloadUrl(query: String): String? = withContext(Dispatchers.IO) {
        try {
            val itunesResponse = itunesService.searchAlbum(term = query, limit = 1)
            val itunesUrl = itunesResponse.results?.firstOrNull()?.collectionViewUrl
            if (itunesUrl.isNullOrBlank()) {
                // Fallback to raw text search if iTunes has no results
                return@withContext query
            }

            val odesliResponse = odesliService.getLinks(url = itunesUrl)
            val tidalUrl = odesliResponse.linksByPlatform?.get("tidal")?.url
            val spotifyUrl = odesliResponse.linksByPlatform?.get("spotify")?.url
            
            if (tidalUrl != null) return@withContext tidalUrl
            if (spotifyUrl != null) return@withContext spotifyUrl
            
            // Fallback to raw text search if Odesli has no links
            return@withContext query
        } catch (e: Exception) {
            // Fallback to raw text search on error
            return@withContext query
        }
    }

    suspend fun getArtistDownloadUrl(query: String): String? = withContext(Dispatchers.IO) {
        try {
            // First search MusicBrainz for the artist
            val searchResponse = musicBrainzService.searchArtist(query)
            val artistMbid = searchResponse.artists?.firstOrNull()?.id
            
            if (!artistMbid.isNullOrBlank()) {
                // Fetch artist relations to get Tidal or Spotify URL
                val artistDetails = musicBrainzService.getArtistById(artistMbid, include = "url-rels")
                
                // Try to find a Tidal URL first (since user prefers it)
                var tidalUrl: String? = null
                var spotifyUrl: String? = null
                
                artistDetails.relations?.forEach { relation ->
                    val url = relation.url?.resource
                    if (url != null) {
                        if (url.contains("tidal.com/artist/")) {
                            tidalUrl = url
                        } else if (url.contains("open.spotify.com/artist/")) {
                            spotifyUrl = url
                        }
                    }
                }
                
                // Return Tidal if available, otherwise Spotify, otherwise fallback to query
                if (tidalUrl != null) return@withContext tidalUrl
                if (spotifyUrl != null) return@withContext spotifyUrl
            }
            
            // Fallback: Send the plain text query for artists so SpotiFLAC can perform a global search using its default provider.
            return@withContext query
        } catch (e: Exception) {
            android.util.Log.e("MusicViewModel", "Failed to fetch artist URL", e)
            return@withContext query
        }
    }

    fun sharePlaylist(context: android.content.Context, playlistName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tracks = repository.getTracksForPlaylist(playlistName).first()
                if (tracks.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Playlist is empty", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                val cacheDir = java.io.File(this@MusicViewModel.context.cacheDir, "shared_m3u")
                cacheDir.mkdirs()
                val safeFileName = playlistName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "playlist" }
                val m3uFile = java.io.File(cacheDir, "${safeFileName}.m3u")
                require(m3uFile.canonicalPath.startsWith(cacheDir.canonicalPath + java.io.File.separator))
                java.io.FileOutputStream(m3uFile).use { fos ->
                    val writer = java.io.OutputStreamWriter(fos)
                    writer.write("#EXTM3U\n")
                    tracks.forEach { track ->
                        val durationSeconds = track.durationMs / 1000
                        writer.write("#EXTINF:$durationSeconds,${track.artist} - ${track.title}\n")
                        writer.write("${track.filePath}\n")
                    }
                    writer.flush()
                }

                val uri = androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    m3uFile
                )

                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "audio/mpegurl"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                withContext(Dispatchers.Main) {
                    val chooser = android.content.Intent.createChooser(shareIntent, "Share Playlist")
                    chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Failed to share playlist: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun decodeAndResizeBitmap(uri: android.net.Uri, maxDimension: Int = 1000): android.graphics.Bitmap? {
        val boundsOpts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDimension * 2 || boundsOpts.outHeight / sampleSize > maxDimension * 2) {
            sampleSize *= 2
        }
        val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null
        if (bitmap.width <= maxDimension && bitmap.height <= maxDimension) return bitmap
        val scale = minOf(maxDimension.toFloat() / bitmap.width, maxDimension.toFloat() / bitmap.height)
        val scaled = android.graphics.Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    fun updatePlaylist(playlistName: String, newName: String, newDescription: String?, newCoverArtUri: String?, onComplete: () -> Unit) {
        viewModelScope.launch {
            val playlist = repository.getRawPlaylistByName(playlistName) ?: return@launch
            var finalCoverArtUri = playlist.coverArtUri

            if (newCoverArtUri != null && newCoverArtUri.startsWith("content://")) {
                withContext(Dispatchers.IO) {
                    try {
                        val destinationFile = java.io.File(context.filesDir, "playlist_covers/${playlist.id}.jpg")
                        destinationFile.parentFile?.mkdirs()
                        val scaledBitmap = decodeAndResizeBitmap(android.net.Uri.parse(newCoverArtUri), 1000)
                        if (scaledBitmap != null) {
                            try {
                                java.io.FileOutputStream(destinationFile).use { output ->
                                    scaledBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, output)
                                }
                            } finally {
                                scaledBitmap.recycle()
                            }
                            finalCoverArtUri = "file://${destinationFile.absolutePath}"
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            } else if (newCoverArtUri == null && playlist.coverArtUri != null) {
                // Delete old custom cover file only if inside playlist_covers/
                withContext(Dispatchers.IO) {
                    try {
                        val uriStr = playlist.coverArtUri
                        val coversDirCanonical = java.io.File(context.filesDir, "playlist_covers").canonicalPath + java.io.File.separator
                        if (uriStr != null && uriStr.startsWith("file://")) {
                            val uri = java.net.URI(uriStr)
                            val file = java.io.File(uri)
                            if (file.canonicalPath.startsWith(coversDirCanonical) && file.exists()) {
                                file.delete()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                finalCoverArtUri = null
            }

            val updatedPlaylist = playlist.copy(
                name = newName,
                description = newDescription,
                coverArtUri = finalCoverArtUri
            )
            repository.updatePlaylist(updatedPlaylist)
            
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }

    fun savePrismPlaylist(
        report: com.aeswox.arcmusic.prism.ArcPrismReport,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val trackIds = (report.topTracks + report.unskippableTracks)
            .map { it.track.id }
            .distinct()
            .take(25)
        if (trackIds.isEmpty()) {
            onComplete(false)
            return
        }
        val playlistName = "Arc Prism ${report.year}"
        val coverArtUri = report.topTracks.firstOrNull { it.track.artworkUri != null }?.track?.artworkUri
            ?: report.topAlbums.firstOrNull { it.artworkUri != null }?.artworkUri
            ?: report.topArtists.firstOrNull { it.photoUri != null }?.photoUri
        val description = "Your top songs & never-skipped favorites from ${report.year}"
        viewModelScope.launch {
            val saved = try {
                val existing = repository.getPlaylistByName(playlistName)
                if (existing != null) {
                    repository.replacePlaylistTracks(existing.id, trackIds)
                } else {
                    repository.createPlaylist(
                        name = playlistName,
                        description = description,
                        coverArtUri = coverArtUri,
                        trackIds = trackIds
                    )
                }
                true
            } catch (e: Exception) {
                android.util.Log.e("ArcPrism", "Failed saving Arc Prism playlist", e)
                false
            }
            withContext(Dispatchers.Main) {
                onComplete(saved)
            }
        }
    }

    fun saveUnskippablesPlaylist(
        report: com.aeswox.arcmusic.prism.ArcPrismReport,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val trackIds = report.unskippableTracks.map { it.track.id }.distinct()
        if (trackIds.isEmpty()) {
            onComplete(false)
            return
        }
        val playlistName = "Never Skipped ${report.year}"
        val coverArtUri = report.unskippableTracks.firstOrNull { it.track.artworkUri != null }?.track?.artworkUri
        val description = "Songs you never skipped in ${report.year}"
        viewModelScope.launch {
            val saved = try {
                val existing = repository.getPlaylistByName(playlistName)
                if (existing != null) {
                    repository.replacePlaylistTracks(existing.id, trackIds)
                } else {
                    repository.createPlaylist(
                        name = playlistName,
                        description = description,
                        coverArtUri = coverArtUri,
                        trackIds = trackIds
                    )
                }
                true
            } catch (e: Exception) {
                android.util.Log.e("ArcPrism", "Failed saving Never Skipped playlist", e)
                false
            }
            withContext(Dispatchers.Main) {
                onComplete(saved)
            }
        }
    }

    fun renamePlaylist(currentName: String, newName: String, onComplete: () -> Unit = {}) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val playlist = repository.getRawPlaylistByName(currentName) ?: return@launch
            if (playlist.name != trimmed) {
                repository.updatePlaylist(playlist.copy(name = trimmed))
            }
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }

    fun createPlaylist(name: String, description: String?, coverArtUri: String?, trackIds: List<String>) {
        viewModelScope.launch {
            val playlistId = java.util.UUID.randomUUID().toString()
            var finalCoverArtUri = coverArtUri
            if (coverArtUri != null && coverArtUri.startsWith("content://")) {
                withContext(Dispatchers.IO) {
                    try {
                        val destinationFile = java.io.File(context.filesDir, "playlist_covers/${playlistId}.jpg")
                        destinationFile.parentFile?.mkdirs()
                        val scaledBitmap = decodeAndResizeBitmap(android.net.Uri.parse(coverArtUri), 1000)
                        if (scaledBitmap != null) {
                            try {
                                java.io.FileOutputStream(destinationFile).use { output ->
                                    scaledBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, output)
                                }
                            } finally {
                                scaledBitmap.recycle()
                            }
                        } else {
                            context.contentResolver.openInputStream(android.net.Uri.parse(coverArtUri))?.use { fallbackInput ->
                                java.io.FileOutputStream(destinationFile).use { output ->
                                    fallbackInput.copyTo(output)
                                }
                            }
                        }
                        finalCoverArtUri = destinationFile.toURI().toString()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
            repository.createPlaylist(name, description, finalCoverArtUri, trackIds, idOverride = playlistId)
        }
    }


    fun refreshLocalLyrics() {
        if (_isRefreshingLocalLyrics.value) return
        
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _isRefreshingLocalLyrics.value = true
            try {
                repository.syncLocalLyricsStatus()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Local lyrics scan complete", android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Failed to scan local lyrics: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            } finally {
                _isRefreshingLocalLyrics.value = false
            }
        }
    }

    fun syncMissingLyrics() {
        if (_isSyncingLyrics.value) return
        
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _isSyncingLyrics.value = true
            var successCount = 0
            var failCount = 0
            
            try {
                val missingTracks = repository.getTracksMissingLyrics().first()
                val total = missingTracks.size
                
                for (track in missingTracks) {
                    val success = lyricsRepository.downloadAndSaveLyrics(track)
                    if (success) {
                        repository.updateLyricsStatus(track.id, true, System.currentTimeMillis())
                        successCount++
                    } else {
                        failCount++
                    }
                }
                
                withContext(Dispatchers.Main) {
                    val message = if (total == 0) {
                        "No tracks missing lyrics"
                    } else if (failCount == 0) {
                        "Successfully fetched lyrics for all $successCount tracks!"
                    } else if (successCount == 0) {
                        "Failed to fetch lyrics for any of the $total tracks."
                    } else {
                        "Fetched $successCount lyrics, failed $failCount."
                    }
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error fetching lyrics: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            } finally {
                _isSyncingLyrics.value = false
            }
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        viewModelScope.launch {
            repository.addTracksToPlaylist(playlistId, trackIds)
        }
    }

    fun loadMissingContent() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _missingContentUiState.value = MissingContentUiState.Loading
            val favoritedArtists = libraryArtists.value.filter { it.isFavorite }
            if (favoritedArtists.isEmpty()) {
                _missingContentUiState.value = MissingContentUiState.Empty()
                return@launch
            }
            
            val albums = libraryAlbums.value
            val albumMap = albums.associate { it.title to it.trackCount }
            
            val missingAlbums = mutableListOf<MissingContentItem>()
            val missingTracks = mutableListOf<MissingContentItem>()
            val missingSingles = mutableListOf<MissingContentItem>()
            
            var hasAnyGaps = false

            var errorMessage = ""

            for (artist in favoritedArtists) {
                try {
                    val gaps = repository.getDetailedDiscographyGaps(artist)
                    if (gaps == null) {
                        errorMessage += "[${artist.name}: gaps returned null] "
                    } else {
                        // Update the cached counts in DB with the accurate new logic counts
                        repository.updateArtistGaps(artist.id, gaps.first.size, gaps.second.size)

                        if (gaps.first.isNotEmpty() || gaps.second.isNotEmpty() || gaps.third.isNotEmpty()) {
                            hasAnyGaps = true
                            missingTracks.addAll(gaps.first)
                            missingAlbums.addAll(gaps.second)
                            missingSingles.addAll(gaps.third)
                        } else {
                            errorMessage += "[${artist.name}: 0 gaps] "
                        }
                    }
                } catch (e: Exception) {
                    errorMessage += "[${artist.name} Exc: ${e.message}] "
                }
                // Delay to respect MusicBrainz 1 request/sec rate limit
                kotlinx.coroutines.delay(1200)
            }
            
            if (!hasAnyGaps) {
                val baseMsg = "Nothing missing! Favorite more artists to track gaps."
                val debugMsg = if (errorMessage.isNotEmpty()) "\n\nDEBUG INFO:\n$errorMessage" else ""
                _missingContentUiState.value = MissingContentUiState.Empty(baseMsg + debugMsg)
            } else {
                _missingContentUiState.value = MissingContentUiState.Success(
                    missingAlbums = missingAlbums.groupBy { it.artistName },
                    missingTracks = missingTracks.groupBy { it.artistName },
                    missingSingles = missingSingles.groupBy { it.artistName }
                )
            }
        }
    }

    private var growthLoadJob: kotlinx.coroutines.Job? = null

    private suspend fun fetchAndPublishCollectionGrowth(apiKey: String?) {
        val data = repository.loadCollectionGrowthData(lastFmApiKey = apiKey)
        if (!data.hasQualifyingArtists) {
            _growthState.value = CollectionGrowthUiState.Empty
            return
        }
        // Interleave card types so the feed feels varied
        val allCards = mutableListOf<GrowthCard>()
        val lists: List<List<GrowthCard>> = listOf(
            data.newReleaseCards,
            data.newSongCards,
            data.completeCollectionCards,
            data.missingTracksCards,
            data.discoveryCards,
            data.trendingCards
        )
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i < list.size) allCards.add(list[i])
            }
        }
        _growthState.value = if (allCards.isEmpty()) {
            CollectionGrowthUiState.Empty
        } else {
            CollectionGrowthUiState.Success(allCards)
        }
    }

    fun loadCollectionGrowth() {
        if (growthLoadJob?.isActive == true) {
            return
        }
        growthLoadJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (_growthState.value !is CollectionGrowthUiState.Success) {
                _growthState.value = CollectionGrowthUiState.Loading
            }
            try {
                val apiKey = settingsRepository.lastFmApiKey.first()
                fetchAndPublishCollectionGrowth(apiKey)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MusicViewModel", "loadCollectionGrowth failed", e)
                if (_growthState.value !is CollectionGrowthUiState.Success) {
                    _growthState.value = CollectionGrowthUiState.Empty
                }
            }
        }
    }

    fun forceRefreshCollectionGrowth() {
        growthLoadJob?.cancel()
        growthLoadJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _growthState.value = CollectionGrowthUiState.Loading
            try {
                val apiKey = settingsRepository.lastFmApiKey.first()
                // Force a background sync for all qualifying artists
                repository.forceRefreshCollectionGrowthData(apiKey)
                // Reload the newly synced data directly
                fetchAndPublishCollectionGrowth(apiKey)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MusicViewModel", "forceRefreshCollectionGrowth failed", e)
                _growthState.value = CollectionGrowthUiState.Empty
            }
        }
    }

    fun dismissGrowthCard(card: GrowthCard) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val (cardType, title, artistName) = when (card) {
                is GrowthCard.CompleteCollection -> Triple("complete_collection", card.missingAlbumTitle, card.artistName)
                is GrowthCard.NewRelease -> Triple("new_release", card.albumTitle, card.artistName)
                is GrowthCard.Discovery -> Triple("discovery", card.suggestedArtistName, card.becauseOfArtist)
                is GrowthCard.MissingTracks -> Triple("missing_tracks", card.albumTitle, card.artistName)
                is GrowthCard.NewSong -> Triple("new_song", card.trackTitle, card.artistName)
                is GrowthCard.Trending -> Triple("trending", card.trackTitle, card.artistName)
            }
            repository.dismissGrowthCard(cardType, title, artistName)
            // Remove card from current state immediately
            val current = _growthState.value
            if (current is CollectionGrowthUiState.Success) {
                val remaining = current.cards.filter { it != card }
                _growthState.value = if (remaining.isEmpty()) {
                    CollectionGrowthUiState.Empty
                } else {
                    CollectionGrowthUiState.Success(remaining)
                }
            }
        }
    }

    fun seekTo(positionFraction: Float) {
        val dur = duration.value
        if (dur > 0) {
            musicPlayerConnection.seekTo((positionFraction * dur).toLong())
        }
    }

    private val _selectedTimeRange = MutableStateFlow(TimeRange.WEEKLY)
    val selectedTimeRange: StateFlow<TimeRange> = _selectedTimeRange.asStateFlow()

    fun setTimeRange(range: TimeRange) {
        _selectedTimeRange.value = range
    }

    private val _selectedPrismYear = MutableStateFlow(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
    val selectedPrismYear: StateFlow<Int> = _selectedPrismYear.asStateFlow()

    fun selectPrismYear(year: Int) {
        _selectedPrismYear.value = year
    }

    val listeningStats: StateFlow<ListeningStatsData>

    val arcPrismReport: StateFlow<com.aeswox.arcmusic.prism.ArcPrismReport>

    fun isPrismDecemberSeason(): Boolean =
        com.aeswox.arcmusic.prism.PrismAnalyticsEngine.isDecemberSeason()

    init {
        usbDacOutputManager.register()
        viewModelScope.launch {
            settingsRepository.usbDacEnabled.collect { enabled ->
                usbDacOutputManager.setEnabled(enabled)
            }
        }
        loadCollectionGrowth()
        
        randomPicks = repository.getRandomTracks(20).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        recentlyPlayed = repository.getRecentlyPlayedTracks(4).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        viewModelScope.launch(Dispatchers.IO) {
            queueStore.load()
        }
        homescreenRecommendations = growthState.map { state ->
            if (state is CollectionGrowthUiState.Success) {
                val newSongs = state.cards.filterIsInstance<GrowthCard.NewSong>()
                val trending = state.cards.filterIsInstance<GrowthCard.Trending>()
                val otherCards = state.cards.filter { it !is GrowthCard.NewSong && it !is GrowthCard.Trending }
                
                val songsWithArt = (newSongs + trending).filter { it.imageUrl != null }
                val songsWithoutArt = (newSongs + trending).filter { it.imageUrl == null }
                val otherWithArt = otherCards.filter { it.imageUrl != null }
                val otherWithoutArt = otherCards.filter { it.imageUrl == null }
                
                val result = mutableListOf<GrowthCard>()
                val prioritized = songsWithArt + songsWithoutArt + otherWithArt + otherWithoutArt
                result.addAll(prioritized.take(5))
                result
            } else {
                emptyList()
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        
        libraryAlbums = repository.getAllAlbums().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        allGenres = repository.getAllGenres()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
            
        genreCounts = repository.getAllTracks().map { tracks ->
            tracks.flatMap { track ->
                val genre = track.genre?.trim() ?: return@flatMap emptyList<String>()
                genre.split(",", "/", ";", "\\")
                    .map { it.trim() }
                    .filter { g ->
                        g.isNotEmpty() &&
                        !g.equals("Unknown", ignoreCase = true) &&
                        !g.equals("Unknown Genre", ignoreCase = true) &&
                        !g.equals("Other", ignoreCase = true)
                    }
                    .map { it.replaceFirstChar { c -> c.uppercase() } }
                    .distinct()
            }
                .groupingBy { it }
                .eachCount()
                .entries
                .map { GenreCount(it.key, it.value) }
                .sortedByDescending { it.count }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        recentSearches = repository.getRecentSearches(5)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        val genreFilter = MutableStateFlow<String?>(null)
        libraryArtists = repository.getAllArtists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        libraryPlaylists = repository.getAllPlaylists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        libraryTracks = repository.getAllTracks()
            .onEach { 
                if (!_isLibraryLoaded.value) {
                    kotlinx.coroutines.delay(150)
                    _isLibraryLoaded.value = true 
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        previousQueueSummary = combine(
            queueStore.savedQueueFlow,
            currentlyPlaying,
            isLibraryLoaded,
            libraryTracks
        ) { saved, activeTrack, loaded, tracks ->
            val eligible = if (loaded && activeTrack == null && saved != null && saved.dismissed && saved.trackIds.isNotEmpty()) {
                saved
            } else {
                null
            }
            eligible to tracks.size
        }
            .distinctUntilChanged()
            .map { (saved, _) ->
                if (saved == null) return@map null
                withContext(Dispatchers.IO) {
                    val tracksById = repository.getTracksByIds(saved.trackIds).associateBy { it.id }
                    val fastResolved = com.aeswox.arcmusic.playback.resolveRestoredQueue(
                        saved = saved,
                        tracksById = tracksById,
                        durationOf = { it.durationMs },
                        isAvailable = { it.filePath.isNotBlank() }
                    ) ?: return@withContext null
                    val fastActivePath = fastResolved.items[fastResolved.startIndex].filePath
                    val resolved = if (java.io.File(fastActivePath).exists()) {
                        fastResolved
                    } else {
                        com.aeswox.arcmusic.playback.resolveRestoredQueue(
                            saved = saved,
                            tracksById = tracksById,
                            durationOf = { it.durationMs },
                            isAvailable = { it.filePath.isNotBlank() && java.io.File(it.filePath).exists() }
                        ) ?: return@withContext null
                    }
                    val activeTrack = resolved.items[resolved.startIndex]
                    PreviousQueueSummary(
                        currentTrackTitle = activeTrack.title,
                        currentTrackArtist = activeTrack.artist,
                        artworkUrl = activeTrack.artworkUri
                            ?: activeTrack.albumId?.let { "content://media/external/audio/albumart/$it" },
                        trackCount = resolved.items.size,
                        positionMs = resolved.startPositionMs,
                        durationMs = activeTrack.durationMs
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
            
        favoriteTracks = libraryTracks.map { tracks -> tracks.filter { it.isFavorite } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        favoriteAlbums = libraryAlbums.map { albums -> albums.filter { it.isFavorite } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        favoriteArtists = libraryArtists.map { artists -> artists.filter { it.isFavorite } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        
        genreTopTracks = repository.getRandomTracks(10).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())


        // --- Listening Stats: computed from PlayHistory + Track library ---
        listeningStats = combine(
            repository.getFullPlayHistory(),
            repository.getAllTracks(),
            repository.getAllArtists(),
            selectedTimeRange
        ) { history, tracks, artists, timeRange ->
            computeListeningStats(history, tracks, artists, timeRange)
        }.flowOn(Dispatchers.Default).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            ListeningStatsData()
        )

        arcPrismReport = combine(
            repository.getFullPlayHistory(),
            repository.getAllTracks(),
            repository.getAllArtists(),
            repository.getAllAlbums(),
            selectedPrismYear
        ) { history, tracks, artists, albums, prismYear ->
            com.aeswox.arcmusic.prism.PrismAnalyticsEngine.computeReport(
                history = history,
                tracks = tracks,
                artists = artists,
                albums = albums,
                year = prismYear
            )
        }.flowOn(Dispatchers.Default).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            com.aeswox.arcmusic.prism.ArcPrismReport()
        )

        // --- Collection Health computation ---
        healthState = combine(
                combine(
                    repository.getTracksMissingArtwork(),
                    repository.getTracksMissingMetadata(),
                    repository.getLowQualityTracks()
                ) { a, b, c -> Triple(a, b, c) },
                combine(
                    repository.getCorruptedTracks(),
                    libraryTracks,
                    libraryArtists
                ) { a, b, c -> Triple(a, b, c) }
            ) { triple1, triple2 ->
                val missingArtwork = triple1.first
                val missingMetadata = triple1.second
                val lowQuality = triple1.third
                val corrupted = triple2.first
                val tracks = triple2.second
                val artists = triple2.third

                if (tracks.isEmpty()) {
                    return@combine CollectionHealthState()
                }

                // Calculate duplicates (Group by title + artist, then fuzzy duration ±5s)
                val duplicateGroups = tracks.groupBy { "${it.title.trim().lowercase()}_${it.artist.trim().lowercase()}" }
                    .filter { it.value.size > 1 }
                    .map { entry -> 
                        val tracksForGroup = entry.value.sortedBy { it.durationMs }
                        val clusters = mutableListOf<List<Track>>()
                        var currentCluster = mutableListOf<Track>()
                        
                        for (track in tracksForGroup) {
                            if (currentCluster.isEmpty()) {
                                currentCluster.add(track)
                            } else {
                                // If within 5 seconds of the first track in the cluster, add it
                                if (track.durationMs - currentCluster.first().durationMs <= 5000L) {
                                    currentCluster.add(track)
                                } else {
                                    clusters.add(currentCluster)
                                    currentCluster = mutableListOf(track)
                                }
                            }
                        }
                        if (currentCluster.isNotEmpty()) {
                            clusters.add(currentCluster)
                        }
                        
                        clusters.filter { it.size > 1 }.map { duplicates ->
                            DuplicateGroup(
                                title = duplicates.first().title,
                                artist = duplicates.first().artist,
                                tracks = duplicates
                            )
                        }
                    }
                    .flatten()

                val trackCount = tracks.size.coerceAtLeast(1).toFloat()
                
                // Score weighting: 25% each (Artwork, Metadata, Duplicates, Quality)
                val healthScore = 100 - (
                    (minOf(25f, (missingArtwork.size.toFloat() / trackCount) * 25f)) +
                    (minOf(25f, (missingMetadata.size.toFloat() / trackCount) * 25f)) +
                    (minOf(25f, (duplicateGroups.size.toFloat() / trackCount) * 25f)) +
                    (minOf(25f, (lowQuality.size.toFloat() / trackCount) * 25f))
                ).toInt()

                val favoritedArtists = artists.filter { it.isFavorite }
                val missingTracks = favoritedArtists.sumOf { it.missingTracksCount ?: 0 }
                val missingAlbums = favoritedArtists.sumOf { it.missingAlbumsCount ?: 0 }

                CollectionHealthState(
                    healthScore = healthScore.coerceIn(0, 100),
                    missingArtworkCount = missingArtwork.size,
                    missingMetadataCount = missingMetadata.size,
                    duplicateGroups = duplicateGroups,
                    corruptedTagsCount = corrupted.size,
                    lowQualityCount = lowQuality.size,
                    missingTracksFromOwnedArtists = missingTracks,
                    missingAlbumsFromOwnedArtists = missingAlbums,
                    favoritedArtistsCount = favoritedArtists.size,
                    missingArtworkTracks = missingArtwork
                )
            }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CollectionHealthState())
        
        // Background sync for discography gaps
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            libraryArtists.collectLatest { artists ->
                val albums = libraryAlbums.value
                val albumMap = albums.associate { it.title to it.trackCount }
                artists.filter { it.isFavorite }.forEach { artist ->
                    if (artist.missingTracksCount == null || artist.missingAlbumsCount == null) {
                        val gaps = repository.fetchDiscographyGaps(artist.name, albumMap)
                        if (gaps != null) {
                            repository.updateArtistGaps(artist.id, gaps.first, gaps.second)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            musicPlayerConnection.currentlyPlayingItem.collectLatest { mediaItem ->
                if (mediaItem != null) {
                    var currentTrack = randomPicks.value.find { it.id == mediaItem.mediaId }
                        ?: recentlyPlayed.value.find { it.id == mediaItem.mediaId }
                        ?: libraryTracks.value.find { it.id == mediaItem.mediaId }
                        ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            repository.getTrackById(mediaItem.mediaId)
                        }
                        
                    if (currentTrack == null) {
                        val artworkUriStr = mediaItem.mediaMetadata.artworkUri?.toString()
                        val extras = mediaItem.mediaMetadata.extras
                        currentTrack = Track(
                            id = mediaItem.mediaId,
                            title = mediaItem.mediaMetadata.title?.toString() ?: "Unknown",
                            artist = mediaItem.mediaMetadata.artist?.toString() ?: "Unknown",
                            albumArtist = null,
                            albumId = null,
                            album = "",
                            genre = null,
                            composer = null,
                            year = null,
                            trackNumber = null,
                            discNumber = null,
                            durationMs = extras?.getLong("durationMs") ?: 0L,
                            filePath = "",
                            fileSizeBytes = 0L,
                            bitrate = null,
                            codec = null,
                            artworkUri = artworkUriStr,
                            sampleRate = null,
                            bitDepth = null,
                            dateAdded = 0L,
                            dateModified = 0L,
                            source = com.aeswox.arcmusic.db.entities.TrackSource.LOCAL,
                            isFavorite = false,
                            playCount = 0,
                            lastPlayedAt = null,
                            remoteId = null
                        )
                    }
                    val existing = _currentlyPlaying.value
                    val shouldReplace = existing?.id != currentTrack.id ||
                        (existing.filePath.isBlank() && currentTrack.filePath.isNotBlank())
                    if (shouldReplace) {
                        _currentlyPlaying.value = currentTrack
                    }
                } else {
                    _currentlyPlaying.value = null
                }
            }
        }

        // ── Autoplay: Queue Manager Logic ────────────────

        // ── Listener 1: Pre-load next autoplay track while last song is still playing ──
        // Fires when index changes to the last item so we queue the next song in advance.
        // ExoPlayer will auto-advance naturally once the current track finishes.
        viewModelScope.launch {
            combine(
                musicPlayerConnection.currentMediaItemIndex,
                musicPlayerConnection.isPlaying
            ) { currentIndex, playing -> currentIndex to playing }
                .distinctUntilChanged()
                .collect { (currentIndex, playing) ->
                    if (!playing) return@collect
                    val currentQueueSize = musicPlayerConnection.getMediaItemCount()
                    if (currentQueueSize == 0) return@collect

                    if (currentIndex == currentQueueSize - 1 &&
                        autoplayEnabled.value &&
                        musicPlayerConnection.repeatMode.value != androidx.media3.common.Player.REPEAT_MODE_ALL
                    ) {
                        resolveAutoplay(skipAfterAppend = false)
                    }
                }
        }

        // ── Listener 2: Advance when queue is fully exhausted (STATE_ENDED) ────────────
        // When the last song ends naturally, ExoPlayer sits in STATE_ENDED and never
        // changes the media item index, so Listener 1 never re-fires. We catch that here
        // and explicitly seek to the newly-appended autoplay track.
        viewModelScope.launch {
            musicPlayerConnection.playbackState.collect { state ->
                if (state == com.aeswox.arcmusic.playback.PlaybackState.ENDED &&
                    autoplayEnabled.value &&
                    musicPlayerConnection.repeatMode.value != androidx.media3.common.Player.REPEAT_MODE_ALL
                ) {
                    resolveAutoplay(skipAfterAppend = true)
                }
            }
        }
    }

    /** Persisted theme preference â€” reads from DataStore on first subscription. */
    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeMode.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ThemeMode.System
    )

    val fontScale: StateFlow<Float> = settingsRepository.fontScale.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        1.0f
    )

    fun setFontScale(scale: Float) {
        viewModelScope.launch { settingsRepository.setFontScale(scale) }
    }

    val overrideFontScaleEnabled: StateFlow<Boolean> = settingsRepository.overrideFontScaleEnabled.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        false
    )

    fun setOverrideFontScaleEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setOverrideFontScaleEnabled(enabled) }
    }

    val tintTransparency: StateFlow<Float> = settingsRepository.tintTransparency.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.4f
    )
    
    val noiseFactor: StateFlow<Float> = settingsRepository.noiseFactor.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.06f
    )
    
    val glowIntensity: StateFlow<Float> = settingsRepository.glowIntensity.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.38f
    )
    
    val physicsMass: StateFlow<Float> = settingsRepository.physicsMass.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.2f
    )
    
    val physicsStiffness: StateFlow<Float> = settingsRepository.physicsStiffness.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        100.0f
    )
    
    val physicsDampingRatio: StateFlow<Float> = settingsRepository.physicsDampingRatio.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0.25f
    )
    
    val physicsAmplitude: StateFlow<Float> = settingsRepository.physicsAmplitude.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = 1.0f
    )
    
    val physicsGravity: StateFlow<Float> = settingsRepository.physicsGravity.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = 9.81f
    )

    val seekbarBaselineHeight: StateFlow<Float> = settingsRepository.seekbarBaselineHeight.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 5.75f)
    val seekbarWaveMaxAmp: StateFlow<Float> = settingsRepository.seekbarWaveMaxAmp.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 8.81f)
    val seekbarCycleLength: StateFlow<Float> = settingsRepository.seekbarCycleLength.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 126.41f)
    val seekbarShadowOffset: StateFlow<Float> = settingsRepository.seekbarShadowOffset.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 2.42f)
    val seekbarShadowOpacity: StateFlow<Float> = settingsRepository.seekbarShadowOpacity.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 0.50f)
    val seekbarPrimaryOpacity: StateFlow<Float> = settingsRepository.seekbarPrimaryOpacity.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 0.92f)
    val seekbarThumbRadius: StateFlow<Float> = settingsRepository.seekbarThumbRadius.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 7.00f)
    val seekbarUnplayedStroke: StateFlow<Float> = settingsRepository.seekbarUnplayedStroke.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 5.75f)
    val seekbarBloomDuration: StateFlow<Float> = settingsRepository.seekbarBloomDuration.stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = 600f)
    
    val lightThemeForNowPlaying: StateFlow<Boolean> = settingsRepository.lightThemeForNowPlaying.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = false
    )
    
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setTintTransparency(value: Float) {
        viewModelScope.launch {
            settingsRepository.setTintTransparency(value)
        }
    }
    
    fun setNoiseFactor(value: Float) {
        viewModelScope.launch {
            settingsRepository.setNoiseFactor(value)
        }
    }

    fun setGlowIntensity(value: Float) {
        viewModelScope.launch {
            settingsRepository.setGlowIntensity(value)
        }
    }
    
    fun setPhysicsMass(value: Float) {
        viewModelScope.launch {
            settingsRepository.setPhysicsMass(value)
        }
    }
    
    fun setPhysicsStiffness(value: Float) {
        viewModelScope.launch {
            settingsRepository.setPhysicsStiffness(value)
        }
    }
    
    fun setPhysicsDampingRatio(value: Float) {
        viewModelScope.launch {
            settingsRepository.setPhysicsDampingRatio(value)
        }
    }
    
    fun setPhysicsAmplitude(value: Float) {
        viewModelScope.launch {
            settingsRepository.setPhysicsAmplitude(value)
        }
    }
    
    fun setPhysicsGravity(value: Float) {
        viewModelScope.launch {
            settingsRepository.setPhysicsGravity(value)
        }
    }

    fun setSeekbarBaselineHeight(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarBaselineHeight(value) } }
    fun setSeekbarWaveMaxAmp(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarWaveMaxAmp(value) } }
    fun setSeekbarCycleLength(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarCycleLength(value) } }
    fun setSeekbarShadowOffset(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarShadowOffset(value) } }
    fun setSeekbarShadowOpacity(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarShadowOpacity(value) } }
    fun setSeekbarPrimaryOpacity(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarPrimaryOpacity(value) } }
    fun setSeekbarThumbRadius(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarThumbRadius(value) } }
    fun setSeekbarUnplayedStroke(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarUnplayedStroke(value) } }
    fun setSeekbarBloomDuration(value: Float) { viewModelScope.launch { settingsRepository.setSeekbarBloomDuration(value) } }
    
    fun setLightThemeForNowPlaying(value: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLightThemeForNowPlaying(value)
        }
    }
    
    val lastFmApiKey = settingsRepository.lastFmApiKey.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    val fanartTvApiKey = settingsRepository.fanartTvApiKey.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    fun setLastFmApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setLastFmApiKey(key)
        }
    }

    fun setFanartTvApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setFanartTvApiKey(key)
        }
    }

    val geminiApiKey = settingsRepository.geminiApiKey.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    fun setGeminiApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setGeminiApiKey(key)
        }
    }

    // ------- AI Search -------

    private val _aiSearchResult = MutableStateFlow<AiSearchUiState>(AiSearchUiState.Idle)
    val aiSearchResult: StateFlow<AiSearchUiState> = _aiSearchResult.asStateFlow()

    fun performAiSearch(prompt: String) {
        val apiKey = geminiApiKey.value
        if (apiKey.isNullOrBlank()) {
            _aiSearchResult.value = AiSearchUiState.Error("Gemini API key not set. Add it in Settings > Integrations.")
            return
        }
        _aiSearchResult.value = AiSearchUiState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tracks = libraryTracks.value
                if (tracks.isEmpty()) {
                    _aiSearchResult.value = AiSearchUiState.Error("Your library is empty.")
                    return@launch
                }
                // Build a compact catalog for the prompt (Limit to 20,000 to prevent OutOfMemory string builder issues)
                val catalog = tracks.take(20000).joinToString("\n") { t ->
                    "${t.id}|${t.title}|${t.artist}|${t.album}|${t.genre ?: ""}|${t.durationMs / 1000}s|${t.year ?: ""}"
                }
                val systemPrompt = """You are Arc Music's AI DJ assistant. The user will describe what they want to listen to in natural language. Your job is to select songs from their LOCAL music library that best match their request.

RULES:
- ONLY select songs from the catalog provided below. Never invent or suggest songs that aren't in the catalog.
- Return ONLY a JSON array of track IDs (strings), ordered by relevance. Example: ["id1","id2","id3"]
- Select between 1 and 25 tracks.
- If no songs match, return an empty array: []
- Do NOT include any explanation, markdown, or text outside the JSON array.

CATALOG (format: id|title|artist|album|genre|duration|year):
$catalog"""

                val userMessage = prompt.trim()

                // Construct the JSON payload using org.json
                val requestJson = org.json.JSONObject().apply {
                    put("contents", org.json.JSONArray().put(
                        org.json.JSONObject().apply {
                            put("role", "user")
                            put("parts", org.json.JSONArray().put(
                                org.json.JSONObject().put("text", systemPrompt + "\n\nUSER REQUEST: " + userMessage)
                            ))
                        }
                    ))
                    put("generationConfig", org.json.JSONObject().apply {
                        put("temperature", 0.7)
                    })
                }

                val requestBody = requestJson.toString().toRequestBody("application/json".toMediaType())

                val request = okhttp3.Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
                    .addHeader("x-goog-api-key", apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody)
                    .build()

                val aiClient = okHttpClient.newBuilder()
                    .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                    .callTimeout(75, java.util.concurrent.TimeUnit.SECONDS)
                    .build()

                val responseString = aiClient.newCall(request).execute().use { response ->
                    val body = response.body?.string() ?: ""
                    if (!response.isSuccessful) {
                        throw Exception("API Error ${response.code}: $body")
                    }
                    body
                }

                val parsed = org.json.JSONObject(responseString)
                val candidates = parsed.optJSONArray("candidates")
                val firstCandidate = candidates?.optJSONObject(0)
                val content = firstCandidate?.optJSONObject("content")
                val parts = content?.optJSONArray("parts")
                val text = parts?.optJSONObject(0)?.optString("text") ?: "[]"

                val jsonStr = text
                    .removePrefix("```json").removePrefix("```")
                    .removeSuffix("```").trim()

                val trackIds = try {
                    val arr = org.json.JSONArray(jsonStr)
                    (0 until arr.length()).map { arr.getString(it) }
                } catch (e: Exception) {
                    emptyList()
                }

                if (trackIds.isEmpty()) {
                    _aiSearchResult.value = AiSearchUiState.Empty
                } else {
                    val trackMap = tracks.associateBy { it.id }
                    val matchedTracks = trackIds.mapNotNull { trackMap[it] }
                    if (matchedTracks.isEmpty()) {
                        _aiSearchResult.value = AiSearchUiState.Empty
                    } else {
                        _aiSearchResult.value = AiSearchUiState.Success(matchedTracks)
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.e("MusicViewModel", "AI search failed", e)
                _aiSearchResult.value = AiSearchUiState.Error(e.message ?: "AI search failed (Check logs for details)")
            }
        }
    }

    fun clearAiSearch() {
        _aiSearchResult.value = AiSearchUiState.Idle
    }


    // ------- Media Management Settings -------

    val coilDiskCacheLimitMb = settingsRepository.coilDiskCacheLimitMb.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 250
    )

    val nowPlayingStyle: StateFlow<NowPlayingStyle> = settingsRepository.nowPlayingStyle.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), NowPlayingStyle.ARC
    )

    val minSongDurationSec = settingsRepository.minSongDurationSec.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 0
    )

    val minTracksPerAlbum = settingsRepository.minTracksPerAlbum.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 1
    )

    val excludedFolders = settingsRepository.excludedFolders.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    fun setMinSongDurationSec(value: Int) {
        viewModelScope.launch { settingsRepository.setMinSongDurationSec(value) }
    }

    fun setMinTracksPerAlbum(value: Int) {
        viewModelScope.launch { settingsRepository.setMinTracksPerAlbum(value) }
    }

    // ── Scan Behavior Settings ──────────────────────────────────────────────────

    val autoScanOnStartup: StateFlow<Boolean> = settingsRepository.autoScanOnStartup.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    val deferScanDuringPlayback: StateFlow<Boolean> = settingsRepository.deferScanDuringPlayback.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    val autoScanLrcFiles: StateFlow<Boolean> = settingsRepository.autoScanLrcFiles.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    val augmentMetadataFromTags: StateFlow<Boolean> = settingsRepository.augmentMetadataFromTags.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    val extractArtistsFromTitle: StateFlow<Boolean> = settingsRepository.extractArtistsFromTitle.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    val artistDelimiters: StateFlow<String> = settingsRepository.artistDelimiters.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), ", / & ; ft. feat."
    )

    val minBitrateKbps: StateFlow<Int> = settingsRepository.minBitrateKbps.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 0
    )

    fun setAutoScanOnStartup(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoScanOnStartup(value) }
    }

    fun setDeferScanDuringPlayback(value: Boolean) {
        viewModelScope.launch { settingsRepository.setDeferScanDuringPlayback(value) }
    }

    fun setAutoScanLrcFiles(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoScanLrcFiles(value) }
    }

    fun setAugmentMetadataFromTags(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAugmentMetadataFromTags(value) }
    }

    fun setExtractArtistsFromTitle(value: Boolean) {
        viewModelScope.launch { settingsRepository.setExtractArtistsFromTitle(value) }
    }

    fun setArtistDelimiters(value: String) {
        viewModelScope.launch { settingsRepository.setArtistDelimiters(value) }
    }

    fun setMinBitrateKbps(value: Int) {
        viewModelScope.launch { settingsRepository.setMinBitrateKbps(value) }
    }

    /** Runs an INCREMENTAL scan (only files changed since last scan timestamp). */
    fun incrementalScan() {
        if (mediaScannerManager.scanProgress.value.isRunning) return
        val intent = android.content.Intent(context, com.aeswox.arcmusic.playback.MediaScannerService::class.java).apply {
            action = com.aeswox.arcmusic.playback.MediaScannerService.ACTION_INCREMENTAL_SCAN
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    /**
     * Schedules a one-shot silent background sync after cold launch UI settles.
     * Runs entirely in a background coroutine (no ForegroundService or progress UI) and exits
     * early when MediaStore generation is unchanged.
     */
    fun scheduleSilentStartupSync() {
        if (!mediaScannerManager.tryMarkStartupSyncScheduled()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Wait until after splash, first frames, and initial home screen settle
                kotlinx.coroutines.delay(4_000L)

                if (!settingsRepository.autoScanOnStartup.first()) return@launch
                if (!hasAudioReadPermission()) return@launch

                if (settingsRepository.deferScanDuringPlayback.first() &&
                    com.aeswox.arcmusic.playback.PlaybackService.isCurrentlyPlaying) {
                    scanLogger.i("Silent startup sync deferred 30s because playback is active")
                    kotlinx.coroutines.delay(30_000L)
                    if (!settingsRepository.autoScanOnStartup.first() || !hasAudioReadPermission()) return@launch
                }

                if (mediaScannerManager.scanProgress.value.isRunning) return@launch

                val lastSyncMs = settingsRepository.getLastSyncTimestamp()
                val lastGen = settingsRepository.getLastMediaStoreGeneration()
                if (lastSyncMs == 0L && repository.getLocalTrackCount() == 0) {
                    scanLogger.i("Silent startup sync skipped: library not initialized yet")
                    return@launch
                }

                val currentGen = repository.getExternalMediaStoreGeneration()
                if (com.aeswox.arcmusic.db.shouldSkipStartupSyncForGeneration(currentGen, lastGen, lastSyncMs)) {
                    scanLogger.i("Silent startup sync skipped: MediaStore generation unchanged ($currentGen)")
                    return@launch
                }

                val scanStartMs = System.currentTimeMillis()
                val minDurMs = settingsRepository.minSongDurationSec.first() * 1000L
                val minTracks = settingsRepository.minTracksPerAlbum.first()
                val excluded = settingsRepository.excludedFolders.first()
                val minBitrateKbps = settingsRepository.minBitrateKbps.first()
                val augmentMeta = settingsRepository.augmentMetadataFromTags.first()
                val sinceSec = if (lastSyncMs > 0L) lastSyncMs / 1000L else 0L

                val result = repository.runSilentStartupSync(
                    minDurationMs = minDurMs,
                    minTracksPerAlbum = minTracks,
                    excludedFolders = excluded,
                    sinceTimestampSec = sinceSec,
                    minBitrateKbps = minBitrateKbps,
                    augmentMetadata = augmentMeta
                ) ?: return@launch

                settingsRepository.setLastSyncTimestamp(
                    com.aeswox.arcmusic.db.computeSyncWatermarkMs(scanStartMs)
                )
                if (currentGen != null) {
                    settingsRepository.setLastMediaStoreGeneration(currentGen)
                }

                scanLogger.i(
                    "Silent startup sync completed: addedOrUpdated=${result.trackCount}, deleted=${result.deletedCount}"
                )
                if (result.trackCount > 0) {
                    runCatching {
                        context.startService(
                            android.content.Intent(context, com.aeswox.arcmusic.playback.MetadataEnrichmentService::class.java)
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                scanLogger.w("Silent startup sync failed safely: ${t.message}")
            }
        }
    }

    private fun hasAudioReadPermission(): Boolean {
        val permission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            permission
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun setCoilDiskCacheLimitMb(value: Int) {
        viewModelScope.launch { settingsRepository.setCoilDiskCacheLimitMb(value) }
    }

    fun setNowPlayingStyle(style: NowPlayingStyle) {
        viewModelScope.launch { settingsRepository.setNowPlayingStyle(style) }
    }

    // â”€â”€ Canvas â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    val canvasEnabled: StateFlow<Boolean> = settingsRepository.canvasEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    // Autoplay
    val autoplayEnabled: StateFlow<Boolean> = settingsRepository.autoplayEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    fun toggleAutoplay() {
        viewModelScope.launch {
            settingsRepository.setAutoplayEnabled(!autoplayEnabled.value)
        }
    }

    val skipSilenceEnabled: StateFlow<Boolean> = settingsRepository.skipSilenceEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    fun setSkipSilenceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSkipSilenceEnabled(enabled)
        }
    }

    val resumeOnBluetoothEnabled: StateFlow<Boolean> = settingsRepository.resumeOnBluetoothEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    fun setResumeOnBluetoothEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setResumeOnBluetoothEnabled(enabled)
        }
    }

    val audioDuckingEnabled: StateFlow<Boolean> = settingsRepository.audioDuckingEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    fun setAudioDuckingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAudioDuckingEnabled(enabled)
        }
    }

    val ambientLyricsEnabled: StateFlow<Boolean> = settingsRepository.ambientLyricsEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), true
    )

    fun setAmbientLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAmbientLyricsEnabled(enabled)
        }
    }

    val usbDacEnabled: StateFlow<Boolean> = settingsRepository.usbDacEnabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    val usbDacOutputState: StateFlow<com.aeswox.arcmusic.playback.UsbDacOutputManager.State> =
        usbDacOutputManager.state

    fun setUsbDacEnabled(enabled: Boolean) {
        usbDacOutputManager.register()
        usbDacOutputManager.setEnabled(enabled)
        viewModelScope.launch {
            settingsRepository.setUsbDacEnabled(enabled)
        }
    }

    val ffmpegEac3Enabled: StateFlow<Boolean> = settingsRepository.ffmpegEac3Enabled.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), false
    )

    fun setFfmpegEac3Enabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFfmpegEac3Enabled(enabled)
        }
    }

    // App icon variant
    val appIconVariant: StateFlow<com.aeswox.arcmusic.data.AppIconVariant> =
        settingsRepository.appIconVariant.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            com.aeswox.arcmusic.data.AppIconVariant.Default
        )

    fun setAppIconVariant(variant: com.aeswox.arcmusic.data.AppIconVariant) {
        viewModelScope.launch {
            settingsRepository.setAppIconVariant(variant)
            // Apply the alias swap immediately
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                applyAppIconAlias(context, variant)
            }
        }
    }

    val canvasCacheLimitMb: StateFlow<Int> = settingsRepository.canvasCacheLimitMb.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), 250
    )


    private val _canvasUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val canvasUrl: StateFlow<String?> = _canvasUrl

    private val _canvasLoading = kotlinx.coroutines.flow.MutableStateFlow(false)
    val canvasLoading: StateFlow<Boolean> = _canvasLoading

    private val _canvasNotFound = kotlinx.coroutines.flow.MutableStateFlow(false)
    val canvasNotFound: StateFlow<Boolean> = _canvasNotFound

    private var canvasFetchJob: kotlinx.coroutines.Job? = null

    /** Triggers a canvas fetch for the given track. Call whenever the playing track changes. */
    fun fetchCanvasForTrack(track: Track) {
        android.util.Log.d("CanvasFetch", "fetchCanvasForTrack called for: ${track.title} - ${track.artist}")
        canvasFetchJob?.cancel()
        _canvasUrl.value = null
        _canvasNotFound.value = false
        if (!canvasEnabled.value) return
        canvasFetchJob = viewModelScope.launch {
            if (track.canvasUrl != null) {
                android.util.Log.d("CanvasFetch", "Found url in DB: ${track.canvasUrl}")
                _canvasUrl.value = track.canvasUrl
                return@launch
            }
            
            android.util.Log.d("CanvasFetch", "Job started, fetching url from API...")
            _canvasLoading.value = true
            var fetchedUrl: String? = null
            try {
                fetchedUrl = canvasProvider.getCanvasUrl(track.title, track.artist, track.album)
                android.util.Log.d("CanvasFetch", "Fetched url: $fetchedUrl")
                if (fetchedUrl != null) {
                    repository.updateCanvasUrl(track.id, fetchedUrl, System.currentTimeMillis())
                }
                _canvasUrl.value = fetchedUrl
            } catch (e: Exception) {
                android.util.Log.e("CanvasFetch", "Error fetching url", e)
            } finally {
                android.util.Log.d("CanvasFetch", "Setting canvasLoading to false")
                _canvasLoading.value = false
            }
            if (fetchedUrl == null && _currentlyPlaying.value?.id == track.id) {
                _canvasNotFound.value = true
                kotlinx.coroutines.delay(5000)
                if (_currentlyPlaying.value?.id == track.id) {
                    _canvasNotFound.value = false
                }
            }
        }
    }

    fun setCanvasEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setCanvasEnabled(enabled) }
        if (!enabled) { _canvasUrl.value = null; canvasFetchJob?.cancel() }
    }

    fun setCanvasCacheLimitMb(limit: Int) {
        viewModelScope.launch { settingsRepository.setCanvasCacheLimitMb(limit) }
    }

    fun addExcludedFolder(path: String) {
        viewModelScope.launch {
            val current = settingsRepository.excludedFolders.first().toMutableList()
            if (!current.contains(path)) {
                current.add(path)
                settingsRepository.setExcludedFolders(current)
            }
        }
    }

    fun removeExcludedFolder(path: String) {
        viewModelScope.launch {
            val current = settingsRepository.excludedFolders.first().toMutableList()
            current.remove(path)
            settingsRepository.setExcludedFolders(current)
        }
    }



    // ---------------------------------------------------------------------------
    // Stats computation â€” pure function, called inside combine() on IO thread.
    // ---------------------------------------------------------------------------

    private fun getEffectivePlayedMs(ph: PlayHistory, track: Track?): Long {
        return when {
            ph.playedMs > 0L -> ph.playedMs
            ph.playedMs == -1L -> 0L // Currently playing or skipped immediately
            else -> track?.durationMs ?: 0L // Legacy row fallback
        }
    }

    private fun computeListeningStats(
        history: List<PlayHistory>,
        tracks: List<Track>,
        artists: List<Artist>,
        timeRange: TimeRange
    ): ListeningStatsData {
        if (history.isEmpty() || tracks.isEmpty()) {
            return ListeningStatsData(timeRange = timeRange)
        }

        val trackById: Map<String, Track> = tracks.associateBy { it.id }

        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = now

        val rangeStart = when (timeRange) {
            TimeRange.DAILY -> {
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            TimeRange.WEEKLY -> {
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.timeInMillis - 6L * 24 * 3600 * 1000
            }
            TimeRange.MONTHLY -> {
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.timeInMillis - 27L * 24 * 3600 * 1000 // 4 weeks (28 days)
            }
            TimeRange.YEARLY -> {
                cal.set(java.util.Calendar.DAY_OF_YEAR, 1)
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            TimeRange.ALL_TIME -> 0L
        }

        val rangeHistory = history.filter { it.timestamp >= rangeStart }
        val totalMs = rangeHistory.sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) }
        val totalMinutes = totalMs / 60_000L
        val lifetimeTotalMinutes = history.sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
        val totalPlays = rangeHistory.size

        val prevRangeStart = when (timeRange) {
            TimeRange.DAILY -> rangeStart - 24L * 3600 * 1000
            TimeRange.WEEKLY -> rangeStart - 7L * 24 * 3600 * 1000
            TimeRange.MONTHLY -> rangeStart - 28L * 24 * 3600 * 1000
            TimeRange.YEARLY -> {
                val pCal = java.util.Calendar.getInstance()
                pCal.timeInMillis = rangeStart
                pCal.add(java.util.Calendar.YEAR, -1)
                pCal.timeInMillis
            }
            else -> 0L
        }

        val prevRangeHistory = if (timeRange == TimeRange.ALL_TIME) emptyList() 
                               else history.filter { it.timestamp in prevRangeStart until rangeStart }

        val weekOverWeekPct: Int? = if (timeRange == TimeRange.ALL_TIME) {
            null
        } else {
            val prevMs = prevRangeHistory.sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) }
            if (prevMs == 0L) {
                if (totalMs > 0L) 100 else 0
            } else {
                ((totalMs - prevMs) * 100L / prevMs).toInt()
            }
        }

        val chartData = mutableListOf<ChartDataEntry>()
        val dayMs = 24L * 3600 * 1000
        when (timeRange) {
            TimeRange.DAILY -> {
                for (hour in 0..23) {
                    val hStart = rangeStart + hour * 3600 * 1000L
                    val hEnd = hStart + 3600 * 1000L
                    val min = rangeHistory.filter { it.timestamp in hStart until hEnd }
                        .sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
                    chartData.add(ChartDataEntry("${hour}h", min))
                }
            }
            TimeRange.WEEKLY -> {
                for (daysAgo in 6 downTo 0) {
                    val dStart = cal.timeInMillis - daysAgo * dayMs
                    val dEnd = dStart + dayMs
                    val min = rangeHistory.filter { it.timestamp in dStart until dEnd }
                        .sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
                    val tempCal = java.util.Calendar.getInstance().apply { timeInMillis = dStart }
                    val label = when (tempCal.get(java.util.Calendar.DAY_OF_WEEK)) {
                        java.util.Calendar.MONDAY -> "Mon"
                        java.util.Calendar.TUESDAY -> "Tue"
                        java.util.Calendar.WEDNESDAY -> "Wed"
                        java.util.Calendar.THURSDAY -> "Thu"
                        java.util.Calendar.FRIDAY -> "Fri"
                        java.util.Calendar.SATURDAY -> "Sat"
                        else -> "Sun"
                    }
                    chartData.add(ChartDataEntry(label, min))
                }
            }
            TimeRange.MONTHLY -> {
                for (weekIndex in 3 downTo 0) {
                    val wStart = cal.timeInMillis - (weekIndex * 7 + 6) * dayMs
                    val wEnd = wStart + 7 * dayMs
                    val min = rangeHistory.filter { it.timestamp in wStart until wEnd }
                        .sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
                    chartData.add(ChartDataEntry("Week ${4 - weekIndex}", min))
                }
            }
            TimeRange.YEARLY -> {
                for (month in 0..11) {
                    val mCal = java.util.Calendar.getInstance().apply {
                        timeInMillis = rangeStart
                        set(java.util.Calendar.MONTH, month)
                    }
                    val mStart = mCal.timeInMillis
                    mCal.add(java.util.Calendar.MONTH, 1)
                    val mEnd = mCal.timeInMillis
                    val min = rangeHistory.filter { it.timestamp in mStart until mEnd }
                        .sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
                    val monthLabels = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
                    chartData.add(ChartDataEntry(monthLabels[month], min))
                }
            }
            TimeRange.ALL_TIME -> {
                val firstPlay = if (history.isNotEmpty()) history.minByOrNull { it.timestamp }?.timestamp ?: now else now
                val firstCal = java.util.Calendar.getInstance().apply { timeInMillis = firstPlay }
                var startYear = firstCal.get(java.util.Calendar.YEAR)
                val currYear = cal.get(java.util.Calendar.YEAR)
                if (currYear - startYear < 4) {
                    startYear = currYear - 4
                }
                for (year in startYear..currYear) {
                    val yCal = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.YEAR, year)
                        set(java.util.Calendar.DAY_OF_YEAR, 1)
                        set(java.util.Calendar.HOUR_OF_DAY, 0)
                        set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }
                    val yStart = yCal.timeInMillis
                    yCal.add(java.util.Calendar.YEAR, 1)
                    val yEnd = yCal.timeInMillis
                    val min = history.filter { it.timestamp in yStart until yEnd }
                        .sumOf { ph -> getEffectivePlayedMs(ph, trackById[ph.trackId]) } / 60_000L
                    chartData.add(ChartDataEntry(year.toString(), min))
                }
            }
        }

        val artistMinutes = mutableMapOf<String, Long>()
        rangeHistory.forEach { ph ->
            val track = trackById[ph.trackId] ?: return@forEach
            val artist = track.artist.ifBlank { return@forEach }
            val playedMin = getEffectivePlayedMs(ph, track) / 60_000L
            artistMinutes[artist] = (artistMinutes[artist] ?: 0L) + playedMin
        }
        val topArtists = artistMinutes.entries
            .sortedByDescending { it.value }
            .take(10)
            .map { (name, minutes) -> 
                val photoUri = artists.find { it.name.equals(name, ignoreCase = true) }?.photoUri
                ArtistStatEntry(name, photoUri, minutes) 
            }

        val topGenres = computeTopGenresByListeningTime(rangeHistory, trackById)

        val nightOwlData: List<Long> = run {
            val msByHour = LongArray(24)
            val hourCal = java.util.Calendar.getInstance()
            history.forEach { ph ->
                val track = trackById[ph.trackId]
                val durationMs = getEffectivePlayedMs(ph, track)
                hourCal.timeInMillis = ph.timestamp
                val hour = hourCal.get(java.util.Calendar.HOUR_OF_DAY)
                msByHour[hour] += durationMs
            }
            msByHour.map { it / 60_000L }
        }

        return ListeningStatsData(
            timeRange = timeRange,
            totalMinutes = totalMinutes,
            lifetimeTotalMinutes = lifetimeTotalMinutes,
            totalPlays = totalPlays,
            weekOverWeekPct = weekOverWeekPct,
            chartData = chartData,
            topArtists = topArtists,
            topGenres = topGenres,
            nightOwlMinutesByHour = nightOwlData
        )
    }

    /** Ranks genres by total listening minutes accumulated in play history. */
    private fun computeTopGenresByListeningTime(
        history: List<PlayHistory>,
        trackById: Map<String, Track>
    ): List<GenreStatEntry> {
        val genreMinutes = mutableMapOf<String, Long>()
        history.forEach { ph ->
            val track = trackById[ph.trackId] ?: return@forEach
            val genre = track.genre?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            val playedMin = getEffectivePlayedMs(ph, track) / 60_000L
            genreMinutes[genre] = (genreMinutes[genre] ?: 0L) + playedMin
        }
        return genreMinutes.entries
            .sortedByDescending { it.value }
            .take(4)
            .map { (genre, minutes) -> GenreStatEntry(genre, minutes) }
    }

    /** Fallback: rank genres by number of tracks in the library (used when no history exists). */
    private fun computeTopGenresByCount(tracks: List<Track>): List<GenreStatEntry> {
        return tracks
            .mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(4)
            .map { GenreStatEntry(it.key, 0L) }
    }
        // --- Missing Artwork Fix ---
    
    fun embedArtworkFromUriById(trackId: String, uri: android.net.Uri) {
        viewModelScope.launch {
            val track = repository.getTrackById(trackId)
            if (track != null) {
                embedArtworkFromUri(track, uri)
            } else {
                android.util.Log.e("ArcMusic", "embedArtworkFromUriById: failed to find track $trackId")
            }
        }
    }

    fun embedArtworkFromUri(track: Track, uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                android.util.Log.d("ArcMusic", "embedArtworkFromUri: track=${track.title}, uri=$uri, filePath=${track.filePath}")
                val resultPair: Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
                    val bitmap = decodeAndResizeBitmap(uri, 1200)
                    val encodedBytes = if (bitmap != null) {
                        try {
                            val baos = java.io.ByteArrayOutputStream()
                            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, baos)
                            baos.toByteArray()
                        } finally {
                            bitmap.recycle()
                        }
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }
                    if (encodedBytes == null) return@withContext null
                    val artDir = java.io.File(context.filesDir, "track_artwork").apply { mkdirs() }
                    val safeTrackId = track.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val localFile = java.io.File(artDir, "$safeTrackId.jpg")
                    java.io.FileOutputStream(localFile).use { it.write(encodedBytes) }
                    encodedBytes to "file://${localFile.absolutePath}"
                }
                android.util.Log.d("ArcMusic", "embedArtworkFromUri: bytes read=${resultPair?.first?.size ?: 0}")
                if (resultPair != null) {
                    val (bytes, persistedUri) = resultPair
                    val success = com.aeswox.arcmusic.utils.TaggingHelper.embedArtworkBytes(context, track.filePath, bytes, "image/jpeg")
                    android.util.Log.d("ArcMusic", "embedArtworkFromUri: embedArtworkBytes result=$success")
                    if (success) {
                        repository.updateTrackArtwork(track.id, persistedUri)
                        withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(context, "Artwork embedded successfully!", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(context, "Failed to embed artwork", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    android.util.Log.e("ArcMusic", "embedArtworkFromUri: failed to read bytes from URI")
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Failed to read image from gallery", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ArcMusic", "embedArtworkFromUri: EXCEPTION: ${e.message}", e)
                e.printStackTrace()
            }
        }
    }

    private val _isAutoFindingArtwork = MutableStateFlow(false)
    val isAutoFindingArtwork = _isAutoFindingArtwork.asStateFlow()
    
    private val _autoFindProgress = MutableStateFlow(0 to 0)
    val autoFindProgress = _autoFindProgress.asStateFlow()

    fun autoFindArtwork() {
        if (_isAutoFindingArtwork.value) return
        viewModelScope.launch {
            _isAutoFindingArtwork.value = true
            val missingTracks = healthState.value.missingArtworkTracks.toList()
            val total = missingTracks.size
            var current = 0
            _autoFindProgress.value = current to total
            
            for (track in missingTracks) {
                try {
                    val url = artworkRepository.fetchBestArtistImage(track.artist, track.title)
                    if (url != null) {
                        val bytes = com.aeswox.arcmusic.utils.TaggingHelper.downloadImageBytes(url)
                        if (bytes != null) {
                            val success = com.aeswox.arcmusic.utils.TaggingHelper.embedArtworkBytes(context, track.filePath, bytes)
                            if (success) {
                                // Update the DB so the Room query stops returning this track as missing
                                repository.updateTrackArtwork(track.id, url)
                                // No manual update needed, the Flow will automatically re-emit when DB updates.
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                current++
                _autoFindProgress.value = current to total
            }
            _isAutoFindingArtwork.value = false
        }
    }

    fun fetchArtworkForTrack(context: android.content.Context, track: Track) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Determine search query: prioritize artist + title
                val url = artworkRepository.fetchBestArtistImage(track.artist, track.title)
                if (url != null) {
                    val request = okhttp3.Request.Builder().url(url).build()
                    val bytes = okHttpClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful) response.body?.bytes() else null
                    }
                    if (bytes != null) {
                        val success = com.aeswox.arcmusic.utils.TaggingHelper.embedArtworkBytes(context, track.filePath, bytes)
                        if (success) {
                            repository.updateTrackArtwork(track.id, url)
                            // No manual update needed, the Flow will automatically re-emit when DB updates.
                            
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(context, "Artwork fetched and embedded successfully", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(context, "Failed to embed artwork to file", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "No artwork found online", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error fetching artwork", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun fetchMissingMetadataForAll(context: android.content.Context) {
        if (_isFetchingMetadata.value) return
        viewModelScope.launch {
            _isFetchingMetadata.value = true
            var successCount = 0
            var failCount = 0
            var lastError: String? = null
            
            try {
                val missingTracks = missingMetadataTracks.value
                val total = missingTracks.size
                for (track in missingTracks) {
                    val result = repository.fetchAndSaveMissingMetadata(context, track, lastFmApiKey.value)
                    if (result.isSuccess) {
                        successCount++
                    } else {
                        failCount++
                        lastError = result.exceptionOrNull()?.message
                    }
                    kotlinx.coroutines.delay(1500) // Rate limiting
                }
                
                withContext(Dispatchers.Main) {
                    val message = if (total == 0) {
                        "No tracks missing metadata"
                    } else if (failCount == 0) {
                        "Successfully updated metadata for all $successCount tracks!"
                    } else if (successCount == 0) {
                        "Failed to update metadata. Reason: ${lastError ?: "Unknown error"}"
                    } else {
                        "Updated $successCount tracks, failed $failCount. Last error: ${lastError ?: "Unknown error"}"
                    }
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
            } finally {
                _isFetchingMetadata.value = false
            }
        }
    }

    fun runDeepScanBackground() {
        if (mediaScannerManager.scanProgress.value.isRunning) return
        viewModelScope.launch {
            try {
                mediaScannerManager.updateProgress(
                    isRunning = true,
                    phase = com.aeswox.arcmusic.db.ScanPhase.PROCESSING_FILES,
                    current = 0,
                    total = 1,
                    isCompleted = false
                )
                repository.runDeepScanBackground { progress, total ->
                    mediaScannerManager.updateProgress(
                        current = progress,
                        total = total
                    )
                }
                mediaScannerManager.updateProgress(isCompleted = true, isRunning = false)
                kotlinx.coroutines.delay(3000)
                mediaScannerManager.clearProgress()
            } catch (e: Exception) {
                e.printStackTrace()
                mediaScannerManager.clearProgress()
            }
        }
    }
    fun fetchMetadataForTrack(context: android.content.Context, track: Track) {
        viewModelScope.launch {
            try {
                val result = repository.fetchAndSaveMissingMetadata(context, track, lastFmApiKey.value)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        android.widget.Toast.makeText(context, "Metadata fetched successfully", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        android.widget.Toast.makeText(context, "Failed to fetch metadata: ${result.exceptionOrNull()?.message}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun importM3uPlaylist(context: android.content.Context, uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val lines = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    inputStream.bufferedReader().use { it.readLines() }
                } ?: run {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Could not open file", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                
                val paths = lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                
                if (paths.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "M3U file is empty or invalid", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                
                val allTracks = repository.getAllTracks().first()
                val trackIds = mutableListOf<String>()
                
                for (path in paths) {
                    val fileName = java.io.File(path).name
                    // First try exact match or endswith, falling back to just filename match
                    val matchedTrack = allTracks.find { it.filePath == path } 
                        ?: allTracks.find { it.filePath.endsWith(path) }
                        ?: allTracks.find { java.io.File(it.filePath).name == fileName }
                        
                    if (matchedTrack != null) {
                        trackIds.add(matchedTrack.id)
                    }
                }
                
                if (trackIds.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "No tracks matched from the M3U file", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                
                // Get a name for the playlist
                var playlistName = "Imported Playlist"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            val name = cursor.getString(nameIndex)
                            if (name.endsWith(".m3u", ignoreCase = true) || name.endsWith(".m3u8", ignoreCase = true)) {
                                playlistName = name.substringBeforeLast(".")
                            } else {
                                playlistName = name
                            }
                        }
                    }
                }
                
                repository.createPlaylist(playlistName, "Imported from M3U", null, trackIds)
                
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Imported ${trackIds.size} tracks to '$playlistName'", android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error importing M3U: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun exportM3uPlaylist(context: android.content.Context, uri: android.net.Uri, playlistId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tracks = repository.getTracksForPlaylistById(playlistId).first()
                if (tracks.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Playlist is empty", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                
                val outputStream = context.contentResolver.openOutputStream(uri)
                if (outputStream == null) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Could not create file", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                
                outputStream.use { fos ->
                    fos.bufferedWriter().use { writer ->
                        writer.write("#EXTM3U\n")
                        for (track in tracks) {
                            val durationSec = track.durationMs / 1000
                            writer.write("#EXTINF:${durationSec},${track.artist} - ${track.title}\n")
                            writer.write("${track.filePath}\n")
                        }
                        writer.flush()
                    }
                }
                
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Playlist exported successfully", android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Error exporting M3U: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    suspend fun fetchHeroCardSnapshot(limit: Int): List<HeroCardItem> {
        val includeArtistsAndAlbums = heroCardIncludeArtistsAndAlbums.value
        if (!includeArtistsAndAlbums) {
            return repository.getRandomTracksWithArtwork(limit).map { HeroCardItem.TrackItem(it) }
        }

        val tracksLimit = (limit * 0.5).toInt()
        val albumsLimit = (limit * 0.3).toInt()
        val artistsLimit = limit - tracksLimit - albumsLimit

        val tracks = repository.getRandomTracksWithArtwork(tracksLimit).map { HeroCardItem.TrackItem(it) }
        val albums = repository.getRandomAlbumsWithArtwork(albumsLimit).map { HeroCardItem.AlbumItem(it) }
        val artists = repository.getRandomArtistsWithArtwork(artistsLimit).map { HeroCardItem.ArtistItem(it) }

        return (tracks + albums + artists).shuffled()
    }
}

/**
 * Applies a launcher icon switch by enabling one [activity-alias] and disabling the other.
 * Android will update the launcher icon within a few seconds of this call.
 *
 * Component names must match the aliases declared in AndroidManifest.xml.
 */
fun applyAppIconAlias(context: android.content.Context, variant: com.aeswox.arcmusic.data.AppIconVariant) {
    val pm = context.packageManager
    val pkg = context.packageName

    data class AliasConfig(val component: android.content.ComponentName, val shouldEnable: Boolean)

    val aliases = listOf(
        AliasConfig(
            android.content.ComponentName(pkg, "$pkg.MainActivity.IconDefault"),
            variant == com.aeswox.arcmusic.data.AppIconVariant.Default
        ),
        AliasConfig(
            android.content.ComponentName(pkg, "$pkg.MainActivity.IconLight"),
            variant == com.aeswox.arcmusic.data.AppIconVariant.Light
        )
    )

    aliases.forEach { (component, shouldEnable) ->
        val newState = if (shouldEnable) {
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        try {
            pm.setComponentEnabledSetting(
                component,
                newState,
                android.content.pm.PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) {
            android.util.Log.e("AppIcon", "Failed to set alias state for $component", e)
        }
    }
}
