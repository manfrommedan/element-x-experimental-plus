/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.audio.CallAudioDevice
import io.element.android.call.api.audio.CallAudioDeviceType
import org.junit.Test

class PhoneCallAudioRoutesTest {
    @Test
    fun `tap toggles both ways if only the built-in routes are available`() {
        val devices = listOf(EARPIECE, SPEAKER)
        assertThat(builtInAudioToggleTarget(devices, EARPIECE)).isEqualTo(SPEAKER)
        assertThat(builtInAudioToggleTarget(devices, SPEAKER)).isEqualTo(EARPIECE)
    }

    @Test
    fun `any external audio device requires choosing a route`() {
        listOf(CallAudioDeviceType.BLUETOOTH, CallAudioDeviceType.USB_HEADSET, CallAudioDeviceType.WIRED_HEADSET).forEach { type ->
            val headset = CallAudioDevice(3, type, "Headset")
            assertThat(builtInAudioToggleTarget(listOf(EARPIECE, SPEAKER, headset), EARPIECE)).isNull()
            assertThat(builtInAudioToggleTarget(listOf(SPEAKER, headset), SPEAKER)).isNull()
        }
    }

    @Test
    fun `missing or stale routes do not guess an output`() {
        val devices = listOf(EARPIECE, SPEAKER)
        assertThat(builtInAudioToggleTarget(emptyList(), EARPIECE)).isNull()
        assertThat(builtInAudioToggleTarget(devices, null)).isNull()
        assertThat(builtInAudioToggleTarget(devices, EARPIECE.copy(id = 9))).isNull()
    }

    private companion object {
        val EARPIECE = CallAudioDevice(1, CallAudioDeviceType.EARPIECE, "Earpiece")
        val SPEAKER = CallAudioDevice(2, CallAudioDeviceType.SPEAKER, "Speaker")
    }
}
