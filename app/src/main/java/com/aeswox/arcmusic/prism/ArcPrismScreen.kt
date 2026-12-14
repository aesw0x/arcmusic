package com.aeswox.arcmusic.prism

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.aeswox.arcmusic.AppCornerRadius
import com.aeswox.arcmusic.GlassCard
import com.aeswox.arcmusic.NightOwlPersonalityCard
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.playback.extractor.CustomExtractorsFactory
import com.aeswox.arcmusic.rememberArcIsForeground
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.components.ArtistImage
import com.aeswox.arcmusic.ui.haptics.AppHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SLIDE_DURATION_MS = 7500

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun buildPrismPreviewPlayer(context: android.content.Context): ExoPlayer {
    val audioAttributes = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
        .build()
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context, CustomExtractorsFactory()))
        .setAudioAttributes(audioAttributes, false)
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
        }
}

@Composable
fun ArcPrismScreen(
    report: ArcPrismReport,
    onClose: () -> Unit,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onSavePlaylist: ((Boolean) -> Unit) -> Unit,
    onSelectYear: (Int) -> Unit = {},
    onSaveUnskippablesPlaylist: ((Boolean) -> Unit) -> Unit = {},
    onPauseMainPlayback: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isForeground = rememberArcIsForeground()
    val captureLayer = rememberGraphicsLayer()
    val currentOnPauseMainPlayback by rememberUpdatedState(onPauseMainPlayback)

    val slides = remember(report) {
        buildList {
            if (!report.hasData) {
                add(PrismSlideType.INTRO)
                return@buildList
            }
            add(PrismSlideType.INTRO)
            if (report.topTracks.isNotEmpty()) {
                add(PrismSlideType.TOP_TRACK)
                add(PrismSlideType.TOP_TRACKS)
            }
            if (report.topArtists.isNotEmpty()) {
                add(PrismSlideType.TOP_ARTISTS)
            }
            if (report.unskippableTracks.isNotEmpty()) {
                add(PrismSlideType.UNSKIPPABLES)
            }
            if (report.singleDayObsession != null ||
                report.afterMidnightTrack != null ||
                report.yearBookends != null ||
                report.yearOverYearDelta != null
            ) {
                add(PrismSlideType.MOMENTS)
            }
            add(PrismSlideType.AUDIOPHILE_DNA)
            add(PrismSlideType.RHYTHM)
            if (report.topAlbums.isNotEmpty() || report.topGenres.isNotEmpty()) {
                add(PrismSlideType.ALBUMS_GENRES)
            }
            add(PrismSlideType.SUMMARY)
        }
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    var isHoldingPause by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var playlistSaved by remember(report.year) { mutableStateOf(false) }
    var unskippablesSaved by remember(report.year) { mutableStateOf(false) }
    var showYearPicker by remember { mutableStateOf(false) }
    var isSoundMuted by remember { mutableStateOf(false) }
    var progressResetNonce by remember { mutableIntStateOf(0) }

    val slideProgress = remember { Animatable(0f) }

    // Dedicated lightweight soundtrack preview player
    val previewPlayer = remember(context) { buildPrismPreviewPlayer(context) }
    var currentPreviewTrackId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(previewPlayer) {
        onDispose {
            try {
                previewPlayer.pause()
                previewPlayer.release()
            } catch (_: Exception) {
            }
        }
    }

    val currentSlide = slides.getOrElse(pagerState.currentPage) { PrismSlideType.INTRO }
    val previewTrack: Track? = remember(report, currentSlide) {
        when (currentSlide) {
            PrismSlideType.TOP_ARTISTS -> {
                val leadArtist = report.topArtists.firstOrNull()?.name
                report.topTracks.firstOrNull { it.track.artist.equals(leadArtist, ignoreCase = true) }?.track
                    ?: report.topTracks.firstOrNull()?.track
            }
            PrismSlideType.UNSKIPPABLES -> report.unskippableTracks.firstOrNull()?.track
            PrismSlideType.MOMENTS -> report.singleDayObsession?.track
                ?: report.afterMidnightTrack?.track
                ?: report.topTracks.firstOrNull()?.track
            PrismSlideType.AUDIOPHILE_DNA, PrismSlideType.RHYTHM, PrismSlideType.ALBUMS_GENRES ->
                report.topTracks.getOrNull(1)?.track ?: report.topTracks.firstOrNull()?.track
            else -> report.topTracks.firstOrNull()?.track
        }
    }

    LaunchedEffect(previewTrack?.id, isSoundMuted, isForeground, report.hasData) {
        val track = previewTrack
        if (!report.hasData || isSoundMuted || !isForeground || track == null) {
            try {
                previewPlayer.volume = 0f
                previewPlayer.pause()
            } catch (_: Exception) {
            }
            return@LaunchedEffect
        }
        try {
            previewPlayer.volume = 0f
            if (currentPreviewTrackId != track.id) {
                currentPreviewTrackId = track.id
                val mediaUri = if (track.filePath.startsWith("content://") || track.filePath.startsWith("http")) {
                    Uri.parse(track.filePath)
                } else {
                    Uri.fromFile(File(track.filePath))
                }
                previewPlayer.setMediaItem(MediaItem.fromUri(mediaUri))
                previewPlayer.prepare()
                val seekPos = (track.durationMs * 0.35f).toLong().coerceAtLeast(0L)
                if (seekPos > 0L) previewPlayer.seekTo(seekPos)
            }
            currentOnPauseMainPlayback()
            previewPlayer.playWhenReady = true
            previewPlayer.play()

            // Wait until ExoPlayer is actually producing audio before ramping volume
            var waitedMs = 0
            while ((previewPlayer.playbackState != Player.STATE_READY || !previewPlayer.isPlaying) && waitedMs < 2500) {
                if (isSoundMuted || !isForeground) {
                    previewPlayer.volume = 0f
                    previewPlayer.pause()
                    return@LaunchedEffect
                }
                delay(25)
                waitedMs += 25
            }

            // Smooth perceptual quadratic ease-in fade to 0.50f over ~1.4s
            val steps = 35
            for (s in 1..steps) {
                if (isSoundMuted || !isForeground) {
                    previewPlayer.volume = 0f
                    previewPlayer.pause()
                    return@LaunchedEffect
                }
                val t = s.toFloat() / steps
                previewPlayer.volume = 0.50f * (t * t)
                delay(40)
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect {
                AppHaptics.click()
            }
    }

    LaunchedEffect(pagerState.currentPage, progressResetNonce, slides.size) {
        slideProgress.snapTo(0f)
    }

    val shouldRunStoryTimer = report.hasData &&
        slides.size > 1 &&
        isForeground &&
        !isHoldingPause &&
        !isExporting &&
        !showYearPicker &&
        !pagerState.isScrollInProgress

    LaunchedEffect(pagerState.currentPage, shouldRunStoryTimer, progressResetNonce) {
        if (!shouldRunStoryTimer) return@LaunchedEffect
        val remaining = (1f - slideProgress.value).coerceIn(0f, 1f)
        val remainingMs = (remaining * SLIDE_DURATION_MS).roundToInt().coerceAtLeast(1)
        slideProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing)
        )
        if (slideProgress.value >= 0.999f && pagerState.currentPage < slides.lastIndex) {
            pagerState.animateScrollToPage(
                page = pagerState.currentPage + 1,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessLow)
            )
        }
    }

    val holdScale by animateFloatAsState(
        targetValue = if (isHoldingPause) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "prism_hold_scale"
    )

    fun navigateStep(forward: Boolean) {
        scope.launch {
            val current = pagerState.currentPage
            if (forward) {
                if (current < slides.lastIndex) {
                    AppHaptics.click()
                    pagerState.animateScrollToPage(
                        current + 1,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow)
                    )
                }
            } else {
                if (current > 0) {
                    AppHaptics.click()
                    pagerState.animateScrollToPage(
                        current - 1,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow)
                    )
                } else {
                    progressResetNonce++
                }
            }
        }
    }

    fun exportSlide(saveOnly: Boolean) {
        if (isExporting) return
        val slide = slides.getOrElse(pagerState.currentPage) { PrismSlideType.SUMMARY }
        scope.launch {
            isExporting = true
            try {
                val pngFile = try {
                    val bmp = captureLayer.toImageBitmap().asAndroidBitmap()
                    PrismShareRenderer.saveBitmapToCachePng(context, bmp, report.year, slide)
                } catch (_: Exception) {
                    PrismShareRenderer.renderSlideToPng(context, report, slide)
                }
                if (saveOnly) {
                    val saved = PrismShareRenderer.saveImageToGallery(context, pngFile)
                    Toast.makeText(
                        context,
                        if (saved) "Saved to Pictures/ArcMusic" else "Could not save image",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    PrismShareRenderer.shareToSystemSheet(context, pngFile)
                }
            } catch (_: Exception) {
                Toast.makeText(context, "Could not export image", Toast.LENGTH_SHORT).show()
            } finally {
                isExporting = false
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Captured Poster Region (pure Opal backdrop + badge + slide content; excludes UI buttons/chrome)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = holdScale
                    scaleY = holdScale
                }
                .drawWithContent {
                    captureLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(captureLayer)
                }
        ) {
            OpalAnimatedBackdrop(
                slideIndex = pagerState.currentPage,
                active = isForeground && !isHoldingPause,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f))
                            .jellyClick(enabled = report.availableYears.size > 1) {
                                AppHaptics.click()
                                showYearPicker = !showYearPicker
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "ARC PRISM • ${report.year}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (report.availableYears.size > 1) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Switch Year",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(slides.size) {
                            val slop = viewConfiguration.touchSlop
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downX = down.position.x
                                    val downY = down.position.y
                                    val downTime = down.uptimeMillis
                                    var dragExceeded = false
                                    var holdTriggered = false

                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        val dx = abs(change.position.x - downX)
                                        val dy = abs(change.position.y - downY)
                                        if (dx > slop || dy > slop) {
                                            dragExceeded = true
                                            if (holdTriggered) {
                                                holdTriggered = false
                                                isHoldingPause = false
                                            }
                                        }
                                        val heldMs = change.uptimeMillis - downTime
                                        if (!dragExceeded && !holdTriggered && heldMs >= 200L && !change.isConsumed) {
                                            holdTriggered = true
                                            isHoldingPause = true
                                        }
                                        if (change.changedToUpIgnoreConsumed()) {
                                            val wasConsumedByChild = change.isConsumed
                                            val elapsed = change.uptimeMillis - downTime
                                            if (holdTriggered) {
                                                isHoldingPause = false
                                            } else if (!wasConsumedByChild && !dragExceeded && elapsed < 260L) {
                                                val w = size.width.toFloat()
                                                if (downX < w * 0.28f) {
                                                    navigateStep(forward = false)
                                                } else if (downX > w * 0.72f) {
                                                    navigateStep(forward = true)
                                                }
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    HorizontalPager(
                        state = pagerState,
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            snapAnimationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessLow
                            )
                        ),
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val slideType = slides[page]
                        val isCurrent = pagerState.currentPage == page
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                    val absOff = abs(pageOffset).coerceIn(0f, 1f)
                                    val scale = 1f - absOff * 0.08f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = 1f - absOff * 0.35f
                                    translationX = pageOffset * -28f
                                }
                        ) {
                            when (slideType) {
                                PrismSlideType.INTRO -> PrismIntroSlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    onExploreClick = { navigateStep(forward = true) }
                                )
                                PrismSlideType.TOP_TRACK -> PrismTopTrackSlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    onPlayAnthem = {
                                        report.topTracks.firstOrNull()?.let { top ->
                                            isSoundMuted = true
                                            previewPlayer.pause()
                                            AppHaptics.click()
                                            onPlayTrack(top.track, report.topTracks.map { it.track })
                                        }
                                    }
                                )
                                PrismSlideType.TOP_TRACKS -> PrismTopTracksSlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    playlistSaved = playlistSaved,
                                    onPlayTrack = { track ->
                                        isSoundMuted = true
                                        previewPlayer.pause()
                                        AppHaptics.click()
                                        onPlayTrack(track, report.topTracks.map { it.track })
                                    },
                                    onSavePlaylist = {
                                        AppHaptics.click()
                                        onSavePlaylist { ok -> if (ok) playlistSaved = true }
                                    }
                                )
                                PrismSlideType.TOP_ARTISTS -> PrismTopArtistsSlide(
                                    report = report,
                                    slideActive = isCurrent
                                )
                                PrismSlideType.UNSKIPPABLES -> PrismUnskippablesSlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    playlistSaved = unskippablesSaved,
                                    onPlayTrack = { track ->
                                        isSoundMuted = true
                                        previewPlayer.pause()
                                        AppHaptics.click()
                                        onPlayTrack(track, report.unskippableTracks.map { it.track })
                                    },
                                    onSaveUnskippablesPlaylist = {
                                        AppHaptics.click()
                                        onSaveUnskippablesPlaylist { ok -> if (ok) unskippablesSaved = true }
                                    }
                                )
                                PrismSlideType.MOMENTS -> PrismMomentsSlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    onPlayTrack = { track ->
                                        isSoundMuted = true
                                        previewPlayer.pause()
                                        AppHaptics.click()
                                        onPlayTrack(track, listOf(track))
                                    }
                                )
                                PrismSlideType.AUDIOPHILE_DNA -> PrismAudiophileSlide(
                                    report = report,
                                    slideActive = isCurrent
                                )
                                PrismSlideType.RHYTHM -> PrismRhythmSlide(
                                    report = report,
                                    slideActive = isCurrent
                                )
                                PrismSlideType.ALBUMS_GENRES -> PrismAlbumsGenresSlide(
                                    report = report,
                                    slideActive = isCurrent
                                )
                                PrismSlideType.SUMMARY -> PrismSummarySlide(
                                    report = report,
                                    slideActive = isCurrent,
                                    isForeground = isForeground,
                                    playlistSaved = playlistSaved,
                                    isExporting = isExporting,
                                    onSavePlaylist = {
                                        AppHaptics.click()
                                        onSavePlaylist { ok -> if (ok) playlistSaved = true }
                                    },
                                    onSaveImage = {
                                        AppHaptics.click()
                                        exportSlide(saveOnly = true)
                                    },
                                    onShareImage = {
                                        AppHaptics.click()
                                        exportSlide(saveOnly = false)
                                    }
                                )
                            }
                        }
                    }
                }

                if (report.hasData && currentSlide != PrismSlideType.SUMMARY) {
                    Spacer(modifier = Modifier.height(78.dp))
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }

        // Interactive Overlay Controls (Excluded from captured PNG posters)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            StoryProgressStrip(
                totalSteps = slides.size,
                currentStep = pagerState.currentPage,
                currentProgress = slideProgress.value,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            // Right-aligned Mute + Close controls (aligned with left badge in captured layer)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (report.hasData && previewTrack != null) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f))
                            .jellyClick {
                                AppHaptics.click()
                                isSoundMuted = !isSoundMuted
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSoundMuted) {
                                Icons.AutoMirrored.Filled.VolumeOff
                            } else {
                                Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = if (isSoundMuted) "Unmute Preview" else "Mute Preview",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f))
                        .jellyClick {
                            AppHaptics.click()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Arc Prism",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Year switcher dropdown strip
            AnimatedVisibility(
                visible = showYearPicker && report.availableYears.size > 1,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    items(report.availableYears.size) { idx ->
                        val y = report.availableYears[idx]
                        val selected = y == report.year
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f)
                                )
                                .jellyClick {
                                    AppHaptics.click()
                                    showYearPicker = false
                                    onSelectYear(y)
                                    scope.launch { pagerState.scrollToPage(0) }
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = y.toString(),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (report.hasData && currentSlide != PrismSlideType.SUMMARY) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OpalActionPill(
                        text = if (isExporting) "Saving..." else "Save",
                        icon = Icons.Default.Download,
                        filled = false,
                        isLoading = isExporting,
                        onClick = {
                            AppHaptics.click()
                            exportSlide(saveOnly = true)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OpalActionPill(
                        text = "Share",
                        icon = Icons.Default.IosShare,
                        filled = true,
                        isLoading = isExporting,
                        onClick = {
                            AppHaptics.click()
                            exportSlide(saveOnly = false)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryProgressStrip(
    totalSteps: Int,
    currentStep: Int,
    currentProgress: Float,
    modifier: Modifier = Modifier
) {
    val opal = rememberOpalPalette()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for (i in 0 until totalSteps) {
            val fill = when {
                i < currentStep -> 1f
                i == currentStep -> currentProgress.coerceIn(0f, 1f)
                else -> 0f
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(opal.progressTrack)
            ) {
                if (fill > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fill)
                            .clip(RoundedCornerShape(100.dp))
                            .background(opal.progressFill)
                    )
                }
            }
        }
    }
}

@Composable
private fun OpalActionPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    filled: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (filled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f)
    }
    val contentColor = if (filled) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(bgColor)
            .jellyClick(enabled = !isLoading, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = contentColor
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OpalOdometerNumber(
    targetValue: Long,
    slideActive: Boolean,
    color: Color,
    fontSizeSp: Float = 62f,
    suffix: String = ""
) {
    val anim = remember(targetValue) { Animatable(0f) }
    LaunchedEffect(slideActive, targetValue) {
        if (slideActive) {
            anim.snapTo(0f)
            anim.animateTo(
                targetValue = targetValue.toFloat(),
                animationSpec = tween(durationMillis = 1050)
            )
        }
    }
    Text(
        text = "${anim.value.roundToInt()}$suffix",
        style = MaterialTheme.typography.displayLarge.copy(
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1.5).sp
        ),
        color = color,
        maxLines = 1
    )
}

@Composable
private fun PrismIntroSlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    onExploreClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        if (!report.hasData) {
            GlassCard {
                Column(modifier = Modifier.padding(28.dp)) {
                    Text(
                        text = "Your ${report.year} Prism\nis Warming Up",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Play songs during ${report.year} in ArcMusic and return here to see your yearly top artists, never-skipped anthems, and audio DNA.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Column
        }

        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Text(
                text = "Your ${report.year}\nin Sound",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 42.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = opal.ink
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 120) {
            Text(
                text = "Every track, late night, and replay from ${report.year}.",
                style = MaterialTheme.typography.bodyLarge,
                color = opal.inkSecondary
            )
        }
        Spacer(modifier = Modifier.height(26.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 200) {
            GlassCard {
                Column(modifier = Modifier.padding(26.dp)) {
                    Text(
                        text = "TIME INSIDE THE MUSIC",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OpalOdometerNumber(
                        targetValue = report.totalMinutes,
                        slideActive = slideActive,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSizeSp = 64f
                    )
                    val hrs = report.totalMinutes / 60L
                    val mins = report.totalMinutes % 60L
                    Text(
                        text = "minutes listened • ${hrs}h ${mins}m total",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 320) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OpalStatMiniCard(
                    value = "${report.totalPlays}",
                    label = "Total Plays",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                OpalStatMiniCard(
                    value = "${report.uniqueTracks}",
                    label = "Songs",
                    accentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                OpalStatMiniCard(
                    value = "${report.uniqueArtists}",
                    label = "Artists",
                    accentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 420) {
            OpalActionPill(
                text = "Tap right or swipe to unfold",
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                filled = false,
                isLoading = false,
                onClick = onExploreClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun OpalStatMiniCard(
    value: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = accentColor,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PrismTopTrackSlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    onPlayAnthem: () -> Unit
) {
    val top = report.topTracks.firstOrNull() ?: return
    val art = top.track.artworkUri ?: top.track.albumId?.let { "content://media/external/audio/albumart/$it" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 50) {
            Text(
                text = "YOUR #1 ANTHEM",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                ),
                color = opal.inkSecondary
            )
        }
        Spacer(modifier = Modifier.height(14.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 150) {
            GlassCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(24.dp))
                    ) {
                        if (art != null) {
                            AsyncImage(
                                model = art,
                                contentDescription = top.track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = top.track.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = top.track.artist,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${top.playCount} plays • ${top.totalMinutes} min",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    OpalActionPill(
                        text = "Play Anthem",
                        icon = Icons.Default.PlayArrow,
                        filled = true,
                        isLoading = false,
                        onClick = onPlayAnthem,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun PrismTopTracksSlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    playlistSaved: Boolean,
    onPlayTrack: (Track) -> Unit,
    onSavePlaylist: () -> Unit
) {
    val maxPlays = report.topTracks.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Text(
                    text = "Top Songs",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink
                )
                Text(
                    text = "Tap any track to play, or save them all as a playlist",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        report.topTracks.forEachIndexed { idx, item ->
            val art = item.track.artworkUri ?: item.track.albumId?.let { "content://media/external/audio/albumart/$it" }
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 90 + idx * 70) {
                GlassCard(
                    modifier = Modifier
                        .padding(bottom = 10.dp)
                        .jellyClick { onPlayTrack(item.track) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(24.dp)
                            )
                            AsyncImage(
                                model = art,
                                contentDescription = item.track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.track.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${item.playCount}×",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val frac = (item.playCount.toFloat() / maxPlays.toFloat()).coerceIn(0.12f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(frac)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(opal.accentBrush)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 460) {
            OpalActionPill(
                text = if (playlistSaved) "Saved \"Arc Prism ${report.year}\"" else "Save Arc Prism ${report.year} Playlist",
                icon = if (playlistSaved) Icons.Default.Check else Icons.AutoMirrored.Filled.PlaylistAdd,
                filled = false,
                isLoading = false,
                onClick = { if (!playlistSaved) onSavePlaylist() },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PrismTopArtistsSlide(
    report: ArcPrismReport,
    slideActive: Boolean
) {
    val lead = report.topArtists.firstOrNull() ?: return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Text(
                    text = "Top Artists",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink
                )
                Text(
                    text = "The voices you kept closest in ${report.year}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 120) {
            GlassCard {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(94.dp)
                            .clip(CircleShape)
                            .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                    ) {
                        ArtistImage(
                            model = lead.photoUri,
                            contentDescription = lead.name,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "#1 ARTIST",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = lead.name,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${lead.totalMinutes} min • ${lead.sharePercent}% of your listening",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        report.topArtists.drop(1).forEachIndexed { idx, artist ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 220 + idx * 70) {
                GlassCard(modifier = Modifier.padding(bottom = 10.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "#${idx + 2}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                        ) {
                            ArtistImage(
                                model = artist.photoUri,
                                contentDescription = artist.name,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${artist.playCount} plays",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${artist.totalMinutes}m",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrismUnskippablesSlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    playlistSaved: Boolean,
    onPlayTrack: (Track) -> Unit,
    onSaveUnskippablesPlaylist: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = null,
                        tint = Color(0xFF3E9A88),
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "Never Skipped",
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = opal.ink
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Every time these started playing, you stayed till the final note.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        report.unskippableTracks.forEachIndexed { idx, item ->
            val pct = (item.completionRate * 100f).roundToInt().coerceIn(0, 100)
            val art = item.track.artworkUri ?: item.track.albumId?.let { "content://media/external/audio/albumart/$it" }
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 110 + idx * 80) {
                GlassCard(
                    modifier = Modifier
                        .padding(bottom = 11.dp)
                        .jellyClick { onPlayTrack(item.track) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = art,
                            contentDescription = item.track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.track.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.track.artist} • ${item.playCount} full plays",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(opal.mintBadgeBg)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = opal.mintBadgeText
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 480) {
            OpalActionPill(
                text = if (playlistSaved) "Saved \"Never Skipped ${report.year}\"" else "Save Never Skipped Playlist",
                icon = if (playlistSaved) Icons.Default.Check else Icons.AutoMirrored.Filled.PlaylistAdd,
                filled = false,
                isLoading = false,
                onClick = { if (!playlistSaved) onSaveUnskippablesPlaylist() },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PrismMomentsSlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    onPlayTrack: (Track) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Text(
                    text = "${report.year} Moments",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink
                )
                Text(
                    text = "Signature snapshots from your listening year",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        report.singleDayObsession?.let { obsession ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 110) {
                GlassCard(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .jellyClick { onPlayTrack(obsession.track) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "SINGLE-DAY OBSESSION",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "On ${obsession.formattedDate}, you played ${obsession.track.title} ${obsession.playCount} times.",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = obsession.track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        report.afterMidnightTrack?.let { midnight ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 190) {
                GlassCard(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .jellyClick { onPlayTrack(midnight.track) }
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(opal.glacierBadgeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.NightsStay, null, tint = opal.glacierBadgeText, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AFTER-MIDNIGHT COMPANION",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = midnight.track.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${midnight.playCount} plays between 12 AM – 4 AM",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        report.yearBookends?.let { bookends ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 270) {
                GlassCard(modifier = Modifier.padding(bottom = 12.dp)) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WbTwilight, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "YEAR BOOKENDS",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "First (${bookends.firstDate}): ${bookends.firstTrack.title}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Latest (${bookends.lastDate}): ${bookends.lastTrack.title}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        report.yearOverYearDelta?.let { delta ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 350) {
                GlassCard {
                    Column(modifier = Modifier.padding(18.dp)) {
                        val sign = if (delta.minutesDeltaPercent >= 0) "+" else ""
                        Text(
                            text = "VS ${delta.previousYear}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${sign}${delta.minutesDeltaPercent}% listening time compared to ${delta.previousYear}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (delta.newTopArtistCrown && delta.previousTopArtist != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "New #1 Artist (took the crown from ${delta.previousTopArtist})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrismAudiophileSlide(
    report: ArcPrismReport,
    slideActive: Boolean
) {
    val dna = report.audiophileDna
    val ringSweep by animateFloatAsState(
        targetValue = if (slideActive) (dna.losslessPercent.coerceIn(4, 100) / 100f) * 360f else 0f,
        animationSpec = tween(durationMillis = 1100),
        label = "audiophile_ring"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "AUDIOPHILE DNA",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    ),
                    color = opal.inkSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = dna.tierTitle,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 150) {
            GlassCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(164.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val ringTrack = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 16.dp.toPx()
                            drawArc(
                                color = ringTrack,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            drawArc(
                                brush = Brush.sweepGradient(opal.ringStops),
                                startAngle = -90f,
                                sweepAngle = ringSweep,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${dna.losslessPercent}%",
                                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "LOSSLESS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = dna.tierBlurb,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OpalStatMiniCard(
                            value = dna.topFormat,
                            label = "Top Format",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        OpalStatMiniCard(
                            value = "${dna.avgBitrateKbps}k",
                            label = "Avg Bitrate",
                            accentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        OpalStatMiniCard(
                            value = "${dna.hiResPercent}%",
                            label = "Hi-Res",
                            accentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrismRhythmSlide(
    report: ArcPrismReport,
    slideActive: Boolean
) {
    val maxHourMin = (report.minutesByHour.maxOrNull() ?: 1L).coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Text(
                    text = "Listening Rhythm",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink
                )
                Text(
                    text = "Your listening personality and daily rhythm in ${report.year}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Exact Listening Personality card from ListeningStatsScreen
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 120) {
            NightOwlPersonalityCard(
                minutesByHour = report.minutesByHour,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 200) {
            GlassCard {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "PEAK HOUR • ${report.personality.peakHourLabel}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val barMuted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                    val barPeak = MaterialTheme.colorScheme.primary
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(78.dp)
                    ) {
                        val barCount = 24
                        val gap = 4.dp.toPx()
                        val barWidth = (size.width - gap * (barCount - 1)) / barCount
                        for (h in 0 until barCount) {
                            val mins = report.minutesByHour.getOrElse(h) { 0L }
                            val ratio = (mins.toFloat() / maxHourMin.toFloat()).coerceIn(0.08f, 1f)
                            val bh = size.height * ratio
                            val left = h * (barWidth + gap)
                            val isPeak = h == report.personality.peakHour
                            drawRoundRect(
                                color = if (isPeak) barPeak else barMuted,
                                topLeft = Offset(left, size.height - bh),
                                size = Size(barWidth, bh),
                                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("12 AM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("12 PM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("11 PM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 280) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Icon(Icons.Default.LocalFireDepartment, null, tint = Color(0xFFC2679D), modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${report.longestStreakDays} Days",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Longest Streak",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                GlassCard(modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Icon(Icons.Default.GraphicEq, null, tint = Color(0xFF3E9A88), modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = report.peakDay?.formattedDate ?: (report.peakMonthName ?: "${report.year}"),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = report.peakDay?.let { "${it.minutes} min peak day" } ?: "Biggest Month",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrismAlbumsGenresSlide(
    report: ArcPrismReport,
    slideActive: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        val opal = rememberOpalPalette()
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 40) {
            Column {
                Text(
                    text = "Albums & Genres",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = opal.ink
                )
                Text(
                    text = "Worlds you pressed play on in ${report.year}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = opal.inkSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        report.topAlbums.take(3).forEachIndexed { idx, album ->
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 110 + idx * 80) {
                GlassCard(modifier = Modifier.padding(bottom = 11.dp)) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AsyncImage(
                            model = album.artworkUri,
                            contentDescription = album.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TOP ALBUM #${idx + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = album.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${album.artist} • ${album.totalMinutes} min",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (report.topGenres.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 360) {
                GlassCard {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "SONIC SPECTRUM",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val pillColors = opal.genrePillColors
                            report.topGenres.forEachIndexed { idx, genre ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(pillColors[idx % pillColors.size].copy(alpha = 0.90f))
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "${genre.name} • ${genre.sharePercent}%",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = opal.genrePillText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrismSummarySlide(
    report: ArcPrismReport,
    slideActive: Boolean,
    isForeground: Boolean,
    playlistSaved: Boolean,
    isExporting: Boolean,
    onSavePlaylist: () -> Unit,
    onSaveImage: () -> Unit,
    onShareImage: () -> Unit
) {
    val opal = rememberOpalPalette()
    val leadArt = report.topTracks.firstOrNull()?.track?.artworkUri
        ?: report.topAlbums.firstOrNull()?.artworkUri
        ?: report.topArtists.firstOrNull()?.photoUri
    val tilt by rememberPrismGyroTilt(active = slideActive && isForeground)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 50) {
            val cardShape = RoundedCornerShape(AppCornerRadius)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        rotationY = tilt.x * 5.5f
                        rotationX = -tilt.y * 5.5f
                        cameraDistance = 12f * density
                        shape = cardShape
                        clip = true
                    }
            ) {
                GlassCard(
                    modifier = Modifier
                        .clip(cardShape)
                        .drawWithContent {
                            drawContent()
                            val w = size.width
                            val h = size.height
                            if (w > 0f && h > 0f) {
                                val shiftX = w * (0.5f + tilt.x * 0.42f)
                                val shiftY = h * (0.5f + tilt.y * 0.42f)
                                val cornerPx = AppCornerRadius.toPx()
                                drawRoundRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            OpalColors.Rose.copy(alpha = if (opal.isDark) 0.08f else 0.14f),
                                            Color.White.copy(alpha = if (opal.isDark) 0.12f else 0.24f),
                                            OpalColors.Mint.copy(alpha = if (opal.isDark) 0.08f else 0.14f),
                                            Color.Transparent
                                        ),
                                        start = Offset(shiftX - w * 0.45f, shiftY - h * 0.45f),
                                        end = Offset(shiftX + w * 0.45f, shiftY + h * 0.45f)
                                    ),
                                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                                )
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(22.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            AsyncImage(
                                model = leadArt,
                                contentDescription = "Top Art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(86.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "MY ${report.year} PRISM",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.4.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${report.totalMinutes} min",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${report.personality.title} • ${report.audiophileDna.tierTitle}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "TOP ARTISTS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                report.topArtists.take(4).forEachIndexed { idx, a ->
                                    Text(
                                        text = "${idx + 1}. ${a.name}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.Medium
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "TOP SONGS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                report.topTracks.take(4).forEachIndexed { idx, t ->
                                    Text(
                                        text = "${idx + 1}. ${t.track.title}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.Medium
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        val unskipped = report.unskippableTracks.firstOrNull()
                        if (unskipped != null) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(opal.mintBadgeBg)
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Never Skipped: ${unskipped.track.title} (${(unskipped.completionRate * 100).roundToInt()}%)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = opal.mintBadgeText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        OpalStaggeredEntrance(slideActive = slideActive, delayMillis = 200) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OpalActionPill(
                    text = if (playlistSaved) "Saved Arc Prism ${report.year} Playlist" else "Save Arc Prism ${report.year} Playlist",
                    icon = if (playlistSaved) Icons.Default.Check else Icons.AutoMirrored.Filled.PlaylistAdd,
                    filled = false,
                    isLoading = false,
                    onClick = { if (!playlistSaved) onSavePlaylist() },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OpalActionPill(
                        text = if (isExporting) "Saving..." else "Save",
                        icon = Icons.Default.Download,
                        filled = false,
                        isLoading = isExporting,
                        onClick = onSaveImage,
                        modifier = Modifier.weight(1f)
                    )
                    OpalActionPill(
                        text = "Share",
                        icon = Icons.Default.IosShare,
                        filled = true,
                        isLoading = isExporting,
                        onClick = onShareImage,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
