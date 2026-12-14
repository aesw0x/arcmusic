package com.aeswox.arcmusic

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@UnstableApi
@RunWith(RobolectricTestRunner::class)
class FfmpegRendererSelectionTest {

    @Test
    fun ffmpegRenderer_defaultsToInertAndRejectsDolbyWhenDisabled() {
        val renderer = FfmpegAudioRenderer()
        assertFalse(renderer.isFormatSupportEnabled)

        val eac3JocFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC)
            .setChannelCount(6)
            .setSampleRate(48_000)
            .build()

        val support = renderer.capabilities.supportsFormat(eac3JocFormat)
        assertEquals(C.FORMAT_UNSUPPORTED_TYPE, RendererCapabilities.getFormatSupport(support))
    }

    @Test
    fun disabledFfmpegRenderer_doesNotStealDolbyTrackFromPlatformDecoder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trackSelector = DefaultTrackSelector(context)
        trackSelector.init({}, DefaultBandwidthMeter.getSingletonInstance(context))
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setRendererDisabled(0, true)
            .build()

        val ffmpegRenderer = FfmpegAudioRenderer()
        assertFalse(ffmpegRenderer.isFormatSupportEnabled)

        val fakePlatformDolbyCaps = object : RendererCapabilities {
            override fun getName(): String = "FakePlatformDolbyAudioRenderer"
            override fun getTrackType(): Int = C.TRACK_TYPE_AUDIO
            override fun supportsFormat(format: Format): Int {
                return if (format.sampleMimeType == MimeTypes.AUDIO_E_AC3_JOC) {
                    RendererCapabilities.create(C.FORMAT_HANDLED)
                } else {
                    RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
                }
            }

            override fun supportsMixedMimeTypeAdaptation(): Int = RendererCapabilities.ADAPTIVE_NOT_SEAMLESS
        }

        val eac3JocFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC)
            .setChannelCount(6)
            .setSampleRate(48_000)
            .build()
        val trackGroups = TrackGroupArray(TrackGroup(eac3JocFormat))
        val timeline = SinglePeriodTimeline(1_000_000L, true, false, false, null, MediaItem.EMPTY)
        val periodId = MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))

        val result = trackSelector.selectTracks(
            arrayOf(ffmpegRenderer.capabilities, fakePlatformDolbyCaps),
            trackGroups,
            periodId,
            timeline
        )

        assertNull(result.selections[0])
        assertNotNull(result.selections[1])
        trackSelector.release()
    }
}
