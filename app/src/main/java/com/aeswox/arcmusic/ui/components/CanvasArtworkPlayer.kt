package com.aeswox.arcmusic.ui.components

import android.view.TextureView
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.isEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Renders a looping, muted video canvas artwork (Spotify Canvas style).
 * Fades in once the first frame is rendered to avoid a jarring flash.
 * Pauses/resumes automatically with [isPlaying].
 */
@OptIn(UnstableApi::class)
@Composable
fun CanvasArtworkPlayer(
    url: String,
    isPlaying: Boolean,
    cacheDataSourceFactory: CacheDataSource.Factory? = null,
    modifier: Modifier = Modifier,
    onCanvasColorExtracted: ((Color) -> Unit)? = null,
    onCanvasFrameExtracted: ((Color, ImageBitmap) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isVideoReady by remember { mutableStateOf(false) }
    var firstFrameRendered by remember { mutableStateOf(false) }
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var isForeground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val latestOnCanvasColorExtracted by rememberUpdatedState(onCanvasColorExtracted)
    val latestOnCanvasFrameExtracted by rememberUpdatedState(onCanvasFrameExtracted)

    LaunchedEffect(url, firstFrameRendered) {
        if (firstFrameRendered) {
            kotlinx.coroutines.delay(100)
            isVideoReady = true

            // Wait a bit more for a representative frame beyond the fade-in
            kotlinx.coroutines.delay(300)
            val tv = textureViewRef ?: return@LaunchedEffect

            suspend fun captureCanvasFrame(view: TextureView): Pair<Color, android.graphics.Bitmap>? {
                val bmp = try {
                    view.getBitmap(128, 128)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    android.util.Log.e("CanvasArtworkPlayer", "Failed to capture canvas frame", e)
                    null
                } ?: return null

                return try {
                    val avgColor = withContext(Dispatchers.Default) {
                        val w = bmp.width
                        val h = bmp.height
                        if (w <= 0 || h <= 0) return@withContext null
                        // Match ArcNowPlayingScreen's static artwork sampling (bottom 20% strip)
                        val stripTop = (h * 0.80f).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
                        val stripHeight = (h - stripTop).coerceAtLeast(1)
                        val pixels = IntArray(w * stripHeight)
                        bmp.getPixels(pixels, 0, w, 0, stripTop, w, stripHeight)
                        var rSum = 0L; var gSum = 0L; var bSum = 0L
                        for (px in pixels) {
                            rSum += android.graphics.Color.red(px)
                            gSum += android.graphics.Color.green(px)
                            bSum += android.graphics.Color.blue(px)
                        }
                        val count = pixels.size.toLong().coerceAtLeast(1L)
                        Color(
                            red = (rSum / count).toInt().coerceIn(0, 255),
                            green = (gSum / count).toInt().coerceIn(0, 255),
                            blue = (bSum / count).toInt().coerceIn(0, 255)
                        )
                    }
                    if (avgColor == null) {
                        bmp.recycle()
                        null
                    } else {
                        avgColor to bmp
                    }
                } catch (ce: CancellationException) {
                    bmp.recycle()
                    throw ce
                } catch (e: Exception) {
                    bmp.recycle()
                    android.util.Log.e("CanvasArtworkPlayer", "Failed to sample canvas frame", e)
                    null
                }
            }

            var selected: Pair<Color, android.graphics.Bitmap>? = null
            try {
                selected = captureCanvasFrame(tv)
                if (selected != null && selected.first.luminance() < 0.03f) {
                    kotlinx.coroutines.delay(700)
                    val retry = captureCanvasFrame(tv)
                    if (retry != null) {
                        selected.second.recycle()
                        selected = retry
                    }
                }

                val result = selected ?: return@LaunchedEffect
                selected = null // Ownership transfers below
                val (avgColor, bmp) = result
                val frameCallback = latestOnCanvasFrameExtracted
                latestOnCanvasColorExtracted?.invoke(avgColor)
                if (frameCallback != null) {
                    // Do NOT recycle bmp — Compose holds and draws it via asImageBitmap()
                    frameCallback.invoke(avgColor, bmp.asImageBitmap())
                } else {
                    bmp.recycle()
                }
            } catch (ce: CancellationException) {
                selected?.second?.recycle()
                throw ce
            } catch (e: Exception) {
                selected?.second?.recycle()
                android.util.Log.e("CanvasArtworkPlayer", "Failed to extract canvas color", e)
            }
        }
    }
    val shouldPlay = isPlaying && isForeground
    val currentShouldPlay by rememberUpdatedState(shouldPlay)

    val exoPlayer = remember {
        val builder = ExoPlayer.Builder(context.applicationContext)
        if (cacheDataSourceFactory != null) {
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(cacheDataSourceFactory))
        }
        builder.build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus= */ false,
            )
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    // Track foreground lifecycle so video decoding stops when screen is off or app is backgrounded
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isForeground = true
                Lifecycle.Event.ON_STOP -> {
                    isForeground = false
                    exoPlayer.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Sync play/pause
    LaunchedEffect(shouldPlay) {
        exoPlayer.playWhenReady = shouldPlay
    }

    // Listen for first frame and errors
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("CanvasArtworkPlayer", "ExoPlayer Error: ${error.errorCodeName}", error)
                firstFrameRendered = false
                isVideoReady = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // Load media
    LaunchedEffect(url) {
        val normalized = url.trim()
        val isM3u8 = normalized.contains(".m3u8", ignoreCase = true) ||
            normalized.contains("apple.com") || normalized.contains("itunes.apple")
        val mimeType = when {
            isM3u8 -> MimeTypes.APPLICATION_M3U8
            normalized.lowercase(Locale.ROOT).contains(".mp4") -> MimeTypes.VIDEO_MP4
            else -> MimeTypes.APPLICATION_M3U8
        }
        firstFrameRendered = false
        isVideoReady = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.setMediaItem(
            MediaItem.Builder().setUri(normalized).setMimeType(mimeType).build()
        )
        exoPlayer.prepare()
        exoPlayer.playWhenReady = currentShouldPlay
    }

    // Release player when composable leaves
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    val alpha by animateFloatAsState(
        targetValue = if (isVideoReady) 1f else 0f,
        animationSpec = if (isVideoReady) tween(durationMillis = 600) else androidx.compose.animation.core.snap(),
        label = "canvasAlpha"
    )

    AndroidView(
        modifier = modifier.alpha(alpha),
        factory = { ctx ->
            AspectRatioFrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setAspectRatio(1f)
                if (childCount == 0) {
                    val textureView = TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                    }
                    addView(textureView)
                    textureViewRef = textureView
                    exoPlayer.setVideoTextureView(textureView)
                }
            }
        },
        update = { /* player is managed by LaunchedEffect; no update needed */ }
    )
}
