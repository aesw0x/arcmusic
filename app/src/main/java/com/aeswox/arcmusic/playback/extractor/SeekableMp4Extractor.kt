package com.aeswox.arcmusic.playback.extractor

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.DefaultExtractorsFactory
import java.io.File
import java.io.RandomAccessFile

class CustomExtractorsFactory(private val filePath: String? = null) : ExtractorsFactory {
    private val defaultFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

    override fun createExtractors(): Array<Extractor> {
        return createExtractors(Uri.EMPTY, mutableMapOf())
    }

    @OptIn(UnstableApi::class)
    override fun createExtractors(uri: Uri, responseHeaders: MutableMap<String, MutableList<String>>): Array<Extractor> {
        val extractors = defaultFactory.createExtractors(uri, responseHeaders)
        val path = filePath ?: uri.path?.takeIf { File(it).exists() }
        if (path != null && (path.endsWith(".m4a", true) || path.endsWith(".mp4", true))) {
            for (i in extractors.indices) {
                if (extractors[i] is FragmentedMp4Extractor) {
                    extractors[i] = SeekableFragmentedMp4Extractor(extractors[i], path)
                }
            }
        }
        return extractors
    }
}

class SeekableFragmentedMp4Extractor(
    private val delegate: Extractor,
    private val filePath: String
) : Extractor {

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)
            override fun endTracks() = output.endTracks()

            override fun seekMap(sm: SeekMap) {
                if (!sm.isSeekable) {
                    val customMap = buildSeekMap(filePath)
                    if (customMap != null) {
                        output.seekMap(customMap)
                        return
                    }
                }
                output.seekMap(sm)
            }
        })
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = delegate.seek(position, timeUs)

    override fun release() = delegate.release()

    @OptIn(UnstableApi::class)
    private fun buildSeekMap(path: String): SeekMap? = buildSeekMapFromFile(path)

    companion object {
        private data class BoxHeader(val pos: Long, val size: Long, val type: String, val headerLen: Long)

        private fun readBoxHeader(file: RandomAccessFile, pos: Long, limit: Long): BoxHeader? {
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

        private fun readFullBoxFlags(file: RandomAccessFile): Pair<Int, Int> {
            val version = file.read()
            val b0 = file.read()
            val b1 = file.read()
            val b2 = file.read()
            val flags = ((b0 and 0xFF) shl 16) or ((b1 and 0xFF) shl 8) or (b2 and 0xFF)
            return version to flags
        }

        @OptIn(UnstableApi::class)
        internal fun buildSeekMapFromFile(path: String): SeekMap? {
            try {
                val offsets = mutableListOf<Long>()
                val timesUs = mutableListOf<Long>()

                var mvhdTimescale = 0L
                var rawMehdDurationTicks = 0L
                var audioTrackId = -1
                var audioTimescale = 0L
                var fallbackTrackId = -1
                var fallbackTimescale = 0L
                val trexDefaultSampleDuration = HashMap<Int, Long>()

                var lastEndTicks = 0L
                var lastFragDurationTicks = 0L

                RandomAccessFile(path, "r").use { file ->
                    val length = file.length()
                    var pos = 0L

                    while (pos < length) {
                        val top = readBoxHeader(file, pos, length) ?: break
                        val topEnd = top.pos + top.size

                        when (top.type) {
                            "moov" -> {
                                var moovPos = top.pos + top.headerLen
                                while (moovPos < topEnd) {
                                    val box = readBoxHeader(file, moovPos, topEnd) ?: break
                                    val boxEnd = box.pos + box.size
                                    when (box.type) {
                                        "mvhd" -> {
                                            val version = file.read()
                                            val skip = if (version == 1) 19L else 11L
                                            if (boxEnd - file.filePointer >= skip + 4L) {
                                                file.seek(file.filePointer + skip)
                                                mvhdTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                            }
                                        }
                                        "trak" -> {
                                            var trackId = -1
                                            var trackTimescale = 0L
                                            var handlerType: String? = null
                                            var trakPos = box.pos + box.headerLen
                                            while (trakPos < boxEnd) {
                                                val trakChild = readBoxHeader(file, trakPos, boxEnd) ?: break
                                                val trakChildEnd = trakChild.pos + trakChild.size
                                                when (trakChild.type) {
                                                    "tkhd" -> {
                                                        val version = file.read()
                                                        val skip = if (version == 1) 19L else 11L
                                                        if (trakChildEnd - file.filePointer >= skip + 4L) {
                                                            file.seek(file.filePointer + skip)
                                                            trackId = file.readInt()
                                                        }
                                                    }
                                                    "mdia" -> {
                                                        var mdiaPos = trakChild.pos + trakChild.headerLen
                                                        while (mdiaPos < trakChildEnd) {
                                                            val mdiaChild = readBoxHeader(file, mdiaPos, trakChildEnd) ?: break
                                                            val mdiaChildEnd = mdiaChild.pos + mdiaChild.size
                                                            when (mdiaChild.type) {
                                                                "mdhd" -> {
                                                                    val version = file.read()
                                                                    val skip = if (version == 1) 19L else 11L
                                                                    if (mdiaChildEnd - file.filePointer >= skip + 4L) {
                                                                        file.seek(file.filePointer + skip)
                                                                        trackTimescale = file.readInt().toLong() and 0xFFFFFFFFL
                                                                    }
                                                                }
                                                                "hdlr" -> {
                                                                    if (mdiaChildEnd - file.filePointer >= 12L) {
                                                                        file.seek(file.filePointer + 8L)
                                                                        val handlerBytes = ByteArray(4)
                                                                        file.readFully(handlerBytes)
                                                                        handlerType = String(handlerBytes, Charsets.US_ASCII)
                                                                    }
                                                                }
                                                            }
                                                            mdiaPos = mdiaChildEnd
                                                        }
                                                    }
                                                }
                                                trakPos = trakChildEnd
                                            }
                                            if (trackTimescale > 0L) {
                                                if (fallbackTimescale == 0L) {
                                                    fallbackTrackId = trackId
                                                    fallbackTimescale = trackTimescale
                                                }
                                                if (handlerType == "soun" && audioTimescale == 0L) {
                                                    audioTrackId = trackId
                                                    audioTimescale = trackTimescale
                                                }
                                            }
                                        }
                                        "mvex" -> {
                                            var mvexPos = box.pos + box.headerLen
                                            while (mvexPos < boxEnd) {
                                                val mvexChild = readBoxHeader(file, mvexPos, boxEnd) ?: break
                                                val mvexChildEnd = mvexChild.pos + mvexChild.size
                                                when (mvexChild.type) {
                                                    "mehd" -> {
                                                        val version = file.read()
                                                        if (mvexChildEnd - file.filePointer >= 3L) {
                                                            file.seek(file.filePointer + 3L)
                                                            if (version == 1 && mvexChildEnd - file.filePointer >= 8L) {
                                                                rawMehdDurationTicks = file.readLong()
                                                            } else if (version != 1 && mvexChildEnd - file.filePointer >= 4L) {
                                                                rawMehdDurationTicks = file.readInt().toLong() and 0xFFFFFFFFL
                                                            }
                                                        }
                                                    }
                                                    "trex" -> {
                                                        if (mvexChildEnd - file.filePointer >= 16L) {
                                                            file.seek(file.filePointer + 4L) // version + flags
                                                            val trackId = file.readInt()
                                                            file.readInt() // default_sample_description_index
                                                            val defDur = file.readInt().toLong() and 0xFFFFFFFFL
                                                            trexDefaultSampleDuration[trackId] = defDur
                                                        }
                                                    }
                                                }
                                                mvexPos = mvexChildEnd
                                            }
                                        }
                                    }
                                    moovPos = boxEnd
                                }
                                if (audioTimescale == 0L && fallbackTimescale > 0L) {
                                    audioTrackId = fallbackTrackId
                                    audioTimescale = fallbackTimescale
                                }
                            }
                            "moof" -> {
                                val effectiveTimescale = if (audioTimescale > 0L) audioTimescale else fallbackTimescale
                                if (effectiveTimescale > 0L) {
                                    var moofChildPos = top.pos + top.headerLen
                                    while (moofChildPos < topEnd) {
                                        val moofChild = readBoxHeader(file, moofChildPos, topEnd) ?: break
                                        val moofChildEnd = moofChild.pos + moofChild.size
                                        if (moofChild.type == "traf") {
                                            var trafTrackId = -1
                                            var tfhdDefDur: Long? = null
                                            var hasTfdt = false
                                            var baseDecodeTime = 0L
                                            var fragDurationTicks = 0L
                                            var skipTraf = false

                                            var trafPos = moofChild.pos + moofChild.headerLen
                                            while (trafPos < moofChildEnd && !skipTraf) {
                                                val trafChild = readBoxHeader(file, trafPos, moofChildEnd) ?: break
                                                val trafChildEnd = trafChild.pos + trafChild.size
                                                when (trafChild.type) {
                                                    "tfhd" -> {
                                                        if (trafChildEnd - file.filePointer >= 8L) {
                                                            val (_, flags) = readFullBoxFlags(file)
                                                            trafTrackId = file.readInt()
                                                            if (audioTrackId != -1 && trafTrackId != audioTrackId) {
                                                                skipTraf = true
                                                            } else {
                                                                if ((flags and 0x000001) != 0 && trafChildEnd - file.filePointer >= 8L) {
                                                                    file.seek(file.filePointer + 8L)
                                                                }
                                                                if ((flags and 0x000002) != 0 && trafChildEnd - file.filePointer >= 4L) {
                                                                    file.seek(file.filePointer + 4L)
                                                                }
                                                                if ((flags and 0x000008) != 0 && trafChildEnd - file.filePointer >= 4L) {
                                                                    tfhdDefDur = file.readInt().toLong() and 0xFFFFFFFFL
                                                                }
                                                            }
                                                        }
                                                    }
                                                    "tfdt" -> {
                                                        if (trafChildEnd - file.filePointer >= 8L) {
                                                            val (v, _) = readFullBoxFlags(file)
                                                            val needed = if (v == 1) 8L else 4L
                                                            if (trafChildEnd - file.filePointer >= needed) {
                                                                baseDecodeTime = if (v == 1) {
                                                                    file.readLong()
                                                                } else {
                                                                    file.readInt().toLong() and 0xFFFFFFFFL
                                                                }
                                                                hasTfdt = true
                                                            }
                                                        }
                                                    }
                                                    "trun" -> {
                                                        if (trafChildEnd - file.filePointer >= 8L) {
                                                            val (_, flags) = readFullBoxFlags(file)
                                                            val sampleCount = file.readInt().toLong() and 0xFFFFFFFFL
                                                            if ((flags and 0x000001) != 0 && trafChildEnd - file.filePointer >= 4L) {
                                                                file.seek(file.filePointer + 4L) // data_offset
                                                            }
                                                            if ((flags and 0x000004) != 0 && trafChildEnd - file.filePointer >= 4L) {
                                                                file.seek(file.filePointer + 4L) // first_sample_flags
                                                            }
                                                            if ((flags and 0x000100) != 0) {
                                                                val trailingBytes =
                                                                    (if ((flags and 0x000200) != 0) 4L else 0L) +
                                                                        (if ((flags and 0x000400) != 0) 4L else 0L) +
                                                                        (if ((flags and 0x000800) != 0) 4L else 0L)
                                                                var i = 0L
                                                                while (i < sampleCount && trafChildEnd - file.filePointer >= 4L + trailingBytes) {
                                                                    fragDurationTicks += file.readInt().toLong() and 0xFFFFFFFFL
                                                                    if (trailingBytes > 0L) {
                                                                        file.seek(file.filePointer + trailingBytes)
                                                                    }
                                                                    i++
                                                                }
                                                            } else {
                                                                val defDur = tfhdDefDur ?: trexDefaultSampleDuration[trafTrackId] ?: 0L
                                                                fragDurationTicks += sampleCount * defDur
                                                            }
                                                        }
                                                    }
                                                }
                                                trafPos = trafChildEnd
                                            }

                                            if (!skipTraf && hasTfdt) {
                                                val timeUs = Util.scaleLargeTimestamp(
                                                    baseDecodeTime,
                                                    C.MICROS_PER_SECOND,
                                                    effectiveTimescale
                                                )
                                                if (timesUs.isEmpty() || timeUs >= timesUs.last()) {
                                                    offsets.add(top.pos)
                                                    timesUs.add(timeUs)
                                                    lastFragDurationTicks = fragDurationTicks
                                                    lastEndTicks = baseDecodeTime + fragDurationTicks
                                                }
                                            }
                                        }
                                        moofChildPos = moofChildEnd
                                    }
                                }
                            }
                        }
                        pos = topEnd
                    }
                }

                val effectiveTimescale = if (audioTimescale > 0L) audioTimescale else fallbackTimescale
                val mehdDurationUs = if (rawMehdDurationTicks > 0L && mvhdTimescale > 0L) {
                    Util.scaleLargeTimestamp(rawMehdDurationTicks, C.MICROS_PER_SECOND, mvhdTimescale)
                } else {
                    0L
                }

                if (offsets.isNotEmpty() && timesUs.isNotEmpty()) {
                    val totalDurationUs = when {
                        lastFragDurationTicks > 0L && effectiveTimescale > 0L ->
                            Util.scaleLargeTimestamp(lastEndTicks, C.MICROS_PER_SECOND, effectiveTimescale)
                        mehdDurationUs > 0L -> mehdDurationUs
                        timesUs.size >= 2 -> timesUs.last() + (timesUs.last() - timesUs[timesUs.lastIndex - 1])
                        else -> timesUs.last().takeIf { it > 0L } ?: C.TIME_UNSET
                    }
                    return object : SeekMap {
                        override fun isSeekable(): Boolean = true
                        override fun getDurationUs(): Long = totalDurationUs

                        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                            var index = timesUs.binarySearch(timeUs)
                            if (index >= 0) {
                                return SeekMap.SeekPoints(SeekPoint(timesUs[index], offsets[index]))
                            }
                            index = (-(index + 1) - 1).coerceIn(0, timesUs.lastIndex)
                            val first = SeekPoint(timesUs[index], offsets[index])
                            return if (timesUs[index] < timeUs && index + 1 < timesUs.size) {
                                val second = SeekPoint(timesUs[index + 1], offsets[index + 1])
                                SeekMap.SeekPoints(first, second)
                            } else {
                                SeekMap.SeekPoints(first)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("SeekableMp4", "Failed to build seek map for $path", e)
            }
            return null
        }
    }
}
