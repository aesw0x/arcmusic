package com.aeswox.arcmusic

import com.aeswox.arcmusic.playback.computeAmbientDelayMs
import com.aeswox.arcmusic.playback.computeDimmedWindowBrightness
import com.aeswox.arcmusic.playback.shouldKeepScreenOnForAmbientLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientLyricsControllerTest {

    @Test
    fun computeAmbientDelayMs_scalesAndClampsCorrectly() {
        assertEquals(20_000L, computeAmbientDelayMs(0L))
        assertEquals(20_000L, computeAmbientDelayMs(-5000L))
        assertEquals(15_000L, computeAmbientDelayMs(10_000L))
        assertEquals(22_500L, computeAmbientDelayMs(30_000L))
        assertEquals(35_000L, computeAmbientDelayMs(120_000L))
    }

    @Test
    fun shouldKeepScreenOnForAmbientLyrics_enforcesAllGuardrails() {
        assertTrue(
            shouldKeepScreenOnForAmbientLyrics(
                ambientEnabled = true,
                isNowPlayingActive = true,
                isForeground = true,
                showLyrics = true,
                isPlaying = true,
                hasSyncedLyrics = true,
                isPocketCovered = false,
                isBatteryRestricted = false
            )
        )

        assertFalse(shouldKeepScreenOnForAmbientLyrics(false, true, true, true, true, true, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, false, true, true, true, true, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, false, true, true, true, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, true, false, true, true, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, true, true, false, true, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, true, true, true, false, false, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, true, true, true, true, true, false))
        assertFalse(shouldKeepScreenOnForAmbientLyrics(true, true, true, true, true, true, false, true))
    }

    @Test
    fun computeDimmedWindowBrightness_neverBrightensAboveCurrentLevel() {
        assertEquals(0.05f, computeDimmedWindowBrightness(0.01f), 0.0001f)
        assertEquals(0.09f, computeDimmedWindowBrightness(0.09f), 0.0001f)
        assertEquals(0.16f, computeDimmedWindowBrightness(0.50f), 0.0001f)
        assertEquals(0.16f, computeDimmedWindowBrightness(1.00f), 0.0001f)
    }
}
