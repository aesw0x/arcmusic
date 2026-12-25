package com.aeswox.arcmusic.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Black-background intro that draws the Arc Music mark on screen, matching the shape
 * used for the app icon (open arc, stroke width modulated like a soundwave envelope).
 * Plays once, then calls onFinished so the caller can swap to real app content.
 *
 * Geometry here (R=22, centered at 54,54 on a 108-unit grid) matches svg4/foreground.svg —
 * corrected from an earlier version that was centered at (54,50) with R=30, which put
 * the top of the arc ~7 units past the adaptive-icon safe-zone radius (33 units) and
 * rendered cramped/clipped-looking against the top edge on-device. Don't change these
 * numbers here without also regenerating the icon assets to match, or the splash and
 * the static launcher icon will visibly disagree.
 */
@Composable
fun AnimatedSplashScreen(
    progressProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val bgColor = androidx.compose.material3.MaterialTheme.colorScheme.background
    val arcColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground
    val path = remember { Path() }
    val buffers = remember { ArcMarkBuffers(totalSamples = 200) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            drawArcMark(
                sweepFraction = progressProvider(),
                arcColor = arcColor,
                path = path,
                buffers = buffers
            )
        }
    }
}

private class ArcMarkBuffers(val totalSamples: Int) {
    private val capacity = totalSamples + 1
    val outerX = FloatArray(capacity)
    val outerY = FloatArray(capacity)
    val innerX = FloatArray(capacity)
    val innerY = FloatArray(capacity)
}

/**
 * Draws the same open-arc soundwave shape as the app icon (svg4/foreground.svg),
 * on a 108-unit design grid, scaled to fill the Canvas. sweepFraction 0..1 controls
 * how much of the arc has been "drawn" so far.
 */
private fun DrawScope.drawArcMark(
    sweepFraction: Float,
    arcColor: Color,
    path: Path,
    buffers: ArcMarkBuffers
) {
    if (sweepFraction <= 0f) return

    val gridSize = 108f
    val scale = min(size.width, size.height) / gridSize
    val cx = size.width / 2f
    val cy = size.height / 2f

    val R = 22f * scale
    val baseW = 5.0f
    val ampW = 5.0f
    val startDeg = -215f
    val endDeg = 35f
    val fullSweep = endDeg - startDeg
    val midDeg = (startDeg + endDeg) / 2f

    val totalSamples = buffers.totalSamples
    val drawProgress = sweepFraction.coerceIn(0f, 1f)
    val eraseProgress = (sweepFraction - 1f).coerceIn(0f, 1f)

    val visibleSamplesDraw = (totalSamples * drawProgress).toInt()
    val visibleSamplesErase = (totalSamples * eraseProgress).toInt()

    if (visibleSamplesErase >= visibleSamplesDraw && visibleSamplesDraw > 0) return

    val count = visibleSamplesDraw - visibleSamplesErase + 1
    if (count <= 1) return

    val outerX = buffers.outerX
    val outerY = buffers.outerY
    val innerX = buffers.innerX
    val innerY = buffers.innerY

    var k = 0
    for (i in visibleSamplesErase..visibleSamplesDraw) {
        val tt = i / totalSamples.toFloat()
        val deg = startDeg + fullSweep * tt
        val rad = Math.toRadians(deg.toDouble()).toFloat()
        val phi = Math.toRadians((deg - midDeg).toDouble()).toFloat()

        val tipTaper = sin(Math.PI * tt).coerceAtLeast(0.0).pow(0.7).toFloat()
        val lobe = 0.55f + 0.45f * cos(2f * phi)
        val w = (baseW + ampW * tipTaper * lobe) * scale

        val rOut = R + w / 2f
        val rIn = R - w / 2f
        val cosRad = cos(rad)
        val sinRad = sin(rad)

        outerX[k] = cx + rOut * cosRad
        outerY[k] = cy + rOut * sinRad
        innerX[k] = cx + rIn * cosRad
        innerY[k] = cy + rIn * sinRad
        k++
    }

    val lastIdx = k - 1
    path.reset()
    path.moveTo(outerX[0], outerY[0])
    for (idx in 1..lastIdx) {
        path.lineTo(outerX[idx], outerY[idx])
    }
    for (idx in lastIdx downTo 0) {
        path.lineTo(innerX[idx], innerY[idx])
    }
    path.close()
    drawPath(path, color = arcColor)

    val tipRadius = (baseW / 2f) * scale

    // Trailing edge cap
    if (eraseProgress < 1f) {
        drawCircle(
            arcColor,
            radius = tipRadius,
            center = Offset(
                (outerX[0] + innerX[0]) / 2f,
                (outerY[0] + innerY[0]) / 2f
            )
        )
    }

    // Leading edge cap (only fully rounded when finished drawing, but before erased)
    if (drawProgress >= 0.999f && eraseProgress < 1f) {
        drawCircle(
            arcColor,
            radius = tipRadius,
            center = Offset(
                (outerX[lastIdx] + innerX[lastIdx]) / 2f,
                (outerY[lastIdx] + innerY[lastIdx]) / 2f
            )
        )
    }
}
