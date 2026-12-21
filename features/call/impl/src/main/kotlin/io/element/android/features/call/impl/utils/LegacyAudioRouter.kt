/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.utils

import android.media.AudioDeviceInfo
import android.media.AudioManager
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

@Suppress("DEPRECATION")
internal class LegacyAudioRouter(
    private val audioManager: AudioManager,
    private val coroutineScope: CoroutineScope,
    private val onBluetoothRouteChanged: (Boolean) -> Unit = {},
) {
    private enum class ScoState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
    }

    private var scoState = ScoState.DISCONNECTED
    private var bluetoothRequested = false
    private var scoStartJob: Job? = null
    private var ownsScoConnection = false
    private var cleanupOnConnected = false
    private var connectionAttempts = 0

    fun select(device: AudioDeviceInfo?) {
        val selectsBluetooth = device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        val isNewBluetoothRequest = selectsBluetooth && !bluetoothRequested
        bluetoothRequested = selectsBluetooth
        if (isNewBluetoothRequest) connectionAttempts = 0

        if (selectsBluetooth) {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = false
            when (scoState) {
                ScoState.DISCONNECTED -> scheduleBluetoothScoStart()
                ScoState.CONNECTING -> if (!ownsScoConnection && scoStartJob == null) scheduleBluetoothScoStart()
                ScoState.CONNECTED -> {
                    if (isNewBluetoothRequest && !ownsScoConnection) startBluetoothSco(ScoState.CONNECTED)
                    enableBluetoothRoute()
                }
            }
        } else {
            disconnectBluetoothSco()
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = device?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
    }

    fun onScoAudioStateChanged(state: Int) {
        when (state) {
            AudioManager.SCO_AUDIO_STATE_CONNECTING -> {
                if (ownsScoConnection) scoStartJob?.cancel()
                scoState = ScoState.CONNECTING
            }
            AudioManager.SCO_AUDIO_STATE_CONNECTED -> {
                scoStartJob?.cancel()
                scoStartJob = null
                scoState = ScoState.CONNECTED
                if (bluetoothRequested) {
                    if (!ownsScoConnection) startBluetoothSco(ScoState.CONNECTED)
                    cleanupOnConnected = false
                    enableBluetoothRoute()
                } else if (ownsScoConnection || cleanupOnConnected) {
                    stopOwnedScoConnection(force = true)
                    cleanupOnConnected = false
                }
            }
            AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> {
                scoStartJob?.cancel()
                scoStartJob = null
                scoState = ScoState.DISCONNECTED
                audioManager.isBluetoothScoOn = false
                onBluetoothRouteChanged(false)
                stopOwnedScoConnection()
                cleanupOnConnected = false
                if (bluetoothRequested && connectionAttempts < MAX_CONNECTION_ATTEMPTS) {
                    scheduleBluetoothScoStart()
                }
            }
        }
    }

    fun stop() {
        disconnectBluetoothSco()
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    private fun scheduleBluetoothScoStart() {
        scoStartJob?.cancel()
        scoState = ScoState.CONNECTING
        scoStartJob = coroutineScope.launch {
            delay(SCO_START_DELAY_MS)
            if (bluetoothRequested) startBluetoothSco(ScoState.CONNECTING)
        }
    }

    private fun startBluetoothSco(resultingState: ScoState) {
        runCatchingExceptions {
            audioManager.startBluetoothSco()
        }.onSuccess {
            ownsScoConnection = true
            connectionAttempts++
            scoState = resultingState
        }.onFailure {
            scoState = ScoState.DISCONNECTED
            Timber.w(it, "Audio: failed to start Bluetooth SCO")
        }
    }

    private fun enableBluetoothRoute() {
        audioManager.isSpeakerphoneOn = false
        audioManager.isBluetoothScoOn = true
        onBluetoothRouteChanged(true)
    }

    private fun disconnectBluetoothSco() {
        bluetoothRequested = false
        scoStartJob?.cancel()
        scoStartJob = null
        cleanupOnConnected = ownsScoConnection && scoState == ScoState.CONNECTING
        audioManager.isBluetoothScoOn = false
        stopOwnedScoConnection()
        scoState = ScoState.DISCONNECTED
        connectionAttempts = 0
    }

    private fun stopOwnedScoConnection(force: Boolean = false) {
        if (!ownsScoConnection && !force) return
        audioManager.stopBluetoothSco()
        ownsScoConnection = false
    }

    private companion object {
        const val SCO_START_DELAY_MS = 500L
        const val MAX_CONNECTION_ATTEMPTS = 2
    }
}
