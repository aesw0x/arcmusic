package com.aeswox.arcmusic.playback

import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

const val DEFAULT_DOLBY_TRACK_GAIN = 1.90f // +5.6 dB fallback
const val MIN_DOLBY_TRACK_GAIN = 1.0f      // 0.0 dB (never lowers below original)
const val MAX_DOLBY_TRACK_GAIN = 3.16f     // +10.0 dB max boost
const val DOLBY_TARGET_RMS_MULTICHANNEL = 0.21f
const val DOLBY_TARGET_RMS_STEREO = 0.22f
const val DOLBY_PEAK_CEILING = 0.96f

private const val MIN_VALID_PROBE_RMS = 0.005f
private const val MIN_VALID_PROBE_PEAK = 0.001f

/**
 * Computes ONE constant per-track linear gain multiplier for a Dolby (AC-3 / E-AC-3) file
 * based on its sampled overall RMS loudness and peak. Preserves 100% of internal song dynamics.
 */
fun computeStaticDolbyTrackGain(rms: Float, peak: Float, channelCount: Int): Float {
    if (!rms.isFinite() || !peak.isFinite() || rms <= MIN_VALID_PROBE_RMS || peak <= MIN_VALID_PROBE_PEAK) {
        return DEFAULT_DOLBY_TRACK_GAIN
    }
    val targetRms = if (channelCount > 2) DOLBY_TARGET_RMS_MULTICHANNEL else DOLBY_TARGET_RMS_STEREO
    val rmsGain = (targetRms / rms).coerceIn(MIN_DOLBY_TRACK_GAIN, MAX_DOLBY_TRACK_GAIN)
    val maxSafeGain = DOLBY_PEAK_CEILING / peak
    return minOf(rmsGain, maxSafeGain).coerceIn(MIN_DOLBY_TRACK_GAIN, MAX_DOLBY_TRACK_GAIN)
}

/**
 * Probes 8 evenly spaced windows of a Dolby audio file using FFmpeg to determine a single
 * constant, clipping-free loudness gain for the entire song.
 * Only called when the user has enabled the FFmpeg Dolby decoder toggle.
 */
@UnstableApi
class DolbyTrackGainAnalyzer {

    companion object {
        private const val TAG = "ArcDolbyDiag"
        private const val PROBE_BUFFER_BYTES = 128 * 1024
        private const val PACKETS_PER_WINDOW = 8
        private const val SEQUENTIAL_FALLBACK_PACKETS = 64
        private val PROBE_FRACTIONS = floatArrayOf(0.12f, 0.23f, 0.34f, 0.45f, 0.56f, 0.67f, 0.78f, 0.89f)
        private val DOLBY_MIMES = setOf(
            "audio/eac3-joc",
            "audio/ec-3-joc",
            "audio/eac3",
            "audio/ec-3",
            "audio/ac3",
            "audio/ac-3"
        )
    }

    private val gainCache = ConcurrentHashMap<String, Float>()

    private fun buildCacheKey(filePath: String): String? {
        val file = File(filePath)
        if (!file.exists() || !file.isFile) return null
        return "$filePath|${file.lastModified()}|${file.length()}"
    }

    fun getCachedGain(filePath: String?): Float? {
        if (filePath.isNullOrBlank()) return null
        val key = buildCacheKey(filePath) ?: return null
        return gainCache[key]
    }

    suspend fun analyzeTrackGain(filePath: String?): Float = withContext(Dispatchers.IO) {
        if (filePath.isNullOrBlank()) return@withContext DEFAULT_DOLBY_TRACK_GAIN
        val key = buildCacheKey(filePath) ?: return@withContext DEFAULT_DOLBY_TRACK_GAIN
        gainCache[key]?.let { return@withContext it }

        var extractor: MediaExtractor? = null
        var probeHandle = 0L
        try {
            extractor = MediaExtractor().apply { setDataSource(filePath) }
            var selectedTrack = -1
            var selectedMime: String? = null
            var durationUs = 0L

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase() ?: continue
                if (mime in DOLBY_MIMES) {
                    selectedTrack = i
                    selectedMime = mime
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = format.getLong(MediaFormat.KEY_DURATION)
                    }
                    break
                }
            }

            if (selectedTrack < 0 || selectedMime == null) {
                gainCache[key] = MIN_DOLBY_TRACK_GAIN
                return@withContext MIN_DOLBY_TRACK_GAIN
            }

            extractor.selectTrack(selectedTrack)
            val probeMime = if (selectedMime == "audio/ec-3" || selectedMime == "audio/ec-3-joc") {
                "audio/eac3"
            } else if (selectedMime == "audio/ac-3") {
                "audio/ac3"
            } else {
                selectedMime
            }

            probeHandle = FfmpegLibrary.createDolbyProbe(probeMime)
            if (probeHandle == 0L) {
                return@withContext DEFAULT_DOLBY_TRACK_GAIN
            }

            val buffer = ByteBuffer.allocateDirect(PROBE_BUFFER_BYTES)

            if (durationUs > 0L) {
                for (fraction in PROBE_FRACTIONS) {
                    val targetUs = (durationUs.toDouble() * fraction.toDouble()).toLong()
                    FfmpegLibrary.flushDolbyProbe(probeHandle)
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    var packetsRead = 0
                    while (packetsRead < PACKETS_PER_WINDOW) {
                        buffer.clear()
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize <= 0) break
                        buffer.limit(sampleSize)
                        FfmpegLibrary.feedDolbyProbePacket(probeHandle, buffer, sampleSize)
                        packetsRead++
                        if (!extractor.advance()) break
                    }
                }
            } else {
                var packetsRead = 0
                while (packetsRead < SEQUENTIAL_FALLBACK_PACKETS) {
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize <= 0) break
                    buffer.limit(sampleSize)
                    FfmpegLibrary.feedDolbyProbePacket(probeHandle, buffer, sampleSize)
                    packetsRead++
                    if (!extractor.advance()) break
                }
            }

            val stats = FfmpegLibrary.finishAndReleaseDolbyProbe(probeHandle)
            probeHandle = 0L

            val rms = stats.getOrElse(0) { 0f }
            val peak = stats.getOrElse(1) { 0f }
            val channels = stats.getOrElse(2) { 0f }.toInt()
            val gain = computeStaticDolbyTrackGain(rms, peak, channels)
            gainCache[key] = gain

            if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                val db = 20.0 * kotlin.math.log10(gain.toDouble().coerceAtLeast(1e-6))
                Log.i(
                    TAG,
                    "staticDolbyGain file=${File(filePath).name} rms=%.4f peak=%.4f ch=%d gain=%.3f (+%.1fdB)"
                        .format(rms, peak, channels, gain, db)
                )
            }
            gain
        } catch (t: Throwable) {
            if (com.aeswox.arcmusic.BuildConfig.DEBUG) {
                Log.w(TAG, "staticDolbyGain analysis failed safely: ${t.message}")
            }
            DEFAULT_DOLBY_TRACK_GAIN
        } finally {
            if (probeHandle != 0L) {
                runCatching { FfmpegLibrary.finishAndReleaseDolbyProbe(probeHandle) }
            }
            runCatching { extractor?.release() }
        }
    }
}
