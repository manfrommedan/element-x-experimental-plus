/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.call.api.audio.CallAudioDevice
import io.element.android.call.api.audio.CallAudioDeviceType
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import kotlinx.collections.immutable.persistentListOf

internal data class PhoneCallScenario(
    val state: NativePhoneCallState,
    val headset: Boolean = false,
    val muted: Boolean = false,
    val cameraRefused: Boolean = false,
)

internal class PhoneCallScenarioPreviewParam : PreviewParameterProvider<PhoneCallScenario> {
    override val values = NativePhoneCallStatus.entries.asSequence().map { PhoneCallScenario(previewState(it)) } +
        PhoneCallScenario(previewState(NativePhoneCallStatus.Connected), headset = true, muted = true, cameraRefused = true) +
        PhoneCallScenario(
            previewState(NativePhoneCallStatus.Connected).copy(isServerUnreachable = true, audioStats = PhoneAudioSample(32, 197, 3), lossPercent = 1.5)
        ) +
        PhoneCallScenario(previewState(NativePhoneCallStatus.Connected).copy(peerAudioLevel = 0f)) +
        PhoneCallScenario(previewState(NativePhoneCallStatus.Connected).copy(peerAudioLevel = 1f))
}

@PreviewsDayNight
@Composable
internal fun NativePhoneCallScreenPreview(@PreviewParameter(PhoneCallScenarioPreviewParam::class) scenario: PhoneCallScenario) {
    val headset = scenario.headset
    ElementPreview {
        ElementTheme(theme = Theme.Dark, applySystemBarsUpdate = false) {
            val earpiece = CallAudioDevice(id = 1, type = CallAudioDeviceType.EARPIECE, productName = "")
            val speaker = CallAudioDevice(id = 2, type = CallAudioDeviceType.SPEAKER, productName = null)
            val bluetooth = CallAudioDevice(id = 3, type = CallAudioDeviceType.BLUETOOTH, productName = "Wireless headset")
            NativePhoneCallScreen(
                state = scenario.state,
                showStats = scenario.state.audioStats != null,
                onToggleStats = {},
                audioDevices = if (headset) persistentListOf(bluetooth, earpiece, speaker) else persistentListOf(earpiece, speaker),
                selectedAudioDevice = if (headset) bluetooth else earpiece,
                isMicrophoneMuted = scenario.muted,
                isCameraPermissionRefused = scenario.cameraRefused,
                onToggleMicrophone = {},
                onSelectAudioDevice = {},
                onEnableCamera = {},
                onMinimize = {},
                onHangUp = {},
            )
        }
    }
}

@PreviewsDayNight
@Preview(name = "Video dialling, compact", widthDp = 320, heightDp = 560, fontScale = 1.5f)
@Preview(name = "Video dialling, landscape", widthDp = 760, heightDp = 380)
@Composable
internal fun VideoRingingContentPreview() {
    ElementPreview {
        ElementTheme(theme = Theme.Dark, applySystemBarsUpdate = false) {
            VideoRingingContent(previewState(NativePhoneCallStatus.WaitingForAnswer))
        }
    }
}

@Preview(name = "Landscape", widthDp = 760, heightDp = 380)
@Composable
internal fun NativePhoneCallScreenLandscapePreview() {
    NativePhoneCallScreenPreview(PhoneCallScenario(previewState(NativePhoneCallStatus.Connected)))
}

@Preview(name = "Compact portrait, large text", widthDp = 320, heightDp = 560, fontScale = 1.5f)
@Composable
internal fun NativePhoneCallScreenCompactPreview() {
    NativePhoneCallScreenPreview(PhoneCallScenario(previewState(NativePhoneCallStatus.Reconnecting)))
}

private fun previewState(status: NativePhoneCallStatus) = NativePhoneCallState(
    peerId = "@alice:example.org",
    displayName = "Alice",
    avatarUrl = null,
    status = status,
    connectedAtElapsedMs = 0L.takeIf { status == NativePhoneCallStatus.Connected || status == NativePhoneCallStatus.Reconnecting },
    peerAudioLevel = if (status == NativePhoneCallStatus.Connected) 0.6f else 0f,
    peerTileId = null,
    audioStats = null,
    isServerUnreachable = false,
    lossPercent = null,
)
