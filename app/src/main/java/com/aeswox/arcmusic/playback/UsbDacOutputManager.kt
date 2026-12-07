package com.aeswox.arcmusic.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Routes Media3 audio to a connected USB output using Android's supported audio-device API. */
@Singleton
@OptIn(UnstableApi::class)
class UsbDacOutputManager @Inject constructor(
    @ApplicationContext context: Context
) {
    enum class State { DISABLED, WAITING_FOR_DEVICE, CONNECTED }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var lastAppliedDeviceId: Int? = null
    private var enabled = false
    private var registered = false

    private val _state = MutableStateFlow(State.DISABLED)
    val state: StateFlow<State> = _state.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = updateRoute()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = updateRoute()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun applyPreferredDevice(targetPlayer: ExoPlayer, device: AudioDeviceInfo?) {
        val targetDeviceId = device?.id
        if (targetDeviceId == lastAppliedDeviceId) return
        lastAppliedDeviceId = targetDeviceId

        val appLooper = targetPlayer.applicationLooper
        if (Looper.myLooper() == appLooper) {
            targetPlayer.setPreferredAudioDevice(device)
        } else {
            Handler(appLooper).post {
                if (player === targetPlayer) {
                    targetPlayer.setPreferredAudioDevice(device)
                }
            }
        }
    }

    fun register() = runOnMain {
        if (registered) return@runOnMain
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        registered = true
        updateRoute()
    }

    fun unregister() = runOnMain {
        if (!registered) return@runOnMain
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        registered = false
        player?.let { applyPreferredDevice(it, null) }
        player = null
        lastAppliedDeviceId = null
        _state.value = State.DISABLED
    }

    fun setEnabled(value: Boolean) = runOnMain {
        enabled = value
        updateRoute()
    }

    fun attachPlayer(exoPlayer: ExoPlayer) = runOnMain {
        player = exoPlayer
        lastAppliedDeviceId = null
        updateRoute()
    }

    fun detachPlayer() = runOnMain {
        player?.let { applyPreferredDevice(it, null) }
        player = null
        lastAppliedDeviceId = null
        updateRoute()
    }

    private fun updateRoute() {
        val device = if (enabled) {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
        } else {
            null
        }

        player?.let { applyPreferredDevice(it, device) }
        _state.value = when {
            !enabled -> State.DISABLED
            device != null -> State.CONNECTED
            else -> State.WAITING_FOR_DEVICE
        }
    }
}
