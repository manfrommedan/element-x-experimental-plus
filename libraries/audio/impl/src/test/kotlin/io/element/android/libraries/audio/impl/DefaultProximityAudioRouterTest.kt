/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.audio.impl

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import android.media.AudioManager
import androidx.core.content.getSystemService
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

@Config(sdk = [30])
class DefaultProximityAudioRouterTest : RobolectricTest() {
    @Test
    fun `switches to earpiece when held near ear and restores when moved away or stopped`() {
        val context = RuntimeEnvironment.getApplication()
        val sensorManager = requireNotNull(context.getSystemService<SensorManager>())
        val audioManager = requireNotNull(context.getSystemService<AudioManager>())
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        val shadowSensorManager = shadowOf(sensorManager)
        shadowSensorManager.addSensor(sensor)

        audioManager.mode = AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = true

        val router = DefaultProximityAudioRouter(context)
        val routeChanges = mutableListOf<Boolean>()

        router.start("voice") { routeChanges += it }
        assertThat(shadowSensorManager.listeners).isNotEmpty()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)

        // Move phone near ear -> enters MODE_IN_COMMUNICATION + earpiece
        shadowSensorManager.sendSensorEventToListeners(proximityEvent(sensor, 0f))
        assertThat(routeChanges).containsExactly(true)
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_COMMUNICATION)
        @Suppress("DEPRECATION")
        assertThat(audioManager.isSpeakerphoneOn).isFalse()

        // Duplicate near reading is ignored
        shadowSensorManager.sendSensorEventToListeners(proximityEvent(sensor, 0f))
        assertThat(routeChanges).containsExactly(true)

        // Move phone away from ear -> restores MODE_NORMAL + previous speaker state
        shadowSensorManager.sendSensorEventToListeners(proximityEvent(sensor, 5f))
        assertThat(routeChanges).containsExactly(true, false).inOrder()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)
        @Suppress("DEPRECATION")
        assertThat(audioManager.isSpeakerphoneOn).isTrue()

        // Stop with wrong owner does not stop active monitoring
        router.stop("other")
        assertThat(shadowSensorManager.listeners).isNotEmpty()

        // Move near ear again, then stop with active owner -> resets earpiece and unregisters sensor
        shadowSensorManager.sendSensorEventToListeners(proximityEvent(sensor, 0f))
        assertThat(routeChanges).containsExactly(true, false, true).inOrder()
        router.stop("voice")
        assertThat(routeChanges).containsExactly(true, false, true, false).inOrder()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_NORMAL)
        assertThat(shadowSensorManager.listeners).isEmpty()
    }

    @Test
    fun `does not interfere when cellular call is active`() {
        val context = RuntimeEnvironment.getApplication()
        val sensorManager = requireNotNull(context.getSystemService<SensorManager>())
        val audioManager = requireNotNull(context.getSystemService<AudioManager>())
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        val shadowSensorManager = shadowOf(sensorManager)
        shadowSensorManager.addSensor(sensor)

        audioManager.mode = AudioManager.MODE_IN_CALL

        val router = DefaultProximityAudioRouter(context)
        val routeChanges = mutableListOf<Boolean>()

        router.start("voice") { routeChanges += it }
        shadowSensorManager.sendSensorEventToListeners(proximityEvent(sensor, 0f))

        assertThat(routeChanges).isEmpty()
        assertThat(audioManager.mode).isEqualTo(AudioManager.MODE_IN_CALL)

        router.stop("voice")
    }

    private fun proximityEvent(sensor: Sensor, distanceCm: Float): SensorEvent {
        return SensorEventBuilder.newBuilder()
            .setSensor(sensor)
            .setValues(floatArrayOf(distanceCm))
            .build()
    }
}
