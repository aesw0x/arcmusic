package com.aeswox.arcmusic.ui.animations

import android.graphics.drawable.ColorDrawable
import android.util.LruCache
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.math.pow

enum class LibraryHeroKind {
    Album,
    Artist,
    Playlist,
}

data class LibraryHeroSelection(
    val itemId: String,
    val kind: LibraryHeroKind,
    val targetId: String,
    val previewTitle: String,
    val previewArtworkUri: String?,
    val previewFallbackResId: Int? = null,
    val sourceBounds: Rect,
    val sourceCornerRadiusPx: Float,
    val sourceVisibleBounds: Rect = sourceBounds,
    val previewPainter: Painter? = null,
    val sourceChromeOverlay: (@Composable () -> Unit)? = null,
)

data class LibraryHeroSession(
    val selection: LibraryHeroSelection,
    val sessionId: Long,
    val parentSessionId: Long? = null,
    val stackDepth: Int = 0,
    val isClosing: Boolean = false,
    val reopenTrigger: Int = 0,
)

class HeroMorphStackState {
    var activeStack by mutableStateOf<List<LibraryHeroSession>>(emptyList())
        private set

    var closingSessions by mutableStateOf<List<LibraryHeroSession>>(emptyList())
        private set

    private var nextSessionId = 1L

    val allSessions: List<LibraryHeroSession>
        get() = activeStack + closingSessions

    val hasAnySession: Boolean
        get() = activeStack.isNotEmpty() || closingSessions.isNotEmpty()

    val hasActiveSession: Boolean
        get() = activeStack.isNotEmpty()

    val topActiveSession: LibraryHeroSession?
        get() = activeStack.lastOrNull()

    fun hiddenItemIdsFor(parentSessionId: Long?): Set<String> =
        allSessions.filter { it.parentSessionId == parentSessionId }.map { it.selection.itemId }.toSet()

    fun isInteractiveFor(parentSessionId: Long?): Boolean =
        if (parentSessionId == null) {
            activeStack.isEmpty()
        } else {
            activeStack.lastOrNull()?.sessionId == parentSessionId
        }

    fun isActiveSessionBlurred(sessionId: Long): Boolean {
        val idx = activeStack.indexOfFirst { it.sessionId == sessionId }
        return idx >= 0 && idx < activeStack.lastIndex
    }

    fun zIndexFor(session: LibraryHeroSession): Float =
        3f + session.stackDepth * 2f + if (session.isClosing) 1f else 0f

    fun open(selection: LibraryHeroSelection, parentSessionId: Long? = null) {
        val parentIndex = if (parentSessionId == null) {
            -1
        } else {
            activeStack.indexOfFirst { it.sessionId == parentSessionId }
        }
        if (parentSessionId != null && parentIndex == -1) return

        val keptActive = if (parentIndex >= 0) activeStack.take(parentIndex + 1) else emptyList()
        val displacedActive = if (parentIndex >= 0) activeStack.drop(parentIndex + 1) else activeStack
        val newDepth = keptActive.size

        val reopening = closingSessions.firstOrNull {
            it.selection.itemId == selection.itemId && it.parentSessionId == parentSessionId
        }
        if (reopening != null) {
            closingSessions = (closingSessions - reopening) + displacedActive.map { it.copy(isClosing = true) }
            activeStack = keptActive + reopening.copy(
                isClosing = false,
                reopenTrigger = reopening.reopenTrigger + 1,
                stackDepth = newDepth,
            )
            return
        }

        closingSessions = closingSessions + displacedActive.map { it.copy(isClosing = true) }
        activeStack = keptActive + LibraryHeroSession(
            selection = selection,
            sessionId = nextSessionId++,
            parentSessionId = parentSessionId,
            stackDepth = newDepth,
        )
    }

    fun beginDismiss(sessionId: Long) {
        val idx = activeStack.indexOfFirst { it.sessionId == sessionId }
        if (idx == -1) return
        val toClose = activeStack.drop(idx)
        activeStack = activeStack.take(idx)
        closingSessions = closingSessions + toClose.map { it.copy(isClosing = true) }
    }

