/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallEndReason
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.id.RoomId
import io.element.android.call.test.FakeMatrixBackend
import io.element.android.features.call.api.CallSummary
import io.element.android.features.call.api.CallSummaryStore
import io.element.android.features.call.api.CurrentCall
import io.element.android.features.call.test.FakeCurrentCallTracker
import io.element.android.features.call.test.FakeRingingCallTracker
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.timeline.item.event.EventType
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ElementXCallLifecycleListenerTest {
    private val saved = mutableMapOf<EventId, CallSummary>()
    private val summaries = object : CallSummaryStore {
        override suspend fun save(eventId: EventId, summary: CallSummary) {
            saved[eventId] = summary
        }

        override fun observe(eventId: EventId) = flowOf(saved[eventId])
    }

    @Test
    fun `launch rollback releases sync but leaves an unanswered ring available for retry`() = runTest {
        val rollback = ElementCallEndReason.entries.firstOrNull { it.isLaunchRollback } ?: return@runTest
        val tracker = FakeRingingCallTracker()
        val foreground = FakeAppForegroundStateService()
        val listener = createListener(ringingCallTracker = tracker, appForegroundStateService = foreground)
        val request = A_CALL.copy(isStartingCall = false, isDm = true).withNativePlus()
        listener.onCallStarted(request)
        listener.onCallEnded(request, rollback)
        runCurrent()
        assertThat(tracker.ended).isEmpty()
        assertThat(foreground.isInCall.value).isFalse()
        assertThat(saved).isEmpty()
    }

    @Test
    fun `only RTC notifications supply event ids for unanswered calls`() = runTest {
        val listener = createListener()
        val request = A_CALL.copy(isDm = true).withNativePlus()
        val backend = listener.trackNotifications(FakeMatrixBackend(sendRoomEventResult = { _, type, _ ->
            if (type == EventType.RTC_NOTIFICATION) "\$ring" else "\$other"
        }))
        listener.onCallStarted(request)
        assertThat(backend.sendRoomEvent(request.roomId.value, "m.room.message", "{}")).isEqualTo("\$other")
        assertThat(backend.sendRoomEvent(request.roomId.value, EventType.RTC_NOTIFICATION, "{}")).isEqualTo("\$ring")
        listener.onCallEnded(request, ElementCallEndReason.UNANSWERED)
        runCurrent()
        if (request.recordsSummary) {
            assertThat(saved).containsExactly(EventId("\$ring"), CallSummary.NoAnswer)
        } else {
            assertThat(saved).isEmpty()
        }
    }

    @Test
    fun `only the owning direct call receives its notification and connected duration`() = runTest {
        val listener = createListener()
        val request = A_CALL.copy(isDm = true).withNativePlus()
        val retry = request.copy()
        listener.onCallStarted(request)
        listener.sendNotification(request.roomId.value) {
            listener.onCallEnded(request, ElementCallEndReason.LEFT)
            listener.onCallStarted(retry)
            "\$old"
        }
        listener.sendNotification(retry.roomId.value) { "\$new" }
        listener.recordDuration(retry, 4_500)
        listener.onCallEnded(retry, ElementCallEndReason.LEFT)
        runCurrent()
        if (request.recordsSummary) {
            assertThat(saved).containsExactly(EventId("\$new"), CallSummary.Connected(4))
        } else {
            assertThat(saved).isEmpty()
        }
    }

    @Test
    fun `a started call is reported as the current call, and cleared when it ends`() = runTest {
        val currentCallTracker = FakeCurrentCallTracker()
        val listener = createListener(currentCallTracker = currentCallTracker)

        listener.onCallStarted(A_CALL)
        listener.onCallEnded(A_CALL, ElementCallEndReason.LEFT)

        assertThat(currentCallTracker.calls).containsExactly(
            CurrentCall.RoomCall(A_ROOM_ID),
            CurrentCall.None,
        ).inOrder()
    }

    @Test
    fun `the app is in a call from start to end, so the sync keeps running in the background`() = runTest {
        val appForegroundStateService = FakeAppForegroundStateService()
        val listener = createListener(appForegroundStateService = appForegroundStateService)

        listener.onCallStarted(A_CALL)
        assertThat(appForegroundStateService.isInCall.value).isTrue()

        listener.onCallEnded(A_CALL, ElementCallEndReason.LEFT)
        assertThat(appForegroundStateService.isInCall.value).isFalse()
    }

    @Test
    fun `joining a call stops the ring`() = runTest {
        val ringingCallTracker = FakeRingingCallTracker()
        val listener = createListener(ringingCallTracker = ringingCallTracker)

        listener.onCallStarted(A_CALL)
        listener.onCallJoined(A_CALL)
        runCurrent()

        assertThat(ringingCallTracker.joined.map { it.roomId }).containsExactly(A_ROOM_ID)
        assertThat(ringingCallTracker.ended).isEmpty()
    }

    @Test
    fun `late callbacks from an equal request do not touch the new call`() = runTest {
        val tracker = FakeRingingCallTracker()
        val foreground = FakeAppForegroundStateService()
        val listener = createListener(ringingCallTracker = tracker, appForegroundStateService = foreground)
        listener.onCallStarted(A_CALL)
        listener.onCallEnded(A_CALL, ElementCallEndReason.LEFT)
        val next = A_CALL.copy()
        listener.onCallStarted(next)
        listener.onCallJoined(A_CALL)
        listener.onCallEnded(A_CALL, ElementCallEndReason.LEFT)
        runCurrent()
        assertThat(tracker.joined).isEmpty()
        assertThat(tracker.ended).hasSize(1)
        assertThat(foreground.isInCall.value).isTrue()
        listener.onCallJoined(next)
        listener.onCallEnded(next, ElementCallEndReason.LEFT)
        runCurrent()
        assertThat(tracker.joined.single()).isSameInstanceAs(tracker.ended.last())
    }

    @Test
    fun `same room redial gets a distinct attempt and preserves callback order`() = runTest {
        val tracker = FakeRingingCallTracker()
        val listener = createListener(ringingCallTracker = tracker)
        repeat(2) {
            listener.onCallStarted(A_CALL)
            listener.onCallJoined(A_CALL)
            listener.onCallEnded(A_CALL, ElementCallEndReason.LEFT)
        }
        runCurrent()
        assertThat(tracker.joined).hasSize(2)
        assertThat(tracker.joined[0]).isNotSameInstanceAs(tracker.joined[1])
        tracker.joined.forEachIndexed { index, attempt -> assertThat(tracker.ended[index]).isSameInstanceAs(attempt) }
    }

    @Test
    fun `ending a call tells the ringing side, and survives a call that never had data`() = runTest {
        val ringingCallTracker = FakeRingingCallTracker()
        val currentCallTracker = FakeCurrentCallTracker()
        val listener = createListener(
            currentCallTracker = currentCallTracker,
            ringingCallTracker = ringingCallTracker,
        )

        listener.onCallEnded(null, ElementCallEndReason.LEFT)
        runCurrent()

        // The current call is always cleared; only the ring needs to know which call it was.
        assertThat(currentCallTracker.calls).containsExactly(CurrentCall.None)
        assertThat(ringingCallTracker.ended).isEmpty()
    }

    private fun TestScope.createListener(
        currentCallTracker: FakeCurrentCallTracker = FakeCurrentCallTracker(),
        ringingCallTracker: FakeRingingCallTracker = FakeRingingCallTracker(),
        appForegroundStateService: FakeAppForegroundStateService = FakeAppForegroundStateService(),
    ) = ElementXCallLifecycleListener(
        sessionId = A_SESSION_ID,
        currentCallTracker = currentCallTracker,
        ringingCallTracker = ringingCallTracker,
        sessionCoroutineScope = this,
        appForegroundStateService = appForegroundStateService,
        callSummaryStore = summaries,
    )

    private companion object {
        val A_CALL = ElementCallData(roomId = RoomId(A_ROOM_ID.value), intent = MatrixRtcCallIntent.AUDIO, isStartingCall = true, isDm = false)
    }
}
