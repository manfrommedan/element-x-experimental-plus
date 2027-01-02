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
import io.element.android.call.ui.CameraConsentDialog
import io.element.android.call.ui.theme.ElementCallStyle
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.callnative.impl.phone.PhoneAvatarHalo
import io.element.android.features.callnative.impl.phone.VideoRingingContent
import io.element.android.features.callnative.impl.phone.videoRingingState
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.matrix.api.timeline.item.event.EventType
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.matrix.rtc.MatrixBackend

// One decision per attempt: changing Labs cannot remove an active background mid-call.
internal const val SUPPORTS_CAMERA_OFF_ANSWER = true

@Composable
internal fun ElementCallStyle.forVideoCall(call: ElementCallSnapshot?, inPictureInPicture: Boolean): ElementCallStyle {
    if (call == null || !call.callData.isNativePlusEnabled || !call.callData.isDm || inPictureInPicture) return this
    val ringing = call.videoRingingState()
    val palette = ElementTheme.colors
    val videoIcons = icons.copy(
        microphoneOn = CompoundIcons.MicOn(),
        microphoneOff = CompoundIcons.MicOff(),
        cameraOn = CompoundIcons.VideoCall(),
        cameraOff = CompoundIcons.VideoCallOff(),
        endCall = CompoundIcons.EndCall(),
        speaker = CompoundIcons.VolumeOn(),
        voiceCall = CompoundIcons.VoiceCall(),
        minimize = CompoundIcons.ChevronDown(),
        overflow = CompoundIcons.OverflowHorizontal(),
    )
    return remember(this, ringing, palette, videoIcons) {
        copy(
            colors = colors.copy(
                controlActiveBackground = palette.bgAccentSelected,
                controlActiveContent = palette.iconPrimary,
                hangUp = palette.bgCriticalPrimary,
                borderControl = palette.bgActionSecondaryRest,
            ),
            icons = videoIcons,
            ringingContent = ringing?.let { state -> @Composable { VideoRingingContent(state) } },
            avatarHalo = { size, level -> PhoneAvatarHalo(size, level, palette.iconInfoPrimary) },
        )
    }
}

internal val MatrixRtcReceiveStats.audioStalled: Boolean get() = isStalled
internal val ElementCallSnapshot.phoneMicrophoneFailed: Boolean get() = microphoneCaptureFailed

internal val ElementCallSnapshot.requiresCameraConsent: Boolean get() = callData.startVideoMuted

@Composable
internal fun PhoneCameraConsent(onDismiss: () -> Unit, onConfirm: () -> Unit) = CameraConsentDialog(onDismiss, onConfirm)

@Composable
internal fun PhoneAudioDevicePicker(
    devices: ImmutableList<CallAudioDevice>,
    selectedDevice: CallAudioDevice?,
    onSelect: (CallAudioDevice) -> Unit,
    onDismiss: () -> Unit,
) = AudioDevicePicker(devices, selectedDevice, onSelect, onDismiss, nativePlus = true)

internal fun ElementCallController.rollbackLaunch(request: ElementCallData) = cancelStart(request)

internal val ElementCallEndReason.isLaunchRollback: Boolean get() = this == ElementCallEndReason.START_CANCELLED

internal val ElementCallData.recordsSummary: Boolean get() = isNativePlusEnabled && isDm

internal fun ElementXCallLifecycleListener.withCallDuration(): ElementCallLifecycleListener = object : ElementCallLifecycleListener by this {
    override fun onCallDuration(callData: ElementCallData, durationMs: Long) = recordDuration(callData, durationMs)
}

internal fun ElementXCallLifecycleListener.trackNotifications(backend: MatrixBackend): MatrixBackend = object : MatrixBackend by backend {
    override suspend fun sendRoomEvent(roomId: String, eventType: String, contentJson: String): String {
        if (eventType != EventType.RTC_NOTIFICATION) return backend.sendRoomEvent(roomId, eventType, contentJson)
        return sendNotification(roomId) { backend.sendRoomEvent(roomId, eventType, contentJson) }
    }
}

internal val ElementCallSnapshot.nativeAttemptId: String? get() = attemptId

internal val ElementCallSnapshot.voiceRequested: Boolean get() = prefersVoiceLayout

internal fun ElementCallController.enablePhoneCamera() = enableCameraWithPermission()

internal fun ElementCallData.withNativePlus(startVideoMuted: Boolean = false): ElementCallData = copy(
    isNativePlusEnabled = true,
    startVideoMuted = startVideoMuted,
    enableScreenSharing = true,
)

@Composable
internal fun FeatureFlagService.nativePlusEnabled(controller: ElementCallController): Boolean {
    // Use the current attempt immediately instead of mounting the standard screen for one frame.
    return remember(controller) {
        controller.state.map { it?.callData?.isNativePlusEnabled == true }.distinctUntilChanged()
    }.collectAsState(initial = controller.state.value?.callData?.isNativePlusEnabled == true).value
}
