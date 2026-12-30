/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.utils

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.element.android.appconfig.ElementCallConfig
import io.element.android.features.call.api.CallData
import io.element.android.features.call.api.CurrentCall
import io.element.android.features.call.api.RingingCallTracker
import io.element.android.features.call.impl.notifications.CallNotificationData
import io.element.android.features.call.impl.notifications.RingingCallNotificationCreator
import io.element.android.features.call.impl.ui.IncomingCallActivity
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.api.callCustomizationEnabledFlow
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrixmedia.api.ImageLoaderHolder
import io.element.android.libraries.push.api.notifications.ForegroundServiceType
import io.element.android.libraries.push.api.notifications.NotificationIdProvider
import io.element.android.libraries.push.api.notifications.OnMissedCallNotificationHandler
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import kotlin.math.min

/**
 * Manages the active call state.
 */
interface ActiveCallManager {
    /**
     * The active call state flow, which will be updated when the active call changes.
     */
    val activeCall: StateFlow<ActiveCall?>

    /**
     * Registers an incoming call if there isn't an existing active call and posts a [CallState.Ringing] notification.
     * @param notificationData The data for the incoming call notification.
     */
    suspend fun registerIncomingCall(notificationData: CallNotificationData, restoringAnswer: Boolean = false)

    /**
     * An action may be received after the app process was killed, but only a current ring may be
     * answered if the manager is tracking one.
     */
    fun canAnswerIncomingCall(notificationData: CallNotificationData, allowUntracked: Boolean): Boolean

    /**
     * Called to hang up the active call. It will hang up the call and remove any existing UI and the active call.
     * @param callData The data about the call.
     * @param notificationData The data for the incoming call notification.
     * @param allowUntrackedNotification Decline directly from a notification after a process restart.
     */
    suspend fun hangUpCall(
        callData: CallData,
        notificationData: CallNotificationData? = null,
        allowUntrackedNotification: Boolean = false,
    )

    /**
     * Called after the user joined a call. It will remove any existing UI and set the call state as [CallState.InCall].
     *
     * @param callData The data about the call.
     */
    suspend fun joinedCall(callData: CallData): Boolean

