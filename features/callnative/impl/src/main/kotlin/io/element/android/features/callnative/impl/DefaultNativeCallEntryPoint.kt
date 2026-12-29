/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.api.rtc.id.RoomId
import io.element.android.call.ui.ElementCallActivity
import io.element.android.features.call.api.CallData
import io.element.android.features.callnative.api.NativeCallEntryPoint
import io.element.android.libraries.androidutils.system.toast
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClientProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private val CALL_STATE_TIMEOUT = 5.seconds
private val PLUS_START_TIMEOUT = 8.seconds

/**
 * Starts a call on the native MatrixRTC stack.
 *
 * App-scoped, while the stack it drives is per session: the session comes from the call rather than
 * from whatever is on screen, so answering a notification for a second account reaches that account's
 * stack.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultNativeCallEntryPoint(
    @ApplicationContext private val context: Context,
    private val controllers: ElementCallControllers,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
    private val matrixClientProvider: MatrixClientProvider,
    private val featureFlagService: FeatureFlagService,
) : NativeCallEntryPoint {
    private val startingCall = Mutex()

    override fun startCall(callData: CallData) {
        appCoroutineScope.launch {
            // Neither implementation can guarantee a camera-off video answer.
            if (callData.startVideoMuted && !callData.isAudioCall) return@launch
            if (!featureFlagService.isFeatureEnabled(FeatureFlags.NativeCallPlus)) {
                startStandardCall(callData)
                return@launch
            }
            // Do not queue taps: a queued second request must not dial once the first one ends.
            if (!startingCall.tryLock()) return@launch
            try {
                val handled = runCatchingExceptions {
                    withTimeoutOrNull(PLUS_START_TIMEOUT) { startOrResumePlusCall(callData) } == true
                }.onFailure {
                    Timber.w("NativeCall: failed to open the call (${it.javaClass.simpleName})")
                }.getOrDefault(false)
                if (!handled) context.toast(R.string.error_native_call_open_android)
            } finally {
                startingCall.unlock()
            }
        }
    }

    // Keep the upstream launch order, including notification answers before the Activity exists.
    private suspend fun startStandardCall(callData: CallData) {
        val controller = controllers.getOrBuild(callData.sessionId) ?: return
        controller.startCall(callData.toNativeRequest())
        if (hasMicrophonePermission()) controller.setMicrophonePermissionGranted(true)
        if (withTimeoutOrNull(CALL_STATE_TIMEOUT) { controller.state.first { it != null } } != null) {
            ElementCallActivity.start(context)
        } else {
            Timber.w("NativeCall: no call state after $CALL_STATE_TIMEOUT, not opening the call screen")
        }
    }

    private suspend fun CallData.toNativeRequest() = ElementCallData(
        roomId = RoomId(roomId.value),
        intent = if (isAudioCall) MatrixRtcCallIntent.AUDIO else MatrixRtcCallIntent.VIDEO,
        // An answer must not ring the other side back, regardless of the presentation mode.
        isStartingCall = notifyEventId == null,
        isDm = isDm(this),
    )

    private suspend fun startOrResumePlusCall(callData: CallData): Boolean {
        val running = controllers.withRunningCall()
        val roomId = RoomId(callData.roomId.value)
        if (running != null) {
            val requestedController = controllers.controller(callData.sessionId).first()
            val current = running.state.first { it?.connection != ElementCallConnection.Ended }
            if (current != null) {
                val sameSession = running === requestedController
                if (sameSession && current.callData.roomId == roomId) {
                    if (!current.isMaximized) running.setMaximized(true)
                    ElementCallActivity.start(context)
                    return true
                }
                // The library can replace a lobby in the same session, but not an active call.
                // A lobby in another session still owns the single call Activity.
                if (!sameSession || current.connection !is ElementCallConnection.Lobby) {
                    context.toast(R.string.error_native_call_already_active_android)
                    return true
                }
            }
        }

        val controller = controllers.getOrBuild(callData.sessionId) ?: return false
        val request = callData.toNativeRequest().withNativePlus()
        controller.startCall(request)
        // startCall dispatches asynchronously. The previous lobby can still be in the state flow
        // while it closes, so neither the permission nor the Activity may target the first non-null value.
        controller.state.first { it?.callData == request }
        val current = controller.state.value ?: return false
        if (current.callData != request || current.connection == ElementCallConnection.Ended) return false
        // The permission dialog still belongs to the Activity. Only forward an existing grant,
        // so notification answers can start even when there is no app screen behind the incoming call.
        if (!current.isMicrophonePermissionGranted &&
            (current.connection == ElementCallConnection.RequestingPermission || current.connection is ElementCallConnection.Lobby) &&
            hasMicrophonePermission()
        ) {
            controller.setMicrophonePermissionGranted(true)
        }
        ElementCallActivity.start(context)
        return true
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // A room we cannot read is taken as a group: the lobby then shows, rather than a DM's ring going out unasked.
    private suspend fun isDm(callData: CallData): Boolean =
        matrixClientProvider.getOrRestore(callData.sessionId).getOrNull()
            ?.getRoom(callData.roomId)
            ?.use { it.roomInfoFlow.value.isDm }
            ?: false
}
