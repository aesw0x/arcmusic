package com.aeswox.arcmusic.prism

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Exact Opal iridescent palette stops (Light & Dark variants).
 */
object OpalColors {
    val Ice = Color(0xFFF4F7FB)       // 0%
    val Glacier = Color(0xFFDBE7F6)   // 25%
    val Rose = Color(0xFFF2D7E8)      // 50%
    val Mint = Color(0xFFBFE6DD)      // 75%
    val Cerulean = Color(0xFF8FB7D9)  // 100%

    // Dark Opal stops (same iridescent hue progression, deep obsidian canvas)
    val DarkIce = Color(0xFF0C1018)      // 0%
    val DarkGlacier = Color(0xFF152036)  // 25%
    val DarkRose = Color(0xFF281A2C)     // 50%
    val DarkMint = Color(0xFF132A29)     // 75%
    val DarkCerulean = Color(0xFF162C42) // 100%

    val Ink = Color(0xFF141926)
    val InkSecondary = Color(0xFF3E4A61)
    val InkMuted = Color(0xFF66738A)

    val DarkInk = Color(0xFFF4F7FB)
    val DarkInkSecondary = Color(0xFFB8C4D8)
    val DarkInkMuted = Color(0xFF8796AE)

    val GlassFill = Color.White.copy(alpha = 0.62f)
    val GlassStrong = Color.White.copy(alpha = 0.78f)
    val GlassSubtle = Color.White.copy(alpha = 0.42f)
    val GlassBorder = Color.White.copy(alpha = 0.90f)
    val GlassShadow = Cerulean.copy(alpha = 0.28f)

    val VerticalBrush: Brush = Brush.verticalGradient(
        0.00f to Ice,
        0.25f to Glacier,
        0.50f to Rose,
        0.75f to Mint,
        1.00f to Cerulean
    )

    val DarkVerticalBrush: Brush = Brush.verticalGradient(
        0.00f to DarkIce,
        0.25f to DarkGlacier,
        0.50f to DarkRose,
        0.75f to DarkMint,
        1.00f to DarkCerulean
    )

    val PrismAccentBrush: Brush = Brush.linearGradient(
        colors = listOf(Cerulean, Mint, Rose, Glacier)
    )

    val DarkPrismAccentBrush: Brush = Brush.linearGradient(
        colors = listOf(
            Color(0xFF7FB2E0),
            Color(0xFF8FD6C9),
            Color(0xFFE3A6CD),
            Color(0xFFB6CEE8)
        )
    )
}

@Immutable
data class OpalThemePalette(
    val isDark: Boolean,
    val verticalBrush: Brush,
    val orbRose: Color,
    val orbMint: Color,
    val orbCerulean: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val accentBrush: Brush,
    val mintBadgeBg: Color,
    val mintBadgeText: Color,
    val glacierBadgeBg: Color,
    val glacierBadgeText: Color,
    val ringStops: List<Color>,
    val genrePillColors: List<Color>,
    val genrePillText: Color,
    val heroPillBg: Color,
    val heroPillBorder: Color,
    val heroButtonBg: Color,
    val heroButtonText: Color,
    val archivePillBrush: Brush,
    val archivePillText: Color
)

