/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallController
import io.element.android.call.api.rtc.MatrixRtcDetailWindow
import io.element.android.call.impl.ElementCallPictureInPicture
import io.element.android.call.ui.theme.ElementCallStyle
import io.element.android.call.ui.theme.ElementCallTheme
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.features.callnative.api.NativeCallScreenHost
import io.element.android.features.callnative.impl.effects.NativeFaceLightLayer
import io.element.android.features.callnative.impl.effects.supportsFaceLight
import io.element.android.features.callnative.impl.phone.NativePhoneCallScreen
import io.element.android.features.callnative.impl.phone.PhoneAudioInterval
import io.element.android.features.callnative.impl.phone.toNativePhoneCallState
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.lockscreen.api.handleSecureFlag
import io.element.android.libraries.androidutils.system.openAppSettingsPage
import io.element.android.libraries.designsystem.utils.KeepScreenOn
import io.element.android.libraries.featureflag.api.FeatureFlagService

/**
 * App-scoped, like the call screen it serves: that screen can open over the lock screen with no
 * session on screen, so it takes whichever session currently has a call.
 */
@ContributesBinding(AppScope::class)
class DefaultNativeCallScreenHost(
    private val controllers: ElementCallControllers,
    private val lockScreenService: LockScreenService,
    private val featureFlagService: FeatureFlagService,
) : NativeCallScreenHost {
    override val elementCallController: ElementCallController?
        get() = controllers.withRunningCall()

    /**
     * The launcher Activity, which is `MainActivity`: `singleTask`, so an instance already under the call
     * screen is brought back rather than a second one started, and its own lock screen applies there.
     */
    override fun leaveCallScreenIntent(context: Context): Intent =
        checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun onCallActivityCreated(activity: ComponentActivity, controller: ElementCallController) {
        // Use the Activity's controller, not a fresh lookup which could select another session.
        activity.window.decorView.setTag(R.id.native_phone_call_controller, controller)
        ElementCallPictureInPicture.attach(activity, controller)
        // As MainActivity does: with a PIN set, the call is kept out of screenshots of Recents too.
        lockScreenService.handleSecureFlag(activity)
    }

    @Composable
    override fun CallScreenContent(content: @Composable (style: ElementCallStyle?) -> Unit) {
        // The call is always dark, and the style's avatars are drawn with Compound's colours.
        ElementTheme(theme = Theme.Dark, applySystemBarsUpdate = false) {
            val style = rememberElementXCallStyle()
            val activity = LocalActivity.current as? ComponentActivity
            val controller = activity?.window?.decorView?.getTag(R.id.native_phone_call_controller) as? ElementCallController
            if (activity == null || controller == null || !featureFlagService.nativePlusEnabled(controller)) {
                content(style)
            } else {
                val snapshot by remember(controller, activity) {
                    controller.state.flowWithLifecycle(activity.lifecycle)
                }.collectAsState(initial = controller.state.value)
                val inPictureInPicture by controller.isInPictureInPicture.collectAsState()
                val pictureInPictureEntry by controller.pictureInPictureEntry.collectAsState()
                val call = snapshot
                val connection = call?.connection
                if (connection is ElementCallConnection.Calling ||
                    connection == ElementCallConnection.ConnectingMedia ||
                    connection == ElementCallConnection.Connected
                ) {
                    DisposableEffect(activity) {
                        val previous = activity.volumeControlStream
                        activity.volumeControlStream = AudioManager.STREAM_VOICE_CALL
                        onDispose { activity.volumeControlStream = previous }
                    }
                }
                val phoneState = call?.toNativePhoneCallState()
                if (call == null || phoneState == null || inPictureInPicture) {
                    NativeFaceLightLayer(
                        attemptId = call?.nativeAttemptId,
                        isAvailable = call?.supportsFaceLight(inPictureInPicture || pictureInPictureEntry != null) == true,
                    ) {
                        content(style.forVideoCall(call, inPictureInPicture || pictureInPictureEntry != null))
                    }
                } else {
                    PhoneCallSystemBars(activity)
                    val attemptId = call.nativeAttemptId
                    var showStats by rememberSaveable(attemptId) { mutableStateOf(false) }
                    val lifecycle by activity.lifecycle.currentStateFlow.collectAsState()
                    val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
                    val statsVisible = showStats && call.isMaximized && started
                    val statsPeer = phoneState.receptionPeer(call.isMaximized, started)
                    var interval by remember(attemptId, statsPeer) { mutableStateOf(PhoneAudioInterval(null, null)) }
                    LaunchedEffect(attemptId, statsPeer, phoneState.audioStats) {
                        if (statsPeer != null) interval = interval.update(phoneState.audioStats)
                    }
                    LaunchedEffect(controller, attemptId) {
                        controller.setDetailWindow(MatrixRtcDetailWindow(ranks = 0..1))
                    }
                    LaunchedEffect(controller, attemptId, statsPeer) {
                        // The status pill also consumes these counters. No video collector is attached.
                        controller.setComposedTiles(setOfNotNull(statsPeer))
                    }
                    val minimize = { whenUnlocked(activity) { controller.setMaximized(false) } }
                    var cameraRequestedFor by rememberSaveable { mutableStateOf<String?>(null) }
                    LaunchedEffect(call.isMaximized, pictureInPictureEntry) {
                        if (!call.isMaximized || pictureInPictureEntry != null) cameraRequestedFor = null
                    }
                    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        val requestedFor = cameraRequestedFor
                        cameraRequestedFor = null
                        val current = controller.state.value
                        if (!activity.isFinishing && !activity.isDestroyed && current != null && requestedFor != null &&
                            current.nativeAttemptId == requestedFor && current.isMaximized && !current.isCameraEnabled &&
                            current.connection == ElementCallConnection.Connected && !controller.isInPictureInPicture.value &&
                            controller.pictureInPictureEntry.value == null
                        ) {
                            if (granted) controller.enablePhoneCamera() else controller.setCameraPermissionGranted(false)
                        }
                    }
                    var confirmCamera by remember(attemptId, call.isMaximized) { mutableStateOf(false) }
                    fun requestCamera() {
                        val current = controller.state.value ?: return
                        if (current.nativeAttemptId != attemptId || !current.isMaximized || current.isCameraEnabled ||
                            current.connection != ElementCallConnection.Connected || cameraRequestedFor != null ||
                            controller.isInPictureInPicture.value || controller.pictureInPictureEntry.value != null
                        ) {
                            return
                        }
                        val permission = Manifest.permission.CAMERA
                        if (ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED) {
                            controller.enablePhoneCamera()
                        } else if (current.isCameraPermissionRefused && !activity.shouldShowRequestPermissionRationale(permission)) {
                            whenUnlocked(activity) { activity.openAppSettingsPage() }
                        } else if (attemptId != null) {
                            cameraRequestedFor = attemptId
                            cameraPermission.launch(permission)
                        }
                    }
                    BackHandler(enabled = call.isMaximized, onBack = minimize)
                    KeepScreenOn(keepScreenOn = call.isMaximized)
                    ElementCallTheme(style = style) {
                        if (confirmCamera && call.isMaximized) {
                            PhoneCameraConsent(
                                onDismiss = { confirmCamera = false },
                                onConfirm = {
                                    confirmCamera = false
                                    requestCamera()
                                },
                            )
                        }
                        NativePhoneCallScreen(
                            state = phoneState.copy(
                                audioStats = interval.sample,
                                lossPercent = interval.lossPercent,
                                peerAudioLevel = if (statsPeer != null) phoneState.peerAudioLevel else 0f,
                            ),
                            showStats = statsVisible,
                            onToggleStats = { showStats = !showStats },
                            audioDevices = call.audioDevices,
                            selectedAudioDevice = call.selectedAudioDevice,
                            isMicrophoneMuted = call.isMicrophoneMuted,
                            isCameraPermissionRefused = call.isCameraPermissionRefused,
                            onToggleMicrophone = {
                                controller.state.value?.let { controller.setMicrophoneMuted(!it.isMicrophoneMuted) }
                            },
                            onSelectAudioDevice = controller::selectAudioDevice,
                            onEnableCamera = {
                                if (call.requiresCameraConsent) confirmCamera = true else requestCamera()
                            },
                            onMinimize = minimize,
                            onHangUp = controller::hangUp,
                        )
                    }
                }
            }
        }
    }

    private fun whenUnlocked(activity: ComponentActivity, action: () -> Unit) {
        val keyguard = activity.getSystemService<KeyguardManager>()
        if (keyguard?.isKeyguardLocked != true) {
            action()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguard.requestDismissKeyguard(
                activity,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        if (!activity.isFinishing && !activity.isDestroyed) action()
                    }
                },
            )
        } else {
            action()
        }
    }
}

@Composable
private fun PhoneCallSystemBars(activity: ComponentActivity) {
    DisposableEffect(activity) {
        val insets = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val lightStatusBars = insets.isAppearanceLightStatusBars
        val lightNavigationBars = insets.isAppearanceLightNavigationBars
        insets.isAppearanceLightStatusBars = false
        insets.isAppearanceLightNavigationBars = false
        onDispose {
            insets.isAppearanceLightStatusBars = lightStatusBars
            insets.isAppearanceLightNavigationBars = lightNavigationBars
        }
    }
}
