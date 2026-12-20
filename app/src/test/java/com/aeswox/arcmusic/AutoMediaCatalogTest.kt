package com.aeswox.arcmusic

import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.TrackSource
import com.aeswox.arcmusic.playback.AutoArtworkRegistry
import com.aeswox.arcmusic.playback.AutoArtworkSource
import com.aeswox.arcmusic.playback.AutoMediaCatalog
import com.aeswox.arcmusic.playback.AutoMediaTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMediaCatalogTest {

    private fun track(
        id: String,
        title: String = "Title $id",
        artist: String = "Artist A",
        album: String = "Album A"
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        albumArtist = artist,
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
        source = TrackSource.LOCAL,
        remoteId = null
    )

    @Test
    fun parseAutoMediaId_roundTripsSpecialCharactersAndUnicode() {
        val specialAlbum = "Title: Deluxe / 日本語 Edition"
        val specialArtist = "AC/DC: Live & Loud"
        val specialPlaylist = "pl:2026/top ★"
        val specialTrackId = "track:99/α"

        assertEquals(
            AutoMediaTarget.AlbumNode(specialAlbum),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.albumNodeId(specialAlbum))
        )
        assertEquals(
            AutoMediaTarget.ArtistNode(specialArtist),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.artistNodeId(specialArtist))
        )
        assertEquals(
            AutoMediaTarget.PlaylistNode(specialPlaylist),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playlistNodeId(specialPlaylist))
        )
        assertEquals(
            AutoMediaTarget.PlayFromAlbum(specialAlbum, specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromAlbumId(specialAlbum, specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.PlayFromArtist(specialArtist, specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromArtistId(specialArtist, specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.PlayFromPlaylist(specialPlaylist, specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromPlaylistId(specialPlaylist, specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.PlayFromFavorites(specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromFavoritesId(specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.PlayFromRecent(specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromRecentId(specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.PlayFromSongs(specialTrackId),
            AutoMediaCatalog.parseAutoMediaId(AutoMediaCatalog.playFromSongsId(specialTrackId))
        )
        assertEquals(
            AutoMediaTarget.RawTrack("42"),
            AutoMediaCatalog.parseAutoMediaId("42")
        )
    }

    @Test
    fun paginateAutoItems_handlesNormalOutOfRangeInvalidAndMaxIntPageSize() {
        val items = (1..250).toList()

        assertEquals((1..50).toList(), AutoMediaCatalog.paginateAutoItems(items, page = 0, pageSize = 50))
        assertEquals((51..100).toList(), AutoMediaCatalog.paginateAutoItems(items, page = 1, pageSize = 50))
        assertEquals(emptyList<Int>(), AutoMediaCatalog.paginateAutoItems(items, page = 5, pageSize = 50))
        assertEquals(emptyList<Int>(), AutoMediaCatalog.paginateAutoItems(items, page = -1, pageSize = 50))
        assertEquals(emptyList<Int>(), AutoMediaCatalog.paginateAutoItems(items, page = 0, pageSize = 0))
        assertEquals(emptyList<Int>(), AutoMediaCatalog.paginateAutoItems(emptyList<Int>(), page = 0, pageSize = 20))

        // Int.MAX_VALUE must be clamped to MAX_AUTO_PAGE_SIZE (100)
        val clamped = AutoMediaCatalog.paginateAutoItems(items, page = 0, pageSize = Int.MAX_VALUE)
        assertEquals(AutoMediaCatalog.MAX_AUTO_PAGE_SIZE, clamped.size)
        assertEquals((1..AutoMediaCatalog.MAX_AUTO_PAGE_SIZE).toList(), clamped)
    }

    @Test
    fun buildQueueWindow_centersWindowNearStartMiddleAndEnd() {
        val items = (0 until 500).toList()

        val nearStart = AutoMediaCatalog.buildQueueWindow(items, targetIndex = 10, maxWindowSize = 300, maxBefore = 50)
        assertEquals(300, nearStart.items.size)
        assertEquals(0, nearStart.items.first())
        assertEquals(10, nearStart.items[nearStart.startIndex])

        val middle = AutoMediaCatalog.buildQueueWindow(items, targetIndex = 200, maxWindowSize = 300, maxBefore = 50)
        assertEquals(300, middle.items.size)
        assertEquals(150, middle.items.first())
        assertEquals(449, middle.items.last())
        assertEquals(200, middle.items[middle.startIndex])

        val nearEnd = AutoMediaCatalog.buildQueueWindow(items, targetIndex = 490, maxWindowSize = 300, maxBefore = 50)
        assertEquals(300, nearEnd.items.size)
        assertEquals(200, nearEnd.items.first())
        assertEquals(499, nearEnd.items.last())
        assertEquals(490, nearEnd.items[nearEnd.startIndex])

        val small = AutoMediaCatalog.buildQueueWindow((0 until 10).toList(), targetIndex = 4, maxWindowSize = 300)
        assertEquals(10, small.items.size)
        assertEquals(4, small.startIndex)

        val empty = AutoMediaCatalog.buildQueueWindow(emptyList<Int>(), targetIndex = 0)
        assertTrue(empty.items.isEmpty())
    }

    @Test
    fun rankSearchTracks_prioritizesExactThenPrefixThenSubstringThenArtist() {
        val exact = track("1", title = "Star", artist = "Other", album = "Misc")
        val prefix = track("2", title = "Starlight", artist = "Other", album = "Misc")
        val titleContains = track("3", title = "Dark Star", artist = "Other", album = "Misc")
        val artistContains = track("4", title = "Morning", artist = "The Star Band", album = "Misc")
        val albumContains = track("5", title = "Night", artist = "Nobody", album = "Red Star")
        val unmatched = track("6", title = "Ocean", artist = "Waves", album = "Blue")

        val ranked = AutoMediaCatalog.rankSearchTracks(
            query = "star",
            candidates = listOf(unmatched, albumContains, artistContains, titleContains, prefix, exact)
        )

        assertEquals(listOf("1", "2", "3", "4", "5"), ranked.map { it.id })
    }

    @Test
    fun autoArtworkRegistry_registersResolvesAndRejectsUnsafeKeys() {
        AutoArtworkRegistry.clear()
        val localKey = AutoMediaCatalog.artworkCacheKey("album", "My Album")
        val proxyKey = AutoMediaCatalog.artworkCacheKey("playlist", "pl-1")
        val embeddedKey = AutoMediaCatalog.artworkCacheKey("track", "42")

        assertTrue(AutoArtworkRegistry.register(localKey, AutoArtworkSource.LocalImageFile("/music/cover.jpg")))
        assertTrue(AutoArtworkRegistry.register(proxyKey, AutoArtworkSource.ContentUriProxy("content://picker/123")))
        assertTrue(AutoArtworkRegistry.register(embeddedKey, AutoArtworkSource.EmbeddedAudioArt("/music/song.flac")))
        assertFalse(AutoArtworkRegistry.register("../bad/key", AutoArtworkSource.LocalImageFile("/etc/passwd")))

        assertEquals(AutoArtworkSource.LocalImageFile("/music/cover.jpg"), AutoArtworkRegistry.resolve(localKey))
        assertEquals(AutoArtworkSource.ContentUriProxy("content://picker/123"), AutoArtworkRegistry.resolve(proxyKey))
        assertEquals(AutoArtworkSource.EmbeddedAudioArt("/music/song.flac"), AutoArtworkRegistry.resolve(embeddedKey))
        assertNull(AutoArtworkRegistry.resolve("missing_key"))
        assertNull(AutoArtworkRegistry.resolve("../bad/key"))
    }

    @Test
    fun formatTrackSubtitle_includesAlbumWhenPresentAndFallsBackCleanly() {
        assertEquals("Artist A • Album A", AutoMediaCatalog.formatTrackSubtitle("Artist A", "Album A"))
        assertEquals("Artist A", AutoMediaCatalog.formatTrackSubtitle("Artist A", ""))
        assertEquals("Unknown Artist • Album A", AutoMediaCatalog.formatTrackSubtitle("", "Album A"))
        assertEquals("Unknown Artist", AutoMediaCatalog.formatTrackSubtitle("", "   "))
    }
}
