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
import io.element.android.call.api.ElementCallController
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

    private enum class LaunchResult { Opened, Busy, Expired, Failed }

    override fun supportsCameraOffAnswer(): Boolean = SUPPORTS_CAMERA_OFF_ANSWER

    override suspend fun answerIncoming(callData: CallData, isStillRinging: () -> Boolean): Boolean {
        if (callData.notifyEventId == null || !isStillRinging()) return false
        val plus = featureFlagService.isFeatureEnabled(FeatureFlags.NativeCallPlus)
        if (callData.startVideoMuted && (callData.isAudioCall || !plus || !supportsCameraOffAnswer())) return false
        return if (plus) launchPlusCall(callData, isStillRinging) else startStandardCall(callData, isStillRinging)
    }

    override fun startCall(callData: CallData) {
        appCoroutineScope.launch {
            val nativePlus = featureFlagService.isFeatureEnabled(FeatureFlags.NativeCallPlus)
            if (callData.startVideoMuted && !callData.isAudioCall && (!nativePlus || !supportsCameraOffAnswer())) return@launch
            if (!nativePlus) {
                startStandardCall(callData)
                return@launch
            }
            launchPlusCall(callData)
        }
    }

    private suspend fun launchPlusCall(callData: CallData, isStillRinging: () -> Boolean = { true }): Boolean {
        // Do not queue taps: a queued second request must not dial once the first one ends.
        if (!startingCall.tryLock()) return false
        try {
            val result = runCatchingExceptions {
                withTimeoutOrNull(PLUS_START_TIMEOUT) { startOrResumePlusCall(callData, isStillRinging) }
            }.onFailure {
                Timber.w("NativeCall: failed to open the call (${it.javaClass.simpleName})")
            }.getOrNull()
            return when (result) {
                LaunchResult.Opened -> true
                LaunchResult.Expired -> false
                LaunchResult.Busy, LaunchResult.Failed, null -> {
                    if (isStillRinging()) {
                        val message = if (result == LaunchResult.Busy) {
                            R.string.error_native_call_already_active_android
                        } else {
                            R.string.error_native_call_open_android
                        }
                        context.toast(message)
                    }
                    false
                }
            }
        } finally {
            startingCall.unlock()
        }
    }

    // Keep the upstream launch order, including notification answers before the Activity exists.
    private suspend fun startStandardCall(callData: CallData, isStillRinging: () -> Boolean = { true }): Boolean {
        val controller = controllers.getOrBuild(callData.sessionId) ?: return false
        val request = callData.toNativeRequest()
        if (!isStillRinging()) return false
        return controller.openNewCall(request) {
            if (callData.notifyEventId == null && hasMicrophonePermission()) controller.setMicrophonePermissionGranted(true)
            if (withTimeoutOrNull(CALL_STATE_TIMEOUT) { controller.state.first { it != null } } == null) {
                Timber.w("NativeCall: no call state after $CALL_STATE_TIMEOUT, not opening the call screen")
                return@openNewCall LaunchResult.Failed
            }
            if (callData.notifyEventId != null && controller.state.value?.callData !== request) return@openNewCall LaunchResult.Busy
            if (isStillRinging()) LaunchResult.Opened else LaunchResult.Expired
        } == LaunchResult.Opened
    }

    private suspend fun ElementCallController.openNewCall(
        request: ElementCallData,
        prepare: suspend () -> LaunchResult,
    ): LaunchResult {
        var opened = false
        try {
            startCall(request)
            val result = prepare()
            if (result == LaunchResult.Opened) {
                ElementCallActivity.start(context)
                opened = true
            }
            return result
        } finally {
            if (!opened) rollbackLaunch(request)
        }
    }

    private suspend fun CallData.toNativeRequest() = ElementCallData(
        roomId = RoomId(roomId.value),
        intent = if (isAudioCall) MatrixRtcCallIntent.AUDIO else MatrixRtcCallIntent.VIDEO,
        // An answer must not ring the other side back, regardless of the presentation mode.
        isStartingCall = notifyEventId == null,
        isDm = isDm(this),
    )

    private suspend fun startOrResumePlusCall(callData: CallData, isStillRinging: () -> Boolean): LaunchResult {
        val running = controllers.withRunningCall()
        val roomId = RoomId(callData.roomId.value)
        if (running != null) {
            val requestedController = controllers.controller(callData.sessionId).first()
            val current = running.state.first { it?.connection != ElementCallConnection.Ended }
            if (current != null) {
                val sameSession = running === requestedController
                // An existing attempt may still have a pending camera request even if it is currently off.
                if (callData.startVideoMuted && !callData.isAudioCall) return LaunchResult.Busy
                if (sameSession && current.callData.roomId == roomId) {
                    if (!isStillRinging()) return LaunchResult.Expired
                    if (!current.isMaximized) running.setMaximized(true)
                    ElementCallActivity.start(context)
                    return LaunchResult.Opened
                }
                // The library can replace a lobby in the same session, but not an active call.
                // A lobby in another session still owns the single call Activity.
                if (!sameSession || current.connection !is ElementCallConnection.Lobby) {
                    return LaunchResult.Busy
                }
            }
        }

        val controller = controllers.getOrBuild(callData.sessionId) ?: return LaunchResult.Failed
        val request = callData.toNativeRequest().withNativePlus(startVideoMuted = callData.startVideoMuted && !callData.isAudioCall)
        if (!isStillRinging()) return LaunchResult.Expired
        return controller.openNewCall(request) {
            // The previous lobby can still be visible while the controller replaces it.
            controller.state.first { it?.callData == request }
            val current = controller.state.value ?: return@openNewCall LaunchResult.Failed
            if (current.callData != request || current.connection == ElementCallConnection.Ended) return@openNewCall LaunchResult.Failed
            if (callData.startVideoMuted && current.callData !== request) return@openNewCall LaunchResult.Busy
            if (!isStillRinging()) return@openNewCall LaunchResult.Expired
            // For an incoming call the Activity grants the microphone after it opens. Joining
            // earlier would consume the ring even if Android rejected the Activity launch.
            if (callData.notifyEventId == null && !current.isMicrophonePermissionGranted &&
                (current.connection == ElementCallConnection.RequestingPermission || current.connection is ElementCallConnection.Lobby) &&
                hasMicrophonePermission()
            ) {
                controller.setMicrophonePermissionGranted(true)
            }
            LaunchResult.Opened
        }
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
