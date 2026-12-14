package com.aeswox.arcmusic.playback

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EqualizerManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "EqualizerManager"
        const val NUM_UI_BANDS = 10
        // Standard Android EQ range is ±15 dB (±1500 mB on most devices)
        const val MIN_LEVEL = -15
        const val MAX_LEVEL = 15
        const val MAX_LOUDNESS_GAIN_MB = 1000
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("EqualizerPrefs", Context.MODE_PRIVATE)

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var outputDisabledByUsb = false

    private var currentAudioSessionId: Int = 0

    // Actual device millibel range – read from hardware on attach
    private var minEqLevel: Short = -1500
    private var maxEqLevel: Short = 1500

    // Global device capability flags – queried once at init
    private var isBassBoostSupportedGlobal = false
    private var isVirtualizerSupportedGlobal = false
    // LoudnessEnhancer is always available on API 19+
    private val isLoudnessSupportedGlobal = true

    // ---------- State flows ----------

    private val _isEnabled = MutableStateFlow(prefs.getBoolean("eq_enabled", false))
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _bandLevels = MutableStateFlow(List(NUM_UI_BANDS) { i ->
        prefs.getInt("eq_band_$i", 0)
    })
    val bandLevels: StateFlow<List<Int>> = _bandLevels.asStateFlow()

    private val _bassBoostEnabled = MutableStateFlow(prefs.getBoolean("bb_enabled", false))
    val bassBoostEnabled: StateFlow<Boolean> = _bassBoostEnabled.asStateFlow()

    private val _bassBoostStrength = MutableStateFlow(prefs.getInt("bb_strength", 500))
    val bassBoostStrength: StateFlow<Int> = _bassBoostStrength.asStateFlow()

    private val _virtualizerEnabled = MutableStateFlow(prefs.getBoolean("virt_enabled", false))
    val virtualizerEnabled: StateFlow<Boolean> = _virtualizerEnabled.asStateFlow()

    private val _virtualizerStrength = MutableStateFlow(prefs.getInt("virt_strength", 500))
    val virtualizerStrength: StateFlow<Int> = _virtualizerStrength.asStateFlow()

    private val _loudnessEnabled = MutableStateFlow(prefs.getBoolean("loudness_enabled", false))
    val loudnessEnabled: StateFlow<Boolean> = _loudnessEnabled.asStateFlow()

    private val _loudnessStrength = MutableStateFlow(prefs.getInt("loudness_strength", 300))
    val loudnessStrength: StateFlow<Int> = _loudnessStrength.asStateFlow()

    val isAttached: Boolean
        get() = currentAudioSessionId != 0 &&
            (equalizer != null || bassBoost != null || virtualizer != null || loudnessEnhancer != null)

    init {
        checkDeviceSupport()
    }

    private fun checkDeviceSupport() {
        try {
            val effects = AudioEffect.queryEffects() ?: return
            isBassBoostSupportedGlobal = effects.any {
                it.type == AudioEffect.EFFECT_TYPE_BASS_BOOST
            }
            isVirtualizerSupportedGlobal = effects.any {
                it.type == AudioEffect.EFFECT_TYPE_VIRTUALIZER
            }
            Log.d(TAG, "Device support – BassBoost: $isBassBoostSupportedGlobal, Virtualizer: $isVirtualizerSupportedGlobal")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query audio effects", e)
        }
    }

    // ---------- Session attachment ----------

    @Synchronized
    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId == 0 || audioSessionId == currentAudioSessionId) return

        releaseEffects()
        currentAudioSessionId = audioSessionId
        syncEffects()
    }

    @Synchronized
    private fun syncEffects() {
        val activeSessionId = currentAudioSessionId
        val allowEffects = activeSessionId != 0 && !outputDisabledByUsb

        if (allowEffects && _isEnabled.value) {
            if (equalizer == null) {
                try {
                    // Priority 0 avoids conflicts with OEM/system spatializers and Atmos DSP.
                    equalizer = Equalizer(0, activeSessionId).apply {
                        val range = bandLevelRange
                        if (range.size >= 2) {
                            minEqLevel = range[0]
                            maxEqLevel = range[1]
                        }
                        enabled = true
                    }
                    applyBandLevels(_bandLevels.value)
                    Log.d(TAG, "EQ lazily attached to session $activeSessionId – range: $minEqLevel to $maxEqLevel mB")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to attach Equalizer for session $activeSessionId", e)
                    runCatching { equalizer?.release() }
                    equalizer = null
                }
            } else {
                runCatching {
                    equalizer?.enabled = true
                    applyBandLevels(_bandLevels.value)
                }.onFailure { Log.e(TAG, "Failed to update Equalizer", it) }
            }
        } else {
            releaseSingleEffect("Equalizer", equalizer) { it.enabled = false; it.release() }
            equalizer = null
        }

        if (allowEffects && _bassBoostEnabled.value && isBassBoostSupportedGlobal) {
            if (bassBoost == null) {
                try {
                    bassBoost = BassBoost(0, activeSessionId).apply {
                        if (strengthSupported) setStrength(_bassBoostStrength.value.toShort())
                        enabled = true
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "BassBoost attach failed: ${e.message}")
                    runCatching { bassBoost?.release() }
                    bassBoost = null
                }
            } else {
                runCatching { bassBoost?.enabled = true }
                    .onFailure { Log.e(TAG, "Failed to update BassBoost", it) }
            }
        } else {
            releaseSingleEffect("BassBoost", bassBoost) { it.enabled = false; it.release() }
            bassBoost = null
        }

        if (allowEffects && _virtualizerEnabled.value && isVirtualizerSupportedGlobal) {
            if (virtualizer == null) {
                try {
                    virtualizer = Virtualizer(0, activeSessionId).apply {
                        if (strengthSupported) setStrength(_virtualizerStrength.value.toShort())
                        enabled = true
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Virtualizer attach failed: ${e.message}")
                    runCatching { virtualizer?.release() }
                    virtualizer = null
                }
            } else {
                runCatching { virtualizer?.enabled = true }
                    .onFailure { Log.e(TAG, "Failed to update Virtualizer", it) }
            }
        } else {
            releaseSingleEffect("Virtualizer", virtualizer) { it.enabled = false; it.release() }
            virtualizer = null
        }

        if (allowEffects && _loudnessEnabled.value) {
            if (loudnessEnhancer == null) {
                try {
                    loudnessEnhancer = LoudnessEnhancer(activeSessionId).apply {
                        setTargetGain(_loudnessStrength.value.coerceIn(0, MAX_LOUDNESS_GAIN_MB))
                        enabled = true
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "LoudnessEnhancer unavailable: ${e.message}")
                    runCatching { loudnessEnhancer?.release() }
                    loudnessEnhancer = null
                }
            } else {
                runCatching { loudnessEnhancer?.enabled = true }
                    .onFailure { Log.e(TAG, "Failed to update LoudnessEnhancer", it) }
            }
        } else {
            releaseSingleEffect("LoudnessEnhancer", loudnessEnhancer) { it.enabled = false; it.release() }
            loudnessEnhancer = null
        }
    }

    private inline fun <T> releaseSingleEffect(name: String, effect: T?, releaseBlock: (T) -> Unit) {
        if (effect != null) {
            runCatching { releaseBlock(effect) }
                .onFailure { Log.e(TAG, "Error releasing $name", it) }
        }
    }

    // ---------- EQ controls ----------

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        prefs.edit().putBoolean("eq_enabled", enabled).apply()
        syncEffects()
    }

    /** Temporarily suspends app effects while USB DAC routing is selected, without changing preferences. */
    @Synchronized
    fun setOutputDisabledByUsb(disabled: Boolean) {
        if (outputDisabledByUsb == disabled) return
        outputDisabledByUsb = disabled
        syncEffects()
    }

    fun setBandLevel(uiBandIndex: Int, level: Int) {
        if (uiBandIndex !in 0 until NUM_UI_BANDS) return

        val clamped = level.coerceIn(MIN_LEVEL, MAX_LEVEL)
        val newLevels = _bandLevels.value.toMutableList()
        newLevels[uiBandIndex] = clamped
        _bandLevels.value = newLevels

        prefs.edit().putInt("eq_band_$uiBandIndex", clamped).apply()
        applyBandLevels(newLevels)
    }

    fun applyPreset(levels: List<Int>) {
        if (levels.size != NUM_UI_BANDS) return
        val clamped = levels.map { it.coerceIn(MIN_LEVEL, MAX_LEVEL) }
        _bandLevels.value = clamped

        val editor = prefs.edit()
        clamped.forEachIndexed { i, v -> editor.putInt("eq_band_$i", v) }
        editor.apply()

        applyBandLevels(clamped)
    }

    private fun applyBandLevels(uiLevels: List<Int>) {
        val eq = equalizer ?: return
        val deviceBandCount = try {
            eq.numberOfBands.toInt()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query numberOfBands", e)
            return
        }
        if (deviceBandCount <= 0) return

        if (deviceBandCount >= NUM_UI_BANDS) {
            // Device has same or more bands – apply 1:1
            uiLevels.forEachIndexed { index, level ->
                applyBandLevelDirect(index, level, deviceBandCount)
            }
        } else {
            // Device has fewer bands (e.g. 5 bands) – average UI bands into device bands
            val ratio = NUM_UI_BANDS.toFloat() / deviceBandCount.toFloat()
            for (deviceBand in 0 until deviceBandCount) {
                val startUi = (deviceBand * ratio).toInt()
                val endUi = ((deviceBand + 1) * ratio).toInt().coerceAtMost(NUM_UI_BANDS)

                var sum = 0; var count = 0
                for (ui in startUi until endUi) {
                    if (ui < uiLevels.size) { sum += uiLevels[ui]; count++ }
                }
                applyBandLevelDirect(deviceBand, if (count > 0) sum / count else 0, deviceBandCount)
            }
        }
    }

    private fun applyBandLevelDirect(bandIndex: Int, normalizedLevel: Int, deviceBandCount: Int) {
        val eq = equalizer ?: return
        if (bandIndex !in 0 until deviceBandCount) return

        // Convert normalized ±15 dB to device millibel range
        // Formula: map [-15, +15] → [minEqLevel, maxEqLevel]
        val range = maxEqLevel - minEqLevel
        val millibelLevel = (minEqLevel + (normalizedLevel + 15) * range / 30).toShort()

        try {
            eq.setBandLevel(bandIndex.toShort(), millibelLevel)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set band $bandIndex level: ${e.message}")
        }
    }

    // ---------- Bass Boost ----------

    @Synchronized
    fun setBassBoostEnabled(enabled: Boolean) {
        if (!isBassBoostSupportedGlobal) return
        _bassBoostEnabled.value = enabled
        prefs.edit().putBoolean("bb_enabled", enabled).apply()
        syncEffects()
    }

    fun setBassBoostStrength(strength: Int) {
        if (!isBassBoostSupportedGlobal) return
        val clamped = strength.coerceIn(0, 1000)
        _bassBoostStrength.value = clamped
        prefs.edit().putInt("bb_strength", clamped).apply()
        try {
            bassBoost?.apply { if (strengthSupported) setStrength(clamped.toShort()) }
        } catch (e: Exception) { Log.e(TAG, "Failed to set BassBoost strength", e) }
    }

    // ---------- Virtualizer ----------

    @Synchronized
    fun setVirtualizerEnabled(enabled: Boolean) {
        if (!isVirtualizerSupportedGlobal) return
        _virtualizerEnabled.value = enabled
        prefs.edit().putBoolean("virt_enabled", enabled).apply()
        syncEffects()
    }

    fun setVirtualizerStrength(strength: Int) {
        if (!isVirtualizerSupportedGlobal) return
        val clamped = strength.coerceIn(0, 1000)
        _virtualizerStrength.value = clamped
        prefs.edit().putInt("virt_strength", clamped).apply()
        try {
            virtualizer?.apply { if (strengthSupported) setStrength(clamped.toShort()) }
        } catch (e: Exception) { Log.e(TAG, "Failed to set Virtualizer strength", e) }
    }

    // ---------- Loudness Enhancer ----------

    @Synchronized
    fun setLoudnessEnabled(enabled: Boolean) {
        _loudnessEnabled.value = enabled
        prefs.edit().putBoolean("loudness_enabled", enabled).apply()
        syncEffects()
    }

    fun setLoudnessStrength(strength: Int) {
        val clamped = strength.coerceIn(0, MAX_LOUDNESS_GAIN_MB)
        _loudnessStrength.value = clamped
        prefs.edit().putInt("loudness_strength", clamped).apply()
        try { loudnessEnhancer?.setTargetGain(clamped) }
        catch (e: Exception) { Log.e(TAG, "Failed to set LoudnessEnhancer strength", e) }
    }

    // ---------- Device capability queries ----------

    fun isBassBoostSupported(): Boolean = isBassBoostSupportedGlobal
    fun isVirtualizerSupported(): Boolean = isVirtualizerSupportedGlobal
    fun isLoudnessEnhancerSupported(): Boolean = isLoudnessSupportedGlobal

    // ---------- Release ----------

    private fun releaseEffects() {
        releaseSingleEffect("Equalizer", equalizer) { it.enabled = false; it.release() }
        releaseSingleEffect("BassBoost", bassBoost) { it.enabled = false; it.release() }
        releaseSingleEffect("Virtualizer", virtualizer) { it.enabled = false; it.release() }
        releaseSingleEffect("LoudnessEnhancer", loudnessEnhancer) { it.enabled = false; it.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
    }

    @Synchronized
    fun release() {
        releaseEffects()
        currentAudioSessionId = 0
    }
}
