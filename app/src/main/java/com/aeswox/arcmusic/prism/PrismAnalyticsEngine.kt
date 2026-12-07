package com.aeswox.arcmusic.prism

import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.PlayHistory
import com.aeswox.arcmusic.db.entities.Track
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

data class PrismTopTrack(
    val track: Track,
    val playCount: Int,
    val totalMinutes: Long,
    val completionRate: Float
)

data class PrismTopArtist(
    val name: String,
    val photoUri: String?,
    val totalMinutes: Long,
    val playCount: Int,
    val sharePercent: Int
)

data class PrismTopAlbum(
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val totalMinutes: Long,
    val playCount: Int
)

data class PrismGenreStat(
    val name: String,
    val minutes: Long,
    val sharePercent: Int
)

data class PrismAudiophileDna(
    val losslessPercent: Int = 0,
    val hiResPercent: Int = 0,
    val atmosPercent: Int = 0,
    val topFormat: String = "AAC",
    val avgBitrateKbps: Int = 0,
    val maxSampleRateHz: Int = 0,
    val tierTitle: String = "Sonic Explorer",
    val tierBlurb: String = "You follow the song first, wherever the music lives."
)

data class PrismPersonality(
    val id: String = "free_spirit",
    val title: String = "The Free Spirit",
    val blurb: String = "Your listening has no schedule — music fits into every corner of your day.",
    val peakHourLabel: String = "8 PM",
    val peakHour: Int = 20
)

data class PrismPeakDay(
    val formattedDate: String,
    val minutes: Long,
    val plays: Int
)

data class PrismSingleDayObsession(
    val track: Track,
    val formattedDate: String,
    val playCount: Int
)

data class PrismAfterMidnightTrack(
    val track: Track,
    val playCount: Int
)

data class PrismYearBookends(
    val firstTrack: Track,
    val firstDate: String,
    val lastTrack: Track,
    val lastDate: String
)

data class PrismYearDelta(
    val previousYear: Int,
    val minutesDeltaPercent: Int,
    val previousTopArtist: String?,
    val newTopArtistCrown: Boolean
)

data class ArcPrismReport(
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val isLifetimeFallback: Boolean = false,
    val hasData: Boolean = false,
    val totalMinutes: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<PrismTopTrack> = emptyList(),
    val topArtists: List<PrismTopArtist> = emptyList(),
    val unskippableTracks: List<PrismTopTrack> = emptyList(),
    val topAlbums: List<PrismTopAlbum> = emptyList(),
    val topGenres: List<PrismGenreStat> = emptyList(),
    val audiophileDna: PrismAudiophileDna = PrismAudiophileDna(),
    val personality: PrismPersonality = PrismPersonality(),
    val minutesByHour: List<Long> = List(24) { 0L },
    val longestStreakDays: Int = 0,
    val peakDay: PrismPeakDay? = null,
    val peakMonthName: String? = null,
    val peakMonthMinutes: Long = 0L,
    val availableYears: List<Int> = emptyList(),
    val singleDayObsession: PrismSingleDayObsession? = null,
    val afterMidnightTrack: PrismAfterMidnightTrack? = null,
    val yearBookends: PrismYearBookends? = null,
    val yearOverYearDelta: PrismYearDelta? = null
)

object PrismAnalyticsEngine {

