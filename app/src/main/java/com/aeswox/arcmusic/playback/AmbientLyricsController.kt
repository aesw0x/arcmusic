package com.aeswox.arcmusic.playback

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

private const val DEFAULT_AMBIENT_DELAY_MS = 20_000L
private const val MIN_AMBIENT_DELAY_MS = 15_000L
private const val MAX_AMBIENT_DELAY_MS = 35_000L
private const val LOW_BATTERY_THRESHOLD_PCT = 15
private const val MAX_DIMMED_BRIGHTNESS_01 = 0.16f
private const val MIN_DIMMED_BRIGHTNESS_01 = 0.05f

internal fun computeAmbientDelayMs(systemTimeoutMs: Long): Long {
    if (systemTimeoutMs <= 0L) return DEFAULT_AMBIENT_DELAY_MS
    return (systemTimeoutMs * 0.75).toLong().coerceIn(MIN_AMBIENT_DELAY_MS, MAX_AMBIENT_DELAY_MS)
}

internal fun shouldKeepScreenOnForAmbientLyrics(
    ambientEnabled: Boolean,
    isNowPlayingActive: Boolean,
    isForeground: Boolean,
    showLyrics: Boolean,
    isPlaying: Boolean,
    hasSyncedLyrics: Boolean,
    isPocketCovered: Boolean,
    isBatteryRestricted: Boolean
): Boolean {
    return ambientEnabled &&
        isNowPlayingActive &&
        isForeground &&
        showLyrics &&
        isPlaying &&
        hasSyncedLyrics &&
        !isPocketCovered &&
        !isBatteryRestricted
}

internal fun computeDimmedWindowBrightness(currentSystemBrightness01: Float): Float {
    return minOf(
        currentSystemBrightness01.coerceIn(MIN_DIMMED_BRIGHTNESS_01, 1f),
        MAX_DIMMED_BRIGHTNESS_01
    ).coerceAtLeast(MIN_DIMMED_BRIGHTNESS_01)
}

data class AmbientLyricsEnvironment(
    val isPocketCovered: Boolean = false,
    val isBatteryRestricted: Boolean = false,
    val ambientDelayMs: Long = DEFAULT_AMBIENT_DELAY_MS
)

@Composable
fun rememberAmbientLyricsEnvironment(monitoringActive: Boolean): AmbientLyricsEnvironment {
    val context = LocalContext.current
    var isPocketCovered by remember { mutableStateOf(false) }
    var isBatteryRestricted by remember { mutableStateOf(false) }
    var ambientDelayMs by remember { mutableLongStateOf(DEFAULT_AMBIENT_DELAY_MS) }

    DisposableEffect(context, monitoringActive) {
        if (!monitoringActive) {
            isPocketCovered = false
            isBatteryRestricted = false
            return@DisposableEffect onDispose {}
        }

        val timeoutMs = runCatching {
            Settings.System.getLong(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
        }.getOrElse { -1L }
        ambientDelayMs = computeAmbientDelayMs(timeoutMs)

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

        fun updateBatteryState(batteryIntent: Intent?) {
            val isPowerSave = powerManager?.isPowerSaveMode == true
            val isLowUnplugged = if (batteryIntent != null) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                pct in 0 until LOW_BATTERY_THRESHOLD_PCT && !isCharging
            } else {
                false
            }
            isBatteryRestricted = isPowerSave || isLowUnplugged
        }

        val initialBatteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        updateBatteryState(initialBatteryIntent)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val batteryIntent = if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    intent
                } else {
                    runCatching {
                        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    }.getOrNull()
                }
                updateBatteryState(batteryIntent)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching { context.registerReceiver(receiver, filter) }

        val sensorListener = if (proximitySensor != null) {
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    val distance = event?.values?.firstOrNull() ?: return
                    isPocketCovered = distance < proximitySensor.maximumRange && distance < 5f
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }.also { listener ->
                sensorManager.registerListener(listener, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } else {
            null
        }

        onDispose {
            sensorListener?.let { sensorManager?.unregisterListener(it) }
            runCatching { context.unregisterReceiver(receiver) }
            isPocketCovered = false
        }
    }

    return AmbientLyricsEnvironment(
        isPocketCovered = isPocketCovered,
        isBatteryRestricted = isBatteryRestricted,
        ambientDelayMs = ambientDelayMs
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun setWindowBrightness(activity: Activity, brightness: Float) {
    val window = activity.window ?: return
    val lp = window.attributes
    if (lp.screenBrightness != brightness) {
        lp.screenBrightness = brightness
        window.attributes = lp
    }
}

private fun readSystemBrightness01(context: Context): Float {
    val raw = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrElse { 128 }
    return (raw / 255f).coerceIn(MIN_DIMMED_BRIGHTNESS_01, 1f)
}

@Composable
fun AmbientLyricsWindowEffect(
    keepScreenOn: Boolean,
    ambientActive: Boolean
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return

    DisposableEffect(activity, keepScreenOn) {
        val window = activity.window
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(activity, ambientActive) {
        val window = activity.window
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (ambientActive) {
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())

            val startBrightness = readSystemBrightness01(context)
            val targetBrightness = computeDimmedWindowBrightness(startBrightness)
            animate(
                initialValue = startBrightness,
                targetValue = targetBrightness,
                animationSpec = tween(durationMillis = 1050, easing = CubicBezierEasing(0.32f, 0f, 0.2f, 1f))
            ) { value, _ ->
                setWindowBrightness(activity, value)
            }
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            setWindowBrightness(activity, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        }
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity.window
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
            setWindowBrightness(activity, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        }
    }
}
