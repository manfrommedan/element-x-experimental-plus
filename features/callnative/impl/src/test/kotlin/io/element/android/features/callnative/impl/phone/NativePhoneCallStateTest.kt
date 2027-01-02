/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallFailure
import io.element.android.call.api.ElementCallInterruption
import io.element.android.call.api.ElementCallRoomMember
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.rtc.MatrixRtcAudioLevel
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.MatrixRtcConnectionState
import io.element.android.call.api.rtc.MatrixRtcReceiveStats
import io.element.android.call.api.rtc.MatrixRtcStreamKind
import io.element.android.call.api.rtc.MatrixRtcStreamRef
import io.element.android.call.api.rtc.MatrixRtcTile
import io.element.android.call.api.rtc.MatrixRtcTileId
import io.element.android.call.api.rtc.MatrixRtcTileKind
import io.element.android.call.api.rtc.MatrixRtcTileRef
import io.element.android.call.api.rtc.MatrixRtcTileRoster
import io.element.android.call.api.rtc.id.RoomId
import io.element.android.call.api.rtc.id.UserId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.Test

class NativePhoneCallStateTest {
    @Test
    fun `video keeps the camera stage but shares the voice identity while ringing`() {
        val voice = CALL.copy(connection = ElementCallConnection.Calling(PEER, isRinging = true))
        val video = voice.copy(callData = voice.callData.copy(intent = MatrixRtcCallIntent.VIDEO), isCameraEnabled = true)
        assertThat(video.toNativePhoneCallState()).isNull()
        assertThat(video.videoRingingState()).isEqualTo(voice.toNativePhoneCallState())
        assertThat(video.copy(connection = ElementCallConnection.Calling(PEER, false)).videoRingingState()?.status).isEqualTo(NativePhoneCallStatus.Calling)
        assertThat(video.copy(connection = ElementCallConnection.Connected).videoRingingState()).isNull()
        assertThat(video.copy(memberCount = 3).videoRingingState()).isNull()
        assertThat(video.copy(isScreenSharing = true).videoRingingState()).isNull()
    }

    @Test
    fun `outgoing video has a presentation before the callee and camera arrive`() {
        val video = CALL.copy(callData = CALL.callData.copy(intent = MatrixRtcCallIntent.VIDEO), roomName = "Alice")
        val phases = listOf(
            ElementCallConnection.RequestingPermission,
            ElementCallConnection.Joining,
            ElementCallConnection.Calling(null, false),
            ElementCallConnection.Calling(PEER, true),
            ElementCallConnection.ConnectingMedia,
        )
        val states = phases.map { video.copy(connection = it).videoRingingState() }
        assertThat(states.map { it?.displayName }.distinct()).containsExactly("Alice")
        assertThat(states.map { it?.status }).containsExactly(
            NativePhoneCallStatus.Connecting,
            NativePhoneCallStatus.Connecting,
            NativePhoneCallStatus.Calling,
            NativePhoneCallStatus.WaitingForAnswer,
            NativePhoneCallStatus.Connecting,
        ).inOrder()
        val joining = video.copy(connection = ElementCallConnection.Joining)
        assertThat(joining.copy(callData = joining.callData.copy(isStartingCall = false)).videoRingingState()).isNull()
        assertThat(joining.copy(callData = joining.callData.copy(isDm = false)).videoRingingState()).isNull()
        assertThat(joining.copy(callData = CALL.callData).videoRingingState()).isNull()
    }

    @Test
    fun `sending the ring and waiting for an answer are distinct from connecting media`() {
        val statuses = listOf(
            ElementCallConnection.Calling(callee = PEER, isRinging = false),
            ElementCallConnection.Calling(callee = PEER, isRinging = true),
            ElementCallConnection.ConnectingMedia,
        ).map { CALL.copy(connection = it).toNativePhoneCallState()?.status }

        assertThat(statuses).containsExactly(
            NativePhoneCallStatus.Calling,
            NativePhoneCallStatus.WaitingForAnswer,
            NativePhoneCallStatus.Connecting,
        ).inOrder()
    }

