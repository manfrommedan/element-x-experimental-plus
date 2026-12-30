/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallEndReason
import io.element.android.call.api.ElementCallLifecycleListener
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.features.call.api.CallData
import io.element.android.features.call.api.CallSummary
import io.element.android.features.call.api.CallSummaryStore
import io.element.android.features.call.api.CurrentCall
import io.element.android.features.call.api.CurrentCallTracker
import io.element.android.features.call.api.RingingCallTracker
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.services.appnavstate.api.AppForegroundStateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Reports a native call back to the parts of Element X that already track calls.
 *
 * The library knows it is in a call; Element X's room list, timeline and ringing machinery each
 * already know how to react to one. This joins the two, so that a native call looks like any other
 * call to the rest of the app rather than needing every reader to learn about it.
 */
class ElementXCallLifecycleListener(
    private val sessionId: SessionId,
    private val currentCallTracker: CurrentCallTracker,
    private val ringingCallTracker: RingingCallTracker,
    private val sessionCoroutineScope: CoroutineScope,
    private val appForegroundStateService: AppForegroundStateService,
    private val callSummaryStore: CallSummaryStore,
) : ElementCallLifecycleListener {
    override val isAppInForeground: Flow<Boolean> = appForegroundStateService.isInForeground
    private class Attempt(val request: ElementCallData, val tracked: CallData) {
        var joined = false
        var durationMs: Long? = null
        var eventId = tracked.notifyEventId.takeUnless { request.isStartingCall }
    }

    private var attempt: Attempt? = null

    @Synchronized
    internal fun recordDuration(request: ElementCallData, durationMs: Long) {
        attempt?.takeIf { it.request === request }?.durationMs = durationMs
    }

    /** Capture the owner before suspending on the homeserver, never on receipt of the response. */
    internal suspend fun sendNotification(roomId: String, send: suspend () -> String): String {
        val owner = synchronized(this) {
            attempt?.takeIf { it.request.isStartingCall && it.request.roomId.value == roomId && it.request.recordsSummary }
        }
        val eventId = send()
        synchronized(this) {
            if (owner != null && attempt === owner && owner.eventId == null) owner.eventId = eventId
        }
        return eventId
    }

    @Synchronized
    override fun onCallStarted(callData: ElementCallData) {
        attempt = Attempt(callData, ringingCallTracker.beginAttempt(callData.toCallData()))
        currentCallTracker.onCallStarted(CurrentCall.RoomCall(callData.roomId()))
        // Keeps the sync running with the app in the background: the call's membership, its to-device media keys
        // and the client's offline state all come through it, and SyncOrchestrator stops it otherwise.
        appForegroundStateService.updateIsInCallState(true)
    }

    @Synchronized
    override fun onCallJoined(callData: ElementCallData) {
        val current = attempt ?: return
        if (current.request !== callData || current.joined) return
        current.joined = true
        // Enter the manager's FIFO mutex in callback order, even on a multi-threaded session scope.
        sessionCoroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { ringingCallTracker.onCallJoined(current.tracked) }
    }

    @Synchronized
    override fun onCallEnded(callData: ElementCallData?, reason: ElementCallEndReason) {
        val ended = attempt
        if (callData != null && ended?.request !== callData) return
        Timber.i("Native call ended: $reason")
        currentCallTracker.onCallEnded()
        attempt = null
        // A failed Activity launch is not a decline. Leave the original ring and its timeout
        // intact for a retry, but always clear an attempt that reached InCall.
        if (ended != null && (ended.joined || !reason.isLaunchRollback)) {
            sessionCoroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { ringingCallTracker.onCallEnded(ended.tracked) }
        }
        appForegroundStateService.updateIsInCallState(false)
        if (ended != null && !reason.isLaunchRollback && ended.request.recordsSummary) saveSummary(ended, reason)
    }

    private fun saveSummary(ended: Attempt, reason: ElementCallEndReason) {
        val eventId = ended.eventId ?: return
        val duration = ended.durationMs
        val summary = when {
            duration != null -> CallSummary.Connected((duration / 1_000).coerceAtLeast(1))
            reason == ElementCallEndReason.UNANSWERED || reason == ElementCallEndReason.DECLINED -> CallSummary.NoAnswer
            else -> return
        }
        sessionCoroutineScope.launch {
            runCatchingExceptions { callSummaryStore.save(EventId(eventId), summary) }
                .onFailure { Timber.w("Native call summary could not be saved") }
        }
    }

    private fun ElementCallData.roomId() = RoomId(roomId.value)

    private fun ElementCallData.toCallData() = CallData(
        sessionId = sessionId,
        roomId = roomId(),
        isAudioCall = intent == MatrixRtcCallIntent.AUDIO,
    )
}
