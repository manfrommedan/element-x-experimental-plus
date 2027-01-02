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
import io.element.android.call.api.rtc.MatrixRtcConnectionState
import io.element.android.call.api.rtc.MatrixRtcReceiveStats
import io.element.android.call.api.rtc.MatrixRtcStreamKind
import io.element.android.call.api.rtc.MatrixRtcStreamRef
import io.element.android.call.api.rtc.MatrixRtcTileId
import io.element.android.call.api.rtc.MatrixRtcTileKind
import io.element.android.features.callnative.impl.audioStalled
import io.element.android.features.callnative.impl.phoneMicrophoneFailed
import io.element.android.features.callnative.impl.voiceRequested
import kotlin.math.roundToInt

internal data class NativePhoneCallState(
    val peerId: String?,
    val displayName: String?,
    val avatarUrl: String?,
    val status: NativePhoneCallStatus,
    val connectedAtElapsedMs: Long?,
    val peerAudioLevel: Float,
    val peerTileId: MatrixRtcTileId?,
    val audioStats: PhoneAudioSample?,
    val isServerUnreachable: Boolean,
    val lossPercent: Double?,
    val reception: PhoneReception = PhoneReception.Waiting,
    val microphoneFailed: Boolean = false,
) {
    /** The main status needs the peer even when the statistics panel is closed. */
    fun receptionPeer(isMaximized: Boolean, isStarted: Boolean): MatrixRtcTileId? = peerTileId.takeIf { isMaximized && isStarted }
}

internal enum class PhoneReception { Waiting, Receiving, Muted, Stalled }

internal data class PhoneAudioInterval(val sample: PhoneAudioSample?, val lossPercent: Double?) {
    fun update(next: PhoneAudioSample?): PhoneAudioInterval {
        if (sample == next) return this
        return PhoneAudioInterval(next, sample?.let { next?.lossSince(it) })
    }
}

internal data class PhoneAudioSample(val jitterMs: Int, val received: Long, val lost: Long) {
    /** Late packets can lower the loss counter. A restarted stream needs a fresh baseline. */
    fun lossSince(previous: PhoneAudioSample): Double? {
        if (received < previous.received) return null
        val receivedDelta = received - previous.received
        val lostDelta = (lost.toDouble() - previous.lost).coerceAtLeast(0.0)
        val expected = receivedDelta + lostDelta
        return if (expected > 0) 100 * lostDelta / expected else null
    }
}

/** RTP jitter is in seconds, not round-trip latency. Loss counters are cumulative for this stream. */
internal fun MatrixRtcReceiveStats.phoneAudioStats(): PhoneAudioSample? {
    if (packetsReceived <= 0 || !jitter.isFinite() || jitter < 0 || jitter * 1000 > Int.MAX_VALUE) return null
    return PhoneAudioSample((jitter * 1000).roundToInt(), packetsReceived, packetsLost)
}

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
        (!voiceRequested && (callData.intent != MatrixRtcCallIntent.AUDIO || settledIntent == MatrixRtcCallIntent.VIDEO || hasVideo)) ||
        !isMicrophonePermissionGranted ||
        isCameraEnabled ||
        isScreenSharing ||
        memberCount > 2 ||
        roster.order.any { it.id.kind == MatrixRtcTileKind.SCREEN_SHARE } ||
        membersMissingKeys.isNotEmpty()
    ) {
        return null
    }

    val status = when (val phase = connection) {
        is ElementCallConnection.Calling -> phase.phoneStatus()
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

    return phonePresentation(status)
}

internal fun ElementCallSnapshot.videoRingingState(): NativePhoneCallState? {
    if (!callData.isDm || !callData.isStartingCall || memberCount > 2 || isScreenSharing) return null
    if (callData.intent != MatrixRtcCallIntent.VIDEO && settledIntent != MatrixRtcCallIntent.VIDEO && !isCameraEnabled) return null
    // The controller starts calling before the RTC room resolves the callee.
    val status = when (val phase = connection) {
        ElementCallConnection.RequestingPermission, ElementCallConnection.Joining, ElementCallConnection.ConnectingMedia -> NativePhoneCallStatus.Connecting
        is ElementCallConnection.Calling -> phase.phoneStatus()
        else -> return null
    }
    return phonePresentation(status)
}

private fun ElementCallSnapshot.phonePresentation(status: NativePhoneCallStatus): NativePhoneCallState {
    val remote = roster.order.firstOrNull { it.id.kind == MatrixRtcTileKind.PERSON }
    val peerId = (connection as? ElementCallConnection.Calling)?.callee
        ?: remote?.userId
        ?: ownUserId?.let { ownId -> roomMembers.keys.singleOrNull { it != ownId } }
    val peer = peerId?.let(roomMembers::get)
    // Audio meters can outlive a mute or a media interruption. Detail may arrive after the first meter.
    val detail = remote?.let { roster.detail[it.id] }
    val canHearPeer = detail == null || (!detail.isMicrophoneMuted && detail.connection == MatrixRtcConnectionState.CONNECTED)
    val audiblePeer = remote?.id?.takeIf { status == NativePhoneCallStatus.Connected && canHearPeer }
    val stats = audiblePeer?.let { receiveStats[MatrixRtcStreamRef(it.memberId, MatrixRtcStreamKind.MICROPHONE)] }
    val reception = when {
        detail?.connection == MatrixRtcConnectionState.CONNECTED && detail.isMicrophoneMuted -> PhoneReception.Muted
        stats == null || stats.packetsReceived == 0L -> PhoneReception.Waiting
        stats.audioStalled -> PhoneReception.Stalled
        else -> PhoneReception.Receiving
    }
    return NativePhoneCallState(
        lossPercent = null,
        peerId = peerId?.value,
        displayName = peer?.displayName ?: roomName ?: peerId?.value,
        avatarUrl = peer?.avatarUrl,
        status = status,
        connectedAtElapsedMs = connectedAtElapsedMs.takeIf { connection == ElementCallConnection.Connected },
        peerAudioLevel = audiblePeer?.let { audioLevels[it.memberId]?.level }?.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
        peerTileId = audiblePeer,
        audioStats = stats?.phoneAudioStats(),
        reception = reception,
        microphoneFailed = phoneMicrophoneFailed,
        isServerUnreachable = status == NativePhoneCallStatus.Connected && interruptions.any { it is ElementCallInterruption.OwnServer },
    )
}

// isRinging means Matrix sent the ring event, not that the other device received it.
private fun ElementCallConnection.Calling.phoneStatus() =
    if (isRinging) NativePhoneCallStatus.WaitingForAnswer else NativePhoneCallStatus.Calling
