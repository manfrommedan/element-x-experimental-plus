/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import android.app.KeyguardManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.IntentCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import dev.zacsweers.metro.Inject
import io.element.android.compound.colors.SemanticColorsLightDark
import io.element.android.features.call.api.ElementCallEntryPoint
import io.element.android.features.call.impl.di.CallBindings
import io.element.android.features.call.impl.notifications.CallNotificationData
import io.element.android.features.call.impl.utils.ActiveCallManager
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.theme.ElementThemeApp
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.featureflag.api.CallCustomization
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.api.callCustomizationFlow
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.preferences.api.store.NotificationSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.resume

/**
 * Activity that's displayed as a full screen intent when an incoming call is received.
 */
class IncomingCallActivity : AppCompatActivity() {
    companion object {
        /**
         * Extra key for the notification data.
         */
        const val EXTRA_NOTIFICATION_DATA = "EXTRA_NOTIFICATION_DATA"

        // Set when the manager launches this activity directly (app in foreground) so
        // it plays the ringtone itself. Left false when the notification's full-screen
        // intent launches it (locked/background), since the notification rings then -
        // this avoids a double ringtone.
        const val EXTRA_PLAY_RINGTONE = "EXTRA_PLAY_RINGTONE"

        /**
         * Answer straight away rather than showing the incoming-call screen.
         *
         * Set by the notification's Answer action, which has already asked the user - showing them
         * the same question again would be the bug. The screen is for the full-screen intent, where
         * the user has not answered anything yet.
         */
        const val EXTRA_ANSWER_IMMEDIATELY = "EXTRA_ANSWER_IMMEDIATELY"
    }

    private var ringtoneJob: Job? = null
    private var displayedRing: CallNotificationData? = null
    private var didAnswer = false

    @Inject
    lateinit var elementCallEntryPoint: ElementCallEntryPoint

    @Inject
    lateinit var activeCallManager: ActiveCallManager

    @Inject
    lateinit var appPreferencesStore: AppPreferencesStore

    @Inject
    lateinit var featureFlagService: FeatureFlagService

    @Inject
    lateinit var enterpriseService: EnterpriseService

    @Inject
    lateinit var buildMeta: BuildMeta

    @AppCoroutineScope
    @Inject lateinit var appCoroutineScope: CoroutineScope

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        bindings<CallBindings>().inject(this)