    @Test
    fun `timer keeps the original controller timestamp throughout reconnection`() {
        val joined = CALL.copy(connectedAtElapsedMs = 5000L)
        val interrupted = joined.copy(interruptions = persistentListOf(ElementCallInterruption.OwnMedia))

        assertThat(joined.toNativePhoneCallState()?.connectedAtElapsedMs).isEqualTo(5000L)
        assertThat(interrupted.toNativePhoneCallState()?.status).isEqualTo(NativePhoneCallStatus.Reconnecting)
        assertThat(interrupted.toNativePhoneCallState()?.connectedAtElapsedMs).isEqualTo(5000L)
        assertThat(interrupted.copy(interruptions = persistentListOf()).toNativePhoneCallState()?.connectedAtElapsedMs).isEqualTo(5000L)
    }

    @Test
    fun `a signalling outage does not replace the timer while media and membership survive`() {
        val call = CALL.copy(
            connectedAtElapsedMs = 5000L,
            interruptions = persistentListOf(ElementCallInterruption.OwnServer(isMembershipLapsed = false)),
        )

        assertThat(call.toNativePhoneCallState()?.status).isEqualTo(NativePhoneCallStatus.Connected)
        assertThat(call.toNativePhoneCallState()?.isServerUnreachable).isTrue()
        assertThat(call.toNativePhoneCallState()?.connectedAtElapsedMs).isEqualTo(5000L)
    }

    @Test
    fun `voice status requests its first report before details open and stops in the background`() {
        val peer = MatrixRtcTileRef(MatrixRtcTileId("peer", MatrixRtcTileKind.PERSON), PEER, isHero = false)
        val state = requireNotNull(CALL.copy(roster = MatrixRtcTileRoster(listOf(peer), emptyMap())).toNativePhoneCallState())
        assertThat(state.reception).isEqualTo(PhoneReception.Waiting)
        assertThat(state.receptionPeer(isMaximized = true, isStarted = true)).isEqualTo(peer.id)
        assertThat(state.receptionPeer(isMaximized = false, isStarted = true)).isNull()
        assertThat(state.receptionPeer(isMaximized = true, isStarted = false)).isNull()
    }

    @Test
    fun `audio statistics show only remote microphone counters and clear on interruption`() {
        val peer = MatrixRtcTileRef(MatrixRtcTileId("peer", MatrixRtcTileKind.PERSON), PEER, isHero = false)
        val call = CALL.copy(
            roster = MatrixRtcTileRoster(listOf(peer), emptyMap()),
            receiveStats = persistentMapOf(
                MatrixRtcStreamRef("peer", MatrixRtcStreamKind.MICROPHONE) to STATS,
                MatrixRtcStreamRef("peer", MatrixRtcStreamKind.CAMERA) to STATS.copy(jitter = 1.0),
                MatrixRtcStreamRef("local", MatrixRtcStreamKind.MICROPHONE) to STATS.copy(jitter = 2.0),
            ),
        )
        assertThat(call.toNativePhoneCallState()?.audioStats).isEqualTo(PhoneAudioSample(24, 98, 2))
        assertThat(call.toNativePhoneCallState()?.reception).isEqualTo(PhoneReception.Receiving)
        assertThat(call.copy(receiveStats = persistentMapOf()).toNativePhoneCallState()?.reception).isEqualTo(PhoneReception.Waiting)
        val interrupted = call.copy(interruptions = persistentListOf(ElementCallInterruption.OwnMedia))
        assertThat(interrupted.toNativePhoneCallState()?.audioStats).isNull()
    }