    fun reopenClosing(sessionId: Long) {
        val closing = closingSessions.firstOrNull { it.sessionId == sessionId } ?: return
        val parentIdx = if (closing.parentSessionId == null) {
            -1
        } else {
            activeStack.indexOfFirst { it.sessionId == closing.parentSessionId }
        }
        if (closing.parentSessionId != null && parentIdx == -1) return

        val keptActive = if (parentIdx >= 0) activeStack.take(parentIdx + 1) else emptyList()
        val displaced = if (parentIdx >= 0) activeStack.drop(parentIdx + 1) else activeStack
        closingSessions = (closingSessions - closing) + displaced.map { it.copy(isClosing = true) }
        activeStack = keptActive + closing.copy(
            isClosing = false,
            reopenTrigger = closing.reopenTrigger + 1,
            stackDepth = keptActive.size,
        )
    }

    fun finishDismiss(sessionId: Long) {
        closingSessions = closingSessions.filterNot { it.sessionId == sessionId }
    }

    fun clearAll() {
        activeStack = emptyList()
        closingSessions = emptyList()
    }
}

@Composable
fun rememberHeroMorphStackState(): HeroMorphStackState = remember { HeroMorphStackState() }

class HeroMorphRenderScope(
    val isClosing: Boolean,
    val openFactor: () -> Float,
    val detailAlpha: () -> Float,
    val detailOffsetY: () -> Float,
    val onBeginDismiss: () -> Unit,
    val onReopenFromClosing: () -> Unit,
    val heroCropOffsetY: () -> Float = { 0f },
    val bottomBlendAlpha: () -> Float = { 1f },
)

private data class MorphVisualState(
    val rect: Rect,
    val cornerPx: Float,
    val scrimAlpha: Float,
    val openFactor: Float,
    val detailAlpha: Float,
    val detailOffsetY: Float,
    val heroCropOffsetY: Float,
    val bottomBlendAlpha: Float,
)

private val ArcLeadEasing = CubicBezierEasing(0.18f, 0.92f, 0.32f, 1f)
private val TextRevealEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

fun LayoutCoordinates.unclippedBoundsInRoot(): Rect {
    val position = positionInRoot()
    return Rect(
        left = position.x,
        top = position.y,
        right = position.x + size.width,
        bottom = position.y + size.height,
    )
}

fun LayoutCoordinates.clippedBoundsInRoot(): Rect = boundsInRoot()

private val TransparentHeroDrawable = ColorDrawable(android.graphics.Color.TRANSPARENT)

/**
 * Caches quantized native blur [RenderEffect] instances (0.5px increments) to avoid
 * reallocating blur effects on every frame at high refresh rates (e.g. 120Hz).
 */
class CachedBlurEffect {
    private var lastQuantizedHalfPx: Int = 0
    private var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null

    fun get(radiusPx: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (radiusPx <= 0.1f) {
            lastQuantizedHalfPx = 0
            cachedEffect = null
            return null
        }
        val quantized = (radiusPx * 2f).toInt().coerceAtLeast(1)
        if (quantized != lastQuantizedHalfPx || cachedEffect == null) {
            val r = quantized * 0.5f
            cachedEffect = android.graphics.RenderEffect.createBlurEffect(
                r,
                r,
                android.graphics.Shader.TileMode.CLAMP,
            ).asComposeRenderEffect()
            lastQuantizedHalfPx = quantized
        }
        return cachedEffect
    }
}

/**
 * Process-wide cache of already-decoded Coil painters keyed by artwork URI/model string so
 * Hero Morph detail overlays paint the source card's artwork synchronously on Frame 1 while
 * Coil resolves the full-width backdrop in the background.
 */
object HeroPainterCache {
    private val painterCache = LruCache<String, Painter>(24)
    private val failedArtistCache = LruCache<String, Boolean>(64)