    fun isDecemberSeason(nowMs: Long = System.currentTimeMillis()): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return cal.get(Calendar.MONTH) == Calendar.DECEMBER
    }

    fun computeReport(
        history: List<PlayHistory>,
        tracks: List<Track>,
        artists: List<Artist>,
        albums: List<Album>,
        year: Int = Calendar.getInstance().get(Calendar.YEAR)
    ): ArcPrismReport {
        if (tracks.isEmpty()) {
            return ArcPrismReport(year = year, hasData = false)
        }

        val trackById = tracks.associateBy { it.id }

        val cal = Calendar.getInstance()
        cal.set(year, Calendar.JANUARY, 1, 0, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val yearStartMs = cal.timeInMillis
        cal.add(Calendar.YEAR, 1)
        val yearEndExclusiveMs = cal.timeInMillis

        val validFullHistory = history.filter { trackById.containsKey(it.trackId) }
        val availableYears = validFullHistory
            .map { ph ->
                cal.timeInMillis = ph.timestamp
                cal.get(Calendar.YEAR)
            }
            .distinct()
            .sortedDescending()

        val sourceHistory = validFullHistory.filter { it.timestamp in yearStartMs until yearEndExclusiveMs }

        if (sourceHistory.isEmpty()) {
            return ArcPrismReport(
                year = year,
                isLifetimeFallback = false,
                hasData = false,
                availableYears = availableYears
            )
        }

        val totalMs = sourceHistory.sumOf { ph ->
            effectivePlayedMs(ph, trackById[ph.trackId])
        }
        val totalMinutes = (totalMs / 60_000L).coerceAtLeast(if (totalMs > 0L) 1L else 0L)
        val totalPlays = sourceHistory.size

        // Group tracks
        data class TrackAcc(
            var ms: Long = 0L,
            var plays: Int = 0,
            var completedPlays: Int = 0
        )

        val trackAccMap = HashMap<String, TrackAcc>()
        val artistMsMap = HashMap<String, Long>()
        val artistPlaysMap = HashMap<String, Int>()
        val albumMsMap = HashMap<String, Long>()
        val albumPlaysMap = HashMap<String, Int>()
        val genreMsMap = HashMap<String, Long>()
        val msByHour = LongArray(24)
        val msByDay = HashMap<Long, Pair<Long, Int>>()
        val msByMonth = HashMap<Int, Long>()
        val activeEpochDays = HashSet<Long>()
        val playsByTrackDay = HashMap<Pair<String, Long>, Int>()
        val afterMidnightPlays = HashMap<String, Int>()
        var earliestPlay: PlayHistory? = null
        var latestPlay: PlayHistory? = null

        val dayFormat = SimpleDateFormat("MMM d", Locale.getDefault())
        val monthFormat = SimpleDateFormat("MMMM", Locale.getDefault())

        sourceHistory.forEach { ph ->
            val track = trackById[ph.trackId] ?: return@forEach
            val playedMs = effectivePlayedMs(ph, track)

            val tAcc = trackAccMap.getOrPut(track.id) { TrackAcc() }
            tAcc.ms += playedMs
            tAcc.plays += 1
            if (isPlayCompleted(ph, track)) {
                tAcc.completedPlays += 1
            }

            val artistName = track.artist.trim()
            if (artistName.isNotEmpty() && !artistName.equals("Unknown Artist", ignoreCase = true)) {
                artistMsMap[artistName] = (artistMsMap[artistName] ?: 0L) + playedMs
                artistPlaysMap[artistName] = (artistPlaysMap[artistName] ?: 0) + 1
            }

            val albumTitle = track.album.trim()
            if (albumTitle.isNotEmpty() && !albumTitle.equals("Unknown Album", ignoreCase = true)) {
                albumMsMap[albumTitle] = (albumMsMap[albumTitle] ?: 0L) + playedMs
                albumPlaysMap[albumTitle] = (albumPlaysMap[albumTitle] ?: 0) + 1
            }

            val genreRaw = track.genre?.trim()
            if (!genreRaw.isNullOrEmpty()) {
                genreRaw.split(",", "/", ";", "\\")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { g ->
                        genreMsMap[g] = (genreMsMap[g] ?: 0L) + playedMs
                    }
            }

            cal.timeInMillis = ph.timestamp
            val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
            msByHour[hour] += playedMs

            val month = cal.get(Calendar.MONTH)
            msByMonth[month] = (msByMonth[month] ?: 0L) + playedMs

            // Local midnight timestamp for day totals and streak calculation
            val offsetMs = (cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)).toLong()
            val epochDay = (ph.timestamp + offsetMs) / 86_400_000L
            activeEpochDays.add(epochDay)

            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val dayStart = cal.timeInMillis
            val existingDay = msByDay[dayStart] ?: (0L to 0)
            msByDay[dayStart] = (existingDay.first + playedMs) to (existingDay.second + 1)

            val trackDayKey = track.id to dayStart
            playsByTrackDay[trackDayKey] = (playsByTrackDay[trackDayKey] ?: 0) + 1

            if (hour in 0..4) {
                afterMidnightPlays[track.id] = (afterMidnightPlays[track.id] ?: 0) + 1
            }

            if (earliestPlay == null || ph.timestamp < earliestPlay!!.timestamp) {
                earliestPlay = ph
            }
            if (latestPlay == null || ph.timestamp > latestPlay!!.timestamp) {
                latestPlay = ph
            }
        }

        val allTrackStats = trackAccMap.mapNotNull { (trackId, acc) ->
            val track = trackById[trackId] ?: return@mapNotNull null
            val completionRate = if (acc.plays > 0) (acc.completedPlays.toFloat() / acc.plays.toFloat()).coerceIn(0f, 1f) else 0f
            PrismTopTrack(
                track = track,
                playCount = acc.plays,
                totalMinutes = (acc.ms / 60_000L).coerceAtLeast(if (acc.ms > 0L) 1L else 0L),
                completionRate = completionRate
            )
        }

        val topTracks = allTrackStats
            .sortedWith(
                compareByDescending<PrismTopTrack> { it.playCount }
                    .thenByDescending { it.totalMinutes }
                    .thenBy { it.track.title }
            )
            .take(5)

        val highPlayUnskippables = allTrackStats
            .filter { it.playCount >= 3 && it.completionRate >= 0.85f }
            .sortedWith(
                compareByDescending<PrismTopTrack> { it.completionRate }
                    .thenByDescending { it.playCount }
                    .thenByDescending { it.totalMinutes }
            )
            .take(5)

        val unskippableTracks = if (highPlayUnskippables.isNotEmpty()) {
            highPlayUnskippables
        } else {
            allTrackStats
                .filter { it.playCount >= 2 && it.completionRate >= 0.85f }
                .sortedWith(
                    compareByDescending<PrismTopTrack> { it.completionRate }
                        .thenByDescending { it.playCount }
                        .thenByDescending { it.totalMinutes }
                )
                .take(5)
        }

        val totalArtistMs = artistMsMap.values.sum().coerceAtLeast(1L)
        val artistLookup = artists.associateBy { it.name.lowercase(Locale.ROOT) }
        val topArtists = artistMsMap.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenByDescending { artistPlaysMap[it.key] ?: 0 }
            )
            .take(5)
            .map { (name, ms) ->
                val entity = artistLookup[name.lowercase(Locale.ROOT)]
                val fallbackArt = topTracks.firstOrNull { it.track.artist.equals(name, ignoreCase = true) }?.track?.artworkUri
                PrismTopArtist(
                    name = name,
                    photoUri = entity?.photoUri ?: fallbackArt,
                    totalMinutes = (ms / 60_000L).coerceAtLeast(if (ms > 0L) 1L else 0L),
                    playCount = artistPlaysMap[name] ?: 0,
                    sharePercent = ((ms * 100.0) / totalArtistMs).roundToInt().coerceIn(1, 100)
                )
            }

        val albumLookup = albums.associateBy { it.title.lowercase(Locale.ROOT) }
        val topAlbums = albumMsMap.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenByDescending { albumPlaysMap[it.key] ?: 0 }
            )
            .take(4)
            .map { (title, ms) ->
                val entity = albumLookup[title.lowercase(Locale.ROOT)]
                val sampleTrack = tracks.firstOrNull { it.album.equals(title, ignoreCase = true) }
                PrismTopAlbum(
                    title = title,
                    artist = entity?.artist ?: sampleTrack?.artist ?: "Unknown Artist",
                    artworkUri = entity?.artworkUri ?: sampleTrack?.artworkUri
                        ?: sampleTrack?.albumId?.let { "content://media/external/audio/albumart/$it" },
                    totalMinutes = (ms / 60_000L).coerceAtLeast(if (ms > 0L) 1L else 0L),
                    playCount = albumPlaysMap[title] ?: 0
                )
            }

        val totalGenreMs = genreMsMap.values.sum().coerceAtLeast(1L)
        val topGenres = genreMsMap.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { (name, ms) ->
                PrismGenreStat(
                    name = name,
                    minutes = (ms / 60_000L).coerceAtLeast(if (ms > 0L) 1L else 0L),
                    sharePercent = ((ms * 100.0) / totalGenreMs).roundToInt().coerceIn(1, 100)
                )
            }

        val playedTracksForDna = sourceHistory.mapNotNull { trackById[it.trackId] }
        val audiophileDna = computeAudiophileDna(playedTracksForDna)
        val minutesByHourList = msByHour.map { it / 60_000L }
        val personality = computePersonality(msByHour)
        val longestStreakDays = computeLongestStreak(activeEpochDays)

        val bestDayEntry = msByDay.maxByOrNull { it.value.first }
        val peakDay = bestDayEntry?.let { (dayMs, pair) ->
            val mins = (pair.first / 60_000L).coerceAtLeast(if (pair.first > 0L) 1L else 0L)
            PrismPeakDay(
                formattedDate = dayFormat.format(dayMs),
                minutes = mins,
                plays = pair.second
            )
        }

        val bestMonthEntry = msByMonth.maxByOrNull { it.value }
        val peakMonthName = bestMonthEntry?.let { (monthIdx, _) ->
            cal.set(Calendar.MONTH, monthIdx)
            cal.set(Calendar.DAY_OF_MONTH, 15)
            monthFormat.format(cal.timeInMillis)
        }
        val peakMonthMinutes = bestMonthEntry?.let {
            (it.value / 60_000L).coerceAtLeast(if (it.value > 0L) 1L else 0L)
        } ?: 0L

        val obsessionEntry = playsByTrackDay.maxByOrNull { it.value }
        val singleDayObsession = obsessionEntry?.takeIf { it.value >= 3 }?.let { (key, count) ->
            val t = trackById[key.first] ?: return@let null
            PrismSingleDayObsession(
                track = t,
                formattedDate = dayFormat.format(key.second),
                playCount = count
            )
        }

        val midnightEntry = afterMidnightPlays.maxByOrNull { it.value }
        val afterMidnightTrack = midnightEntry?.takeIf { it.value >= 2 }?.let { (trackId, count) ->
            val t = trackById[trackId] ?: return@let null
            PrismAfterMidnightTrack(track = t, playCount = count)
        }

        val yearBookends = if (earliestPlay != null && latestPlay != null) {
            val firstT = trackById[earliestPlay!!.trackId]
            val lastT = trackById[latestPlay!!.trackId]
            if (firstT != null && lastT != null) {
                PrismYearBookends(
                    firstTrack = firstT,
                    firstDate = dayFormat.format(earliestPlay!!.timestamp),
                    lastTrack = lastT,
                    lastDate = dayFormat.format(latestPlay!!.timestamp)
                )
            } else null
        } else null

        // Year-over-Year delta against (year - 1) if previous year history exists
        cal.set(year - 1, Calendar.JANUARY, 1, 0, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val prevStartMs = cal.timeInMillis
        val prevHistory = validFullHistory.filter { it.timestamp in prevStartMs until yearStartMs }
        val yearOverYearDelta = if (prevHistory.isNotEmpty()) {
            val prevTotalMs = prevHistory.sumOf { ph -> effectivePlayedMs(ph, trackById[ph.trackId]) }
            val prevMinutes = (prevTotalMs / 60_000L).coerceAtLeast(1L)
            val deltaPct = (((totalMinutes - prevMinutes) * 100.0) / prevMinutes.toDouble()).roundToInt()

            val prevArtistMs = HashMap<String, Long>()
            prevHistory.forEach { ph ->
                val t = trackById[ph.trackId] ?: return@forEach
                val a = t.artist.trim()
                if (a.isNotEmpty() && !a.equals("Unknown Artist", ignoreCase = true)) {
                    prevArtistMs[a] = (prevArtistMs[a] ?: 0L) + effectivePlayedMs(ph, t)
                }
            }
            val prevTopArtist = prevArtistMs.maxByOrNull { it.value }?.key
            val currentTopArtist = topArtists.firstOrNull()?.name
            val newCrown = prevTopArtist != null &&
                currentTopArtist != null &&
                !prevTopArtist.equals(currentTopArtist, ignoreCase = true)

            PrismYearDelta(
                previousYear = year - 1,
                minutesDeltaPercent = deltaPct,
                previousTopArtist = prevTopArtist,
                newTopArtistCrown = newCrown
            )
        } else null

        return ArcPrismReport(
            year = year,
            isLifetimeFallback = false,
            hasData = true,
            totalMinutes = totalMinutes,
            totalPlays = totalPlays,
            uniqueTracks = trackAccMap.size,
            uniqueArtists = artistMsMap.size,
            topTracks = topTracks,
            topArtists = topArtists,
            unskippableTracks = unskippableTracks,
            topAlbums = topAlbums,
            topGenres = topGenres,
            audiophileDna = audiophileDna,
            personality = personality,
            minutesByHour = minutesByHourList,
            longestStreakDays = longestStreakDays,
            peakDay = peakDay,
            peakMonthName = peakMonthName,
            peakMonthMinutes = peakMonthMinutes,
            availableYears = availableYears,
            singleDayObsession = singleDayObsession,
            afterMidnightTrack = afterMidnightTrack,
            yearBookends = yearBookends,
            yearOverYearDelta = yearOverYearDelta
        )
    }

    private fun effectivePlayedMs(ph: PlayHistory, track: Track?): Long {
        return when {
            ph.playedMs > 0L -> ph.playedMs
            ph.playedMs == -1L -> 0L
            else -> track?.durationMs?.coerceAtLeast(0L) ?: 0L
        }
    }

    private fun isPlayCompleted(ph: PlayHistory, track: Track): Boolean {
        if (ph.completed) return true
        return ph.playedMs > 0L && track.durationMs > 0L && ph.playedMs >= (track.durationMs * 0.85).toLong()
    }

    private fun computeAudiophileDna(playedTracks: List<Track>): PrismAudiophileDna {
        if (playedTracks.isEmpty()) return PrismAudiophileDna()

        var losslessCount = 0
        var hiResCount = 0
        var atmosCount = 0
        val formatCounts = HashMap<String, Int>()
        var bitrateSum = 0L
        var bitrateCount = 0
        var maxSampleRate = 0

        playedTracks.forEach { t ->
            val codecLower = t.codec?.lowercase(Locale.ROOT) ?: ""
            val pathLower = t.filePath.lowercase(Locale.ROOT)

            val isAtmos = codecLower.contains("atmos") ||
                codecLower.contains("eac3") ||
                codecLower.contains("ac3") ||
                codecLower.contains("ec-3") ||
                pathLower.endsWith(".eac3") ||
                pathLower.endsWith(".ac3")

            val isLossless = listOf("flac", "alac", "wav", "ape", "dsd")
                .any { codecLower.contains(it) || pathLower.endsWith(".$it") }

            val sr = t.sampleRate ?: 0
            val bd = t.bitDepth ?: 0
            val isHiRes = isLossless && (sr > 48_000 || bd > 16)

            if (isAtmos) atmosCount++
            if (isLossless) losslessCount++
            if (isHiRes) hiResCount++

            if (sr > maxSampleRate) maxSampleRate = sr
            val br = t.bitrate ?: 0
            if (br > 0) {
                bitrateSum += (br / 1000).coerceAtLeast(1)
                bitrateCount++
            }

            val formatLabel = when {
                isAtmos -> "Dolby Atmos"
                codecLower.contains("flac") || pathLower.endsWith(".flac") -> "FLAC"
                codecLower.contains("alac") || pathLower.endsWith(".m4a") && isLossless -> "ALAC"
                codecLower.contains("wav") || pathLower.endsWith(".wav") -> "WAV"
                codecLower.contains("dsd") || pathLower.endsWith(".dsf") -> "DSD"
                codecLower.contains("opus") || pathLower.endsWith(".opus") -> "OPUS"
                codecLower.contains("aac") || pathLower.endsWith(".m4a") || pathLower.endsWith(".aac") -> "AAC"
                codecLower.contains("mp3") || codecLower.contains("mpeg") || pathLower.endsWith(".mp3") -> "MP3"
                codecLower.isNotBlank() -> codecLower.uppercase(Locale.ROOT).take(8)
                else -> pathLower.substringAfterLast('.', "AUDIO").uppercase(Locale.ROOT).take(6)
            }
            formatCounts[formatLabel] = (formatCounts[formatLabel] ?: 0) + 1
        }

        val total = playedTracks.size.toDouble()
        val losslessPct = ((losslessCount * 100.0) / total).roundToInt().coerceIn(0, 100)
        val hiResPct = ((hiResCount * 100.0) / total).roundToInt().coerceIn(0, 100)
        val atmosPct = ((atmosCount * 100.0) / total).roundToInt().coerceIn(0, 100)
        val avgBitrate = if (bitrateCount > 0) (bitrateSum / bitrateCount).toInt() else 0
        val topFormat = formatCounts.maxByOrNull { it.value }?.key ?: "AUDIO"

        val (tierTitle, tierBlurb) = when {
            hiResPct >= 30 -> "Hi-Res Connoisseur" to "Every breath and overtone matters — you live in studio master territory."
            atmosPct >= 15 -> "Spatial Immersionist" to "You crave three-dimensional soundstages that wrap the whole room in music."
            losslessPct >= 50 -> "Lossless Purist" to "Bit-perfect clarity over compromise — your library shines in uncompressed detail."
            avgBitrate >= 256 -> "Fidelity Enthusiast" to "Crisp dynamics and balanced warmth power almost every session you play."
            else -> "Sonic Explorer" to "Great music hits harder than file specs — you chase feeling above everything."
        }

        return PrismAudiophileDna(
            losslessPercent = losslessPct,
            hiResPercent = hiResPct,
            atmosPercent = atmosPct,
            topFormat = topFormat,
            avgBitrateKbps = avgBitrate,
            maxSampleRateHz = maxSampleRate,
            tierTitle = tierTitle,
            tierBlurb = tierBlurb
        )
    }

    private fun computePersonality(msByHour: LongArray): PrismPersonality {
        val morningTotal = (5..10).sumOf { msByHour[it] }
        val dayTotal = (11..16).sumOf { msByHour[it] }
        val eveningTotal = (17..21).sumOf { msByHour[it] }
        val nightTotal = listOf(22, 23, 0, 1, 2, 3, 4).sumOf { msByHour[it] }

        val grandTotal = (morningTotal + dayTotal + eveningTotal + nightTotal).coerceAtLeast(1L)
        val maxTotal = maxOf(morningTotal, dayTotal, eveningTotal, nightTotal)
        val maxFraction = maxTotal.toFloat() / grandTotal.toFloat()

        var peakHour = 20
        var peakHourMs = -1L
        for (h in 0..23) {
            if (msByHour[h] > peakHourMs) {
                peakHourMs = msByHour[h]
                peakHour = h
            }
        }
        val peakHourLabel = when {
            peakHour == 0 -> "12 AM"
            peakHour < 12 -> "$peakHour AM"
            peakHour == 12 -> "12 PM"
            else -> "${peakHour - 12} PM"
        }

        return when {
            maxTotal == 0L || maxFraction < 0.35f -> PrismPersonality(
                id = "free_spirit",
                title = "The Free Spirit",
                blurb = "Your listening follows no clock — music weaves effortlessly through sunrise, rush hour, and midnight.",
                peakHourLabel = peakHourLabel,
                peakHour = peakHour
            )
            maxTotal == morningTotal -> PrismPersonality(
                id = "early_bird",
                title = "The Early Bird",
                blurb = "You wake up with the melodies — crisp morning air and favorite tracks set the pace for your whole day.",
                peakHourLabel = peakHourLabel,
                peakHour = peakHour
            )
            maxTotal == dayTotal -> PrismPersonality(
                id = "daytripper",
                title = "The Daytripper",
                blurb = "Sunlit afternoons are your prime stage — work, walks, and focus sessions all run on your soundtrack.",
                peakHourLabel = peakHourLabel,
                peakHour = peakHour
            )
            maxTotal == eveningTotal -> PrismPersonality(
                id = "evening_unwinder",
                title = "The Evening Unwinder",
                blurb = "As golden hour settles in, your headphones go on and the noise of the day fades out.",
                peakHourLabel = peakHourLabel,
                peakHour = peakHour
            )
            else -> PrismPersonality(
                id = "night_owl",
                title = "The Night Owl",
                blurb = "When the city slows down and lights dim, your deepest listening sessions truly begin.",
                peakHourLabel = peakHourLabel,
                peakHour = peakHour
            )
        }
    }

    private fun computeLongestStreak(epochDays: Set<Long>): Int {
        if (epochDays.isEmpty()) return 0
        val sorted = epochDays.sorted()
        var best = 1
        var current = 1
        for (i in 1 until sorted.size) {
            if (sorted[i] == sorted[i - 1] + 1L) {
                current++
                if (current > best) best = current
            } else {
                current = 1
            }
        }
        return best
    }
}
