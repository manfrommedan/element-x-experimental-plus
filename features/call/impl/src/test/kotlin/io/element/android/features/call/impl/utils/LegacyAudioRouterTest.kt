/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.utils

import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("DEPRECATION")
class LegacyAudioRouterTest {
    private val audioManager = mockk<AudioManager>(relaxed = true)

    @Test
    fun `selecting Bluetooth waits for the headset before starting SCO without routing early`() = runTest {
        val router = createRouter()

        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        verify(exactly = 0) { audioManager.startBluetoothSco() }
        advanceUntilIdle()

        verifyOrder {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = false
            audioManager.startBluetoothSco()
        }
        verify(exactly = 0) { audioManager.isBluetoothScoOn = true }
    }

    @Test
    fun `Bluetooth route is enabled after SCO connects`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verifyOrder {
            audioManager.isSpeakerphoneOn = false
            audioManager.isBluetoothScoOn = true
        }
    }

    @Test
    fun `connected event before delayed start retains SCO before enabling it`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)
        advanceUntilIdle()

        verifyOrder {
            audioManager.startBluetoothSco()
            audioManager.isBluetoothScoOn = true
        }
    }

    @Test
    fun `late connected event after reselecting Bluetooth retains the new request`() = runTest {
        val router = createRouter()
        val headset = audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        router.select(headset)
        advanceUntilIdle()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        router.select(headset)

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verifyOrder {
            audioManager.startBluetoothSco()
            audioManager.stopBluetoothSco()
            audioManager.startBluetoothSco()
            audioManager.isBluetoothScoOn = true
        }
    }

    @Test
    fun `already connected SCO is applied immediately while retaining the connection`() = runTest {
        val router = createRouter()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))

        verifyOrder {
            audioManager.startBluetoothSco()
            audioManager.isSpeakerphoneOn = false
            audioManager.isBluetoothScoOn = true
        }
    }

    @Test
    fun `repeated selection while SCO is connecting does not issue another start`() = runTest {
        val router = createRouter()
        val headset = audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)

        router.select(headset)
        router.select(headset)
        advanceUntilIdle()

        verify(exactly = 1) { audioManager.startBluetoothSco() }
    }

    @Test
    fun `failed SCO start does not prevent selecting another route`() = runTest {
        val router = createRouter()
        every { audioManager.startBluetoothSco() } throws SecurityException()

        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))

        verify { audioManager.isSpeakerphoneOn = true }
    }

    @Test
    fun `selecting speaker while SCO is connecting cancels pending Bluetooth route`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        advanceUntilIdle()

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verify(exactly = 0) { audioManager.startBluetoothSco() }
        verifyOrder {
            audioManager.isBluetoothScoOn = false
            audioManager.isSpeakerphoneOn = true
        }
        verify(exactly = 0) { audioManager.stopBluetoothSco() }
        verify(exactly = 0) { audioManager.isBluetoothScoOn = true }
    }

    @Test
    fun `selecting speaker disconnects owned Bluetooth SCO before enabling speaker`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))

        verifyOrder {
            audioManager.isBluetoothScoOn = true
            audioManager.isBluetoothScoOn = false
            audioManager.stopBluetoothSco()
            audioManager.isSpeakerphoneOn = true
        }
    }

    @Test
    fun `non Bluetooth route without an owned connection does not stop SCO`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))

        verify(exactly = 0) { audioManager.stopBluetoothSco() }
        verify { audioManager.isSpeakerphoneOn = true }
    }

    @Test
    fun `stopping releases owned Bluetooth SCO exactly once and restores normal audio mode`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        router.stop()
        router.stop()

        verify(exactly = 1) { audioManager.stopBluetoothSco() }
        verifyOrder {
            audioManager.isBluetoothScoOn = false
            audioManager.stopBluetoothSco()
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }

    @Test
    fun `disconnected event before delayed start does not strand the request`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
        advanceUntilIdle()

        verify(exactly = 1) { audioManager.startBluetoothSco() }
    }

    @Test
    fun `failed SCO establishment cleans up and retries once`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
        advanceUntilIdle()

        verifyOrder {
            audioManager.startBluetoothSco()
            audioManager.stopBluetoothSco()
            audioManager.startBluetoothSco()
        }
    }

    @Test
    fun `late connected event after route cancellation cleans up owned SCO`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verify(exactly = 2) { audioManager.stopBluetoothSco() }
        verify(exactly = 0) { audioManager.isBluetoothScoOn = true }
    }

    @Test
    fun `stopping cancels a pending Bluetooth route`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        router.stop()
        advanceUntilIdle()

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verify(exactly = 0) { audioManager.startBluetoothSco() }
        verify(exactly = 0) { audioManager.isBluetoothScoOn = true }
    }

    @Test
    fun `late connecting event does not cancel a new delayed request`() = runTest {
        val router = createRouter()
        val headset = audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        router.select(headset)
        advanceUntilIdle()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        router.select(headset)

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTING)
        advanceUntilIdle()

        verify(exactly = 2) { audioManager.startBluetoothSco() }
    }

    @Test
    fun `selected Bluetooth reconnects after an SCO disconnect`() = runTest {
        val router = createRouter()
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
        advanceUntilIdle()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)

        verify(exactly = 2) { audioManager.startBluetoothSco() }
        verify(exactly = 2) { audioManager.isBluetoothScoOn = true }
    }

    @Test
    fun `route confirmation follows actual SCO connection state`() = runTest {
        var bluetoothConfirmed: Boolean? = null
        val router = LegacyAudioRouter(audioManager, this) { bluetoothConfirmed = it }
        router.select(audioDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        advanceUntilIdle()

        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_CONNECTED)
        assertThat(bluetoothConfirmed).isTrue()
        router.onScoAudioStateChanged(AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
        assertThat(bluetoothConfirmed).isFalse()
    }

    private fun TestScope.createRouter() = LegacyAudioRouter(audioManager, this)

    private fun audioDevice(type: Int): AudioDeviceInfo = mockk {
        every { this@mockk.type } returns type
    }
}
