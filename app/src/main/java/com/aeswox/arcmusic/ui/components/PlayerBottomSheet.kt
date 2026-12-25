package com.aeswox.arcmusic.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.aeswox.arcmusic.ui.animations.CachedBlurEffect
import kotlin.math.roundToInt

private class SheetFractionRef(var get: () -> Float = { 0f })

val LocalAppOccludedByPlayer = compositionLocalOf<State<Boolean>> { mutableStateOf(false) }
val LocalIsNowPlayingActive = compositionLocalOf<State<Boolean>> { mutableStateOf(true) }

@Composable
fun PlayerBottomSheet(
    isExpanded: Boolean,
    isVisible: Boolean = true,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onSwipeUp: (() -> Unit)? = null,
    onMiniPlayerDismiss: () -> Unit,
    miniPlayerHeight: Dp = 80.dp,
    bottomOffset: Dp = 88.dp, // Default bottom navigation height approx
    bottomOffsetProvider: (() -> Dp)? = null,
    backgroundBlurRadius: Dp = 12.dp,
    miniPlayerContent: @Composable () -> Unit,
    nowPlayingContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenHeightPx = constraints.maxHeight.toFloat()
        val maxBackgroundBlurRadiusPx = with(density) { backgroundBlurRadius.toPx() }
        val expansionFractionRef = remember { SheetFractionRef { if (isExpanded) 1f else 0f } }
        val bgBlurEffect = remember { CachedBlurEffect() }
        val isAppOccludedState = remember { mutableStateOf(isExpanded) }
        val isNowPlayingActiveState = remember { mutableStateOf(isExpanded) }

        // Main app content (always rendered underneath). Reads expansionFractionRef only inside
        // graphicsLayer so dragging/expanding the sheet or animating bottomOffset does not
        // recompose the app tree behind it at 120Hz.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val frac = expansionFractionRef.get().coerceIn(0f, 1f)
                    val fullyOccluded = frac >= 0.995f
                    val radiusPx = if (fullyOccluded) 0f else maxBackgroundBlurRadiusPx * frac
                    renderEffect = bgBlurEffect.get(radiusPx)
                    alpha = if (fullyOccluded) 0f else 1f
                }
        ) {
            CompositionLocalProvider(LocalAppOccludedByPlayer provides isAppOccludedState) {
                content()
            }
        }

        PlayerBottomSheetOverlay(
            screenHeightPx = screenHeightPx,
            isExpanded = isExpanded,
            isVisible = isVisible,
            onExpand = onExpand,
            onCollapse = onCollapse,
            onSwipeUp = onSwipeUp,
            onMiniPlayerDismiss = onMiniPlayerDismiss,
            miniPlayerHeight = miniPlayerHeight,
            bottomOffset = bottomOffset,
            bottomOffsetProvider = bottomOffsetProvider,
            expansionFractionRef = expansionFractionRef,
            isAppOccludedState = isAppOccludedState,
            isNowPlayingActiveState = isNowPlayingActiveState,
            miniPlayerContent = miniPlayerContent,
            nowPlayingContent = {
                CompositionLocalProvider(LocalIsNowPlayingActive provides isNowPlayingActiveState) {
                    nowPlayingContent()
                }
            },
        )
    }
}