    fun clear() {
        painterCache.evictAll()
        failedArtistCache.evictAll()
    }

    private fun keyFor(model: Any?): String? {
        val key = model as? String ?: return null
        return key.takeIf { it.isNotEmpty() }
    }

    fun put(model: Any?, painter: Painter) {
        val key = keyFor(model) ?: return
        failedArtistCache.remove(key)
        painterCache.put(key, painter)
    }

    fun markFailed(model: Any?) {
        val key = keyFor(model) ?: return
        failedArtistCache.put(key, true)
    }

    fun get(model: Any?): Painter? {
        val key = keyFor(model) ?: return null
        return painterCache.get(key)
    }

    fun isFailed(model: Any?): Boolean {
        val key = keyFor(model) ?: return false
        return failedArtistCache.get(key) == true
    }
}

/**
 * Renders detail backdrop artwork without a Frame-1 empty/placeholder/crossfade flash during
 * Hero Morph transitions by painting [HeroPainterCache] synchronously underneath a non-crossfaded
 * [AsyncImage] with a transparent placeholder.
 */
@Composable
fun HeroMorphArtwork(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    isArtist: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
    previewArtworkUri: String? = null,
    previewPainter: Painter? = null,
) {
    if (previewPainter == null && (model == null || model == "" || (isArtist && model == com.aeswox.arcmusic.R.drawable.ic_default_artwork))) {
        if (isArtist) {
            com.aeswox.arcmusic.ui.components.DefaultArtistImage(modifier = modifier)
        } else {
            Image(
                painter = painterResource(com.aeswox.arcmusic.R.drawable.ic_music_placeholder),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = modifier,
            )
        }
        return
    }

    if (previewPainter == null && model is Int) {
        Image(
            painter = painterResource(model),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val cachedPainter = remember(model, previewArtworkUri, previewPainter) {
        previewPainter
            ?: HeroPainterCache.get(model)
            ?: HeroPainterCache.get(previewArtworkUri)
    }
    var retainedPainter by remember { mutableStateOf(cachedPainter) }
    val displayPainter = cachedPainter ?: retainedPainter
    var loadFailed by remember(model) { mutableStateOf(isArtist && HeroPainterCache.isFailed(model)) }

    val hasRetainedPainter = displayPainter != null
    val request = remember(context, model, hasRetainedPainter, isArtist) {
        ImageRequest.Builder(context)
            .data(model)
            .crossfade(false)
            .placeholder(TransparentHeroDrawable)
            .fallback(TransparentHeroDrawable)
            .apply {
                if (hasRetainedPainter || isArtist) {
                    error(TransparentHeroDrawable)
                }
            }
            .build()
    }

    Box(modifier = modifier) {
        if (displayPainter != null) {
            Image(
                painter = displayPainter,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (isArtist && loadFailed) {
            com.aeswox.arcmusic.ui.components.DefaultArtistImage(modifier = Modifier.fillMaxSize())
        }
        if (model != null && model != "" && !(isArtist && model == com.aeswox.arcmusic.R.drawable.ic_default_artwork)) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                onSuccess = { state ->
                    loadFailed = false
                    retainedPainter = state.painter
                    HeroPainterCache.put(model, state.painter)
                },
                onError = {
                    loadFailed = true
                    HeroPainterCache.markFailed(model)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun FrostedHeroMorphOverlay(
    session: LibraryHeroSession,
    backHandlerEnabled: Boolean,
    onBeginDismiss: () -> Unit,
    onReopenFromClosing: () -> Unit,
    onFinishDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrimColor: Color = Color.Black,
    content: @Composable (HeroMorphRenderScope) -> Unit,
) {
    val density = LocalDensity.current
    val animProgress = remember(session.sessionId) { Animatable(0f) }

    var hasInitialized by remember(session.sessionId) { mutableStateOf(false) }
    var targetIsOpen by remember(session.sessionId) { mutableStateOf(true) }
    var anchorRect by remember(session.sessionId) { mutableStateOf(session.selection.sourceBounds) }
    var anchorCornerPx by remember(session.sessionId) {
        mutableFloatStateOf(session.selection.sourceCornerRadiusPx)
    }
    var anchorOpenFactor by remember(session.sessionId) { mutableFloatStateOf(0f) }
    var anchorScrimAlpha by remember(session.sessionId) { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val fullRect = remember(fullW, fullH) { Rect(0f, 0f, fullW, fullH) }
        val sourceBounds = remember(session.selection.sourceBounds, fullW, fullH) {
            if (session.selection.sourceBounds.width > 1f && session.selection.sourceBounds.height > 1f) {
                session.selection.sourceBounds
            } else {
                Rect(fullW * 0.35f, fullH * 0.30f, fullW * 0.65f, fullH * 0.50f)
            }
        }
        val sourceCornerPx = session.selection.sourceCornerRadiusPx.coerceAtLeast(0f)
        val sourceVisibleBounds = remember(session.selection.sourceVisibleBounds, sourceBounds) {
            val vis = session.selection.sourceVisibleBounds
            if (vis.width > 1f && vis.height > 1f) vis else sourceBounds
        }
        val hasTopClip = sourceVisibleBounds.top > sourceBounds.top + 1f
        val hasBottomClip = sourceVisibleBounds.bottom < sourceBounds.bottom - 1f
        val hasLeftClip = sourceVisibleBounds.left > sourceBounds.left + 1f
        val hasRightClip = sourceVisibleBounds.right < sourceBounds.right - 1f
        val needsViewportClip = hasTopClip || hasBottomClip || hasLeftClip || hasRightClip
        val sourceUnscaledH = fullW * (sourceBounds.height / sourceBounds.width.coerceAtLeast(1f))
        val initialCropOffsetY = ((sourceUnscaledH - fullW) * 0.5f).coerceAtMost(0f)
        val detailSlideBasePx = with(density) { 18.dp.toPx() }

        fun computeVisualState(): MorphVisualState {
            val p = animProgress.value.coerceIn(0f, 1.15f)
            val pClamped = p.coerceIn(0f, 1f)
            val startRect = if (anchorRect.width > 1f) anchorRect else sourceBounds
            val destRect = if (targetIsOpen) fullRect else sourceBounds
            val destCorner = if (targetIsOpen) 0f else sourceCornerPx
            val destOpenFactor = if (targetIsOpen) 1f else 0f

            val tX = if (targetIsOpen) {
                ArcLeadEasing.transform(pClamped)
            } else {
                p
            }
            val tY = if (targetIsOpen) p else pClamped.pow(0.76f)
            val tSize = p
            val tCorner = if (targetIsOpen) pClamped.pow(1.55f) else pClamped.pow(0.66f)

            val baseCx = lerp(startRect.center.x, destRect.center.x, tX)
            val baseCy = lerp(startRect.center.y, destRect.center.y, tY)
            val baseW = lerp(startRect.width, destRect.width, tSize).coerceAtLeast(1f)
            val baseH = lerp(startRect.height, destRect.height, tSize).coerceAtLeast(1f)
            val baseRect = Rect(
                left = baseCx - baseW * 0.5f,
                top = baseCy - baseH * 0.5f,
                right = baseCx + baseW * 0.5f,
                bottom = baseCy + baseH * 0.5f,
            )
            val baseCorner = lerp(anchorCornerPx, destCorner, tCorner).coerceAtLeast(0f)
            val openFactor = lerp(anchorOpenFactor, destOpenFactor, pClamped).coerceIn(0f, 1f)

            val baseScrim = if (targetIsOpen) {
                lerp(anchorScrimAlpha, 1f, pClamped)
            } else {
                lerp(anchorScrimAlpha, 0f, pClamped.pow(0.85f))
            }
            val detailAlpha = if (targetIsOpen) {
                val raw = ((openFactor - 0.24f) / 0.76f).coerceIn(0f, 1f)
                TextRevealEasing.transform(raw)
            } else {
                val raw = ((openFactor - 0.18f) / 0.82f).coerceIn(0f, 1f)
                raw.pow(1.4f)
            }
            val detailOffsetY = if (targetIsOpen) detailSlideBasePx * (1f - detailAlpha) else 0f
            val scale = (baseRect.width / fullW).coerceAtLeast(0.01f)
            val unscaledH = (baseRect.height / scale).coerceAtLeast(1f)
            val heroCropOffsetY = lerp(initialCropOffsetY, 0f, openFactor)
            val artworkBottomY = fullW + heroCropOffsetY
            val bodyExposed = ((unscaledH - artworkBottomY) / (fullW * 0.04f)).coerceIn(0f, 1f)
            val bottomBlendAlpha = maxOf(bodyExposed, ((openFactor - 0.02f) / 0.12f).coerceIn(0f, 1f))

            return MorphVisualState(
                rect = baseRect,
                cornerPx = baseCorner,
                scrimAlpha = baseScrim,
                openFactor = openFactor,
                detailAlpha = detailAlpha,
                detailOffsetY = detailOffsetY,
                heroCropOffsetY = heroCropOffsetY,
                bottomBlendAlpha = bottomBlendAlpha,
            )
        }

        val visualState = remember(session.sessionId, fullW, fullH, sourceBounds, sourceCornerPx) {
            derivedStateOf { computeVisualState() }
        }

        LaunchedEffect(session.sessionId, session.isClosing, session.reopenTrigger) {
            if (!hasInitialized) {
                hasInitialized = true
                anchorRect = sourceBounds
                anchorCornerPx = sourceCornerPx
                anchorOpenFactor = 0f
                anchorScrimAlpha = 0f
                targetIsOpen = true
                animProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 260f),
                )
            } else if (session.isClosing) {
                val snapshot = computeVisualState()
                anchorRect = snapshot.rect
                anchorCornerPx = snapshot.cornerPx
                anchorOpenFactor = snapshot.openFactor
                anchorScrimAlpha = snapshot.scrimAlpha
                targetIsOpen = false
                animProgress.snapTo(0f)
                animProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.92f,
                        stiffness = 360f,
                        visibilityThreshold = 0.025f,
                    ),
                )
                onFinishDismiss()
            } else {
                val snapshot = computeVisualState()
                anchorRect = snapshot.rect
                anchorCornerPx = snapshot.cornerPx
                anchorOpenFactor = snapshot.openFactor
                anchorScrimAlpha = snapshot.scrimAlpha
                targetIsOpen = true
                animProgress.snapTo(0f)
                animProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 280f),
                )
            }
        }

        PredictiveBackHandler(enabled = !session.isClosing && backHandlerEnabled) { events ->
            var started = false
            var committed = false
            try {
                events.collect { event ->
                    if (!started) {
                        val snapshot = computeVisualState()
                        anchorRect = snapshot.rect
                        anchorCornerPx = snapshot.cornerPx
                        anchorOpenFactor = snapshot.openFactor
                        anchorScrimAlpha = snapshot.scrimAlpha
                        targetIsOpen = false
                        animProgress.snapTo(0f)
                        started = true
                    }
                    animProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
                committed = true
                onBeginDismiss()
            } catch (cancelled: CancellationException) {
                if (!committed) {
                    withContext(NonCancellable) {
                        val snapshot = computeVisualState()
                        anchorRect = snapshot.rect
                        anchorCornerPx = snapshot.cornerPx
                        anchorOpenFactor = snapshot.openFactor
                        anchorScrimAlpha = snapshot.scrimAlpha
                        targetIsOpen = true
                        animProgress.snapTo(0f)
                        animProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 280f),
                        )
                    }
                }
                throw cancelled
            }
        }

        val clipPath = remember { Path() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val state = visualState.value
                    drawRect(scrimColor, alpha = state.scrimAlpha * 0.92f)
                }
                .then(
                    if (!session.isClosing) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                    } else {
                        Modifier
                    },
                ),
        )

        val renderScope = remember(session.sessionId, session.isClosing, onBeginDismiss, onReopenFromClosing) {
            HeroMorphRenderScope(
                isClosing = session.isClosing,
                openFactor = { visualState.value.openFactor },
                detailAlpha = { visualState.value.detailAlpha },
                detailOffsetY = { visualState.value.detailOffsetY },
                onBeginDismiss = onBeginDismiss,
                onReopenFromClosing = onReopenFromClosing,
                heroCropOffsetY = { visualState.value.heroCropOffsetY },
                bottomBlendAlpha = { visualState.value.bottomBlendAlpha },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (needsViewportClip) {
                        Modifier.drawWithContent {
                            val state = visualState.value
                            val release = (state.openFactor / 0.28f).coerceIn(0f, 1f)
                            val easedRelease = 1f - (1f - release) * (1f - release)
                            if (easedRelease < 0.999f) {
                                val clipLeft = if (hasLeftClip) lerp(sourceVisibleBounds.left, 0f, easedRelease) else 0f
                                val clipTop = if (hasTopClip) lerp(sourceVisibleBounds.top, 0f, easedRelease) else 0f
                                val clipRight = if (hasRightClip) lerp(sourceVisibleBounds.right, size.width, easedRelease) else size.width
                                val clipBottom = if (hasBottomClip) lerp(sourceVisibleBounds.bottom, size.height, easedRelease) else size.height
                                clipRect(clipLeft, clipTop, clipRight, clipBottom) {
                                    this@drawWithContent.drawContent()
                                }
                            } else {
                                this@drawWithContent.drawContent()
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val state = visualState.value
                        val scale = (state.rect.width / fullW).coerceAtLeast(0.01f)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = state.rect.left
                        translationY = state.rect.top
                        scaleX = scale
                        scaleY = scale
                    }
                    .drawWithContent {
                        val state = visualState.value
                        val scale = (state.rect.width / fullW).coerceAtLeast(0.01f)
                        val unscaledH = (state.rect.height / scale).coerceAtLeast(1f)
                        val unscaledR = (state.cornerPx / scale).coerceAtLeast(0f)
                        clipPath.rewind()
                        clipPath.addRoundRect(
                            RoundRect(
                                left = 0f,
                                top = 0f,
                                right = size.width,
                                bottom = unscaledH,
                                cornerRadius = CornerRadius(unscaledR, unscaledR),
                            ),
                        )
                        clipPath(clipPath) {
                            this@drawWithContent.drawContent()
                        }
                    },
            ) {
                content(renderScope)
                val sourceChromeOverlay = session.selection.sourceChromeOverlay
                if (sourceChromeOverlay != null) {
                    val sourceWidthDp = with(density) { sourceBounds.width.toDp() }
                    val sourceHeightDp = with(density) { sourceBounds.height.toDp() }
                    val invScale = fullW / sourceBounds.width.coerceAtLeast(1f)
                    Box(
                        modifier = Modifier
                            .size(sourceWidthDp, sourceHeightDp)
                            .graphicsLayer {
                                val state = visualState.value
                                val chromeAlpha = if (targetIsOpen) {
                                    (1f - state.openFactor / 0.22f).coerceIn(0f, 1f)
                                } else {
                                    val t = ((0.48f - state.openFactor) / 0.48f).coerceIn(0f, 1f)
                                    t * t * (3f - 2f * t)
                                }
                                alpha = chromeAlpha
                                val scale = (state.rect.width / fullW).coerceAtLeast(0.01f)
                                val unscaledH = (state.rect.height / scale).coerceAtLeast(1f)
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = invScale
                                scaleY = invScale
                                translationY = (unscaledH - sourceUnscaledH).coerceAtLeast(0f)
                            },
                    ) {
                        sourceChromeOverlay()
                    }
                }
            }
        }
    }
}
