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
import kotlinx.coroutines.withContext
import timber.log.Timber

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

    // When the AnswerCallOnLockScreen flag is on, answering does not dismiss the keyguard,
    // so the call opens over the lock screen without forcing an unlock.
    private var answerWithoutUnlocking = true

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

        featureFlagService.callCustomizationFlow(FeatureFlags.AnswerCallOnLockScreen)
            // Upstream never asks Android to dismiss the keyguard.
            .onEach { answerWithoutUnlocking = it != CallCustomization.Disabled }
            .launchIn(lifecycleScope)

        // Set flags so it can be displayed in the lock screen
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        if (answerImmediatelyIfAsked(intent)) return
        val notificationData = intent?.ringingNotification()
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

    /**
     * Answers and finishes when the intent is the notification's Answer action, and reports whether
     * it did.
     *
     * Answering goes through this activity rather than straight to a call screen so that it goes
     * through `ElementCallEntryPoint`, which is what decides between the WebView and the native
     * stack. The notification action used to name `ElementCallActivity` outright, so answering from
     * the notification always opened the WebView however the flag was set.
     */
    private fun answerImmediatelyIfAsked(intent: Intent?): Boolean {
        if (intent == null || !intent.getBooleanExtra(EXTRA_ANSWER_IMMEDIATELY, false)) return false
        val notificationData = intent.ringingNotification() ?: return false
        val displayed = displayedRing?.matchesRing(notificationData) == true
        val answering = answerCall(notificationData, allowUntracked = displayedRing == null)
        if (displayedRing == null || (answering && !displayed)) finish()
        return true
    }

    private fun onAnswer(notificationData: CallNotificationData) {
        answerCall(notificationData)
    }

    private fun answerCall(notificationData: CallNotificationData, allowUntracked: Boolean = false, startVideoMuted: Boolean = false): Boolean {
        if (didAnswer || !activeCallManager.canAnswerIncomingCall(notificationData, allowUntracked)) return false
        didAnswer = true
        stopRingtone()
        if (!answerWithoutUnlocking && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Dismiss the keyguard so the call screen is reachable when answering from the
            // lock screen. With AnswerCallOnLockScreen we skip this and let the call open
            // over the lock screen (ElementCallActivity is shown-when-locked).
            // requestDismissKeyguard needs API 26; below that the window flags set in
            // onCreate are what get us past the keyguard.
            getSystemService<KeyguardManager>()?.requestDismissKeyguard(this, null)
        }
        if (displayedRing?.matchesRing(notificationData) == true) {
            val manager = activeCallManager
            val stillRinging = { manager.canAnswerIncomingCall(notificationData, allowUntracked = false) }
            appCoroutineScope.launch(Dispatchers.Main.immediate) {
                val opened = runCatchingExceptions {
                    elementCallEntryPoint.answerIncoming(notificationData.toCallData().copy(startVideoMuted = startVideoMuted), stillRinging)
                }.getOrDefault(false)
                if (isDestroyed || isFinishing || displayedRing?.matchesRing(notificationData) != true) return@launch
                if (opened) {
                    finish()
                } else if (stillRinging()) {
                    didAnswer = false
                    if (intent?.getBooleanExtra(EXTRA_PLAY_RINGTONE, false) == true) startRingtone(notificationData)
                }
            }
        } else if (!startVideoMuted) {
            elementCallEntryPoint.startCall(notificationData.toCallData())
        }
        return true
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
