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
import io.element.android.features.call.api.CurrentCall
import io.element.android.features.call.api.CurrentCallTracker
import io.element.android.features.call.api.RingingCallTracker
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
) : ElementCallLifecycleListener {
    override val isAppInForeground: Flow<Boolean> = appForegroundStateService.isInForeground
    private class Attempt(val request: ElementCallData, val tracked: CallData)
    private var attempt: Attempt? = null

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
        if (current.request !== callData) return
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
        if (ended != null) {
            sessionCoroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { ringingCallTracker.onCallEnded(ended.tracked) }
        }
        appForegroundStateService.updateIsInCallState(false)
    }

    private fun ElementCallData.roomId() = RoomId(roomId.value)

    private fun ElementCallData.toCallData() = CallData(
        sessionId = sessionId,
        roomId = roomId(),
        isAudioCall = intent == MatrixRtcCallIntent.AUDIO,
    )
}