private val LightOpalPalette = OpalThemePalette(
    isDark = false,
    verticalBrush = OpalColors.VerticalBrush,
    orbRose = OpalColors.Rose.copy(alpha = 0.72f),
    orbMint = OpalColors.Mint.copy(alpha = 0.70f),
    orbCerulean = OpalColors.Cerulean.copy(alpha = 0.55f),
    ink = OpalColors.Ink,
    inkSecondary = OpalColors.InkSecondary,
    inkMuted = OpalColors.InkMuted,
    progressTrack = OpalColors.Ink.copy(alpha = 0.14f),
    progressFill = OpalColors.Ink.copy(alpha = 0.85f),
    accentBrush = OpalColors.PrismAccentBrush,
    mintBadgeBg = OpalColors.Mint.copy(alpha = 0.85f),
    mintBadgeText = OpalColors.Ink,
    glacierBadgeBg = OpalColors.Glacier.copy(alpha = 0.85f),
    glacierBadgeText = OpalColors.Ink,
    ringStops = listOf(OpalColors.Cerulean, OpalColors.Mint, OpalColors.Rose, OpalColors.Cerulean),
    genrePillColors = listOf(
        OpalColors.Glacier,
        OpalColors.Rose,
        OpalColors.Mint,
        OpalColors.Cerulean.copy(alpha = 0.45f)
    ),
    genrePillText = OpalColors.Ink,
    heroPillBg = OpalColors.GlassStrong,
    heroPillBorder = Color.White,
    heroButtonBg = OpalColors.Ink,
    heroButtonText = OpalColors.Ice,
    archivePillBrush = Brush.horizontalGradient(
        colors = listOf(OpalColors.Glacier, OpalColors.Rose, OpalColors.Mint)
    ),
    archivePillText = OpalColors.Ink
)

private val DarkOpalPalette = OpalThemePalette(
    isDark = true,
    verticalBrush = OpalColors.DarkVerticalBrush,
    orbRose = Color(0xFF9C5482).copy(alpha = 0.25f),
    orbMint = Color(0xFF3E8C80).copy(alpha = 0.22f),
    orbCerulean = Color(0xFF477AA6).copy(alpha = 0.28f),
    ink = OpalColors.DarkInk,
    inkSecondary = OpalColors.DarkInkSecondary,
    inkMuted = OpalColors.DarkInkMuted,
    progressTrack = Color.White.copy(alpha = 0.18f),
    progressFill = Color.White.copy(alpha = 0.90f),
    accentBrush = OpalColors.DarkPrismAccentBrush,
    mintBadgeBg = Color(0xFF1B3F3B),
    mintBadgeText = OpalColors.Mint,
    glacierBadgeBg = Color(0xFF1C2C46),
    glacierBadgeText = OpalColors.Glacier,
    ringStops = listOf(
        Color(0xFF7FB2E0),
        Color(0xFF8FD6C9),
        Color(0xFFE3A6CD),
        Color(0xFF7FB2E0)
    ),
    genrePillColors = listOf(
        Color(0xFF1D2C44),
        Color(0xFF342038),
        Color(0xFF1B3A37),
        Color(0xFF1D334D)
    ),
    genrePillText = OpalColors.DarkInk,
    heroPillBg = Color(0xFF131926).copy(alpha = 0.72f),
    heroPillBorder = Color.White.copy(alpha = 0.18f),
    heroButtonBg = OpalColors.Ice,
    heroButtonText = OpalColors.Ink,
    archivePillBrush = Brush.horizontalGradient(
        colors = listOf(Color(0xFF1E2D47), Color(0xFF35213A), Color(0xFF1B3A37))
    ),
    archivePillText = OpalColors.DarkInk
)

@Composable
fun rememberOpalPalette(): OpalThemePalette {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) DarkOpalPalette else LightOpalPalette
}

/**
 * 180-degree Opal iridescent backdrop with drifting translucent caustic highlights
 * driven by a foreground-gated frame loop (pauses cleanly when occluded or inactive).
 */
