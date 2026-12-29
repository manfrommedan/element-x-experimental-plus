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
        assertThat(call.toNativePhoneCallState()?.connectedAtElapsedMs).isEqualTo(5000L)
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
