package com.aeswox.arcmusic.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import com.aeswox.arcmusic.R
import com.aeswox.arcmusic.db.entities.Track
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

object AutoMediaCatalog {
    const val ROOT_ID = "auto_root"
    const val TAB_HOME_ID = "auto_tab_home"
    const val TAB_ALBUMS_ID = "auto_tab_albums"
    const val TAB_ARTISTS_ID = "auto_tab_artists"
    const val TAB_PLAYLISTS_ID = "auto_tab_playlists"

    const val NODE_SONGS_ID = "auto_node_songs"
    const val NODE_FAVORITES_ID = "auto_node_favorites"
    const val NODE_RECENT_ID = "auto_node_recent"
    const val ACTION_SHUFFLE_ALL_ID = "auto_action_shuffle_all"

    const val EXTRAS_KEY_SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
    const val EXTRAS_KEY_IS_EXPLICIT = "android.media.IS_EXPLICIT"
    const val EXTRAS_VALUE_ATTRIBUTE_PRESENT = 1L
    const val EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"
    const val CONTENT_STYLE_CATEGORY_LIST_ITEM = 3
    const val MAX_AUTO_PAGE_SIZE = 100

    private const val PREFIX_ALBUM = "auto_album:"
    private const val PREFIX_ARTIST = "auto_artist:"
    private const val PREFIX_PLAYLIST = "auto_playlist:"

    private const val PREFIX_PLAY_ALBUM = "auto_play_album:"
    private const val PREFIX_PLAY_ARTIST = "auto_play_artist:"
    private const val PREFIX_PLAY_PLAYLIST = "auto_play_playlist:"
    private const val PREFIX_PLAY_FAV = "auto_play_fav:"
    private const val PREFIX_PLAY_RECENT = "auto_play_recent:"
    private const val PREFIX_PLAY_SONGS = "auto_play_songs:"