@Composable
fun OpalAnimatedBackdrop(
    slideIndex: Int,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val opal = rememberOpalPalette()
    var phase by remember { mutableFloatStateOf(0f) }

    val smoothSlideShift by animateFloatAsState(
        targetValue = slideIndex * 0.42f,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = 65f
        ),
        label = "opal_slide_shift"
    )

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase = (phase + dt * 0.45f) % (2f * PI.toFloat())
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .background(opal.verticalBrush)
            .drawBehind {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@drawBehind

                val theta = phase + smoothSlideShift
                // Drifting Rose / Blush caustic orb
                val roseCenter = Offset(
                    x = w * (0.28f + 0.24f * sin(theta)),
                    y = h * (0.34f + 0.12f * cos(theta * 0.8f))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            opal.orbRose,
                            opal.orbRose.copy(alpha = 0f)
                        ),
                        center = roseCenter,
                        radius = w * 0.78f
                    ),
                    radius = w * 0.78f,
                    center = roseCenter
                )

                // Drifting Mint / Cyan caustic orb
                val mintCenter = Offset(
                    x = w * (0.76f + 0.18f * cos(theta * 0.9f)),
                    y = h * (0.64f + 0.14f * sin(theta * 1.1f))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            opal.orbMint,
                            opal.orbMint.copy(alpha = 0f)
                        ),
                        center = mintCenter,
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = mintCenter
                )

                // Drifting Cerulean / Glacier specular wash
                val ceruleanCenter = Offset(
                    x = w * (0.50f + 0.22f * sin(theta * 0.6f + 1.4f)),
                    y = h * (0.86f + 0.08f * cos(theta))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            opal.orbCerulean,
                            opal.orbCerulean.copy(alpha = 0f)
                        ),
                        center = ceruleanCenter,
                        radius = w * 0.80f
                    ),
                    radius = w * 0.80f,
                    center = ceruleanCenter
                )
            }
    )
}

/**
 * Frosted glass card calibrated to the Opal light iridescent aesthetic.
 */
@Composable
fun OpalGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = OpalColors.GlassFill,
    elevation: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val borderBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                OpalColors.Rose.copy(alpha = 0.55f),
                OpalColors.Mint.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.85f)
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = OpalColors.GlassShadow,
                spotColor = OpalColors.GlassShadow
            )
            .clip(shape)
            .background(containerColor)
            .border(width = 1.25.dp, brush = borderBrush, shape = shape),
        content = content
    )
}

/**
 * Physics-driven staggered entrance for Frosted Jelly story elements.
 */
@Composable
fun OpalStaggeredEntrance(
    slideActive: Boolean,
    delayMillis: Int = 0,
    offsetYDp: Dp = 26.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(slideActive) {
        if (slideActive) {
            progress.snapTo(0f)
            if (delayMillis > 0) delay(delayMillis.toLong())
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            progress.snapTo(0f)
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * offsetYDp.toPx()
            val scale = 0.93f + 0.07f * p
            scaleX = scale
            scaleY = scale
        }
    ) {
        content()
    }
}

/**
 * Reads gentle pitch/roll tilt from the device rotation vector sensor for holographic card sheen.
 * Normalized into -1f..1f on both axes; falls back to Offset.Zero when inactive or unavailable.
 */
@Composable
fun rememberPrismGyroTilt(active: Boolean): State<Offset> {
    val context = LocalContext.current
    val tiltState = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(active, context) {
        if (!active) {
            tiltState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensorManager == null || rotationSensor == null) {
            return@DisposableEffect onDispose {}
        }

        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var baseAzimuthPitchSet = false
        var basePitch = 0f
        var baseRoll = 0f
        var smoothX = 0f
        var smoothY = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                try {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
                    SensorManager.getOrientation(rotationMatrix, orientation)
                    val pitch = orientation[1]
                    val roll = orientation[2]
                    if (!baseAzimuthPitchSet) {
                        basePitch = pitch
                        baseRoll = roll
                        baseAzimuthPitchSet = true
                    }
                    val targetX = ((roll - baseRoll) / 0.45f).coerceIn(-1f, 1f)
                    val targetY = ((pitch - basePitch) / 0.45f).coerceIn(-1f, 1f)
                    smoothX += (targetX - smoothX) * 0.16f
                    smoothY += (targetY - smoothY) * 0.16f
                    tiltState.value = Offset(smoothX, smoothY)
                } catch (_: Exception) {
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    return tiltState
}
