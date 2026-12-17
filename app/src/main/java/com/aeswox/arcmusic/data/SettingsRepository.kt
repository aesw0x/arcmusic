package com.aeswox.arcmusic.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aeswox.arcmusic.ThemeMode
import com.aeswox.arcmusic.data.model.LyricsDisplayStyle
import com.aeswox.arcmusic.data.model.NowPlayingStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.booleanPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import com.aeswox.arcmusic.ui.haptics.HapticIntensity

/** The two launcher icon variants available in Arc Music. */
enum class AppIconVariant {
    /** Black background, white foreground — the original icon. */
    Default,
    /** White background, black foreground — the inverted variant. */
    Light
}


private val Context.dataStore by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    companion object {
        val DEFAULT_EXCLUDED_FOLDERS = listOf(
            "/Android/media",
            "/Android/data",
            "/Downloads/VoiceNotes",
            "/WhatsApp/Media/WhatsApp Audio",
            "/WhatsApp/Media/WhatsApp Voice Notes",
            "/WhatsApp/Media/Sent"
        )
    }
    private val HAS_COMPLETED_ONBOARDING_KEY = booleanPreferencesKey("has_completed_onboarding")
    private val LAST_FM_KEY   = stringPreferencesKey("last_fm_api_key")
    private val FANART_TV_KEY = stringPreferencesKey("fanart_tv_api_key")
    private val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
    private val TINT_TRANSPARENCY_KEY = floatPreferencesKey("tint_transparency")
    private val NOISE_FACTOR_KEY = floatPreferencesKey("noise_factor")
    private val GLOW_INTENSITY_KEY = floatPreferencesKey("glow_intensity")
    private val MIN_SONG_DURATION_KEY = intPreferencesKey("min_song_duration_sec")
    private val MIN_TRACKS_PER_ALBUM_KEY = intPreferencesKey("min_tracks_per_album")
    // Stored as pipe-separated string e.g. "/Android/media|/Downloads/VoiceNotes"
    private val EXCLUDED_FOLDERS_KEY = stringPreferencesKey("excluded_folders")
    private val LIGHT_THEME_NOW_PLAYING_KEY = stringPreferencesKey("light_theme_now_playing")
    private val COIL_DISK_CACHE_LIMIT_MB_KEY = intPreferencesKey("coil_disk_cache_limit_mb")

    // ------- Scan Behavior Prefs -------
    private val AUTO_SCAN_ON_STARTUP_KEY = booleanPreferencesKey("auto_scan_on_startup")
    private val DEFER_SCAN_DURING_PLAYBACK_KEY = booleanPreferencesKey("defer_scan_during_playback")
    private val AUTO_SCAN_LRC_FILES_KEY = booleanPreferencesKey("auto_scan_lrc_files")
    private val AUGMENT_METADATA_FROM_TAGS_KEY = booleanPreferencesKey("augment_metadata_from_tags")
    private val EXTRACT_ARTISTS_FROM_TITLE_KEY = booleanPreferencesKey("extract_artists_from_title")
    private val ARTIST_DELIMITERS_KEY = stringPreferencesKey("artist_delimiters")
    private val MIN_BITRATE_KBPS_KEY = intPreferencesKey("min_bitrate_kbps")
    private val LAST_SYNC_TIMESTAMP_KEY = androidx.datastore.preferences.core.longPreferencesKey("last_sync_timestamp")
    private val LAST_MEDIA_STORE_GENERATION_KEY = androidx.datastore.preferences.core.longPreferencesKey("last_media_store_generation")
    private val NOW_PLAYING_STYLE_KEY = stringPreferencesKey("now_playing_style")

    private val CANVAS_ENABLED_KEY = booleanPreferencesKey("canvas_enabled")
    private val CANVAS_CACHE_LIMIT_MB_KEY = intPreferencesKey("canvas_cache_limit_mb")
    private val HERO_CARD_PLAYING_STATE_ENABLED_KEY = booleanPreferencesKey("hero_card_playing_state_enabled")
    private val HERO_CARD_INCLUDE_ARTISTS_ALBUMS_KEY = booleanPreferencesKey("hero_card_include_artists_albums")
    private val DYNAMIC_COLORS_ENABLED_KEY = booleanPreferencesKey("dynamic_colors_enabled")

    private val MASS_KEY = floatPreferencesKey("physics_mass")
    private val STIFFNESS_KEY = floatPreferencesKey("physics_stiffness")
    private val DAMPING_RATIO_KEY = floatPreferencesKey("physics_damping_ratio")
    private val AMPLITUDE_KEY = floatPreferencesKey("physics_amplitude")
    private val GRAVITY_KEY = floatPreferencesKey("physics_gravity")

    private val SEEKBAR_BASELINE_HEIGHT_KEY = floatPreferencesKey("seekbar_baseline_height")
    private val SEEKBAR_WAVE_MAX_AMP_KEY = floatPreferencesKey("seekbar_wave_max_amp")
    private val SEEKBAR_CYCLE_LENGTH_KEY = floatPreferencesKey("seekbar_cycle_length")
    private val SEEKBAR_SHADOW_OFFSET_KEY = floatPreferencesKey("seekbar_shadow_offset")
    private val SEEKBAR_SHADOW_OPACITY_KEY = floatPreferencesKey("seekbar_shadow_opacity")
    private val SEEKBAR_PRIMARY_OPACITY_KEY = floatPreferencesKey("seekbar_primary_opacity")
    private val SEEKBAR_THUMB_RADIUS_KEY = floatPreferencesKey("seekbar_thumb_radius")
    private val SEEKBAR_UNPLAYED_STROKE_KEY = floatPreferencesKey("seekbar_unplayed_stroke")
    private val SEEKBAR_BLOOM_DURATION_KEY = floatPreferencesKey("seekbar_bloom_duration")
    private val AUTOPLAY_ENABLED_KEY = booleanPreferencesKey("autoplay_enabled")
    private val SKIP_SILENCE_ENABLED_KEY = booleanPreferencesKey("skip_silence_enabled")
    private val RESUME_ON_BLUETOOTH_ENABLED_KEY = booleanPreferencesKey("resume_on_bluetooth_enabled")
    private val AUDIO_DUCKING_ENABLED_KEY = booleanPreferencesKey("audio_ducking_enabled")
    private val AMBIENT_LYRICS_ENABLED_KEY = booleanPreferencesKey("ambient_lyrics_enabled")
    private val USB_DAC_ENABLED_KEY = booleanPreferencesKey("usb_dac_enabled")
    private val FFMPEG_EAC3_ENABLED_KEY = booleanPreferencesKey("ffmpeg_eac3_enabled")
    private val APP_ICON_VARIANT_KEY = stringPreferencesKey("app_icon_variant")
    private val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
    private val DEVELOPER_OPTIONS_UNLOCKED_KEY = booleanPreferencesKey("developer_options_unlocked")
    private val NFC_ALWAYS_LISTEN_KEY = booleanPreferencesKey("nfc_always_listen")
    private val AUTO_UPDATE_ENABLED_KEY = booleanPreferencesKey("auto_update_enabled")
    private val FONT_SCALE_KEY = floatPreferencesKey("font_scale")
    private val OVERRIDE_FONT_SCALE_ENABLED_KEY = booleanPreferencesKey("override_font_scale_enabled")
    private val HAPTICS_ENABLED_KEY = booleanPreferencesKey("haptics_enabled")
    private val HAPTIC_INTENSITY_KEY = stringPreferencesKey("haptic_intensity")

    val hapticsEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[HAPTICS_ENABLED_KEY] ?: true
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[HAPTICS_ENABLED_KEY] = enabled
        }
    }

    val hapticIntensity: Flow<HapticIntensity> = context.dataStore.data.map { preferences ->
        HapticIntensity.fromString(preferences[HAPTIC_INTENSITY_KEY])
    }

    suspend fun setHapticIntensity(intensity: HapticIntensity) {
        context.dataStore.edit { preferences ->
            preferences[HAPTIC_INTENSITY_KEY] = intensity.name
        }
    }

    private val IMMERSIVE_MODE_ENABLED_KEY = booleanPreferencesKey("immersive_mode_enabled")

    val immersiveModeEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IMMERSIVE_MODE_ENABLED_KEY] ?: true
    }

    suspend fun setImmersiveModeEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IMMERSIVE_MODE_ENABLED_KEY] = enabled
        }
    }

    val appIconVariant: Flow<AppIconVariant> = context.dataStore.data.map { preferences ->
        when (preferences[APP_ICON_VARIANT_KEY]) {
            "light"   -> AppIconVariant.Light
            else      -> AppIconVariant.Default
        }
    }

    suspend fun setAppIconVariant(variant: AppIconVariant) {
        context.dataStore.edit { preferences ->
            preferences[APP_ICON_VARIANT_KEY] = when (variant) {
                AppIconVariant.Default -> "default"
                AppIconVariant.Light   -> "light"
            }
        }
    }

    val hasCompletedOnboarding: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[HAS_COMPLETED_ONBOARDING_KEY] ?: false
    }

    val lastFmApiKey: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[LAST_FM_KEY]
    }

    val fanartTvApiKey: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[FANART_TV_KEY]
    }

    val geminiApiKey: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[GEMINI_API_KEY]
    }

    /** Persisted theme preference. Emits [ThemeMode.System] by default (first-run). */
    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { preferences ->
        when (preferences[THEME_MODE_KEY]) {
            "dark"   -> ThemeMode.Dark
            "light"  -> ThemeMode.Light
            "system" -> ThemeMode.System
            else     -> ThemeMode.System
        }
    }
    val nowPlayingStyle: Flow<NowPlayingStyle> = context.dataStore.data.map { preferences ->
        when (preferences[NOW_PLAYING_STYLE_KEY]) {
            else    -> NowPlayingStyle.ARC
        }
    }
    val canvasEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[CANVAS_ENABLED_KEY] ?: true
    }
    
    val dynamicColorsEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[DYNAMIC_COLORS_ENABLED_KEY] ?: true
    }

    val autoUpdateEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[AUTO_UPDATE_ENABLED_KEY] ?: true
    }
    
    val developerOptionsUnlocked: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[DEVELOPER_OPTIONS_UNLOCKED_KEY] ?: false
    }

    val nfcAlwaysListen: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NFC_ALWAYS_LISTEN_KEY] ?: false
    }

    suspend fun setNfcAlwaysListen(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NFC_ALWAYS_LISTEN_KEY] = enabled
        }
    }

    val canvasCacheLimitMb: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[CANVAS_CACHE_LIMIT_MB_KEY] ?: 250
    }

    val heroCardPlayingStateEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[HERO_CARD_PLAYING_STATE_ENABLED_KEY] ?: true
    }

    val heroCardIncludeArtistsAndAlbums: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[HERO_CARD_INCLUDE_ARTISTS_ALBUMS_KEY] ?: false
    }

    val tintTransparency: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[TINT_TRANSPARENCY_KEY] ?: 0.4f
    }
    
    val noiseFactor: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[NOISE_FACTOR_KEY] ?: 0.06f
    }
    
    val glowIntensity: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[GLOW_INTENSITY_KEY] ?: 0.38f
    }
    
    val physicsMass: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[MASS_KEY] ?: 0.2f
    }
    
    val physicsStiffness: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[STIFFNESS_KEY] ?: 100.0f
    }
    
    val physicsDampingRatio: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[DAMPING_RATIO_KEY] ?: 0.25f
    }
    
    val physicsAmplitude: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[AMPLITUDE_KEY] ?: 1.0f
    }
    
    val physicsGravity: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[GRAVITY_KEY] ?: 9.81f
    }

    val seekbarBaselineHeight: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_BASELINE_HEIGHT_KEY] ?: 5.75f }
    val seekbarWaveMaxAmp: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_WAVE_MAX_AMP_KEY] ?: 8.81f }
    val seekbarCycleLength: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_CYCLE_LENGTH_KEY] ?: 126.41f }
    val seekbarShadowOffset: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_SHADOW_OFFSET_KEY] ?: 2.42f }
    val seekbarShadowOpacity: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_SHADOW_OPACITY_KEY] ?: 0.50f }
    val seekbarPrimaryOpacity: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_PRIMARY_OPACITY_KEY] ?: 0.92f }
    val seekbarThumbRadius: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_THUMB_RADIUS_KEY] ?: 7.00f }
    val seekbarUnplayedStroke: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_UNPLAYED_STROKE_KEY] ?: 5.75f }
    val seekbarBloomDuration: Flow<Float> = context.dataStore.data.map { preferences -> preferences[SEEKBAR_BLOOM_DURATION_KEY] ?: 600f }


    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[HAS_COMPLETED_ONBOARDING_KEY] = completed
        }
    }

    suspend fun setLastFmApiKey(key: String) {
        context.dataStore.edit { preferences ->
            if (key.isBlank()) {
                preferences.remove(LAST_FM_KEY)
            } else {
                preferences[LAST_FM_KEY] = key.trim()
            }
        }
    }

    suspend fun setFanartTvApiKey(key: String) {
        context.dataStore.edit { preferences ->
            if (key.isBlank()) {
                preferences.remove(FANART_TV_KEY)
            } else {
                preferences[FANART_TV_KEY] = key.trim()
            }
        }
    }

    suspend fun setGeminiApiKey(key: String) {
        context.dataStore.edit { preferences ->
            if (key.isBlank()) {
                preferences.remove(GEMINI_API_KEY)
            } else {
                preferences[GEMINI_API_KEY] = key.trim()
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { preferences ->
            preferences[THEME_MODE_KEY] = when (mode) {
                ThemeMode.Dark   -> "dark"
                ThemeMode.System -> "system"
                ThemeMode.Light  -> "light"
            }
        }
    }

    suspend fun setTintTransparency(value: Float) {
        context.dataStore.edit { preferences ->
            preferences[TINT_TRANSPARENCY_KEY] = value
        }
    }
    
    suspend fun setNoiseFactor(value: Float) {
        context.dataStore.edit { preferences -> preferences[NOISE_FACTOR_KEY] = value }
    }
    
    suspend fun setGlowIntensity(value: Float) {
        context.dataStore.edit { preferences -> preferences[GLOW_INTENSITY_KEY] = value }
    }
    
    suspend fun setPhysicsMass(value: Float) {
        context.dataStore.edit { preferences -> preferences[MASS_KEY] = value }
    }
    
    suspend fun setPhysicsStiffness(value: Float) {
        context.dataStore.edit { preferences -> preferences[STIFFNESS_KEY] = value }
    }
    
    suspend fun setPhysicsDampingRatio(value: Float) {
        context.dataStore.edit { preferences -> preferences[DAMPING_RATIO_KEY] = value }
    }
    
    suspend fun setPhysicsAmplitude(value: Float) {
        context.dataStore.edit { preferences -> preferences[AMPLITUDE_KEY] = value }
    }
    
    suspend fun setPhysicsGravity(value: Float) {
        context.dataStore.edit { preferences -> preferences[GRAVITY_KEY] = value }
    }

    suspend fun setSeekbarBaselineHeight(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_BASELINE_HEIGHT_KEY] = value } }
    suspend fun setSeekbarWaveMaxAmp(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_WAVE_MAX_AMP_KEY] = value } }
    suspend fun setSeekbarCycleLength(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_CYCLE_LENGTH_KEY] = value } }
    suspend fun setSeekbarShadowOffset(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_SHADOW_OFFSET_KEY] = value } }
    suspend fun setSeekbarShadowOpacity(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_SHADOW_OPACITY_KEY] = value } }
    suspend fun setSeekbarPrimaryOpacity(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_PRIMARY_OPACITY_KEY] = value } }
    suspend fun setSeekbarThumbRadius(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_THUMB_RADIUS_KEY] = value } }
    suspend fun setSeekbarUnplayedStroke(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_UNPLAYED_STROKE_KEY] = value } }
    suspend fun setSeekbarBloomDuration(value: Float) { context.dataStore.edit { preferences -> preferences[SEEKBAR_BLOOM_DURATION_KEY] = value } }


    // ------- Media Management Prefs -------

    val minSongDurationSec: Flow<Int> = context.dataStore.data.map { it[MIN_SONG_DURATION_KEY] ?: 0 }
    val minTracksPerAlbum: Flow<Int> = context.dataStore.data.map { it[MIN_TRACKS_PER_ALBUM_KEY] ?: 1 }
    val excludedFolders: Flow<List<String>> = context.dataStore.data.map { prefs ->
        if (prefs.contains(EXCLUDED_FOLDERS_KEY)) {
            prefs[EXCLUDED_FOLDERS_KEY]?.split("|")?.filter { it.isNotBlank() } ?: emptyList()
        } else {
            DEFAULT_EXCLUDED_FOLDERS
        }
    }
    val lightThemeForNowPlaying: Flow<Boolean> = context.dataStore.data.map {
        it[LIGHT_THEME_NOW_PLAYING_KEY] == "true"
    }


    
    val coilDiskCacheLimitMb: Flow<Int> = context.dataStore.data.map {
        it[COIL_DISK_CACHE_LIMIT_MB_KEY] ?: 500 // default 500MB
    }

    suspend fun setMinSongDurationSec(value: Int) {
        context.dataStore.edit { it[MIN_SONG_DURATION_KEY] = value }
    }

    suspend fun setMinTracksPerAlbum(value: Int) {
        context.dataStore.edit { it[MIN_TRACKS_PER_ALBUM_KEY] = value }
    }

    suspend fun setExcludedFolders(folders: List<String>) {
        context.dataStore.edit { it[EXCLUDED_FOLDERS_KEY] = folders.joinToString("|") }
    }

    suspend fun setLightThemeForNowPlaying(value: Boolean) {
        context.dataStore.edit { it[LIGHT_THEME_NOW_PLAYING_KEY] = value.toString() }
    }

    
    suspend fun setCoilDiskCacheLimitMb(value: Int) {
        context.dataStore.edit { it[COIL_DISK_CACHE_LIMIT_MB_KEY] = value }
    }

    // ------- Scan Behavior Flows -------

    val autoScanOnStartup: Flow<Boolean> = context.dataStore.data.map {
        it[AUTO_SCAN_ON_STARTUP_KEY] ?: true
    }

    val deferScanDuringPlayback: Flow<Boolean> = context.dataStore.data.map {
        it[DEFER_SCAN_DURING_PLAYBACK_KEY] ?: true
    }

    val autoScanLrcFiles: Flow<Boolean> = context.dataStore.data.map {
        it[AUTO_SCAN_LRC_FILES_KEY] ?: true
    }

    val augmentMetadataFromTags: Flow<Boolean> = context.dataStore.data.map {
        it[AUGMENT_METADATA_FROM_TAGS_KEY] ?: true
    }

    val extractArtistsFromTitle: Flow<Boolean> = context.dataStore.data.map {
        it[EXTRACT_ARTISTS_FROM_TITLE_KEY] ?: false
    }

    /** Comma-separated list of delimiters used to split multi-artist strings. */
    val artistDelimiters: Flow<String> = context.dataStore.data.map {
        it[ARTIST_DELIMITERS_KEY] ?: ", / & ; ft. feat."
    }

    /** Minimum bitrate in kbps. 0 = disabled (no filter). */
    val minBitrateKbps: Flow<Int> = context.dataStore.data.map {
        it[MIN_BITRATE_KBPS_KEY] ?: 0
    }

    /** Epoch-ms timestamp of the last successful scan. 0 = never synced (full scan). */
    val lastSyncTimestamp: Flow<Long> = context.dataStore.data.map {
        it[LAST_SYNC_TIMESTAMP_KEY] ?: 0L
    }

    /** Last MediaStore generation snapshot recorded during a library sync. 0 = unknown. */
    val lastMediaStoreGeneration: Flow<Long> = context.dataStore.data.map {
        it[LAST_MEDIA_STORE_GENERATION_KEY] ?: 0L
    }

    suspend fun getLastMediaStoreGeneration(): Long {
        return context.dataStore.data.map { it[LAST_MEDIA_STORE_GENERATION_KEY] ?: 0L }.first()
    }

    suspend fun setLastMediaStoreGeneration(generation: Long) {
        context.dataStore.edit { it[LAST_MEDIA_STORE_GENERATION_KEY] = generation }
    }

    suspend fun setAutoScanOnStartup(value: Boolean) {
        context.dataStore.edit { it[AUTO_SCAN_ON_STARTUP_KEY] = value }
    }

    suspend fun setDeferScanDuringPlayback(value: Boolean) {
        context.dataStore.edit { it[DEFER_SCAN_DURING_PLAYBACK_KEY] = value }
    }

    suspend fun setAutoScanLrcFiles(value: Boolean) {
        context.dataStore.edit { it[AUTO_SCAN_LRC_FILES_KEY] = value }
    }

    suspend fun setAugmentMetadataFromTags(value: Boolean) {
        context.dataStore.edit { it[AUGMENT_METADATA_FROM_TAGS_KEY] = value }
    }

    suspend fun setExtractArtistsFromTitle(value: Boolean) {
        context.dataStore.edit { it[EXTRACT_ARTISTS_FROM_TITLE_KEY] = value }
    }

    suspend fun setArtistDelimiters(value: String) {
        context.dataStore.edit { it[ARTIST_DELIMITERS_KEY] = value }
    }

    suspend fun setMinBitrateKbps(value: Int) {
        context.dataStore.edit { it[MIN_BITRATE_KBPS_KEY] = value }
    }

    suspend fun setLastSyncTimestamp(timestampMs: Long) {
        context.dataStore.edit { it[LAST_SYNC_TIMESTAMP_KEY] = timestampMs }
    }

    suspend fun getLastSyncTimestamp(): Long {
        return context.dataStore.data.map { it[LAST_SYNC_TIMESTAMP_KEY] ?: 0L }.first()
    }



    suspend fun setCanvasEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[CANVAS_ENABLED_KEY] = enabled
        }
    }

    suspend fun setDynamicColorsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[DYNAMIC_COLORS_ENABLED_KEY] = enabled
        }
    }

    suspend fun setDeveloperOptionsUnlocked(unlocked: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[DEVELOPER_OPTIONS_UNLOCKED_KEY] = unlocked
        }
    }

    suspend fun setAutoUpdateEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_UPDATE_ENABLED_KEY] = enabled
        }
    }

    suspend fun setCanvasCacheLimitMb(limit: Int) {
        context.dataStore.edit { preferences ->
            preferences[CANVAS_CACHE_LIMIT_MB_KEY] = limit
        }
    }

    suspend fun setHeroCardPlayingStateEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[HERO_CARD_PLAYING_STATE_ENABLED_KEY] = enabled
        }
    }

    suspend fun setHeroCardIncludeArtistsAndAlbums(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[HERO_CARD_INCLUDE_ARTISTS_ALBUMS_KEY] = enabled
        }
    }

    suspend fun setNowPlayingStyle(style: NowPlayingStyle) {
        context.dataStore.edit {
            it[NOW_PLAYING_STYLE_KEY] = when (style) {
                NowPlayingStyle.ARC   -> "arc"
            }
        }
    }

    val autoplayEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[AUTOPLAY_ENABLED_KEY] ?: false
    }

    val skipSilenceEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[SKIP_SILENCE_ENABLED_KEY] ?: false
    }

    val resumeOnBluetoothEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[RESUME_ON_BLUETOOTH_ENABLED_KEY] ?: false
    }

    val audioDuckingEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[AUDIO_DUCKING_ENABLED_KEY] ?: true
    }

    val ambientLyricsEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[AMBIENT_LYRICS_ENABLED_KEY] ?: true
    }

    val usbDacEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[USB_DAC_ENABLED_KEY] ?: false
    }

    val ffmpegEac3Enabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[FFMPEG_EAC3_ENABLED_KEY] ?: false
    }

    suspend fun setAutoplayEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTOPLAY_ENABLED_KEY] = enabled
        }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SKIP_SILENCE_ENABLED_KEY] = enabled
        }
    }

    suspend fun setResumeOnBluetoothEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[RESUME_ON_BLUETOOTH_ENABLED_KEY] = enabled
        }
    }

    suspend fun setAudioDuckingEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUDIO_DUCKING_ENABLED_KEY] = enabled
        }
    }

    suspend fun setAmbientLyricsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AMBIENT_LYRICS_ENABLED_KEY] = enabled
        }
    }

    suspend fun setUsbDacEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[USB_DAC_ENABLED_KEY] = enabled
        }
    }

    suspend fun setFfmpegEac3Enabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[FFMPEG_EAC3_ENABLED_KEY] = enabled
        }
    }

    val fontScale: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[FONT_SCALE_KEY] ?: 1.0f
    }

    suspend fun setFontScale(scale: Float) {
        context.dataStore.edit { preferences ->
            preferences[FONT_SCALE_KEY] = scale
        }
    }

    val overrideFontScaleEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[OVERRIDE_FONT_SCALE_ENABLED_KEY] ?: false
    }

    suspend fun setOverrideFontScaleEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[OVERRIDE_FONT_SCALE_ENABLED_KEY] = enabled
        }
    }
}