    fun encodeToken(raw: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

    fun decodeToken(encoded: String): String? = runCatching {
        String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
    }.getOrNull()

    fun albumNodeId(albumTitle: String): String = "$PREFIX_ALBUM${encodeToken(albumTitle)}"
    fun artistNodeId(artistName: String): String = "$PREFIX_ARTIST${encodeToken(artistName)}"
    fun playlistNodeId(playlistId: String): String = "$PREFIX_PLAYLIST${encodeToken(playlistId)}"

    fun playFromAlbumId(albumTitle: String, trackId: String): String =
        "$PREFIX_PLAY_ALBUM${encodeToken(albumTitle)}:${encodeToken(trackId)}"

    fun playFromArtistId(artistName: String, trackId: String): String =
        "$PREFIX_PLAY_ARTIST${encodeToken(artistName)}:${encodeToken(trackId)}"

    fun playFromPlaylistId(playlistId: String, trackId: String): String =
        "$PREFIX_PLAY_PLAYLIST${encodeToken(playlistId)}:${encodeToken(trackId)}"

    fun playFromFavoritesId(trackId: String): String = "$PREFIX_PLAY_FAV${encodeToken(trackId)}"
    fun playFromRecentId(trackId: String): String = "$PREFIX_PLAY_RECENT${encodeToken(trackId)}"
    fun playFromSongsId(trackId: String): String = "$PREFIX_PLAY_SONGS${encodeToken(trackId)}"

    fun parseAutoMediaId(mediaId: String): AutoMediaTarget = when (mediaId) {
        ROOT_ID -> AutoMediaTarget.Root
        TAB_HOME_ID -> AutoMediaTarget.TabHome
        TAB_ALBUMS_ID -> AutoMediaTarget.TabAlbums
        TAB_ARTISTS_ID -> AutoMediaTarget.TabArtists
        TAB_PLAYLISTS_ID -> AutoMediaTarget.TabPlaylists
        NODE_SONGS_ID -> AutoMediaTarget.NodeSongs
        NODE_FAVORITES_ID -> AutoMediaTarget.NodeFavorites
        NODE_RECENT_ID -> AutoMediaTarget.NodeRecent
        ACTION_SHUFFLE_ALL_ID -> AutoMediaTarget.ShuffleAll
        else -> when {
            mediaId.startsWith(PREFIX_ALBUM) ->
                decodeToken(mediaId.removePrefix(PREFIX_ALBUM))
                    ?.let { AutoMediaTarget.AlbumNode(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_ARTIST) ->
                decodeToken(mediaId.removePrefix(PREFIX_ARTIST))
                    ?.let { AutoMediaTarget.ArtistNode(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAYLIST) ->
                decodeToken(mediaId.removePrefix(PREFIX_PLAYLIST))
                    ?.let { AutoMediaTarget.PlaylistNode(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_ALBUM) ->
                parsePair(mediaId.removePrefix(PREFIX_PLAY_ALBUM))
                    ?.let { (album, track) -> AutoMediaTarget.PlayFromAlbum(album, track) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_ARTIST) ->
                parsePair(mediaId.removePrefix(PREFIX_PLAY_ARTIST))
                    ?.let { (artist, track) -> AutoMediaTarget.PlayFromArtist(artist, track) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_PLAYLIST) ->
                parsePair(mediaId.removePrefix(PREFIX_PLAY_PLAYLIST))
                    ?.let { (playlist, track) -> AutoMediaTarget.PlayFromPlaylist(playlist, track) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_FAV) ->
                decodeToken(mediaId.removePrefix(PREFIX_PLAY_FAV))
                    ?.let { AutoMediaTarget.PlayFromFavorites(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_RECENT) ->
                decodeToken(mediaId.removePrefix(PREFIX_PLAY_RECENT))
                    ?.let { AutoMediaTarget.PlayFromRecent(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            mediaId.startsWith(PREFIX_PLAY_SONGS) ->
                decodeToken(mediaId.removePrefix(PREFIX_PLAY_SONGS))
                    ?.let { AutoMediaTarget.PlayFromSongs(it) }
                    ?: AutoMediaTarget.RawTrack(mediaId)

            else -> AutoMediaTarget.RawTrack(mediaId)
        }
    }

    private fun parsePair(remainder: String): Pair<String, String>? {
        val sep = remainder.indexOf(':')
        if (sep <= 0 || sep >= remainder.lastIndex) return null
        val first = decodeToken(remainder.substring(0, sep)) ?: return null
        val second = decodeToken(remainder.substring(sep + 1)) ?: return null
        return first to second
    }

    fun <T> paginateAutoItems(
        items: List<T>,
        page: Int,
        pageSize: Int,
        maxPageSize: Int = MAX_AUTO_PAGE_SIZE
    ): List<T> {
        if (items.isEmpty() || page < 0 || pageSize <= 0 || maxPageSize <= 0) return emptyList()
        val effectivePageSize = pageSize.coerceAtMost(maxPageSize)
        val startLong = page.toLong() * effectivePageSize.toLong()
        if (startLong >= items.size.toLong()) return emptyList()
        val start = startLong.toInt()
        val end = (startLong + effectivePageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(start, end)
    }

    fun <T> buildQueueWindow(
        sourceList: List<T>,
        targetIndex: Int,
        maxWindowSize: Int = 300,
        maxBefore: Int = 50
    ): QueueWindow<T> {
        if (sourceList.isEmpty()) return QueueWindow(emptyList(), 0)
        val safeTarget = targetIndex.coerceIn(0, sourceList.lastIndex)
        val safeWindow = maxWindowSize.coerceAtLeast(1)
        if (sourceList.size <= safeWindow) {
            return QueueWindow(sourceList, safeTarget)
        }
        val safeBefore = maxBefore.coerceIn(0, safeWindow - 1)
        var start = (safeTarget - safeBefore).coerceAtLeast(0)
        var end = start + safeWindow
        if (end > sourceList.size) {
            end = sourceList.size
            start = (end - safeWindow).coerceAtLeast(0)
        }
        return QueueWindow(sourceList.subList(start, end), safeTarget - start)
    }

    fun rankSearchTracks(query: String, candidates: List<Track>): List<Track> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return candidates
        return candidates
            .mapNotNull { track ->
                val title = track.title.lowercase()
                val artist = track.artist.lowercase()
                val album = track.album.lowercase()
                val score = when {
                    title == q -> 0
                    title.startsWith(q) -> 1
                    title.contains(q) -> 2
                    artist == q -> 3
                    artist.startsWith(q) -> 4
                    artist.contains(q) -> 5
                    album.contains(q) -> 6
                    else -> return@mapNotNull null
                }
                score to track
            }
            .sortedWith(compareBy<Pair<Int, Track>> { it.first }.thenBy { it.second.title.lowercase() })
            .map { it.second }
    }

    fun resourceIconUri(packageName: String, @DrawableRes resId: Int): Uri =
        Uri.parse("android.resource://$packageName/$resId")

    fun formatTrackSubtitle(artist: String, album: String): String {
        val cleanArtist = artist.ifBlank { "Unknown Artist" }
        val cleanAlbum = album.trim()
        return if (cleanAlbum.isNotEmpty()) "$cleanArtist • $cleanAlbum" else cleanArtist
    }

    fun artworkCacheKey(prefix: String, raw: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        val hex = buildString(24) {
            for (i in 0 until 12) {
                val v = digest[i].toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
        return "${prefix}_$hex"
    }

    fun safeArtworkUri(uriString: String?, fallbackIconUri: Uri): Uri {
        if (uriString.isNullOrBlank()) return fallbackIconUri
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return fallbackIconUri
        val scheme = parsed.scheme?.lowercase() ?: return fallbackIconUri
        return when (scheme) {
            "content", "https", "http", "android.resource" -> parsed
            else -> fallbackIconUri
        }
    }

    /**
     * Resolves an artwork URI readable across processes by Android Auto:
     * - `https://`, `http://`, `android.resource://`, and `content://media/...` are passed through directly.
     * - `file://` paths (or bare `/...` paths) are proxied via [AutoArtworkProvider].
     * - Other `content://` URIs (e.g. user-picked playlist covers) are proxied via [AutoArtworkProvider].
     * - Missing URIs with [audioFilePathForEmbedded] extract embedded cover art on demand.
     */
    fun resolveAutoArtworkUri(
        packageName: String,
        uriString: String?,
        fallbackIconUri: Uri,
        cacheKey: String,
        audioFilePathForEmbedded: String? = null
    ): Uri {
        if (!uriString.isNullOrBlank()) {
            val trimmed = uriString.trim()
            if (trimmed.startsWith("/")) {
                return AutoArtworkRegistry.registerAndBuildUri(
                    packageName,
                    cacheKey,
                    AutoArtworkSource.LocalImageFile(trimmed)
                ) ?: fallbackIconUri
            }
            val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
            if (parsed != null) {
                when (parsed.scheme?.lowercase()) {
                    "https", "http", "android.resource" -> return parsed
                    "content" -> {
                        val authority = parsed.authority?.lowercase().orEmpty()
                        return if (authority == "media") {
                            parsed
                        } else {
                            AutoArtworkRegistry.registerAndBuildUri(
                                packageName,
                                cacheKey,
                                AutoArtworkSource.ContentUriProxy(trimmed)
                            ) ?: fallbackIconUri
                        }
                    }
                    "file" -> {
                        val filePath = parsed.path
                        if (!filePath.isNullOrBlank()) {
                            return AutoArtworkRegistry.registerAndBuildUri(
                                packageName,
                                cacheKey,
                                AutoArtworkSource.LocalImageFile(filePath)
                            ) ?: fallbackIconUri
                        }
                    }
                }
            }
        }
        if (!audioFilePathForEmbedded.isNullOrBlank()) {
            return AutoArtworkRegistry.registerAndBuildUri(
                packageName,
                cacheKey,
                AutoArtworkSource.EmbeddedAudioArt(audioFilePathForEmbedded)
            ) ?: fallbackIconUri
        }
        return fallbackIconUri
    }

    fun buildBrowsableItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        browsableStyle: Int? = null,
        playableStyle: Int? = null,
        singleItemStyle: Int? = null,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            if (browsableStyle != null) {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, browsableStyle)
            }
            if (playableStyle != null) {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, playableStyle)
            }
            if (singleItemStyle != null) {
                putInt(EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, singleItemStyle)
            }
            if (!groupTitle.isNullOrBlank()) {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .apply {
                if (!subtitle.isNullOrBlank()) setSubtitle(subtitle)
                if (artworkUri != null) setArtworkUri(artworkUri)
            }
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    fun buildPlayableActionItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        singleItemStyle: Int? = null,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            if (singleItemStyle != null) {
                putInt(EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, singleItemStyle)
            }
            if (!groupTitle.isNullOrBlank()) {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .apply {
                if (!subtitle.isNullOrBlank()) setSubtitle(subtitle)
                if (artworkUri != null) setArtworkUri(artworkUri)
            }
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    fun Track.toAutoPlayableMediaItem(
        contextMediaId: String,
        packageName: String,
        groupTitle: String? = null
    ): MediaItem {
        val fallback = resourceIconUri(packageName, R.drawable.ic_auto_songs)
        val extras = Bundle().apply {
            putLong("durationMs", durationMs)
            if (isExplicit == true) {
                putLong(EXTRAS_KEY_IS_EXPLICIT, EXTRAS_VALUE_ATTRIBUTE_PRESENT)
            }
            if (!groupTitle.isNullOrBlank()) {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
            }
        }
        val resolvedArt = resolveAutoArtworkUri(
            packageName = packageName,
            uriString = artworkUri,
            fallbackIconUri = fallback,
            cacheKey = artworkCacheKey("track", id),
            audioFilePathForEmbedded = filePath
        )
        val metadata = MediaMetadata.Builder()
            .setTitle(title.ifBlank { "Unknown Title" })
            .setArtist(artist.ifBlank { "Unknown Artist" })
            .setAlbumTitle(album)
            .setSubtitle(formatTrackSubtitle(artist, album))
            .apply {
                if ((trackNumber ?: 0) > 0) setTrackNumber(trackNumber)
                if ((year ?: 0) > 0) setReleaseYear(year)
            }
            .setArtworkUri(resolvedArt)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(contextMediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    fun Track.toPlaybackMediaItem(): MediaItem {
        val artwork = artworkUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val extras = Bundle().apply {
            putLong("durationMs", durationMs)
            if (isExplicit == true) {
                putLong(EXTRAS_KEY_IS_EXPLICIT, EXTRAS_VALUE_ATTRIBUTE_PRESENT)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply {
                if ((trackNumber ?: 0) > 0) setTrackNumber(trackNumber)
                if ((year ?: 0) > 0) setReleaseYear(year)
            }
            .setArtworkUri(artwork)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setUri(Uri.fromFile(File(filePath)))
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }
}

data class QueueWindow<T>(val items: List<T>, val startIndex: Int)

sealed class AutoMediaTarget {
    data object Root : AutoMediaTarget()
    data object TabHome : AutoMediaTarget()
    data object TabAlbums : AutoMediaTarget()
    data object TabArtists : AutoMediaTarget()
    data object TabPlaylists : AutoMediaTarget()
    data object NodeSongs : AutoMediaTarget()
    data object NodeFavorites : AutoMediaTarget()
    data object NodeRecent : AutoMediaTarget()
    data object ShuffleAll : AutoMediaTarget()
    data class AlbumNode(val albumTitle: String) : AutoMediaTarget()
    data class ArtistNode(val artistName: String) : AutoMediaTarget()
    data class PlaylistNode(val playlistId: String) : AutoMediaTarget()
    data class PlayFromAlbum(val albumTitle: String, val trackId: String) : AutoMediaTarget()
    data class PlayFromArtist(val artistName: String, val trackId: String) : AutoMediaTarget()
    data class PlayFromPlaylist(val playlistId: String, val trackId: String) : AutoMediaTarget()
    data class PlayFromFavorites(val trackId: String) : AutoMediaTarget()
    data class PlayFromRecent(val trackId: String) : AutoMediaTarget()
    data class PlayFromSongs(val trackId: String) : AutoMediaTarget()
    data class RawTrack(val trackId: String) : AutoMediaTarget()
}
