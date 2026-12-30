/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.id.RoomId
import io.element.android.call.test.FakeElementCallController
import io.element.android.call.ui.ElementCallActivity
import io.element.android.features.call.api.CallData
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultNativeCallEntryPointTest : RobolectricTest() {
    @Test
    fun `standard native calls forward existing permission immediately and time out without the Plus toast`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        createEntryPoint(controller, nativePlus = false).startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.microphonePermissionAnswers).containsExactly(true)
        advanceTimeBy(6.seconds)
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
        assertThat(ShadowToast.getTextOfLatestToast()).isNull()
    }

    @Test
    fun `starting a call answers the microphone permission the app already holds`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.map { it.roomId.value }).containsExactly(A_ROOM_ID.value)
        assertThat(controller.microphonePermissionAnswers).isEmpty()
        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.RequestingPermission,
        )
        runCurrent()

        assertThat(controller.microphonePermissionAnswers).containsExactly(true)
    }

    @Test
    fun `a call the user placed opens on the call screen, not in the minimized bar`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()
        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.RequestingPermission,
        )
        runCurrent()

        // A snapshot starts maximized, which is what the user asked for by pressing call. Saying
        // otherwise here is what a UI-less build had to do, and it would now dock a freshly placed
        // call into the bar.
        assertThat(controller.maximizedCalls).isEmpty()
    }

    @Test
    fun `the call still starts without the microphone permission, so the call screen can ask`() = runTest {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()
        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.RequestingPermission,
        )
        runCurrent()

        assertThat(controller.startedCalls).hasSize(1)
        // Nothing to report, and nothing to report it from: only an Activity can ask, and the call
        // screen does exactly that once it appears.
        assertThat(controller.microphonePermissionAnswers).isEmpty()
    }

    @Test
    fun `nothing happens for a session that cannot be restored`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, sessionCanBeRestored = false)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls).isEmpty()
    }

    @Test
    fun `the call screen opens once the controller has the call`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()
        // Opened before the call exists, the screen would find nothing to show and close at once.
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()

        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.RequestingPermission,
        )
        runCurrent()

        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertThat(started?.component?.className).isEqualTo(ElementCallActivity::class.java.name)
    }

    @Test
    fun `the call screen does not open when the call never starts`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        advanceTimeBy(10.seconds)

        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo(RuntimeEnvironment.getApplication().getString(R.string.error_native_call_open_android))
    }

    @Test
    fun `the call carries the user's choice of voice or video`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA.copy(isAudioCall = false))
        runCurrent()

        assertThat(controller.startedCalls.single().intent).isEqualTo(MatrixRtcCallIntent.VIDEO)
    }

    @Test
    fun `rapid taps while starting are not queued as another call`() = runTest {
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        entryPoint.startCall(A_CALL_DATA.copy(roomId = A_ROOM_ID_2))
        advanceTimeBy(10.seconds)

        assertThat(controller.startedCalls.map { it.roomId.value }).containsExactly(A_ROOM_ID.value)
    }

    @Test
    fun `calling the same room again brings the minimized call back without restarting it`() = runTest {
        val controller = FakeElementCallController()
        controller.state.value = ElementCallSnapshot(
            callData = EXISTING_CALL,
            connection = ElementCallConnection.Connected,
            isMaximized = false,
        )
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls).isEmpty()
        assertThat(controller.maximizedCalls).containsExactly(true)
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertThat(started?.component?.className).isEqualTo(ElementCallActivity::class.java.name)
    }

    @Test
    fun `a call in another account blocks a second call even for an identical room id`() = runTest {
        val running = FakeElementCallController().apply {
            state.value = ElementCallSnapshot(EXISTING_CALL, ElementCallConnection.Connected)
        }
        val requested = FakeElementCallController()
        val controllers = FakeElementCallControllers(controller = requested, runningController = running)
        val entryPoint = createEntryPoint(requested, controllers = controllers)

        entryPoint.startCall(A_CALL_DATA.copy(sessionId = A_SESSION_ID_2))
        runCurrent()

        assertThat(controllers.requestedSessions).isEmpty()
        assertThat(requested.startedCalls).isEmpty()
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo(RuntimeEnvironment.getApplication().getString(R.string.error_native_call_already_active_android))
    }

    @Test
    fun `replacing a lobby waits for the requested room before using the microphone or opening the screen`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        controller.state.value = ElementCallSnapshot(EXISTING_CALL, ElementCallConnection.Lobby(null, hasSeenMembers = false))
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA.copy(roomId = A_ROOM_ID_2))
        runCurrent()
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
        assertThat(controller.microphonePermissionAnswers).isEmpty()

        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.Lobby(null, hasSeenMembers = false),
        )
        runCurrent()

        assertThat(controller.microphonePermissionAnswers).containsExactly(true)
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity?.component?.className)
            .isEqualTo(ElementCallActivity::class.java.name)
    }

    @Test
    fun `a DM is said to be one, so it rings instead of opening on the lobby`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.single().isDm).isTrue()
        assertThat(controller.startedCalls.single().isStartingCall).isTrue()
    }

    @Test
    fun `answering a DM ring never starts a new outgoing call`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))

        entryPoint.startCall(A_CALL_DATA.copy(notifyEventId = "\$ring"))
        runCurrent()

        assertThat(controller.startedCalls.single().isStartingCall).isFalse()
    }

    @Test
    fun `a camera-off video answer is refused when Native Plus is disabled`() = runTest {
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, nativePlus = false)

        entryPoint.startCall(A_CALL_DATA.copy(isAudioCall = false, notifyEventId = "\$ring", startVideoMuted = true))
        runCurrent()

        assertThat(controller.startedCalls).isEmpty()
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
    }

    @Test
    fun `a pending video join in the same room cannot satisfy a camera-off answer`() = runTest {
        val controller = FakeElementCallController()
        controller.state.value = ElementCallSnapshot(
            callData = EXISTING_CALL.copy(intent = MatrixRtcCallIntent.VIDEO),
            connection = ElementCallConnection.Joining,
            isCameraEnabled = false,
            isMaximized = false,
        )
        val entry = createEntryPoint(controller)
        val opened = entry.answerIncoming(A_CALL_DATA.copy(isAudioCall = false, notifyEventId = "\$ring", startVideoMuted = true)) { true }
        assertThat(opened).isFalse()
        assertThat(controller.maximizedCalls).isEmpty()
        assertThat(controller.startedCalls).isEmpty()
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
    }

    @Test
    fun `a refused camera-off answer releases the launch gate for a retry`() = runTest {
        val controller = FakeElementCallController()
        val entry = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))
        val video = A_CALL_DATA.copy(isAudioCall = false, notifyEventId = "\$ring", startVideoMuted = true)
        assertThat(entry.answerIncoming(video) { false }).isFalse()
        assertThat(controller.startedCalls).isEmpty()
        val retry = async { entry.answerIncoming(video) { true } }
        runCurrent()
        if (entry.supportsCameraOffAnswer()) {
            val request = controller.startedCalls.single()
            assertThat(request.isStartingCall).isFalse()
            assertThat(request.intent).isEqualTo(MatrixRtcCallIntent.VIDEO)
            controller.state.value = ElementCallSnapshot(request, ElementCallConnection.RequestingPermission)
            assertThat(retry.await()).isTrue()
        } else {
            assertThat(retry.await()).isFalse()
            assertThat(controller.startedCalls).isEmpty()
        }
    }

    @Test
    fun `an answer withdrawn before permission never opens the activity or enables the microphone`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entry = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))
        var ringing = true
        val answer = async { entry.answerIncoming(A_CALL_DATA.copy(isAudioCall = false, notifyEventId = "\$ring", startVideoMuted = true)) { ringing } }
        runCurrent()
        ringing = false
        if (entry.supportsCameraOffAnswer()) {
            controller.state.value = ElementCallSnapshot(controller.startedCalls.single(), ElementCallConnection.RequestingPermission)
        }
        assertThat(answer.await()).isFalse()
        assertThat(controller.microphonePermissionAnswers).isEmpty()
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
    }

    @Test
    fun `only a compatible companion receives a camera-off video answer`() = runTest {
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))
        entryPoint.startCall(A_CALL_DATA.copy(isAudioCall = false, notifyEventId = "\$ring", startVideoMuted = true))
        runCurrent()

        if (entryPoint.supportsCameraOffAnswer()) {
            val expected = ElementCallData(EXISTING_CALL.roomId, MatrixRtcCallIntent.VIDEO, isStartingCall = false, isDm = true)
            assertThat(controller.startedCalls.single()).isEqualTo(expected.withNativePlus(startVideoMuted = true))
        } else {
            assertThat(controller.startedCalls).isEmpty()
        }
    }

    @Test
    fun `a room that cannot be read is taken as a group`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = null)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.single().isDm).isFalse()
    }

    @Test
    fun `failed activity launch rolls back only the newly created incoming attempt`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent, options: android.os.Bundle?) = throw ActivityNotFoundException()
        }
        val entry = createEntryPoint(controller, context = context)
        val incoming = A_CALL_DATA.copy(notifyEventId = "\$ring")
        val answer = async { entry.answerIncoming(incoming) { true } }
        runCurrent()
        controller.state.value = ElementCallSnapshot(controller.startedCalls.single(), ElementCallConnection.RequestingPermission)
        assertThat(answer.await()).isFalse()
        assertThat(controller.microphonePermissionAnswers).isEmpty()
        assertThat(controller.hangUpCount).isEqualTo(1)
        controller.state.value = ElementCallSnapshot(EXISTING_CALL, ElementCallConnection.Connected)
        assertThat(entry.answerIncoming(incoming) { true }).isFalse()
        assertThat(controller.hangUpCount).isEqualTo(1)
    }

    private fun grantMicrophonePermission() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun TestScope.createEntryPoint(
        controller: FakeElementCallController,
        sessionCanBeRestored: Boolean = true,
        roomInfo: RoomInfo? = aRoomInfo(isDm = false),
        controllers: ElementCallControllers = FakeElementCallControllers(controller.takeIf { sessionCanBeRestored }),
        nativePlus: Boolean = true,
        context: Context = InstrumentationRegistry.getInstrumentation().targetContext as Application,
    ) = DefaultNativeCallEntryPoint(
        context = context,
        controllers = controllers,
        appCoroutineScope = this,
        featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.NativeCallPlus.key to nativePlus)),
        matrixClientProvider = FakeMatrixClientProvider {
            Result.success(
                FakeMatrixClient().apply {
                    roomInfo?.let { givenGetRoomResult(A_ROOM_ID, FakeBaseRoom(roomId = A_ROOM_ID, initialRoomInfo = it)) }
                }
            )
        },
    )

    private companion object {
        val A_CALL_DATA = CallData(sessionId = A_SESSION_ID, roomId = A_ROOM_ID, isAudioCall = true)
        val EXISTING_CALL = ElementCallData(
            roomId = RoomId(A_ROOM_ID.value),
            intent = MatrixRtcCallIntent.AUDIO,
            isStartingCall = true,
            isDm = false,
        )
    }
}