@Composable
private fun PlayerBottomSheetOverlay(
    screenHeightPx: Float,
    isExpanded: Boolean,
    isVisible: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onSwipeUp: (() -> Unit)?,
    onMiniPlayerDismiss: () -> Unit,
    miniPlayerHeight: Dp,
    bottomOffset: Dp,
    bottomOffsetProvider: (() -> Dp)?,
    expansionFractionRef: SheetFractionRef,
    isAppOccludedState: MutableState<Boolean>,
    isNowPlayingActiveState: MutableState<Boolean>,
    miniPlayerContent: @Composable () -> Unit,
    nowPlayingContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    var dragOffset by remember { mutableFloatStateOf(0f) }

    val resolvedBottomOffset = bottomOffsetProvider?.invoke() ?: bottomOffset
    val collapsedOffset = (screenHeightPx - with(density) { (resolvedBottomOffset + miniPlayerHeight).toPx() }).coerceAtLeast(1f)
    val expandedOffset = 0f

    val targetOffset = if (isExpanded) expandedOffset else collapsedOffset

    val isDragging = dragOffset != 0f
    val animatedOffsetState = animateFloatAsState(
        targetValue = targetOffset + dragOffset,
        animationSpec = if (isDragging) snap() else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "sheetOffset"
    )
    val animatedOffset = animatedOffsetState.value

    // 0.0f = fully collapsed, 1.0f = fully expanded
    val expansionFraction = ((collapsedOffset - animatedOffset) / collapsedOffset).coerceIn(0f, 1f)
    expansionFractionRef.get = {
        ((collapsedOffset - animatedOffsetState.value) / collapsedOffset).coerceIn(0f, 1f)
    }

    val isFullyOccluded = expansionFraction >= 0.995f
    LaunchedEffect(isFullyOccluded) {
        isAppOccludedState.value = isFullyOccluded
    }
    val isNowPlayingActive = isExpanded || expansionFraction > 0.01f
    LaunchedEffect(isNowPlayingActive) {
        isNowPlayingActiveState.value = isNowPlayingActive
    }

    // Shape animations
    val maxCornerRadius = 32.dp
    val cornerBlendProgress = ((expansionFraction - 0.82f) / 0.18f).coerceIn(0f, 1f)
    val smoothBlend = cornerBlendProgress * cornerBlendProgress * cornerBlendProgress
    val topCornerSize = maxCornerRadius * (1f - smoothBlend)
    val bottomCornerSize = 28.dp * (1f - expansionFraction)
    val sheetShape = RoundedCornerShape(
        topStart = topCornerSize,
        topEnd = topCornerSize,
        bottomStart = bottomCornerSize,
        bottomEnd = bottomCornerSize
    )

    val bottomEdgePx = screenHeightPx - with(density) { resolvedBottomOffset.toPx() } * (1f - expansionFraction)
    val sheetHeightPx = (bottomEdgePx - animatedOffset).coerceAtLeast(0f)
    val sheetHeightDp = with(density) { sheetHeightPx.toDp() }

    // ── Enter / Exit spring animation ─────────────────────────────────────────
    val shouldBeVisible = isVisible || isExpanded
    val visibilityProgress by animateFloatAsState(
        targetValue = if (shouldBeVisible) 1f else 0f,
        animationSpec = if (shouldBeVisible) {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        },
        label = "miniPlayerVisibility"
    )

    val enterExitOffsetPx = with(density) { miniPlayerHeight.toPx() } * (1f - visibilityProgress)

    val dragModifier = Modifier.draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { delta ->
            dragOffset = (dragOffset + delta).coerceIn(
                minimumValue = if (isExpanded && onSwipeUp != null) -with(density) { 150.dp.toPx() } else if (isExpanded) 0f else expandedOffset - targetOffset,
                maximumValue = screenHeightPx - targetOffset
            )
        },
        onDragStopped = { velocity ->
            val currentOffset = targetOffset + dragOffset
            if (isExpanded) {
                if (currentOffset > collapsedOffset * 0.3f || velocity > 1000f) {
                    onCollapse()
                } else if (currentOffset < -with(density) { 50.dp.toPx() } || (currentOffset <= 0f && velocity < -1000f)) {
                    onSwipeUp?.invoke()
                }
            } else {
                if (currentOffset > collapsedOffset + with(density) { 40.dp.toPx() } || velocity > 1000f) {
                    onMiniPlayerDismiss()
                } else if (currentOffset < collapsedOffset * 0.7f || velocity < -1000f) {
                    onExpand()
                }
            }
            dragOffset = 0f
        }
    )

    if (isVisible || isExpanded || dragOffset != 0f || visibilityProgress > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset {
                    IntOffset(
                        x = 0,
                        y = (animatedOffset + enterExitOffsetPx).roundToInt()
                    )
                }
        ) {
            val horizontalPaddingDp = 24.dp * (1f - expansionFraction)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPaddingDp)
                    .height(sheetHeightDp)
                    .clip(sheetShape)
                    .then(dragModifier)
            ) {
                // ── Collapsed Miniplayer Content ──────────────────────────────
                if (expansionFraction < 0.45f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(miniPlayerHeight)
                            .offset {
                                val upwardDrift = (collapsedOffset - animatedOffset) * 0.5f
                                IntOffset(0, upwardDrift.roundToInt())
                            }
                            .zIndex(if (expansionFraction < 0.5f) 1f else 0f)
                            .graphicsLayer { alpha = (1f - expansionFraction * 2.5f).coerceIn(0f, 1f) }
                            .clip(sheetShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = expansionFraction < 0.15f && dragOffset == 0f
                            ) {
                                onExpand()
                            }
                    ) {
                        miniPlayerContent()
                    }
                }

                // ── Expanded Player Content ───────────────────────────────────
                if (isExpanded || expansionFraction > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .requiredHeight(with(density) { screenHeightPx.toDp() })
                            .zIndex(if (expansionFraction >= 0.5f) 1f else 0f)
                            .graphicsLayer { alpha = ((expansionFraction - 0.10f) / 0.55f).coerceIn(0f, 1f) }
                            .clip(sheetShape)
                    ) {
                        nowPlayingContent()
                    }
                }
            }
        }
    }
}
