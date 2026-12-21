/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.call.impl.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Looper
import android.webkit.WebView
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.plantTestTimber
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToneGenerator
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class WebViewAudioManagerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val audioManager: AudioManager
        get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        plantTestTimber()
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `first ring pins the preferred device for this call type`() = runTest {
        useDevices(earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
    }

    @Test
    fun `a BLE headset is reported as a headset and preferred over built in outputs`() = runTest {
        val headset = aDeviceInfo(id = 4, type = AudioDeviceInfo.TYPE_BLE_HEADSET, name = "BLE headset")
        val webView = WebView(context)
        useDevices(loudspeaker(), earpiece(), headset)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()

        assertThat(SerializableAudioDevice.fromAudioDeviceInfo(headset).isExternalHeadset).isTrue()
        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)
        manager.onCallStopped()
    }

    @Test
    fun `outputs are sent to the picker before remote audio starts`() = runTest {
        val speaker = loudspeaker()
        val handset = earpiece()
        useDevices(handset, speaker)
        val webView = WebView(context)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()

        assertThat(shadowOf(webView).lastEvaluatedJavascript).startsWith("controls.setAudioDeviceSnapshot?.(")
        assertThat(shadowOf(webView).lastEvaluatedJavascript).contains("\"id\":\"${speaker.id}\"")
        assertThat(shadowOf(webView).lastEvaluatedJavascript).contains("\"id\":\"${handset.id}\"")

        manager.simulateWebViewDevicePick(speaker.id)
        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)
        manager.onCallStopped()
    }

    @Test
    fun `ring pin never overrides a device picked from the webview`() = runTest {
        useDevices(earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateWebViewDevicePick(loudspeaker().id)
        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    }

    @Test
    fun `delayed bluetooth selection after disconnect does not clear the speaker route`() = runTest {
        val headset = bluetooth()
        val speaker = loudspeaker()
        useDevices(headset, speaker)
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()
        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)

        useDevices(speaker)
        manager.simulateWebViewDevicePick(speaker.id)
        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S])
    @Suppress("DEPRECATION")
    fun `Android 12 speaker selection reports the confirmed communication device`() = runTest {
        val speaker = loudspeaker()
        useDevices(speaker)
        val webView = WebView(context)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        manager.simulateWebViewDevicePick(speaker.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)
        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)
        assertThat(shadowOf(webView).lastEvaluatedJavascript).isEqualTo("controls.setAudioDevice(\"${speaker.id}\");")
        manager.onCallStopped()
    }

    @Test
    @Suppress("DEPRECATION")
    fun `a rejected bluetooth switch keeps the confirmed route without forcing legacy sco`() = runTest {
        val speaker = loudspeaker()
        val headset = bluetooth()
        useDevices(speaker, headset)
        val webView = WebView(context)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()
        manager.simulateWebViewDevicePick(speaker.id)
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        val deviceShadow = shadowOf(audioManager)
        deviceShadow.lockCommunicationDevice(true)
        try {
            manager.simulateWebViewDevicePick(headset.id)
            mainDispatcher.scheduler.advanceUntilIdle()

            assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)
            assertThat(audioManager.isBluetoothScoOn).isFalse()
            assertThat(shadowOf(webView).lastEvaluatedJavascript).isEqualTo("controls.setAudioDevice(\"${speaker.id}\");")
        } finally {
            deviceShadow.lockCommunicationDevice(false)
            manager.onCallStopped()
        }
    }

    @Test
    fun `a rejected route during ringing is reported with the confirmed route`() = runTest {
        val speaker = loudspeaker()
        val headset = bluetooth()
        useDevices(speaker, headset)
        val webView = WebView(context)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()
        manager.simulateWebViewDevicePick(speaker.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        val deviceShadow = shadowOf(audioManager)
        deviceShadow.lockCommunicationDevice(true)
        try {
            manager.simulateWebViewDevicePick(headset.id)
            mainDispatcher.scheduler.advanceUntilIdle()
            assertThat(shadowOf(webView).lastEvaluatedJavascript).endsWith(", \"${speaker.id}\", \"${headset.id}\");")
        } finally {
            deviceShadow.lockCommunicationDevice(false)
            manager.onCallStopped()
        }
    }

    @Test
    fun `ordinary remote leave plays a completion tone`() = runTest {
        ShadowToneGenerator.reset()
        useDevices(loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateCallFeedback("left")
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(ShadowToneGenerator.getPlayedTones().map { it.type() })
            .containsExactly(ToneGenerator.TONE_PROP_BEEP)
        manager.onCallStopped()
    }

    @Test
    fun `device removal takes precedence over a stale platform list until reconnection`() = runTest {
        val headset = bluetooth()
        val speaker = loudspeaker()
        useDevices(headset, speaker)
        val deviceShadow = shadowOf(audioManager)
        deviceShadow.setOutputDevices(listOf(headset, speaker))
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        deviceShadow.removeOutputDevice(headset, true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(audioManager.availableCommunicationDevices).contains(headset)
        manager.simulateWebViewDevicePick(speaker.id)
        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)

        deviceShadow.addOutputDevice(headset, true)
        shadowOf(Looper.getMainLooper()).idle()
        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)
        manager.onCallStopped()
    }

    @Test
    fun `playback start releases our pin when nothing else took over`() = runTest {
        useDevices(earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)

        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice).isNull()
    }

    @Test
    fun `playback start keeps element call's own pick instead of releasing it`() = runTest {
        useDevices(earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateRinging(true)
        manager.simulateWebViewDevicePick(loudspeaker().id)
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    }

    @Test
    fun `playback start keeps a pinned bluetooth route instead of tearing down SCO`() = runTest {
        useDevices(bluetooth(), earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)

        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.type).isEqualTo(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
    }

    @Test
    fun `call stop clears the ring pin even when nothing ever played`() = runTest {
        useDevices(earpiece(), loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateRinging(true)
        mainDispatcher.scheduler.advanceUntilIdle()
        manager.onCallStopped()

        assertThat(audioManager.communicationDevice).isNull()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)
    }

    @Test
    fun `stopping before delayed playback setup clears a selected route without updating the webview`() = runTest {
        val speaker = loudspeaker()
        val webView = WebView(context)
        useDevices(speaker)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()
        manager.simulateWebViewDevicePick(speaker.id)
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.runCurrent()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)
        val lastScript = shadowOf(webView).lastEvaluatedJavascript

        manager.onCallStopped()
        assertThat(audioManager.communicationDevice).isNull()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(shadowOf(webView).lastEvaluatedJavascript).isEqualTo(lastScript)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    @Suppress("DEPRECATION")
    fun `Android 9 bluetooth selection waits for SCO connection without showing unsupported error`() = runTest {
        val headset = bluetooth()
        val speaker = loudspeaker()
        shadowOf(audioManager).setOutputDevices(listOf(headset, speaker))
        var invalidDeviceReported = false
        val webView = WebView(context)
        val manager = WebViewAudioManager(
            webView = webView,
            coroutineScope = this,
            onInvalidAudioDeviceAdded = { invalidDeviceReported = true },
            isAudioOnlyCall = true,
        )
        manager.onCallStarted()
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)
        assertThat(audioManager.isBluetoothScoOn).isFalse()
        assertThat(invalidDeviceReported).isFalse()

        context.sendBroadcast(
            Intent(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                .putExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_CONNECTED)
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(audioManager.isBluetoothScoOn).isTrue()
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(shadowOf(webView).lastEvaluatedJavascript).isEqualTo("controls.setAudioDevice(\"${headset.id}\");")
        manager.onCallStopped()
        assertThat(audioManager.isBluetoothScoOn).isFalse()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    @Suppress("DEPRECATION")
    fun `Android 9 rejects Bluetooth selection when SCO receiver cannot be registered`() = runTest {
        val headset = bluetooth()
        val speaker = loudspeaker()
        shadowOf(audioManager).setOutputDevices(listOf(headset, speaker))
        val rejectingContext = object : ContextWrapper(context) {
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
                throw SecurityException("Receiver registration refused")
            }
        }
        val webView = WebView(rejectingContext)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()

        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.isBluetoothScoOn).isFalse()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)
        assertThat(shadowOf(webView).lastEvaluatedJavascript).endsWith(", \"${headset.id}\");")
        manager.onCallStopped()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S])
    @Suppress("DEPRECATION")
    fun `Android 12 bluetooth uses communication devices without legacy SCO`() = runTest {
        val headset = bluetooth()
        val speaker = loudspeaker()
        shadowOf(audioManager).setOutputDevices(listOf(headset, speaker))
        useDevices(headset, speaker)
        val webView = WebView(context)
        val manager = newManager(this, isAudioOnlyCall = true, webView = webView)
        manager.onCallStarted()
        manager.simulatePlaybackStarted()
        mainDispatcher.scheduler.advanceUntilIdle()

        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)
        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)
        assertThat(audioManager.isBluetoothScoOn).isFalse()

        manager.simulateWebViewDevicePick(speaker.id)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(speaker.id)

        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)
        assertThat(audioManager.isBluetoothScoOn).isFalse()
        assertThat(shadowOf(webView).lastEvaluatedJavascript).isEqualTo("controls.setAudioDevice(\"${headset.id}\");")
        manager.onCallStopped()
    }

    @Test
    @Suppress("DEPRECATION")
    fun `Android 13 bluetooth uses communication devices without legacy SCO`() = runTest {
        val headset = bluetooth()
        useDevices(headset, loudspeaker())
        val manager = newManager(this, isAudioOnlyCall = true)
        manager.onCallStarted()

        manager.simulateWebViewDevicePick(headset.id)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertThat(audioManager.communicationDevice?.id).isEqualTo(headset.id)
        assertThat(audioManager.isBluetoothScoOn).isFalse()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)
        manager.onCallStopped()
    }

    private fun newManager(scope: CoroutineScope, isAudioOnlyCall: Boolean, webView: WebView = WebView(context)): WebViewAudioManager {
        return WebViewAudioManager(
            webView = webView,
            coroutineScope = scope,
            onInvalidAudioDeviceAdded = {},
            isAudioOnlyCall = isAudioOnlyCall,
        )
    }

    private fun useDevices(vararg devices: AudioDeviceInfo) {
        shadowOf(audioManager).setAvailableCommunicationDevices(devices.toList())
    }

    private fun bluetooth(): AudioDeviceInfo = aDeviceInfo(id = 3, type = AudioDeviceInfo.TYPE_BLUETOOTH_SCO, name = "bluetooth")

    private fun earpiece(): AudioDeviceInfo = aDeviceInfo(id = 1, type = AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, name = "earpiece")

    private fun loudspeaker(): AudioDeviceInfo = aDeviceInfo(id = 2, type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, name = "speaker")

    private fun aDeviceInfo(id: Int, type: Int, name: String): AudioDeviceInfo = mockk {
        every { this@mockk.id } returns id
        every { this@mockk.type } returns type
        every { productName } returns name
        every { isSink } returns true
    }

    private fun WebViewAudioManager.simulateRinging(ringing: Boolean) = invokeBridge("setRinging", Boolean::class.javaPrimitiveType, ringing)

    private fun WebViewAudioManager.simulatePlaybackStarted() = invokeBridge("onTrackReady")

    private fun WebViewAudioManager.simulateCallFeedback(feedback: String) = invokeBridge("playCallFeedback", String::class.java, feedback)

    private fun WebViewAudioManager.simulateWebViewDevicePick(deviceId: Int) = invokeBridge("setAudioDevice", String::class.java, deviceId.toString())

    private fun WebViewAudioManager.invokeBridge(method: String, paramType: Class<*>? = null, arg: Any? = null) {
        val field = WebViewAudioManager::class.java.getDeclaredField("webView").apply { isAccessible = true }
        val webView = field.get(this) as WebView
        val bridge = shadowOf(webView).getJavascriptInterface("androidNativeBridge")
        val javaMethod = if (paramType == null) {
            bridge.javaClass.getMethod(method)
        } else {
            bridge.javaClass.getMethod(method, paramType)
        }
        if (arg == null) javaMethod.invoke(bridge) else javaMethod.invoke(bridge, arg)
    }
}
