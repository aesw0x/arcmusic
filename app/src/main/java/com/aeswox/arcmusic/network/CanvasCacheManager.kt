package com.aeswox.arcmusic.network

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import com.aeswox.arcmusic.data.SettingsRepository

@UnstableApi
@Singleton
class CanvasCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private var simpleCache: SimpleCache? = null
    private var cacheDataSourceFactory: CacheDataSource.Factory? = null
    private val _cacheDataSourceFactoryFlow = MutableStateFlow<CacheDataSource.Factory?>(null)
    val cacheDataSourceFactoryFlow: StateFlow<CacheDataSource.Factory?> = _cacheDataSourceFactoryFlow.asStateFlow()
    private var currentLimitBytes: Long = 250L * 1024L * 1024L

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val initialLimitMb = settingsRepository.canvasCacheLimitMb.first().coerceAtLeast(50)
            currentLimitBytes = initialLimitMb * 1024L * 1024L
            initializeCache()
        }
    }

    @Synchronized
    private fun initializeCache() {
        if (simpleCache != null) return
        val cacheDir = File(context.cacheDir, "canvas_cache")
        val evictor = LeastRecentlyUsedCacheEvictor(currentLimitBytes.coerceAtLeast(50L * 1024L * 1024L))
        val databaseProvider = StandaloneDatabaseProvider(context)
        
        simpleCache = SimpleCache(cacheDir, evictor, databaseProvider)
        
        val upstreamFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            
        val factory = CacheDataSource.Factory()
            .setCache(simpleCache!!)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        cacheDataSourceFactory = factory
        _cacheDataSourceFactoryFlow.value = factory
    }

    @Synchronized
    fun getCacheDataSourceFactory(): CacheDataSource.Factory {
        if (cacheDataSourceFactory == null) {
            initializeCache()
        }
        return cacheDataSourceFactory!!
    }

    @Synchronized
    fun getCache(): SimpleCache {
        if (simpleCache == null) {
            initializeCache()
        }
        return simpleCache!!
    }

    @Synchronized
    fun clearCache() {
        simpleCache?.let {
            for (key in it.keys) {
                it.removeResource(key)
            }
        }
    }

    fun getCacheSizeBytes(): Long {
        return simpleCache?.cacheSpace ?: 0L
    }
}