    @Test
    fun `missing counters and invalid jitter are not reported as a good connection`() {
        assertThat(STATS.copy(packetsReceived = 0).phoneAudioStats()).isNull()
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThat(STATS.copy(jitter = invalid).phoneAudioStats()).isNull()
        }
    }

    @Test
    fun `repeated samples keep the interval and a missing stream clears its baseline`() {
        val first = PhoneAudioSample(10, 98, 2)
        val second = PhoneAudioSample(20, 197, 3)
        val interval = PhoneAudioInterval(null, null).update(first).update(second)
        assertThat(interval.lossPercent).isEqualTo(1.0)
        assertThat(interval.update(second)).isEqualTo(interval)
        assertThat(interval.update(null).update(second).lossPercent).isNull()
    }

    @Test
    fun `loss uses the latest interval and distinguishes resets and idle counters from zero loss`() {
        val first = PhoneAudioSample(12, 1000, 100)
        assertThat(first.copy(received = 1098, lost = 102).lossSince(first)).isEqualTo(2.0)
        assertThat(first.copy(received = 1100, lost = 99).lossSince(first)).isEqualTo(0.0)
        assertThat(first.copy(lost = 110).lossSince(first)).isEqualTo(100.0)
        assertThat(first.copy(received = 1).lossSince(first)).isNull()
        assertThat(first.lossSince(first)).isNull()
    }

    @Test
    fun `the peer profile is used before the peer publishes media`() {
        val call = CALL.copy(
            ownUserId = SELF,
            roomName = "Room alias",
            roomMembers = persistentMapOf(
                SELF to ElementCallRoomMember(SELF, "Me", null),
                PEER to ElementCallRoomMember(PEER, "Alice", "mxc://example.org/alice"),
            ),
        )

        val state = requireNotNull(call.toNativePhoneCallState())
        assertThat(state.displayName).isEqualTo("Alice")
        assertThat(state.avatarUrl).isEqualTo("mxc://example.org/alice")
        assertThat(state.peerId).isEqualTo(PEER.value)
    }

    @Test
    fun `missing profiles fall back to the room name without identifying our profile as the peer`() {
        val call = CALL.copy(
            ownUserId = SELF,
            roomName = "Direct room",
            roomMembers = persistentMapOf(SELF to ElementCallRoomMember(SELF, "Me", null)),
        )

        val state = requireNotNull(call.toNativePhoneCallState())
        assertThat(state.displayName).isEqualTo("Direct room")
        assertThat(state.peerId).isNull()
    }

    @Test
    fun `permissions failures and ending use the standard screen`() {
        listOf(
            CALL.copy(isMicrophonePermissionGranted = false),
            CALL.copy(connection = ElementCallConnection.RequestingPermission),
            CALL.copy(connection = ElementCallConnection.Failed(ElementCallFailure.MicrophoneRefused)),
            CALL.copy(connection = ElementCallConnection.RingNotSent(PEER)),
            CALL.copy(connection = ElementCallConnection.Ended),
        ).forEach { assertThat(it.toNativePhoneCallState()).isNull() }
    }

    @Test
    fun `the avatar uses remote playback level and clears it when media is interrupted`() {
        val remote = MatrixRtcTileRef(MatrixRtcTileId("peer", MatrixRtcTileKind.PERSON), PEER, isHero = false)
        val call = CALL.copy(
            roster = MatrixRtcTileRoster(listOf(remote), emptyMap()),
            audioLevels = persistentMapOf("peer" to meter(0.5f), "local" to meter(1f)),
        )

        assertThat(call.toNativePhoneCallState()?.peerAudioLevel).isEqualTo(0.5f)
        assertThat(call.copy(audioLevels = persistentMapOf("local" to meter(1f))).toNativePhoneCallState()?.peerAudioLevel).isEqualTo(0f)
        assertThat(call.copy(audioLevels = persistentMapOf("peer" to meter(Float.NaN))).toNativePhoneCallState()?.peerAudioLevel).isEqualTo(0f)
        val reconnecting = call.copy(interruptions = persistentListOf(ElementCallInterruption.OwnMedia))
        assertThat(reconnecting.toNativePhoneCallState()?.peerAudioLevel).isEqualTo(0f)
    }

    @Test
    fun `a stale audio meter stops driving the avatar when a peer mutes or loses media`() {
        val id = MatrixRtcTileId("peer", MatrixRtcTileKind.PERSON)
        val peer = MatrixRtcTileRef(id, PEER, isHero = false)
        val live = MatrixRtcTile(
            id = id,
            userId = PEER,
            deviceId = null,
            isHero = false,
            hasVideo = false,
            isMicrophoneMuted = false,
            isSpeaking = true,
            handRaisedAtMs = null,
            handRaisedPosition = null,
            connection = MatrixRtcConnectionState.CONNECTED,
            unableToDecrypt = null,
        )
        fun level(tile: MatrixRtcTile) = CALL.copy(
            roster = MatrixRtcTileRoster(listOf(peer), mapOf(id to tile)),
            audioLevels = persistentMapOf("peer" to meter(0.8f)),
        ).toNativePhoneCallState()?.peerAudioLevel

        assertThat(level(live)).isEqualTo(0.8f)
        assertThat(level(live.copy(isMicrophoneMuted = true))).isEqualTo(0f)
        assertThat(level(live.copy(connection = MatrixRtcConnectionState.RECONNECTING))).isEqualTo(0f)
    }

    @Test
    fun `voice glow clamps remote levels and ignores infinite values`() {
        val peer = MatrixRtcTileRef(MatrixRtcTileId("peer", MatrixRtcTileKind.PERSON), PEER, isHero = false)
        val call = CALL.copy(roster = MatrixRtcTileRoster(listOf(peer), emptyMap()))
        for ((input, expected) in listOf(-0.2f to 0f, 1.5f to 1f, Float.POSITIVE_INFINITY to 0f, Float.NEGATIVE_INFINITY to 0f)) {
            val snapshot = call.copy(audioLevels = persistentMapOf("peer" to meter(input)))
            assertThat(snapshot.toNativePhoneCallState()?.peerAudioLevel).isEqualTo(expected)
        }
    }

    @Test
    fun `groups and video keep the standard screen including an upgrade from audio`() {
        val share = MatrixRtcTileRef(MatrixRtcTileId("peer", MatrixRtcTileKind.SCREEN_SHARE), PEER, isHero = true)
        listOf(
            CALL.copy(callData = CALL.callData.copy(isDm = false)),
            CALL.copy(callData = CALL.callData.copy(intent = MatrixRtcCallIntent.VIDEO)),
            CALL.copy(settledIntent = MatrixRtcCallIntent.VIDEO),
            CALL.copy(isCameraEnabled = true),
            CALL.copy(memberCount = 3),
            CALL.copy(roster = MatrixRtcTileRoster(listOf(share), emptyMap())),
        ).forEach { assertThat(it.toNativePhoneCallState()).isNull() }
    }

    private fun meter(level: Float) = MatrixRtcAudioLevel(level, 1L, null, null)

    private companion object {
        val STATS = MatrixRtcReceiveStats(
            packetsReceived = 98,
            packetsLost = 2,
            bytesReceived = 5000,
            jitter = 0.024,
            framesDecoded = 0,
            framesDropped = 0,
            totalSamplesReceived = 0,
            concealedSamples = 0,
            silentConcealedSamples = 0,
            concealmentEvents = 0,
            codec = null,
        )
        val SELF = UserId("@me:example.org")
        val PEER = UserId("@alice:example.org")
        val CALL = ElementCallSnapshot(
            callData = ElementCallData(
                roomId = RoomId("!dm:example.org"),
                intent = MatrixRtcCallIntent.AUDIO,
                isStartingCall = true,
                isDm = true,
            ),
            connection = ElementCallConnection.Connected,
            isMicrophonePermissionGranted = true,
        )
    }
}
