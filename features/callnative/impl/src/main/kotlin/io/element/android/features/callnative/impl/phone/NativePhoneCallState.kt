/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallInterruption
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.MatrixRtcTileKind

internal data class NativePhoneCallState(
    val peerId: String?,
    val displayName: String?,
    val avatarUrl: String?,
    val status: NativePhoneCallStatus,
    val connectedAtElapsedMs: Long?,
    val peerAudioLevel: Float,
)

internal enum class NativePhoneCallStatus {
    Calling,
    WaitingForAnswer,
    Connecting,
    Connected,
    Reconnecting,
}

/**
 * Null delegates to the library UI. In particular, keep the library's permission request,
 * failure handling and video rendering rather than duplicating them in the phone layout.
 */
internal fun ElementCallSnapshot.toNativePhoneCallState(): NativePhoneCallState? {
    if (!callData.isDm ||
        callData.intent != MatrixRtcCallIntent.AUDIO ||
        settledIntent == MatrixRtcCallIntent.VIDEO ||
        !isMicrophonePermissionGranted ||
        hasVideo ||
        isScreenSharing ||
        memberCount > 2 ||
        roster.order.any { it.id.kind == MatrixRtcTileKind.SCREEN_SHARE } ||
        membersMissingKeys.isNotEmpty()
    ) {
        return null
    }

    val status = when (val phase = connection) {
        is ElementCallConnection.Calling -> {
            // isRinging means Matrix sent the ring event, not that the other device received it.
            if (phase.isRinging) NativePhoneCallStatus.WaitingForAnswer else NativePhoneCallStatus.Calling
        }
        ElementCallConnection.Joining, ElementCallConnection.ConnectingMedia -> NativePhoneCallStatus.Connecting
        ElementCallConnection.Connected -> {
            val isReconnecting = interruptions.any {
                it !is ElementCallInterruption.OwnServer || it.isMembershipLapsed
            }
            if (isReconnecting) NativePhoneCallStatus.Reconnecting else NativePhoneCallStatus.Connected
        }
        is ElementCallConnection.Lobby,
        ElementCallConnection.RequestingPermission,
        is ElementCallConnection.Failed,
        is ElementCallConnection.RingNotSent,
        ElementCallConnection.Ended -> return null
    }

    val remote = roster.order.firstOrNull { it.id.kind == MatrixRtcTileKind.PERSON }
    val peerId = (connection as? ElementCallConnection.Calling)?.callee
        ?: remote?.userId
        ?: ownUserId?.let { ownId -> roomMembers.keys.singleOrNull { it != ownId } }
    val peer = peerId?.let(roomMembers::get)
    val audioLevel = if (status == NativePhoneCallStatus.Connected) {
        remote?.let { audioLevels[it.id.memberId]?.level }?.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    } else {
        0f
    }
    return NativePhoneCallState(
        peerId = peerId?.value,
        displayName = peer?.displayName ?: roomName ?: peerId?.value,
        avatarUrl = peer?.avatarUrl,
        status = status,
        connectedAtElapsedMs = connectedAtElapsedMs.takeIf { connection == ElementCallConnection.Connected },
        peerAudioLevel = audioLevel,
    )
}