    /** Only the WebView instance that registered this exact attempt can release it. */
    suspend fun leaveWebCall(attempt: CallData)
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<ActiveCallManager>())
@ContributesBinding(AppScope::class, binding = binding<RingingCallTracker>())
class DefaultActiveCallManager(
    @ApplicationContext private val context: Context,
    @AppCoroutineScope
    private val coroutineScope: CoroutineScope,
    private val onMissedCallNotificationHandler: OnMissedCallNotificationHandler,
    private val ringingCallNotificationCreator: RingingCallNotificationCreator,
    private val notificationManagerCompat: NotificationManagerCompat,
    private val matrixClientProvider: MatrixClientProvider,
    private val defaultCurrentCallService: DefaultCurrentCallService,
    private val appForegroundStateService: AppForegroundStateService,
    private val imageLoaderHolder: ImageLoaderHolder,
    private val systemClock: SystemClock,
    private val featureFlagService: FeatureFlagService,
) : ActiveCallManager, RingingCallTracker {
    override fun beginAttempt(callData: CallData): CallData {
        val ring = activeCall.value?.ringingNotification() ?: return callData
        if (ring.sessionId != callData.sessionId || ring.roomId != callData.roomId || ring.audioOnly != callData.isAudioCall) return callData
        return callData.copy(notifyEventId = ring.eventId.value)
    }

    override suspend fun onCallJoined(callData: CallData) = mutex.withLock {
        val current = activeCall.value
        if (current != null && !current.belongsTo(callData)) return@withLock
        markJoined(callData)
    }

    override suspend fun onCallEnded(callData: CallData) = hangUpCall(callData, null, false, nativeAttempt = true)

    private fun ActiveCall.belongsTo(attempt: CallData): Boolean {
        val ring = ringingNotification() ?: return callData === attempt
        return ring.sessionId == attempt.sessionId && ring.roomId == attempt.roomId && ring.eventId.value == attempt.notifyEventId
    }

    private val tag = "ActiveCallManager"
    private var timedOutCallJob: Job? = null

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal val activeWakeLock: PowerManager.WakeLock? = context.getSystemService<PowerManager>()
        ?.takeIf { it.isWakeLockLevelSupported(PowerManager.PARTIAL_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "${context.packageName}:IncomingCallWakeLock")

    override val activeCall = MutableStateFlow<ActiveCall?>(null)

    private val mutex = Mutex()
    private var webAttempt: CallData? = null

    init {
        observeRingingCall()
    }

    override suspend fun registerIncomingCall(notificationData: CallNotificationData, restoringAnswer: Boolean) {
        mutex.withLock {
            val ringDuration =
                min(
                    notificationData.expirationTimestamp - systemClock.epochMillis(),
                    ElementCallConfig.RINGING_CALL_DURATION_SECONDS * 1000L
                )

            if (ringDuration <= 0) {
                // Should already have stopped ringing, ignore.
                Timber.tag(tag).d("Received timed-out incoming ringing call for room id: ${notificationData.roomId}, cancel ringing")
                return
            }

            Timber.tag(tag).d("Received incoming call for room id: ${notificationData.roomId}, ringDuration(ms): $ringDuration")
            val current = activeCall.value
            if (current?.ringingNotification()?.matchesRing(notificationData) == true) return
            // The outgoing engine can hold the audio while it is still joining and has not yet
            // registered an InCall entry with this manager.
            if (current != null || appForegroundStateService.isInCall.value) {
                displayMissedCallNotification(notificationData)
                Timber.tag(tag).w("Already have an active call, ignoring ring from room ${notificationData.roomId}")
                return
            }
            appForegroundStateService.updateHasRingingCall(true)
            activeCall.value = ActiveCall(
                callData = notificationData.toCallData(),
                callState = CallState.Ringing(notificationData),
            )

            timedOutCallJob = coroutineScope.launch {
                // The ring lifetime must not depend on loading a profile or building its notification.
                launch prepare@{
                    setUpCoil(notificationData.sessionId)
                    // The existing notification launched the answer. Do not ring a second time.
                    if (restoringAnswer) return@prepare
                    val phoneStyleIncoming = featureFlagService.callCustomizationEnabledFlow(FeatureFlags.PhoneIncomingCall).first()
                    if (phoneStyleIncoming && appForegroundStateService.isInForeground.value && isScreenOnAndUnlocked()) {
                        mutex.withLock {
                            if (canAnswerIncomingCall(notificationData, allowUntracked = false)) launchIncomingCallScreen(notificationData)
                        }
                    } else {
                        showIncomingCallNotification(notificationData)
                    }
                }
                delay(timeMillis = ringDuration)
                finishRingingCall(notificationData, missed = true)
            }

            // Acquire a wake lock to keep the device awake during the incoming call, so we can process the room info data
            if (activeWakeLock?.isHeld == false) {
                Timber.tag(tag).d("Acquiring partial wakelock")
                activeWakeLock.acquire(ringDuration)
            }
        }
    }

    override fun canAnswerIncomingCall(notificationData: CallNotificationData, allowUntracked: Boolean): Boolean {
        if (notificationData.expirationTimestamp <= systemClock.epochMillis()) return false
        val current = activeCall.value ?: return allowUntracked && !appForegroundStateService.isInCall.value
        return current.ringingNotification()?.matchesRing(notificationData) == true
    }

    private fun isCurrentRing(notificationData: CallNotificationData): Boolean =
        activeCall.value?.ringingNotification()?.matchesRing(notificationData) == true

    @OptIn(DelicateCoilApi::class)
    private suspend fun setUpCoil(sessionId: SessionId) {
        val matrixClient = matrixClientProvider.getOrRestore(sessionId).getOrNull() ?: return
        // Ensure that the image loader is set, else the IncomingCallActivity will not be able to render the caller avatar
        SingletonImageLoader.setUnsafe(imageLoaderHolder.get(matrixClient))
    }

    /**
     * Clears only the ring which timed out or was handled on another device.
     */
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    suspend fun finishRingingCall(notificationData: CallNotificationData, missed: Boolean) = mutex.withLock {
        if (!isCurrentRing(notificationData)) return@withLock
        activeCall.value = null
        clearRingingUi()
        if (missed) displayMissedCallNotification(notificationData)
    }

    override suspend fun hangUpCall(
        callData: CallData,
        notificationData: CallNotificationData?,
        allowUntrackedNotification: Boolean,
    ) = hangUpCall(callData, notificationData, allowUntrackedNotification, nativeAttempt = false)

    private suspend fun hangUpCall(
        callData: CallData,
        notificationData: CallNotificationData?,
        allowUntrackedNotification: Boolean,
        nativeAttempt: Boolean,
    ) {
        val ringing = mutex.withLock {
            if (notificationData != null && notificationData.expirationTimestamp <= systemClock.epochMillis()) return
            val current = activeCall.value
            if (nativeAttempt && current?.belongsTo(callData) != true) return
            if (!nativeAttempt && current?.callState == CallState.InCall) return
            if (current == null && (!allowUntrackedNotification || notificationData == null)) return
            val currentData = current?.callData ?: callData
            val currentRing = if (current == null) notificationData else current.ringingNotification()
            if (currentData.sessionId != callData.sessionId || currentData.roomId != callData.roomId || currentData.isAudioCall != callData.isAudioCall) {
                return
            }
            // Notification actions may outlive their ring. They cannot affect an ongoing call or
            // a different ring in the same room.
            if (notificationData != null && currentRing?.matchesRing(notificationData) != true) return
            clearRingingUi()
            activeCall.value = null
            currentRing
        }
        // A homeserver round trip must not hold up the next incoming call.
        if (ringing != null) {
            matrixClientProvider.getOrRestore(ringing.sessionId).getOrNull()
                ?.getRoom(ringing.roomId)
                ?.use { it.declineCall(ringing.eventId) }
                ?.onFailure {
                    Timber.e(it, "Failed to decline incoming call")
                }
                ?: run {
                    Timber.tag(tag).d("Couldn't find session or room to decline call for incoming call")
                }
        }
    }

    override suspend fun joinedCall(callData: CallData): Boolean = mutex.withLock {
        val current = activeCall.value
        if (current?.ringingNotification() != null && !current.belongsTo(callData)) return@withLock false
        if (current?.callState == CallState.InCall && webAttempt != callData) return@withLock false
        webAttempt = callData
        markJoined(callData)
        // Native calls report directly from ElementXCallLifecycleListener. Do not replay those
        // events from a delayed StateFlow collector after the next call has started.
        defaultCurrentCallService.onCallStarted(CurrentCall.RoomCall(callData.roomId))
        appForegroundStateService.updateIsInCallState(true)
        true
    }

    override suspend fun leaveWebCall(attempt: CallData) = mutex.withLock {
        if (webAttempt !== attempt) return@withLock
        webAttempt = null
        activeCall.value = null
        defaultCurrentCallService.onCallEnded()
        appForegroundStateService.updateIsInCallState(false)
    }

    private fun markJoined(callData: CallData) {
        clearRingingUi()

        activeCall.value = ActiveCall(
            callData = callData,
            callState = CallState.InCall,
        )
    }

    // Launch the incoming-call screen directly. Used when the app is in the
    // foreground, where Android won't auto-fire the notification's full-screen
    // intent (it would only show a heads-up banner). EXTRA_PLAY_RINGTONE tells the
    // activity to ring itself, since we skip the (ringing) notification in this case.
    // Safe from background-activity-launch limits because callers gate on a foreground,
    // on-and-unlocked screen (see isScreenOnAndUnlocked).
    private fun launchIncomingCallScreen(notificationData: CallNotificationData) {
        Timber.tag(tag).d("App in foreground, launching incoming call screen directly")
        val intent = Intent(context, IncomingCallActivity::class.java).apply {
            putExtra(IncomingCallActivity.EXTRA_NOTIFICATION_DATA, notificationData)
            putExtra(IncomingCallActivity.EXTRA_PLAY_RINGTONE, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    // A direct activity start only reaches the user when the screen is on and unlocked. While the
    // device is locked or the screen is off, background-activity-launch limits silently drop it, so
    // the incoming-call screen must come from the notification's full-screen intent instead.
    // isInForeground alone is not enough: this ringing call's own foreground service keeps the
    // process "foreground" even while the device is locked.
    private fun isScreenOnAndUnlocked(): Boolean {
        val powerManager = context.getSystemService<PowerManager>()
        val keyguardManager = context.getSystemService<KeyguardManager>()
        val screenOn = powerManager?.isInteractive != false
        val locked = keyguardManager?.isKeyguardLocked == true
        return screenOn && !locked
    }

    @SuppressLint("MissingPermission")
    private suspend fun showIncomingCallNotification(notificationData: CallNotificationData) {
        Timber.tag(tag).d("Displaying ringing call notification")
        val notification = ringingCallNotificationCreator.createNotification(
            sessionId = notificationData.sessionId,
            roomId = notificationData.roomId,
            eventId = notificationData.eventId,
            senderId = notificationData.senderId,
            roomName = notificationData.roomName,
            senderDisplayName = notificationData.senderName ?: notificationData.senderId.value,
            roomAvatarUrl = notificationData.avatarUrl,
            notificationChannelId = notificationData.notificationChannelId,
            timestamp = notificationData.timestamp,
            textContent = notificationData.textContent,
            expirationTimestamp = notificationData.expirationTimestamp,
            audioOnly = notificationData.audioOnly,
        ) ?: return
        mutex.withLock {
            if (!canAnswerIncomingCall(notificationData, allowUntracked = false)) return
            runCatchingExceptions {
                notificationManagerCompat.notify(
                    NotificationIdProvider.getForegroundServiceNotificationId(ForegroundServiceType.INCOMING_CALL),
                    notification,
                )
            }.onFailure {
                Timber.e(it, "Failed to publish notification for incoming call")
            }
        }
    }

    private fun clearRingingUi() {
        timedOutCallJob?.cancel()
        timedOutCallJob = null
        if (activeWakeLock?.isHeld == true) activeWakeLock.release()
        appForegroundStateService.updateHasRingingCall(false)
        Timber.tag(tag).d("Ringing call notification cancelled")
        notificationManagerCompat.cancel(NotificationIdProvider.getForegroundServiceNotificationId(ForegroundServiceType.INCOMING_CALL))
    }

    private fun displayMissedCallNotification(notificationData: CallNotificationData) {
        Timber.tag(tag).d("Displaying missed call notification")
        coroutineScope.launch {
            onMissedCallNotificationHandler.addMissedCallNotification(
                sessionId = notificationData.sessionId,
                roomId = notificationData.roomId,
                eventId = notificationData.eventId,
            )
        }
    }

    private fun observeRingingCall() {
        coroutineScope.launch {
            // Null and InCall must cancel both observers, not be filtered out before switching flows.
            activeCall.collectLatest { active ->
                val ringing = active?.ringingNotification() ?: return@collectLatest
                val client = matrixClientProvider.getOrRestore(ringing.sessionId).getOrNull() ?: return@collectLatest
                val room = client.getRoom(ringing.roomId) ?: return@collectLatest
                room.use {
                    coroutineScope {
                        launch {
                            if (room.subscribeToCallDecline(ringing.eventId).firstOrNull { it == client.sessionId } != null) {
                                finishRingingCall(ringing, missed = false)
                            }
                        }
                        val (_, answeredElsewhere) = room.roomInfoFlow
                            .map { it.hasRoomCall to (ringing.sessionId in it.activeRoomCallParticipants) }
                            .distinctUntilChanged()
                            // Push can arrive before sync. No room call only means cancellation after seeing it active.
                            .dropWhile { (hasRoomCall, answered) -> !hasRoomCall && !answered }
                            .first { (hasRoomCall, answered) -> !hasRoomCall || answered }
                        finishRingingCall(ringing, missed = !answeredElsewhere)
                    }
                }
            }
        }
    }
}

/**
 * Represents an active call.
 */
data class ActiveCall(
    val callData: CallData,
    val callState: CallState,
) {
    fun ringingNotification(): CallNotificationData? = (callState as? CallState.Ringing)?.notificationData
}

/**
 * Represents the state of an active call.
 */
sealed interface CallState {
    /**
     * The call is in a ringing state.
     * @param notificationData The data for the incoming call notification.
     */
    data class Ringing(val notificationData: CallNotificationData) : CallState

    /**
     * The call is in an in-call state.
     */
    data object InCall : CallState
}
