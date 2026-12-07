package com.aeswox.arcmusic

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.aeswox.arcmusic.data.SettingsRepository
import com.aeswox.arcmusic.ui.animations.HeroPainterCache
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ArcMusicApplication : Application(), ImageLoaderFactory {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate() {
        super.onCreate()
        com.aeswox.arcmusic.ui.haptics.AppHaptics.init(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            launch {
                settingsRepository.hapticsEnabled.collect {
                    com.aeswox.arcmusic.ui.haptics.AppHaptics.isEnabled = it
                }
            }
            launch {
                settingsRepository.hapticIntensity.collect {
                    com.aeswox.arcmusic.ui.haptics.AppHaptics.intensity = it
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            HeroPainterCache.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        HeroPainterCache.clear()
    }

    override fun newImageLoader(): ImageLoader {
        val defaultCacheLimitMb = 250L
        return ImageLoader.Builder(this)
            .crossfade(true)
            .respectCacheHeaders(false)
            .placeholder(R.drawable.ic_music_placeholder)
            .error(R.drawable.ic_music_placeholder)
            .fallback(R.drawable.ic_music_placeholder)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(this.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(defaultCacheLimitMb * 1024L * 1024L)
                    .build()
            }
            .build()
    }
}
