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

internal class NativePhoneCallStatePreviewProvider : PreviewParameterProvider<NativePhoneCallState> {
    override val values = NativePhoneCallStatus.entries.asSequence().map(::previewState)
}

@PreviewsDayNight
@Composable
internal fun NativePhoneCallScreenPreview(@PreviewParameter(NativePhoneCallStatePreviewProvider::class) state: NativePhoneCallState) {
    ElementPreview {
        ElementTheme(theme = Theme.Dark, applySystemBarsUpdate = false) {
            val earpiece = CallAudioDevice(id = 1, type = CallAudioDeviceType.EARPIECE, productName = "")
            NativePhoneCallScreen(
                state = state,
                audioDevices = persistentListOf(earpiece),
                selectedAudioDevice = earpiece,
                isMicrophoneMuted = false,
                isCameraPermissionRefused = false,
                onToggleMicrophone = {},
                onSelectAudioDevice = {},
                onEnableCamera = {},
                onMinimize = {},
                onShowStandardControls = {},
                onHangUp = {},
            )
        }
    }
}

@Preview(name = "Landscape", widthDp = 760, heightDp = 380)
@Composable
internal fun NativePhoneCallScreenLandscapePreview() {
    NativePhoneCallScreenPreview(previewState(NativePhoneCallStatus.Connected))
}

@Preview(name = "Compact portrait, large text", widthDp = 320, heightDp = 560, fontScale = 1.5f)
@Composable
internal fun NativePhoneCallScreenCompactPreview() {
    NativePhoneCallScreenPreview(previewState(NativePhoneCallStatus.Reconnecting).copy(connectedAtElapsedMs = 0L))
}

private fun previewState(status: NativePhoneCallStatus) = NativePhoneCallState(
    peerId = "@alice:example.org",
    displayName = "Alice",
    avatarUrl = null,
    status = status,
    connectedAtElapsedMs = 0L.takeIf { status == NativePhoneCallStatus.Connected },
    peerAudioLevel = if (status == NativePhoneCallStatus.Connected) 0.6f else 0f,
)
