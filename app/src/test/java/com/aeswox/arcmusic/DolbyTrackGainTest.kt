package com.aeswox.arcmusic

import com.aeswox.arcmusic.playback.DEFAULT_DOLBY_TRACK_GAIN
import com.aeswox.arcmusic.playback.DOLBY_PEAK_CEILING
import com.aeswox.arcmusic.playback.MAX_DOLBY_TRACK_GAIN
import com.aeswox.arcmusic.playback.MIN_DOLBY_TRACK_GAIN
import com.aeswox.arcmusic.playback.computeStaticDolbyTrackGain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyTrackGainTest {

    @Test
    fun quietAtmosTrack_boostsToMaxGainSafely() {
        val gain = computeStaticDolbyTrackGain(rms = 0.06f, peak = 0.26f, channelCount = 6)
        assertEquals(MAX_DOLBY_TRACK_GAIN, gain, 0.001f)
        assertTrue(gain * 0.26f <= DOLBY_PEAK_CEILING + 0.001f)
    }

    @Test
    fun moderateAtmosTrack_clampsToPeakSafeConstantGain() {
        val gain = computeStaticDolbyTrackGain(rms = 0.09f, peak = 0.42f, channelCount = 6)
        val expected = DOLBY_PEAK_CEILING / 0.42f
        assertEquals(expected, gain, 0.001f)
        assertTrue(gain * 0.42f <= DOLBY_PEAK_CEILING + 0.001f)
    }

    @Test
    fun loudAtmosTrack_backsOffToAvoidClipping() {
        val gain = computeStaticDolbyTrackGain(rms = 0.18f, peak = 0.88f, channelCount = 6)
        val expected = DOLBY_PEAK_CEILING / 0.88f
        assertEquals(expected, gain, 0.001f)
        assertTrue(gain * 0.88f <= DOLBY_PEAK_CEILING + 0.001f)
    }

    @Test
    fun fullScaleTrack_neverDropsBelowOriginalVolume() {
        val gain = computeStaticDolbyTrackGain(rms = 0.25f, peak = 0.99f, channelCount = 6)
        assertEquals(MIN_DOLBY_TRACK_GAIN, gain, 0.001f)
    }

    @Test
    fun silentZeroOrNanInputs_returnDefaultSafeGain() {
        assertEquals(DEFAULT_DOLBY_TRACK_GAIN, computeStaticDolbyTrackGain(0f, 0f, 6), 0.001f)
        assertEquals(DEFAULT_DOLBY_TRACK_GAIN, computeStaticDolbyTrackGain(0.002f, 0.1f, 6), 0.001f)
        assertEquals(DEFAULT_DOLBY_TRACK_GAIN, computeStaticDolbyTrackGain(Float.NaN, 0.5f, 6), 0.001f)
        assertEquals(DEFAULT_DOLBY_TRACK_GAIN, computeStaticDolbyTrackGain(0.1f, Float.POSITIVE_INFINITY, 6), 0.001f)
    }
}
