package com.aeswox.arcmusic.playback

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.aeswox.arcmusic.R
import com.aeswox.arcmusic.db.MusicRepository
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.playback.AutoMediaCatalog.toAutoPlayableMediaItem
import com.aeswox.arcmusic.playback.AutoMediaCatalog.toPlaybackMediaItem
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@UnstableApi
data class PendingResumptionPlaybackState(
    val expectedItemCount: Int,
    val shuffleOrder: IntArray?,
    val shuffleEnabled: Boolean,
    val repeatMode: Int
)

@UnstableApi
class AutoMediaLibraryCallback(
    private val context: Context,
    private val repository: MusicRepository,
    private val serviceScope: CoroutineScope,
    private val queueStore: PlaybackQueueStore,
    private val onCustomLayoutInvalidated: () -> Unit,
    private val onClientTouchedQueue: () -> Unit = {},
    private val onPendingResumptionState: (PendingResumptionPlaybackState?) -> Unit = {},
    private val onDismissMiniPlayer: () -> Unit = {},
    private val onResumePreviousQueue: () -> Unit = {}
) : MediaLibrarySession.Callback {

    companion object {
        private const val TAG = "ArcAutoLibrary"

        const val ACTION_TOGGLE_FAVORITE = "com.aeswox.arcmusic.auto.TOGGLE_FAVORITE"
        const val ACTION_TOGGLE_SHUFFLE = "com.aeswox.arcmusic.auto.TOGGLE_SHUFFLE"
        const val ACTION_CYCLE_REPEAT = "com.aeswox.arcmusic.auto.CYCLE_REPEAT"
        const val ACTION_DISMISS_MINI_PLAYER = "com.aeswox.arcmusic.player.DISMISS_MINI_PLAYER"
        const val ACTION_RESUME_PREVIOUS_QUEUE = "com.aeswox.arcmusic.player.RESUME_PREVIOUS_QUEUE"

        private const val MAX_SHUFFLE_QUEUE = 200
        private const val MAX_HOME_SECTION_ITEMS = 15
        private const val MAX_RECENT_ITEMS = 50
        private const val MAX_RESUMPTION_ITEMS = 50

        fun buildCustomLayout(
            isFavorite: Boolean,
            shuffleEnabled: Boolean,
            repeatMode: Int
        ): List<CommandButton> {
            val favoriteButton = CommandButton.Builder()
                .setDisplayName(if (isFavorite) "Remove Favorite" else "Favorite")
                .setIconResId(if (isFavorite) R.drawable.ic_auto_favorites else R.drawable.ic_auto_favorite_border)
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
                .build()

            val shuffleButton = CommandButton.Builder()
                .setDisplayName(if (shuffleEnabled) "Shuffle On" else "Shuffle Off")
                .setIconResId(if (shuffleEnabled) R.drawable.ic_auto_shuffle_on else R.drawable.ic_auto_shuffle)
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .build()

            val (repeatLabel, repeatIcon) = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repeat One" to R.drawable.ic_auto_repeat_one
                Player.REPEAT_MODE_ALL -> "Repeat All" to R.drawable.ic_auto_repeat_on
                else -> "Repeat Off" to R.drawable.ic_auto_repeat
            }
            val repeatButton = CommandButton.Builder()
                .setDisplayName(repeatLabel)
                .setIconResId(repeatIcon)
                .setSessionCommand(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
                .build()

            return listOf(favoriteButton, shuffleButton, repeatButton)
        }
    }

    private val pkg = context.packageName

    private fun <T> futureOnIo(
        fallback: () -> T,
        block: suspend () -> T
    ): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        serviceScope.launch(Dispatchers.IO) {
            try {
                future.set(block())
            } catch (e: CancellationException) {
                future.cancel(false)
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Auto library operation failed safely: ${t.message}", t)
                future.set(fallback())
            }
        }
        return future
    }

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val builder = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
            .buildUpon()
            .add(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
            .add(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
            .add(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
        if (controller.packageName == context.packageName) {
            builder
                .add(SessionCommand(ACTION_DISMISS_MINI_PLAYER, Bundle.EMPTY))
                .add(SessionCommand(ACTION_RESUME_PREVIOUS_QUEUE, Bundle.EMPTY))
        }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(builder.build())
            .build()
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putBoolean(AutoMediaCatalog.EXTRAS_KEY_SEARCH_SUPPORTED, true)
        }
        val rootItem = buildRootItem()
        val rootParams = LibraryParams.Builder().setExtras(extras).build()
        return Futures.immediateFuture(LibraryResult.ofItem(rootItem, rootParams))
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = futureOnIo(
        fallback = { LibraryResult.ofItemList(ImmutableList.of(), params) }
    ) {
        val children: List<MediaItem> = when (val target = AutoMediaCatalog.parseAutoMediaId(parentId)) {
            AutoMediaTarget.Root -> buildRootTabs()
            AutoMediaTarget.TabHome -> buildHomeItems()
            AutoMediaTarget.TabAlbums -> buildAlbumItems()
            AutoMediaTarget.TabArtists -> buildArtistItems()
            AutoMediaTarget.TabPlaylists -> buildPlaylistItems()
            AutoMediaTarget.NodeSongs -> {
                repository.getAllTracks().first()
                    .sortedBy { it.title.lowercase() }
                    .map { it.toAutoPlayableMediaItem(AutoMediaCatalog.playFromSongsId(it.id), pkg) }
            }
            AutoMediaTarget.NodeFavorites -> {
                repository.getAllTracks().first()
                    .filter { it.isFavorite }
                    .sortedBy { it.title.lowercase() }
                    .map { it.toAutoPlayableMediaItem(AutoMediaCatalog.playFromFavoritesId(it.id), pkg) }
            }
            AutoMediaTarget.NodeRecent -> {
                repository.getRecentlyPlayedTracks(MAX_RECENT_ITEMS).first()
                    .filter { (it.lastPlayedAt ?: 0L) > 0L }
                    .map { it.toAutoPlayableMediaItem(AutoMediaCatalog.playFromRecentId(it.id), pkg) }
            }
            is AutoMediaTarget.AlbumNode -> {
                sortAlbumTracks(repository.getTracksByAlbum(target.albumTitle).first())
                    .map {
                        it.toAutoPlayableMediaItem(
                            AutoMediaCatalog.playFromAlbumId(target.albumTitle, it.id),
                            pkg
                        )
                    }
            }
            is AutoMediaTarget.ArtistNode -> {
                repository.getTracksByArtist(target.artistName).first()
                    .sortedWith(compareBy<Track>({ it.album.lowercase() }, { it.discNumber ?: 0 }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
                    .map {
                        it.toAutoPlayableMediaItem(
                            AutoMediaCatalog.playFromArtistId(target.artistName, it.id),
                            pkg
                        )
                    }
            }
            is AutoMediaTarget.PlaylistNode -> {
                repository.getTracksForPlaylistById(target.playlistId).first()
                    .map {
                        it.toAutoPlayableMediaItem(
                            AutoMediaCatalog.playFromPlaylistId(target.playlistId, it.id),
                            pkg
                        )
                    }
            }
            else -> emptyList()
        }

        val paged = AutoMediaCatalog.paginateAutoItems(children, page, pageSize)
        LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> = futureOnIo(
        fallback = { LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) }
    ) {
        val item: MediaItem? = when (val target = AutoMediaCatalog.parseAutoMediaId(mediaId)) {
            AutoMediaTarget.Root -> buildRootItem()
            AutoMediaTarget.TabHome,
            AutoMediaTarget.TabAlbums,
            AutoMediaTarget.TabArtists,
            AutoMediaTarget.TabPlaylists -> buildRootTabs().firstOrNull { it.mediaId == mediaId }
            AutoMediaTarget.NodeSongs -> AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.NODE_SONGS_ID,
                title = "All Songs",
                artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_songs),
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            AutoMediaTarget.NodeFavorites -> AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.NODE_FAVORITES_ID,
                title = "Favorites",
                artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_favorites),
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            AutoMediaTarget.NodeRecent -> AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.NODE_RECENT_ID,
                title = "Recently Played",
                artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_recent),
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            AutoMediaTarget.ShuffleAll -> AutoMediaCatalog.buildPlayableActionItem(
                mediaId = AutoMediaCatalog.ACTION_SHUFFLE_ALL_ID,
                title = "Shuffle All",
                artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_shuffle_on),
                singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            is AutoMediaTarget.AlbumNode -> {
                repository.getAlbumById(target.albumTitle).first()?.let { album ->
                    val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_albums)
                    AutoMediaCatalog.buildBrowsableItem(
                        mediaId = mediaId,
                        title = album.title,
                        subtitle = formatAlbumSubtitle(album.artist, album.trackCount),
                        artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                            packageName = pkg,
                            uriString = album.artworkUri,
                            fallbackIconUri = fallback,
                            cacheKey = AutoMediaCatalog.artworkCacheKey("album", album.title)
                        ),
                        mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                        playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
            }
            is AutoMediaTarget.ArtistNode -> {
                repository.getArtistById(target.artistName).first()?.let { artist ->
                    val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_artists)
                    AutoMediaCatalog.buildBrowsableItem(
                        mediaId = mediaId,
                        title = artist.name,
                        artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                            packageName = pkg,
                            uriString = artist.photoUri,
                            fallbackIconUri = fallback,
                            cacheKey = AutoMediaCatalog.artworkCacheKey("artist", artist.name)
                        ),
                        mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                        playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
            }
            is AutoMediaTarget.PlaylistNode -> {
                repository.getAllPlaylists().first().firstOrNull { it.id == target.playlistId }?.let { playlist ->
                    val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_playlists)
                    AutoMediaCatalog.buildBrowsableItem(
                        mediaId = mediaId,
                        title = playlist.name,
                        artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                            packageName = pkg,
                            uriString = playlist.coverArtUri,
                            fallbackIconUri = fallback,
                            cacheKey = AutoMediaCatalog.artworkCacheKey("playlist", playlist.id)
                        ),
                        mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
            }
            is AutoMediaTarget.PlayFromAlbum -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.PlayFromArtist -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.PlayFromPlaylist -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.PlayFromFavorites -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.PlayFromRecent -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.PlayFromSongs -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
            is AutoMediaTarget.RawTrack -> repository.getTrackById(target.trackId)?.toAutoPlayableMediaItem(mediaId, pkg)
        }

        if (item != null) {
            LibraryResult.ofItem(item, null)
        } else {
            LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        onClientTouchedQueue()
        onPendingResumptionState(null)
        // Leave Phone-originated queues completely untouched when URIs are already populated.
        if (mediaItems.isNotEmpty() && mediaItems.all { it.localConfiguration?.uri != null }) {
            return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        }

        val snapshot = mediaItems.toList()
        return futureOnIo(
            fallback = {
                MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
            }
        ) {
            if (snapshot.isEmpty()) {
                return@futureOnIo MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
            }

            val first = snapshot.first()
            val searchQuery = first.requestMetadata.searchQuery?.trim().orEmpty()
            if (snapshot.size == 1 && searchQuery.isNotEmpty()) {
                val resolved = resolveVoiceSearchQueue(searchQuery)
                return@futureOnIo MediaSession.MediaItemsWithStartPosition(resolved, 0, 0L)
            }

            if (snapshot.size == 1) {
                val contextual = resolveContextualQueue(first.mediaId)
                if (contextual != null) {
                    val playbackItems = contextual.items.map { it.toPlaybackMediaItem() }
                    return@futureOnIo MediaSession.MediaItemsWithStartPosition(
                        playbackItems,
                        contextual.startIndex,
                        startPositionMs.coerceAtLeast(0L)
                    )
                }
            }

            val resolvedItems = resolveIndividualMediaItems(snapshot)
            val safeStart = startIndex.coerceIn(0, (resolvedItems.size - 1).coerceAtLeast(0))
            MediaSession.MediaItemsWithStartPosition(
                resolvedItems,
                safeStart,
                startPositionMs.coerceAtLeast(0L)
            )
        }
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>
    ): ListenableFuture<MutableList<MediaItem>> {
        onClientTouchedQueue()
        onPendingResumptionState(null)
        if (mediaItems.isNotEmpty() && mediaItems.all { it.localConfiguration?.uri != null }) {
            return Futures.immediateFuture(mediaItems)
        }
        val snapshot = mediaItems.toList()
        return futureOnIo(
            fallback = { mutableListOf() }
        ) {
            resolveIndividualMediaItems(snapshot).toMutableList()
        }
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> = futureOnIo(
        fallback = { LibraryResult.ofVoid(params) }
    ) {
        val count = performSearchItems(query).size
        session.notifySearchResultChanged(browser, query, count, params)
        LibraryResult.ofVoid(params)
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = futureOnIo(
        fallback = { LibraryResult.ofItemList(ImmutableList.of(), params) }
    ) {
        val results = performSearchItems(query)
        val paged = AutoMediaCatalog.paginateAutoItems(results, page, pageSize)
        LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        onClientTouchedQueue()
        return futureOnIo(
            fallback = { MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L) }
        ) {
            val saved = queueStore.load()
            if (saved != null && saved.trackIds.isNotEmpty()) {
                val tracksById = repository.getTracksByIds(saved.trackIds).associateBy { it.id }
                val resolved = resolveRestoredQueue(
                    saved = saved,
                    tracksById = tracksById,
                    durationOf = { it.durationMs },
                    isAvailable = { it.filePath.isNotBlank() && java.io.File(it.filePath).exists() }
                )
                if (resolved != null && resolved.items.isNotEmpty()) {
                    serviceScope.launch(Dispatchers.Main) {
                        onPendingResumptionState(
                            PendingResumptionPlaybackState(
                                expectedItemCount = resolved.items.size,
                                shuffleOrder = resolved.shuffleOrder,
                                shuffleEnabled = resolved.shuffleEnabled,
                                repeatMode = resolved.repeatMode
                            )
                        )
                    }
                    return@futureOnIo MediaSession.MediaItemsWithStartPosition(
                        resolved.items.map { it.toPlaybackMediaItem() },
                        resolved.startIndex,
                        resolved.startPositionMs
                    )
                }
            }

            val recent = repository.getRecentlyPlayedTracks(MAX_RESUMPTION_ITEMS).first()
                .filter { (it.lastPlayedAt ?: 0L) > 0L }
            val tracks = recent.ifEmpty {
                repository.getAllTracks().first().take(MAX_RESUMPTION_ITEMS)
            }
            MediaSession.MediaItemsWithStartPosition(
                tracks.map { it.toPlaybackMediaItem() },
                0,
                0L
            )
        }
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        val player = session.player
        return when (customCommand.customAction) {
            ACTION_TOGGLE_FAVORITE -> {
                val trackId = player.currentMediaItem?.mediaId
                if (trackId.isNullOrBlank()) {
                    Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                } else {
                    futureOnIo(fallback = { SessionResult(SessionError.ERROR_UNKNOWN) }) {
                        val track = repository.getTrackById(trackId)
                            ?: return@futureOnIo SessionResult(SessionError.ERROR_BAD_VALUE)
                        repository.toggleFavorite(trackId, !track.isFavorite)
                        onCustomLayoutInvalidated()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
            }
            ACTION_TOGGLE_SHUFFLE -> {
                player.shuffleModeEnabled = !player.shuffleModeEnabled
                onCustomLayoutInvalidated()
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_CYCLE_REPEAT -> {
                player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                onCustomLayoutInvalidated()
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_DISMISS_MINI_PLAYER -> {
                onDismissMiniPlayer()
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_RESUME_PREVIOUS_QUEUE -> {
                onResumePreviousQueue()
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            else -> super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    private fun buildRootItem(): MediaItem = AutoMediaCatalog.buildBrowsableItem(
        mediaId = AutoMediaCatalog.ROOT_ID,
        title = "Arc Music",
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
        playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
    )

    private fun buildRootTabs(): List<MediaItem> = listOf(
        AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.TAB_HOME_ID,
            title = "For You",
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_home),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            browsableStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        ),
        AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.TAB_ALBUMS_ID,
            title = "Albums",
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_albums),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
            browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        ),
        AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.TAB_ARTISTS_ID,
            title = "Artists",
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_artists),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
            browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        ),
        AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.TAB_PLAYLISTS_ID,
            title = "Playlists",
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_playlists),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
            browsableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        )
    )

    private suspend fun buildHomeItems(): List<MediaItem> {
        val allTracks = repository.getAllTracks().first()
        val favorites = allTracks.filter { it.isFavorite }.sortedBy { it.title.lowercase() }
        val recent = repository.getRecentlyPlayedTracks(MAX_HOME_SECTION_ITEMS).first()
            .filter { (it.lastPlayedAt ?: 0L) > 0L }

        val items = mutableListOf<MediaItem>()

        // Quick Actions section
        items += AutoMediaCatalog.buildPlayableActionItem(
            mediaId = AutoMediaCatalog.ACTION_SHUFFLE_ALL_ID,
            title = "Shuffle All",
            subtitle = formatSongCount(allTracks.size),
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_shuffle_on),
            singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM,
            groupTitle = "Quick Actions"
        )
        items += AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.NODE_FAVORITES_ID,
            title = "Favorites",
            subtitle = formatSongCount(favorites.size),
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_favorites),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM,
            groupTitle = "Quick Actions"
        )
        items += AutoMediaCatalog.buildBrowsableItem(
            mediaId = AutoMediaCatalog.NODE_SONGS_ID,
            title = "All Songs",
            subtitle = formatSongCount(allTracks.size),
            artworkUri = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_songs),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            singleItemStyle = AutoMediaCatalog.CONTENT_STYLE_CATEGORY_LIST_ITEM,
            groupTitle = "Quick Actions"
        )

        // Recently Played section
        recent.forEach { track ->
            items += track.toAutoPlayableMediaItem(
                contextMediaId = AutoMediaCatalog.playFromRecentId(track.id),
                packageName = pkg,
                groupTitle = "Recently Played"
            )
        }

        // Favorites section
        favorites.take(MAX_HOME_SECTION_ITEMS).forEach { track ->
            items += track.toAutoPlayableMediaItem(
                contextMediaId = AutoMediaCatalog.playFromFavoritesId(track.id),
                packageName = pkg,
                groupTitle = "Favorites"
            )
        }

        return items
    }

    private suspend fun buildAlbumItems(): List<MediaItem> {
        val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_albums)
        return repository.getAllAlbums().first()
            .sortedBy { it.title.lowercase() }
            .map { album ->
                AutoMediaCatalog.buildBrowsableItem(
                    mediaId = AutoMediaCatalog.albumNodeId(album.title),
                    title = album.title.ifBlank { "Unknown Album" },
                    subtitle = formatAlbumSubtitle(album.artist, album.trackCount),
                    artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                        packageName = pkg,
                        uriString = album.artworkUri,
                        fallbackIconUri = fallback,
                        cacheKey = AutoMediaCatalog.artworkCacheKey("album", album.title)
                    ),
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
    }

    private suspend fun buildArtistItems(): List<MediaItem> {
        val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_artists)
        return repository.getAllArtists().first()
            .sortedBy { it.name.lowercase() }
            .map { artist ->
                AutoMediaCatalog.buildBrowsableItem(
                    mediaId = AutoMediaCatalog.artistNodeId(artist.name),
                    title = artist.name.ifBlank { "Unknown Artist" },
                    artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                        packageName = pkg,
                        uriString = artist.photoUri,
                        fallbackIconUri = fallback,
                        cacheKey = AutoMediaCatalog.artworkCacheKey("artist", artist.name)
                    ),
                    mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                    playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
    }

    private suspend fun buildPlaylistItems(): List<MediaItem> {
        val fallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_playlists)
        return repository.getAllPlaylists().first()
            .sortedBy { it.name.lowercase() }
            .map { playlist ->
                AutoMediaCatalog.buildBrowsableItem(
                    mediaId = AutoMediaCatalog.playlistNodeId(playlist.id),
                    title = playlist.name.ifBlank { "Untitled Playlist" },
                    artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                        packageName = pkg,
                        uriString = playlist.coverArtUri,
                        fallbackIconUri = fallback,
                        cacheKey = AutoMediaCatalog.artworkCacheKey("playlist", playlist.id)
                    ),
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    playableStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
    }

    private suspend fun resolveContextualQueue(mediaId: String): QueueWindow<Track>? {
        return when (val target = AutoMediaCatalog.parseAutoMediaId(mediaId)) {
            AutoMediaTarget.ShuffleAll -> {
                val tracks = repository.getAllTracks().first().shuffled().take(MAX_SHUFFLE_QUEUE)
                QueueWindow(tracks, 0)
            }
            is AutoMediaTarget.PlayFromAlbum -> {
                val tracks = sortAlbumTracks(repository.getTracksByAlbum(target.albumTitle).first())
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.PlayFromArtist -> {
                val tracks = repository.getTracksByArtist(target.artistName).first()
                    .sortedWith(compareBy<Track>({ it.album.lowercase() }, { it.discNumber ?: 0 }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.PlayFromPlaylist -> {
                val tracks = repository.getTracksForPlaylistById(target.playlistId).first()
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.PlayFromFavorites -> {
                val tracks = repository.getAllTracks().first()
                    .filter { it.isFavorite }
                    .sortedBy { it.title.lowercase() }
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.PlayFromRecent -> {
                val tracks = repository.getRecentlyPlayedTracks(MAX_RECENT_ITEMS).first()
                    .filter { (it.lastPlayedAt ?: 0L) > 0L }
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.PlayFromSongs -> {
                val tracks = repository.getAllTracks().first().sortedBy { it.title.lowercase() }
                val idx = tracks.indexOfFirst { it.id == target.trackId }
                if (idx >= 0) AutoMediaCatalog.buildQueueWindow(tracks, idx) else null
            }
            is AutoMediaTarget.AlbumNode -> {
                val tracks = sortAlbumTracks(repository.getTracksByAlbum(target.albumTitle).first())
                if (tracks.isNotEmpty()) QueueWindow(tracks, 0) else null
            }
            is AutoMediaTarget.ArtistNode -> {
                val tracks = repository.getTracksByArtist(target.artistName).first()
                    .sortedWith(compareBy<Track>({ it.album.lowercase() }, { it.discNumber ?: 0 }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
                if (tracks.isNotEmpty()) QueueWindow(tracks, 0) else null
            }
            is AutoMediaTarget.PlaylistNode -> {
                val tracks = repository.getTracksForPlaylistById(target.playlistId).first()
                if (tracks.isNotEmpty()) QueueWindow(tracks, 0) else null
            }
            else -> null
        }
    }

    private suspend fun resolveIndividualMediaItems(items: List<MediaItem>): List<MediaItem> {
        val result = mutableListOf<MediaItem>()
        for (item in items) {
            if (item.localConfiguration?.uri != null) {
                result += item
                continue
            }
            val rawId = when (val parsed = AutoMediaCatalog.parseAutoMediaId(item.mediaId)) {
                is AutoMediaTarget.PlayFromAlbum -> parsed.trackId
                is AutoMediaTarget.PlayFromArtist -> parsed.trackId
                is AutoMediaTarget.PlayFromPlaylist -> parsed.trackId
                is AutoMediaTarget.PlayFromFavorites -> parsed.trackId
                is AutoMediaTarget.PlayFromRecent -> parsed.trackId
                is AutoMediaTarget.PlayFromSongs -> parsed.trackId
                is AutoMediaTarget.RawTrack -> parsed.trackId
                else -> null
            }
            if (rawId != null) {
                repository.getTrackById(rawId)?.let { result += it.toPlaybackMediaItem() }
            }
        }
        return result
    }

    private suspend fun resolveVoiceSearchQueue(query: String): List<MediaItem> {
        val allTracks = repository.getAllTracks().first()
        val rankedTracks = AutoMediaCatalog.rankSearchTracks(query, allTracks)
        if (rankedTracks.isNotEmpty()) {
            return rankedTracks.take(50).map { it.toPlaybackMediaItem() }
        }
        val q = query.lowercase()
        val matchedAlbum = repository.getAllAlbums().first()
            .firstOrNull { it.title.contains(q, ignoreCase = true) }
        if (matchedAlbum != null) {
            return sortAlbumTracks(repository.getTracksByAlbum(matchedAlbum.title).first())
                .map { it.toPlaybackMediaItem() }
        }
        val matchedArtist = repository.getAllArtists().first()
            .firstOrNull { it.name.contains(q, ignoreCase = true) }
        if (matchedArtist != null) {
            return repository.getTracksByArtist(matchedArtist.name).first()
                .map { it.toPlaybackMediaItem() }
        }
        val matchedPlaylist = repository.getAllPlaylists().first()
            .firstOrNull { it.name.contains(q, ignoreCase = true) }
        if (matchedPlaylist != null) {
            return repository.getTracksForPlaylistById(matchedPlaylist.id).first()
                .map { it.toPlaybackMediaItem() }
        }
        return emptyList()
    }

    private suspend fun performSearchItems(rawQuery: String): List<MediaItem> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()

        val items = mutableListOf<MediaItem>()

        // Tracks (FTS with safe substring fallback)
        val ftsTracks = runCatching { repository.searchTracks(query).first() }.getOrDefault(emptyList())
        val allTracks = if (ftsTracks.isEmpty()) {
            repository.getAllTracks().first()
        } else {
            ftsTracks
        }
        val rankedTracks = AutoMediaCatalog.rankSearchTracks(query, allTracks)
        rankedTracks.take(25).forEach { track ->
            items += track.toAutoPlayableMediaItem(
                contextMediaId = AutoMediaCatalog.playFromSongsId(track.id),
                packageName = pkg,
                groupTitle = "Songs"
            )
        }

        // Albums
        val albumFallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_albums)
        val albums = runCatching { repository.searchAlbums(query).first() }.getOrDefault(emptyList())
            .ifEmpty {
                repository.getAllAlbums().first().filter {
                    it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true)
                }
            }
        albums.take(10).forEach { album ->
            items += AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.albumNodeId(album.title),
                title = album.title,
                subtitle = formatAlbumSubtitle(album.artist, album.trackCount),
                artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                    packageName = pkg,
                    uriString = album.artworkUri,
                    fallbackIconUri = albumFallback,
                    cacheKey = AutoMediaCatalog.artworkCacheKey("album", album.title)
                ),
                mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                groupTitle = "Albums"
            )
        }

        // Artists
        val artistFallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_artists)
        val artists = runCatching { repository.searchArtists(query).first() }.getOrDefault(emptyList())
            .ifEmpty {
                repository.getAllArtists().first().filter { it.name.contains(query, ignoreCase = true) }
            }
        artists.take(10).forEach { artist ->
            items += AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.artistNodeId(artist.name),
                title = artist.name,
                artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                    packageName = pkg,
                    uriString = artist.photoUri,
                    fallbackIconUri = artistFallback,
                    cacheKey = AutoMediaCatalog.artworkCacheKey("artist", artist.name)
                ),
                mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                groupTitle = "Artists"
            )
        }

        // Playlists
        val playlistFallback = AutoMediaCatalog.resourceIconUri(pkg, R.drawable.ic_auto_playlists)
        val playlists = runCatching { repository.searchPlaylists(query).first() }.getOrDefault(emptyList())
            .ifEmpty {
                repository.getAllPlaylists().first().filter { it.name.contains(query, ignoreCase = true) }
            }
        playlists.take(10).forEach { playlist ->
            items += AutoMediaCatalog.buildBrowsableItem(
                mediaId = AutoMediaCatalog.playlistNodeId(playlist.id),
                title = playlist.name,
                artworkUri = AutoMediaCatalog.resolveAutoArtworkUri(
                    packageName = pkg,
                    uriString = playlist.coverArtUri,
                    fallbackIconUri = playlistFallback,
                    cacheKey = AutoMediaCatalog.artworkCacheKey("playlist", playlist.id)
                ),
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                groupTitle = "Playlists"
            )
        }

        return items
    }

    private fun sortAlbumTracks(tracks: List<Track>): List<Track> =
        tracks.sortedWith(compareBy<Track>({ it.discNumber ?: 0 }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))

    private fun formatSongCount(count: Int): String = if (count == 1) "1 song" else "$count songs"

    private fun formatAlbumSubtitle(artist: String, trackCount: Int): String {
        val cleanArtist = artist.ifBlank { "Unknown Artist" }
        return if (trackCount > 0) "$cleanArtist • ${formatSongCount(trackCount)}" else cleanArtist
    }
}
