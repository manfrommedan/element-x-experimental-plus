/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import io.element.android.call.api.ElementCallController
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallEndReason
import io.element.android.call.api.ElementCallLifecycleListener
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.audio.CallAudioDevice
import io.element.android.call.api.rtc.MatrixRtcReceiveStats
import io.element.android.call.ui.AudioDevicePicker
import io.element.android.call.ui.theme.ElementCallStyle
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import kotlinx.collections.immutable.ImmutableList
import org.matrix.rtc.MatrixBackend

internal fun ElementCallStyle.forVideoCall(call: ElementCallSnapshot?, inPictureInPicture: Boolean) = this

// Upstream has no per-attempt extensions. Only the host's UI can opt in.
internal const val SUPPORTS_CAMERA_OFF_ANSWER = false

internal val MatrixRtcReceiveStats.audioStalled: Boolean get() = false
internal val ElementCallSnapshot.phoneMicrophoneFailed: Boolean get() = false

internal val ElementCallSnapshot.requiresCameraConsent: Boolean get() = false

@Composable
internal fun PhoneCameraConsent(onDismiss: () -> Unit, onConfirm: () -> Unit) = Unit

@Composable
internal fun PhoneAudioDevicePicker(
    devices: ImmutableList<CallAudioDevice>,
    selectedDevice: CallAudioDevice?,
    onSelect: (CallAudioDevice) -> Unit,
    onDismiss: () -> Unit,
) = AudioDevicePicker(devices, selectedDevice, onSelect, onDismiss)

internal fun ElementCallController.rollbackLaunch(request: ElementCallData) {
    if (state.value?.callData === request) hangUp()
}

internal val ElementCallEndReason.isLaunchRollback: Boolean get() = false

internal val ElementCallData.recordsSummary: Boolean get() = false

internal fun ElementXCallLifecycleListener.withCallDuration(): ElementCallLifecycleListener = this

internal fun ElementXCallLifecycleListener.trackNotifications(backend: MatrixBackend): MatrixBackend = backend

internal val ElementCallSnapshot.nativeAttemptId: String? get() = connectedAtElapsedMs?.toString()

internal val ElementCallSnapshot.voiceRequested: Boolean get() = false

internal fun ElementCallController.enablePhoneCamera() = setCameraPermissionGranted(true)

internal fun ElementCallData.withNativePlus(startVideoMuted: Boolean = false): ElementCallData {
    require(!startVideoMuted)
    return this
}

@Composable
internal fun FeatureFlagService.nativePlusEnabled(controller: ElementCallController): Boolean =
    remember(controller) { isFeatureEnabledFlow(FeatureFlags.NativeCallPlus) }.collectAsState(initial = false).value
