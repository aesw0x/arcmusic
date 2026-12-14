package com.aeswox.arcmusic

import androidx.media3.common.C
import androidx.media3.common.util.Util
import com.aeswox.arcmusic.playback.MetadataEnrichmentService
import com.aeswox.arcmusic.playback.extractor.SeekableFragmentedMp4Extractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class SeekableMp4ExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun singleTrackWithTrexDuration_includesLastFragmentAndBracketsSeekPoints() {
        val moov = box(
            "moov",
            mvhd(timescale = 1000),
            trak(trackId = 1, timescale = 48_000, handlerType = "soun"),
            mvex(trex(trackId = 1, defaultSampleDuration = 1024))
        )
        val moof1 = box(
            "moof",
            traf(
                trackId = 1,
                baseDecodeTime = 0L,
                sampleCount = 47,
                sampleDurations = null
            )
        )
        val moof2 = box(
            "moof",
            traf(
                trackId = 1,
                baseDecodeTime = 48_128L,
                sampleCount = 47,
                sampleDurations = null
            )
        )

        val moof1Offset = moov.size.toLong()
        val moof2Offset = moof1Offset + moof1.size
        val file = writeTempMp4("single_trex.m4a", moov, moof1, moof2)

        val seekMap = SeekableFragmentedMp4Extractor.buildSeekMapFromFile(file.absolutePath)
        assertNotNull(seekMap)
        seekMap!!
        assertTrue(seekMap.isSeekable)

        val expectedDurationUs = Util.scaleLargeTimestamp(96_256L, C.MICROS_PER_SECOND, 48_000L)
        assertEquals(expectedDurationUs, seekMap.durationUs)

        val exactStart = seekMap.getSeekPoints(0L)
        assertEquals(moof1Offset, exactStart.first.position)
        assertEquals(exactStart.first, exactStart.second)

        val midSeek = seekMap.getSeekPoints(500_000L)
        assertEquals(moof1Offset, midSeek.first.position)
        assertEquals(moof2Offset, midSeek.second.position)
    }

    @Test
    fun multiTrackFmp4_preservesAudioTimescaleAndIgnoresNonAudioTraf() {
        val moov = box(
            "moov",
            mvhd(timescale = 1000),
            trak(trackId = 1, timescale = 48_000, handlerType = "soun"),
            trak(trackId = 2, timescale = 1_000, handlerType = "vide"),
            mvex(
                trex(trackId = 1, defaultSampleDuration = 1536),
                trex(trackId = 2, defaultSampleDuration = 1000)
            )
        )
        val moof1 = box(
            "moof",
            traf(trackId = 2, baseDecodeTime = 500L, sampleCount = 1, sampleDurations = null),
            traf(trackId = 1, baseDecodeTime = 0L, sampleCount = 10, sampleDurations = null)
        )
        val moof2 = box(
            "moof",
            traf(trackId = 1, baseDecodeTime = 15_360L, sampleCount = 10, sampleDurations = null)
        )

        val moof1Offset = moov.size.toLong()
        val moof2Offset = moof1Offset + moof1.size
        val file = writeTempMp4("multi_track.m4a", moov, moof1, moof2)

        val seekMap = SeekableFragmentedMp4Extractor.buildSeekMapFromFile(file.absolutePath)
        assertNotNull(seekMap)
        seekMap!!

        // 30_720 ticks at 48_000 Hz = 640_000 us
        assertEquals(640_000L, seekMap.durationUs)

        val secondMoofTimeUs = Util.scaleLargeTimestamp(15_360L, C.MICROS_PER_SECOND, 48_000L)
        val midSeek = seekMap.getSeekPoints(100_000L)
        assertEquals(moof1Offset, midSeek.first.position)
        assertEquals(0L, midSeek.first.timeUs)
        assertEquals(moof2Offset, midSeek.second.position)
        assertEquals(secondMoofTimeUs, midSeek.second.timeUs)
    }

    @Test
    fun singleFragmentWithPerSampleTrunDurations_computesPositiveDuration() {
        val moov = box(
            "moov",
            mvhd(timescale = 1000),
            trak(trackId = 1, timescale = 48_000, handlerType = "soun")
        )
        val moof1 = box(
            "moof",
            traf(
                trackId = 1,
                baseDecodeTime = 0L,
                sampleCount = 3,
                sampleDurations = listOf(1536, 1536, 1536)
            )
        )

        val file = writeTempMp4("single_trun.m4a", moov, moof1)
        val seekMap = SeekableFragmentedMp4Extractor.buildSeekMapFromFile(file.absolutePath)
        assertNotNull(seekMap)
        seekMap!!
        assertTrue(seekMap.durationUs > 0L)
        assertEquals(96_000L, seekMap.durationUs)
    }

    @Test
    fun metadataEnrichmentExtractMp4DurationMs_usesAudioTimescaleForFragmentedMp4() {
        val moov = box(
            "moov",
            mvhd(timescale = 1000, duration = 0),
            trak(trackId = 1, timescale = 48_000, handlerType = "soun"),
            mvex(trex(trackId = 1, defaultSampleDuration = 1024))
        )
        val moof1 = box(
            "moof",
            traf(trackId = 1, baseDecodeTime = 0L, sampleCount = 47, sampleDurations = null)
        )
        val moof2 = box(
            "moof",
            traf(trackId = 1, baseDecodeTime = 48_128L, sampleCount = 47, sampleDurations = null)
        )

        val file = writeTempMp4("enrich_frag.m4a", moov, moof1, moof2)
        val durationMs = MetadataEnrichmentService.extractMp4DurationMs(file.absolutePath)
        assertEquals(2_005L, durationMs)
    }

    @Test
    fun metadataEnrichmentExtractMp4DurationMs_fallsBackForNonFragmentedMp4() {
        val moov = box(
            "moov",
            mvhd(timescale = 1000, duration = 180_000),
            trak(trackId = 1, timescale = 48_000, handlerType = "soun")
        )

        val file = writeTempMp4("enrich_nonfrag.m4a", moov)
        val durationMs = MetadataEnrichmentService.extractMp4DurationMs(file.absolutePath)
        assertEquals(180_000L, durationMs)
    }

    private fun writeTempMp4(name: String, vararg boxes: ByteArray): File {
        val file = tempFolder.newFile(name)
        file.outputStream().use { out ->
            boxes.forEach { out.write(it) }
        }
        return file
    }

    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val payloadSize = children.sumOf { it.size }
        val baos = ByteArrayOutputStream(8 + payloadSize)
        val dos = DataOutputStream(baos)
        dos.writeInt(8 + payloadSize)
        dos.write(type.toByteArray(Charsets.US_ASCII), 0, 4)
        children.forEach { dos.write(it) }
        dos.flush()
        return baos.toByteArray()
    }

    private fun fullBox(type: String, version: Int, flags: Int, bodyWriter: (DataOutputStream) -> Unit): ByteArray {
        val bodyBaos = ByteArrayOutputStream()
        val bodyDos = DataOutputStream(bodyBaos)
        bodyDos.writeByte(version)
        bodyDos.writeByte((flags ushr 16) and 0xFF)
        bodyDos.writeByte((flags ushr 8) and 0xFF)
        bodyDos.writeByte(flags and 0xFF)
        bodyWriter(bodyDos)
        bodyDos.flush()
        return box(type, bodyBaos.toByteArray())
    }

    private fun mvhd(timescale: Int, duration: Int = 0): ByteArray =
        fullBox("mvhd", version = 0, flags = 0) { dos ->
            dos.writeInt(0) // creation_time
            dos.writeInt(0) // modification_time
            dos.writeInt(timescale)
            dos.writeInt(duration)
        }

    private fun trak(trackId: Int, timescale: Int, handlerType: String): ByteArray =
        box(
            "trak",
            fullBox("tkhd", version = 0, flags = 0) { dos ->
                dos.writeInt(0)
                dos.writeInt(0)
                dos.writeInt(trackId)
            },
            box(
                "mdia",
                fullBox("mdhd", version = 0, flags = 0) { dos ->
                    dos.writeInt(0)
                    dos.writeInt(0)
                    dos.writeInt(timescale)
                },
                fullBox("hdlr", version = 0, flags = 0) { dos ->
                    dos.writeInt(0) // pre_defined
                    dos.write(handlerType.toByteArray(Charsets.US_ASCII), 0, 4)
                }
            )
        )

    private fun mvex(vararg children: ByteArray): ByteArray = box("mvex", *children)

    private fun trex(trackId: Int, defaultSampleDuration: Int): ByteArray =
        fullBox("trex", version = 0, flags = 0) { dos ->
            dos.writeInt(trackId)
            dos.writeInt(1) // default_sample_description_index
            dos.writeInt(defaultSampleDuration)
            dos.writeInt(0) // default_sample_size
            dos.writeInt(0) // default_sample_flags
        }

    private fun traf(
        trackId: Int,
        baseDecodeTime: Long,
        sampleCount: Int,
        sampleDurations: List<Int>?
    ): ByteArray {
        val tfhd = fullBox("tfhd", version = 0, flags = 0) { dos ->
            dos.writeInt(trackId)
        }
        val tfdt = fullBox("tfdt", version = 1, flags = 0) { dos ->
            dos.writeLong(baseDecodeTime)
        }
        val trunFlags = if (sampleDurations != null) 0x000300 else 0x000000
        val trun = fullBox("trun", version = 0, flags = trunFlags) { dos ->
            dos.writeInt(sampleCount)
            if (sampleDurations != null) {
                for (dur in sampleDurations) {
                    dos.writeInt(dur)
                    dos.writeInt(400) // dummy sample_size
                }
            }
        }
        return box("traf", tfhd, tfdt, trun)
    }
}
