package com.aeswox.arcmusic.playback

import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.IBinder
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.aeswox.arcmusic.db.MusicRepository
import com.aeswox.arcmusic.playback.extractor.SeekableFragmentedMp4Extractor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MetadataEnrichmentService : Service() {

    @Inject
    lateinit var repository: MusicRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var isRunning = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isRunning) {
            isRunning = true
            serviceScope.launch {
                try {
                    enrichMetadata()
                } catch (e: Exception) {
                    Log.e("MetadataEnrichment", "Error enriching metadata", e)
                } finally {
                    isRunning = false
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun enrichMetadata() {
        while (true) {
            val tracksToEnrich = repository.getTracksMissingDeepMetadata()
            if (tracksToEnrich.isEmpty()) break
            Log.d("MetadataEnrichment", "Found ${tracksToEnrich.size} tracks to enrich in this batch")

        for (track in tracksToEnrich) {
            val result = com.aeswox.arcmusic.data.DeepTagScanner.scanFile(track.filePath)

            var durationMs = track.durationMs
            var sampleRate = result.sampleRate
            var bitDepth = result.bitDepth
            var codec = result.codec
            var estimatedBitrate = result.bitrate ?: (track.bitrate ?: 0)

            if (durationMs == 0L) {
                var retriever: MediaMetadataRetriever? = null
                try {
                    retriever = MediaMetadataRetriever()
                    retriever.setDataSource(track.filePath)
                    val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    if (durStr != null) {
                        durationMs = durStr.toLong()
                    }
                } catch (e: Exception) {
                    Log.e("MetadataEnrichment", "Retriever failed for ${track.filePath}", e)
                } finally {
                    runCatching { retriever?.release() }
                }
                if (durationMs == 0L && (track.filePath.endsWith(".mp4", true) || track.filePath.endsWith(".m4a", true))) {
                    durationMs = extractMp4DurationMs(track.filePath)
                }
            }

            if (estimatedBitrate <= 0 && durationMs > 0) {
                val durationSecs = durationMs / 1000.0
                if (durationSecs > 0) {
                    estimatedBitrate = ((track.fileSizeBytes * 8) / durationSecs).toInt()
                }
            }

            // Always update to clear the null values if we processed it, so we don't query it again endlessly.
            if (codec == null) {
                codec = track.codec ?: "unknown"
            }
            if (sampleRate == null) sampleRate = 0
            if (bitDepth == null) bitDepth = 0
            if (durationMs == 0L) durationMs = 1L // fallback to prevent looping

            repository.updateTrackDeepMetadata(
                trackId = track.id, 
                durationMs = durationMs, 
                sampleRate = sampleRate, 
                bitDepth = bitDepth, 
                bitrate = estimatedBitrate, 
                codec = codec,
                year = result.year,
                composer = result.composer,
                trackNumber = result.trackNumber,
                discNumber = result.discNumber,
                hasLyrics = track.hasLyrics || result.hasLyrics,
                isExplicit = (track.isExplicit == true) || result.isExplicit
            )
        }
        }
        
        Log.d("MetadataEnrichment", "Enrichment complete")
    }
    
    private fun extractMp4DurationMs(filePath: String): Long = Companion.extractMp4DurationMs(filePath)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private data class BoxHeader(val pos: Long, val size: Long, val type: String, val headerLen: Long)

        private fun readBoxHeader(file: java.io.RandomAccessFile, pos: Long, limit: Long): BoxHeader? {
            if (limit - pos < 8L) return null
            file.seek(pos)
            var size = file.readInt().toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            file.readFully(typeBytes)
            val type = String(typeBytes, Charsets.US_ASCII)
            var headerLen = 8L
            if (size == 1L) {
                if (limit - pos < 16L) return null
                size = file.readLong()
                headerLen = 16L
            } else if (size == 0L) {
                size = limit - pos
            }
            if (size < headerLen || pos + size > limit) return null
            return BoxHeader(pos, size, type, headerLen)
        }

        @OptIn(UnstableApi::class)
        internal fun extractMp4DurationMs(filePath: String): Long {
            val seekMap = SeekableFragmentedMp4Extractor.buildSeekMapFromFile(filePath)
            val seekMapDurUs = seekMap?.durationUs ?: C.TIME_UNSET
            if (seekMapDurUs != C.TIME_UNSET && seekMapDurUs > 0L) {
                return seekMapDurUs / 1000L
            }
            return readNonFragmentedMp4DurationMs(filePath)
        }

        @OptIn(UnstableApi::class)
        private fun readNonFragmentedMp4DurationMs(filePath: String): Long {
            try {
                var mvhdTimescale = 0L
                var mvhdDuration = 0L
                var audioTimescale = 0L
                var audioDuration = 0L
                var fallbackTimescale = 0L
                var fallbackDuration = 0L

                java.io.RandomAccessFile(filePath, "r").use { file ->
                    val length = file.length()
                    var pos = 0L
                    while (pos < length) {
                        val top = readBoxHeader(file, pos, length) ?: break
                        val topEnd = top.pos + top.size
                        if (top.type == "moov") {
                            var moovPos = top.pos + top.headerLen
                            while (moovPos < topEnd) {
                                val child = readBoxHeader(file, moovPos, topEnd) ?: break
                                val childEnd = child.pos + child.size
                                when (child.type) {
                                    "mvhd" -> {
                                        val version = file.read()
                                        if (childEnd - file.filePointer >= 3L) {
                                            file.seek(file.filePointer + 3L)
                                            if (version == 1 && childEnd - file.filePointer >= 28L) {
                                                file.readLong(); file.readLong()
                                                mvhdTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                                mvhdDuration = file.readLong()
                                            } else if (version != 1 && childEnd - file.filePointer >= 16L) {
                                                file.readInt(); file.readInt()
                                                mvhdTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                                mvhdDuration = file.readInt().toLong() and 0xFFFFFFFFL
                                            }
                                        }
                                    }
                                    "trak" -> {
                                        var trackTimescale = 0L
                                        var trackDuration = 0L
                                        var handlerType: String? = null
                                        var trakPos = child.pos + child.headerLen
                                        while (trakPos < childEnd) {
                                            val trakChild = readBoxHeader(file, trakPos, childEnd) ?: break
                                            val trakChildEnd = trakChild.pos + trakChild.size
                                            if (trakChild.type == "mdia") {
                                                var mdiaPos = trakChild.pos + trakChild.headerLen
                                                while (mdiaPos < trakChildEnd) {
                                                    val mdiaChild = readBoxHeader(file, mdiaPos, trakChildEnd) ?: break
                                                    val mdiaChildEnd = mdiaChild.pos + mdiaChild.size
                                                    when (mdiaChild.type) {
                                                        "mdhd" -> {
                                                            val version = file.read()
                                                            if (mdiaChildEnd - file.filePointer >= 3L) {
                                                                file.seek(file.filePointer + 3L)
                                                                if (version == 1 && mdiaChildEnd - file.filePointer >= 28L) {
                                                                    file.readLong(); file.readLong()
                                                                    trackTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                                                    trackDuration = file.readLong()
                                                                } else if (version != 1 && mdiaChildEnd - file.filePointer >= 16L) {
                                                                    file.readInt(); file.readInt()
                                                                    trackTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                                                    trackDuration = file.readInt().toLong() and 0xFFFFFFFFL
                                                                }
                                                            }
                                                        }
                                                        "hdlr" -> {
                                                            if (mdiaChildEnd - file.filePointer >= 12L) {
                                                                file.seek(file.filePointer + 8L)
                                                                val hb = ByteArray(4)
                                                                file.readFully(hb)
                                                                handlerType = String(hb, Charsets.US_ASCII)
                                                            }
                                                        }
                                                    }
                                                    mdiaPos = mdiaChildEnd
                                                }
                                            }
                                            trakPos = trakChildEnd
                                        }
                                        if (trackTimescale > 0L && trackDuration > 0L) {
                                            if (fallbackTimescale == 0L) {
                                                fallbackTimescale = trackTimescale
                                                fallbackDuration = trackDuration
                                            }
                                            if (handlerType == "soun" && audioTimescale == 0L) {
                                                audioTimescale = trackTimescale
                                                audioDuration = trackDuration
                                            }
                                        }
                                    }
                                }
                                moovPos = childEnd
                            }
                            break
                        }
                        pos = topEnd
                    }
                }

                return when {
                    mvhdTimescale > 0L && mvhdDuration > 0L ->
                        Util.scaleLargeTimestamp(mvhdDuration, 1000L, mvhdTimescale)
                    audioTimescale > 0L && audioDuration > 0L ->
                        Util.scaleLargeTimestamp(audioDuration, 1000L, audioTimescale)
                    fallbackTimescale > 0L && fallbackDuration > 0L ->
                        Util.scaleLargeTimestamp(fallbackDuration, 1000L, fallbackTimescale)
                    else -> 0L
                }
            } catch (e: Exception) {
                Log.e("MetadataEnrichment", "Custom parser failed for $filePath", e)
                return 0L
            }
        }
    }
}
