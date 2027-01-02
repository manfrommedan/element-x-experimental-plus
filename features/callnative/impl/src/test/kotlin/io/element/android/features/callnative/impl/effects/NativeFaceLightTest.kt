/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.effects

import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.id.RoomId
import org.junit.Test

class NativeFaceLightTest {
    @Test
    fun `face light stays inside the preview margin on phones and tablets`() {
        for (density in listOf(0.75f, 1f, 2.625f, 3f, 4f)) {
            assertThat(faceLightDepth(0f, density)).isEqualTo(0f)
            for (shortSide in listOf(240f, 320f, 400f, 600f, 1024f)) {
                val depth = faceLightDepth(shortSide * density, density)
                assertThat(depth).isGreaterThan(0f)
                assertThat(depth).isAtMost(12f * density)
                assertThat(depth).isAtMost(shortSide * density * 0.03f)
            }
        }
    }

    @Test
    fun `face light is available for a connected fullscreen call with the front camera on`() {
        assertThat(frontCameraCall.supportsFaceLight(isFloating = false)).isTrue()
    }

    @Test
    fun `face light is available in the lobby after the preview is ready`() {
        val lobby = frontCameraCall.copy(connection = ElementCallConnection.Lobby(memberCount = null, hasSeenMembers = false))
        val ready = lobby.copy(connection = ElementCallConnection.Lobby(memberCount = 0, hasSeenMembers = false))

        assertThat(lobby.supportsFaceLight(isFloating = false)).isFalse()
        assertThat(ready.supportsFaceLight(isFloating = false)).isTrue()
    }

    @Test
    fun `face light is hidden when camera access or the front camera goes away`() {
        assertThat(frontCameraCall.copy(isCameraEnabled = false).supportsFaceLight(isFloating = false)).isFalse()
        assertThat(frontCameraCall.copy(isCameraPermissionGranted = false).supportsFaceLight(isFloating = false)).isFalse()
        assertThat(frontCameraCall.copy(isFrontCamera = false).supportsFaceLight(isFloating = false)).isFalse()
    }

    @Test
    fun `face light is hidden during connection and outside fullscreen`() {
        assertThat(frontCameraCall.copy(connection = ElementCallConnection.ConnectingMedia).supportsFaceLight(isFloating = false)).isFalse()
        assertThat(frontCameraCall.copy(isMaximized = false).supportsFaceLight(isFloating = false)).isFalse()
        assertThat(frontCameraCall.supportsFaceLight(isFloating = true)).isFalse()
    }

    private val frontCameraCall = ElementCallSnapshot(
        callData = ElementCallData(
            roomId = RoomId("!dm:example.org"),
            intent = MatrixRtcCallIntent.VIDEO,
            isStartingCall = true,
            isDm = true,
        ),
        connection = ElementCallConnection.Connected,
        isCameraEnabled = true,
        isCameraPermissionGranted = true,
        isFrontCamera = true,
    )
}
