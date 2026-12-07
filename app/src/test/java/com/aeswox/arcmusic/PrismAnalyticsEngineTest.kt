package com.aeswox.arcmusic

import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.PlayHistory
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.TrackSource
import com.aeswox.arcmusic.prism.PrismAnalyticsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PrismAnalyticsEngineTest {

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String = "Artist A",
        album: String = "Album 1",
        genre: String = "Dream Pop",
        durationMs: Long = 180_000L,
        codec: String = "flac",
        bitrate: Int = 1_411_000,
        sampleRate: Int = 96_000,
        bitDepth: Int = 24,
        playCount: Int = 0
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        albumArtist = artist,
        albumId = 1L,
        album = album,
        genre = genre,
        composer = null,
        year = 2026,
        trackNumber = 1,
        discNumber = 1,
        durationMs = durationMs,
        filePath = "/music/$id.$codec",
        fileSizeBytes = 30_000_000L,
        bitrate = bitrate,
        codec = codec,
        artworkUri = "content://art/$id",
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        dateAdded = 1_700_000_000_000L,
        dateModified = 1_700_000_000_000L,
        isFavorite = false,
        playCount = playCount,
        lastPlayedAt = null,
        source = TrackSource.LOCAL,
        remoteId = null
    )

    private fun tsFor(year: Int, month: Int, day: Int, hour: Int = 22): Long {
        return Calendar.getInstance().apply {
            set(year, month, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun isDecemberSeason_detectsDecemberCorrectly() {
        assertTrue(PrismAnalyticsEngine.isDecemberSeason(tsFor(2026, Calendar.DECEMBER, 7)))
        assertFalse(PrismAnalyticsEngine.isDecemberSeason(tsFor(2026, Calendar.NOVEMBER, 30)))
        assertFalse(PrismAnalyticsEngine.isDecemberSeason(tsFor(2027, Calendar.JANUARY, 1)))
    }

    @Test
    fun computeReport_emptyLibraryReturnsNoData() {
        val report = PrismAnalyticsEngine.computeReport(
            history = emptyList(),
            tracks = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            year = 2026
        )
        assertFalse(report.hasData)
        assertEquals(0L, report.totalMinutes)
    }

    @Test
    fun computeReport_computesTopTracksUnskippablesDnaAndStreak() {
        val anthem = sampleTrack("t1", "Opal Nights", artist = "Luna", codec = "flac", sampleRate = 96_000, bitDepth = 24)
        val skipped = sampleTrack("t2", "Halfway Song", artist = "Solar", codec = "mp3", bitrate = 320_000, sampleRate = 44_100, bitDepth = 16)
        val steady = sampleTrack("t3", "No Skip Anthem", artist = "Luna", codec = "flac", sampleRate = 44_100, bitDepth = 16)

        val history = listOf(
            // Anthem played 4 times completed across a 3-day streak
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.DECEMBER, 1, 22), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.DECEMBER, 2, 23), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.DECEMBER, 3, 22), playedMs = 175_000L, completed = false, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.DECEMBER, 3, 23), playedMs = 180_000L, completed = true, skipReason = null),
            // Track t3 completed 3 times
            PlayHistory(trackId = "t3", timestamp = tsFor(2026, Calendar.DECEMBER, 3, 22), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t3", timestamp = tsFor(2026, Calendar.DECEMBER, 5, 22), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t3", timestamp = tsFor(2026, Calendar.DECEMBER, 6, 22), playedMs = 180_000L, completed = true, skipReason = null),
            // Track t2 skipped early 3 times
            PlayHistory(trackId = "t2", timestamp = tsFor(2026, Calendar.DECEMBER, 6, 14), playedMs = 20_000L, completed = false, skipReason = null),
            PlayHistory(trackId = "t2", timestamp = tsFor(2026, Calendar.DECEMBER, 6, 15), playedMs = 15_000L, completed = false, skipReason = null),
            PlayHistory(trackId = "t2", timestamp = tsFor(2026, Calendar.DECEMBER, 6, 16), playedMs = 12_000L, completed = false, skipReason = null)
        )

        val report = PrismAnalyticsEngine.computeReport(
            history = history,
            tracks = listOf(anthem, skipped, steady),
            artists = listOf(Artist("a1", "Luna", "content://luna", null)),
            albums = listOf(Album("al1", "Album 1", "Luna", 2026, "content://album1", 10)),
            year = 2026
        )

        assertTrue(report.hasData)
        assertFalse(report.isLifetimeFallback)
        assertEquals(10, report.totalPlays)
        assertEquals("t1", report.topTracks.first().track.id)
        assertEquals("Luna", report.topArtists.first().name)
        assertEquals(3, report.longestStreakDays)
        assertNotNull(report.peakDay)
        // t2 was skipped 100% of the time so it must NOT appear in unskippables
        assertTrue(report.unskippableTracks.any { it.track.id == "t1" })
        assertTrue(report.unskippableTracks.any { it.track.id == "t3" })
        assertFalse(report.unskippableTracks.any { it.track.id == "t2" })
        // 7 lossless plays out of 10 -> 70%
        assertEquals(70, report.audiophileDna.losslessPercent)
        assertEquals("Hi-Res Connoisseur", report.audiophileDna.tierTitle)
        // New yearly moments metrics
        assertEquals(listOf(2026), report.availableYears)
        assertNotNull(report.yearBookends)
        assertEquals("t1", report.yearBookends?.firstTrack?.id)
        assertEquals("t3", report.yearBookends?.lastTrack?.id)
    }

    @Test
    fun computeReport_computesSingleDayObsessionAndYearOverYearDelta() {
        val t1 = sampleTrack("t1", "Repeat Song", artist = "New Crown", durationMs = 180_000L)
        val tOld = sampleTrack("tOld", "Old Favorite", artist = "Old Crown", durationMs = 180_000L)
        val history = listOf(
            // 2025 history (1 play = 3 mins, artist = Old Crown)
            PlayHistory(trackId = "tOld", timestamp = tsFor(2025, Calendar.DECEMBER, 20, 21), playedMs = 180_000L, completed = true, skipReason = null),
            // 2026 history: 4 plays of t1 on May 10 (12 mins -> +300% YoY)
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.MAY, 10, 1), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.MAY, 10, 2), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.MAY, 10, 3), playedMs = 180_000L, completed = true, skipReason = null),
            PlayHistory(trackId = "t1", timestamp = tsFor(2026, Calendar.MAY, 10, 14), playedMs = 180_000L, completed = true, skipReason = null)
        )

        val report = PrismAnalyticsEngine.computeReport(
            history = history,
            tracks = listOf(t1, tOld),
            artists = emptyList(),
            albums = emptyList(),
            year = 2026
        )

        assertEquals(listOf(2026, 2025), report.availableYears)
        assertEquals("t1", report.singleDayObsession?.track?.id)
        assertEquals(4, report.singleDayObsession?.playCount)
        assertEquals("t1", report.afterMidnightTrack?.track?.id)
        assertEquals(3, report.afterMidnightTrack?.playCount)
        assertEquals(2025, report.yearOverYearDelta?.previousYear)
        assertEquals(300, report.yearOverYearDelta?.minutesDeltaPercent)
        assertEquals("Old Crown", report.yearOverYearDelta?.previousTopArtist)
        assertTrue(report.yearOverYearDelta?.newTopArtistCrown == true)
    }

    @Test
    fun computeReport_excludesPreviousYearHistoryAndReturnsEmptyWhenCurrentYearHasNoPlays() {
        val legacyTrack = sampleTrack("legacy1", "Old Favorite", artist = "Classic", playCount = 7, codec = "flac", sampleRate = 44_100, bitDepth = 16)
        val lastYearHistory = listOf(
            PlayHistory(
                trackId = "legacy1",
                timestamp = tsFor(2025, Calendar.DECEMBER, 20, 21),
                playedMs = 180_000L,
                completed = true,
                skipReason = null
            )
        )
        val report = PrismAnalyticsEngine.computeReport(
            history = lastYearHistory,
            tracks = listOf(legacyTrack),
            artists = emptyList(),
            albums = emptyList(),
            year = 2026
        )
        assertFalse(report.hasData)
        assertFalse(report.isLifetimeFallback)
        assertEquals(0, report.totalPlays)
        assertEquals(listOf(2025), report.availableYears)
    }
}