        // Set flags so it can be displayed in the lock screen
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        if (answerImmediatelyIfAsked(intent)) return
        showRing(intent?.ringingNotification())
    }

    private fun showRing(notificationData: CallNotificationData?) {
        if (notificationData != null && activeCallManager.canAnswerIncomingCall(notificationData, allowUntracked = false)) {
            displayedRing = notificationData
            if (intent?.getBooleanExtra(EXTRA_PLAY_RINGTONE, false) == true) startRingtone(notificationData)
            setContent {
                val colors by remember {
                    enterpriseService.semanticColorsFlow(sessionId = notificationData.sessionId)
                }.collectAsState(SemanticColorsLightDark.default)
                val incomingStyle by remember {
                    featureFlagService.callCustomizationFlow(FeatureFlags.PhoneIncomingCall)
                }.collectAsState(initial = CallCustomization.StandardNative)
                ElementThemeApp(
                    appPreferencesStore = appPreferencesStore,
                    featureFlagService = featureFlagService,
                    compoundLight = colors.light,
                    compoundDark = colors.dark,
                    buildMeta = buildMeta,
                ) {
                    IncomingCallScreen(
                        notificationData = notificationData,
                        onAnswer = ::onAnswer,
                        onCancel = { onCancel(notificationData) },
                        onAnswerWithoutCamera = if (incomingStyle == CallCustomization.NativePlus && elementCallEntryPoint.supportsCameraOffAnswer()) {
                            { ring -> answerCall(ring, startVideoMuted = true) }
                        } else {
                            null
                        },
                        phoneStyleIncomingCall = incomingStyle.isEnabled,
                        nativePlus = incomingStyle == CallCustomization.NativePlus,
                    )
                }
            }
        } else {
            // No data, finish the activity
            finish()
            return
        }

        activeCallManager.activeCall
            .filter { it?.ringingNotification()?.matchesRing(notificationData) != true }
            .onEach {
                stopRingtone()
                finish()
            }
            .launchIn(lifecycleScope)
    }

    /**
     * The Answer action can arrive while this activity is already showing the ringing screen, because
     * the full screen intent put it there and it is `singleTask`. That delivers a new intent instead
     * of recreating the activity, so the answer has to be handled here as well as in [onCreate].
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (answerImmediatelyIfAsked(intent)) return
        val notificationData = intent.ringingNotification() ?: return
        if (displayedRing?.matchesRing(notificationData) != true &&
            activeCallManager.canAnswerIncomingCall(notificationData, allowUntracked = false)
        ) {
            setIntent(intent)
            recreate()
        }
    }

    /** Keep this Activity alive until the notification answer has passed the lock-screen policy. */
    private fun answerImmediatelyIfAsked(intent: Intent?): Boolean {
        if (intent == null || !intent.getBooleanExtra(EXTRA_ANSWER_IMMEDIATELY, false)) return false
        val notificationData = intent.ringingNotification() ?: return false
        if (didAnswer) return true
        val allowUntracked = displayedRing == null && activeCallManager.activeCall.value == null
        if (!answerCall(notificationData, allowUntracked = allowUntracked) && displayedRing == null) finish()
        return true
    }

    private fun onAnswer(notificationData: CallNotificationData) {
        answerCall(notificationData)
    }

    private fun answerCall(notificationData: CallNotificationData, allowUntracked: Boolean = false, startVideoMuted: Boolean = false): Boolean {
        if (didAnswer || !activeCallManager.canAnswerIncomingCall(notificationData, allowUntracked)) return false
        didAnswer = true
        stopRingtone()
        lifecycleScope.launch {
            val stillRinging = { activeCallManager.canAnswerIncomingCall(notificationData, allowUntracked) }
            val allowed = runCatchingExceptions {
                val keyguard = getSystemService<KeyguardManager>()
                keyguard?.isKeyguardLocked != true || featureFlagService.allowLockedAnswer(stillRinging) { awaitUnlock(keyguard) }
            }.getOrDefault(false)
            if (isFinishing || isDestroyed) return@launch
            if (!stillRinging()) {
                if (displayedRing == null) finish()
                return@launch
            }
            if (!allowed) {
                if (displayedRing?.matchesRing(notificationData) == true) restoreRing(notificationData) else finish()
                return@launch
            }
            // Restore the timeout and event identity before the native engine marks us in-call.
            if (allowUntracked) activeCallManager.registerIncomingCall(notificationData, restoringAnswer = true)
            openCall(notificationData, startVideoMuted)
        }
        return true
    }

    private suspend fun awaitUnlock(keyguard: KeyguardManager): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return !keyguard.isKeyguardLocked
        if (!lifecycle.withResumed { keyguard.isKeyguardLocked }) return true
        return suspendCancellableCoroutine { continuation ->
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = continuation.resume(true)
                    override fun onDismissCancelled() = continuation.resume(false)
                    override fun onDismissError() = continuation.resume(false)
                },
            )
        }
    }

    private fun openCall(notificationData: CallNotificationData, startVideoMuted: Boolean) {
        val manager = activeCallManager
        val stillRinging = { manager.canAnswerIncomingCall(notificationData, allowUntracked = false) }
        appCoroutineScope.launch(Dispatchers.Main.immediate) {
            val opened = runCatchingExceptions {
                stillRinging() && elementCallEntryPoint.answerIncoming(notificationData.toCallData().copy(startVideoMuted = startVideoMuted), stillRinging)
            }.getOrDefault(false)
            if (isDestroyed || isFinishing) return@launch
            when {
                opened || !stillRinging() -> finish()
                displayedRing?.matchesRing(notificationData) == true -> restoreRing(notificationData)
                else -> {
                    didAnswer = false
                    // Recreating the retry screen must not replay the notification's Answer.
                    setIntent(Intent(intent).apply {
                        putExtra(EXTRA_NOTIFICATION_DATA, notificationData)
                        removeExtra(EXTRA_ANSWER_IMMEDIATELY)
                    })
                    showRing(notificationData)
                }
            }
        }
    }

    private fun restoreRing(notificationData: CallNotificationData) {
        didAnswer = false
        if (intent?.getBooleanExtra(EXTRA_PLAY_RINGTONE, false) == true) startRingtone(notificationData)
    }

    private fun onCancel(notificationData: CallNotificationData) {
        stopRingtone()
        appCoroutineScope.launch {
            activeCallManager.hangUpCall(callData = notificationData.toCallData(), notificationData = notificationData)
        }
    }

    private fun Intent.ringingNotification(): CallNotificationData? =
        IntentCompat.getParcelableExtra(this, EXTRA_NOTIFICATION_DATA, CallNotificationData::class.java)

    override fun onDestroy() {
        stopRingtone()
        super.onDestroy()
    }

    private fun startRingtone(ring: CallNotificationData) {
        if (ringtoneJob?.isActive == true) return
        ringtoneJob = lifecycleScope.launch {
            runCatchingExceptions {
                val audio = getSystemService<AudioManager>() ?: return@launch
                if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return@launch
                val style = featureFlagService.callCustomizationFlow(FeatureFlags.PhoneIncomingCall).first()
                if (!style.isEnabled) return@launch
                val uri = if (style == CallCustomization.NativePlus) preferredRingtone() else Settings.System.DEFAULT_RINGTONE_URI
                if (uri == null) return@launch
                val player = MediaPlayer()
                try {
                    // A content provider can be slow. Never prepare on the thread drawing the answer controls.
                    withContext(Dispatchers.IO) {
                        player.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        player.setDataSource(this@IncomingCallActivity, uri)
                        player.isLooping = true
                        player.prepare()
                    }
                    if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || !activeCallManager.canAnswerIncomingCall(ring, false)) return@launch
                    player.setOnErrorListener { _, _, _ ->
                        stopRingtone()
                        true
                    }
                    player.start()
                    awaitCancellation()
                } finally {
                    player.release()
                }
            }.onFailure {
                Timber.w("Unable to play incoming call ringtone: %s", it.javaClass.simpleName)
            }
        }
    }

    private suspend fun preferredRingtone(): Uri? = when (val sound = appPreferencesStore.getCallRingtoneFlow().first()) {
        NotificationSound.Silent -> null
        is NotificationSound.Custom -> sound.uri.toUri()
        else -> Settings.System.DEFAULT_RINGTONE_URI
    }

    private fun stopRingtone() {
        ringtoneJob?.cancel()
        ringtoneJob = null
    }
}

internal suspend fun FeatureFlagService.allowLockedAnswer(stillRinging: () -> Boolean, requestUnlock: suspend () -> Boolean): Boolean {
    // Notification actions can arrive in onCreate before the preferences have emitted.
    val policy = callCustomizationFlow(FeatureFlags.AnswerCallOnLockScreen).first()
    if (!stillRinging()) return false
    return policy != CallCustomization.Disabled || (requestUnlock() && stillRinging())
}
