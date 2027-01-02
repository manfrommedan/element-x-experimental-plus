/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import android.os.SystemClock
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.element.android.call.api.audio.CallAudioDevice
import io.element.android.call.api.audio.CallAudioDeviceType
import io.element.android.call.ui.theme.ElementCallTheme
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.callnative.impl.PhoneAudioDevicePicker
import io.element.android.features.callnative.impl.R
import io.element.android.libraries.designsystem.background.CallBackground
import io.element.android.libraries.designsystem.components.avatar.Avatar
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.theme.components.DropdownMenu
import io.element.android.libraries.designsystem.theme.components.DropdownMenuItem
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun NativePhoneCallScreen(
    state: NativePhoneCallState,
    showStats: Boolean,
    onToggleStats: () -> Unit,
    audioDevices: ImmutableList<CallAudioDevice>,
    selectedAudioDevice: CallAudioDevice?,
    isMicrophoneMuted: Boolean,
    isCameraPermissionRefused: Boolean,
    onToggleMicrophone: () -> Unit,
    onSelectAudioDevice: (CallAudioDevice) -> Unit,
    onEnableCamera: () -> Unit,
    onMinimize: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAudioDevices by rememberSaveable { mutableStateOf(false) }
    val route = audioDevices.currentRoute(selectedAudioDevice)
    val routeLabel = route?.outputLabel()
    LaunchedEffect(audioDevices.isEmpty()) {
        if (audioDevices.isEmpty()) showAudioDevices = false
    }
    val accent by animateColorAsState(
        targetValue = when (state.status) {
            NativePhoneCallStatus.Connected -> when (state.reception) {
                PhoneReception.Waiting -> ElementTheme.colors.iconInfoPrimary
                PhoneReception.Muted -> ElementTheme.colors.textSecondary
                PhoneReception.Stalled -> ElementTheme.colors.iconWarningPrimary
                PhoneReception.Receiving -> ElementTheme.colors.bgAccentRest
            }
            NativePhoneCallStatus.Reconnecting -> ElementTheme.colors.iconWarningPrimary
            else -> ElementTheme.colors.iconInfoPrimary
        },
        animationSpec = tween(350),
        label = "Call phase colour",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxSize(),
    ) {
        CallBackground(
            peerId = state.peerId,
            accent = accent,
            isRinging = state.status != NativePhoneCallStatus.Connected,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            PhoneCallLayout(
                isLandscape = maxWidth > maxHeight && maxWidth >= 540.dp,
                viewportHeight = if (constraints.hasBoundedHeight) maxHeight else 0.dp,
                audioOutput = routeLabel,
                avatar = { avatarSize -> PhoneCallAvatar(state, accent, avatarSize) },
                details = {
                    PhoneCallDetails(state, accent, showStats, onToggleStats)
                    if (state.microphoneFailed) {
                        Text(
                            text = stringResource(R.string.screen_native_phone_call_mic_failed_android),
                            color = ElementTheme.colors.iconWarningPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (isCameraPermissionRefused) {
                        Text(
                            text = stringResource(R.string.screen_native_phone_call_camera_permission_android),
                            color = ElementTheme.colors.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                },
                controls = {
                    PhoneCallDock(
                        isMicrophoneMuted = isMicrophoneMuted,
                        canEnableCamera = state.status == NativePhoneCallStatus.Connected,
                        microphoneAvailable = !state.microphoneFailed,
                        audioOutput = route,
                        outputLabel = routeLabel,
                        canSelectAudioOutput = audioDevices.isNotEmpty(),
                        onToggleMicrophone = onToggleMicrophone,
                        onEnableCamera = onEnableCamera,
                        onSelectAudioOutput = { showAudioDevices = true },
                        onHangUp = onHangUp,
                    )
                },
                onMinimize = onMinimize,
                onPickAudio = { showAudioDevices = true },
                canPickAudio = audioDevices.isNotEmpty(),
                onToggleStats = onToggleStats,
                canToggleStats = showStats || state.peerTileId != null,
            )
        }
    }
    if (showAudioDevices && audioDevices.isNotEmpty()) {
        PhoneAudioDevicePicker(
            devices = audioDevices,
            selectedDevice = route,
            onSelect = onSelectAudioDevice,
            onDismiss = { showAudioDevices = false },
        )
    }
}

@Composable
private fun PhoneCallLayout(
    isLandscape: Boolean,
    viewportHeight: Dp,
    audioOutput: String?,
    avatar: @Composable (Dp) -> Unit,
    details: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    onMinimize: () -> Unit,
    onPickAudio: () -> Unit,
    canPickAudio: Boolean,
    onToggleStats: () -> Unit,
    canToggleStats: Boolean,
) {
    val scroll = rememberScrollState()
    // Keep controls reachable on a normal portrait screen and scrollable on a short one.
    val pinControls = !isLandscape && viewportHeight >= 480.dp
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PhoneCallButton(
                icon = CompoundIcons.ChevronDown(),
                label = stringResource(CommonStrings.action_minimize),
                onClick = onMinimize,
            )
            Row(
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    .clickable(enabled = canPickAudio, onClick = onPickAudio)
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = audioOutput ?: stringResource(CommonStrings.common_voice_call),
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = ElementTheme.colors.textSecondary,
                )
                if (canPickAudio) {
                    Icon(
                        imageVector = CompoundIcons.ChevronDown(),
                        contentDescription = null,
                        tint = ElementTheme.colors.iconSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Box {
                var expanded by rememberSaveable { mutableStateOf(false) }
                PhoneCallButton(
                    icon = CompoundIcons.OverflowHorizontal(),
                    label = stringResource(R.string.a11y_native_phone_call_options_android),
                    onClick = { expanded = true },
                )
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.a11y_native_phone_call_audio_output_android)) },
                        enabled = canPickAudio,
                        onClick = {
                            expanded = false
                            onPickAudio()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.a11y_native_call_toggle_stats_android)) },
                        enabled = canToggleStats,
                        onClick = {
                            expanded = false
                            onToggleStats()
                        },
                    )
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (isLandscape) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { avatar(104.dp) }
                    Column(
                        modifier = Modifier.weight(1.7f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        details()
                        controls()
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                ) {
                    avatar(144.dp)
                    details()
                    if (!pinControls) controls()
                }
            }
        }
        if (pinControls) {
            Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                controls()
            }
        }
    }
}

@Composable
private fun CallAudioDevice.outputLabel(): String {
    if (!type.isBuiltIn && !productName.isNullOrBlank()) return productName.orEmpty()
    return stringResource(
        when (type) {
            CallAudioDeviceType.EARPIECE -> R.string.screen_native_phone_call_earpiece_android
            CallAudioDeviceType.SPEAKER -> R.string.screen_native_phone_call_speaker_android
            CallAudioDeviceType.BLUETOOTH -> R.string.screen_native_phone_call_bluetooth_android
            else -> R.string.screen_native_phone_call_headset_android
        }
    )
}

@Composable
private fun PhoneCallDock(
    isMicrophoneMuted: Boolean,
    microphoneAvailable: Boolean,
    canEnableCamera: Boolean,
    audioOutput: CallAudioDevice?,
    outputLabel: String?,
    canSelectAudioOutput: Boolean,
    onToggleMicrophone: () -> Unit,
    onEnableCamera: () -> Unit,
    onSelectAudioOutput: () -> Unit,
    onHangUp: () -> Unit,
) {
    val shape = RoundedCornerShape(32.dp)
    val surface = ElementTheme.colors.bgSubtlePrimary
    FlowRow(
        modifier = Modifier
            .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0.96f), surface.copy(alpha = 0.82f))), shape)
            .border(1.dp, ElementTheme.colors.textPrimary.copy(alpha = 0.12f), shape)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PhoneCallDockButton(
            icon = when (audioOutput?.type) {
                null, CallAudioDeviceType.EARPIECE -> CompoundIcons.VoiceCall()
                CallAudioDeviceType.SPEAKER -> CompoundIcons.VolumeOn()
                CallAudioDeviceType.BLUETOOTH -> ElementCallTheme.icons.bluetooth
                else -> CompoundIcons.HeadphonesSolid()
            },
            label = stringResource(R.string.a11y_native_phone_call_audio_output_android),
            caption = stringResource(R.string.screen_native_phone_call_audio_android),
            currentValue = outputLabel,
            isSelected = audioOutput != null && audioOutput.type != CallAudioDeviceType.EARPIECE,
            enabled = canSelectAudioOutput,
            onClick = onSelectAudioOutput,
        )
        PhoneCallDockButton(
            icon = CompoundIcons.VideoCallOff(),
            label = stringResource(R.string.a11y_native_phone_call_enable_camera_android),
            caption = stringResource(R.string.screen_native_phone_call_camera_android),
            enabled = canEnableCamera,
            onClick = onEnableCamera,
        )
        PhoneCallDockButton(
            icon = if (isMicrophoneMuted) CompoundIcons.MicOff() else CompoundIcons.MicOn(),
            label = stringResource(if (isMicrophoneMuted) CommonStrings.common_unmute else CommonStrings.common_mute),
            caption = stringResource(R.string.screen_native_phone_call_microphone_android),
            enabled = microphoneAvailable,
            onClick = onToggleMicrophone,
            isSelected = isMicrophoneMuted,
        )
        PhoneCallDockButton(
            icon = CompoundIcons.EndCall(),
            label = stringResource(R.string.a11y_native_phone_call_end_android),
            caption = stringResource(R.string.screen_native_phone_call_hang_up_android),
            isDestructive = true,
            onClick = onHangUp,
        )
    }
}

@Composable
private fun PhoneCallDockButton(
    icon: ImageVector,
    label: String,
    caption: String,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    isSelected: Boolean = false,
    currentValue: String? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.widthIn(min = 64.dp, max = 88.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PhoneCallButton(
            icon = icon,
            label = label,
            enabled = enabled,
            isDestructive = isDestructive,
            isSelected = isSelected,
            currentValue = currentValue,
            onClick = onClick,
        )
        Text(
            text = caption,
            modifier = Modifier.clearAndSetSemantics {},
            color = ElementTheme.colors.textSecondary,
            style = ElementTheme.typography.fontBodyXsRegular,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun VideoRingingContent(state: NativePhoneCallState) {
    val accent = ElementTheme.colors.iconInfoPrimary
    val identity = if (state.displayName.isNullOrBlank()) state.copy(displayName = stringResource(CommonStrings.action_video_call)) else state
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CallBackground(peerId = state.peerId, accent = accent, isRinging = true)
        val compact = maxHeight < 720.dp
        val showAvatar = maxHeight >= 480.dp
        // Leave the bottom corner to the movable camera preview.
        Column(
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = if (compact) 64.dp else 144.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 20.dp),
        ) {
            if (showAvatar) PhoneCallAvatar(identity, accent, if (compact) 96.dp else 144.dp)
            PhoneCallDetails(identity, accent, showStats = false, onToggleStats = {})
        }
    }
}

@Composable
private fun PhoneCallAvatar(state: NativePhoneCallState, accent: Color, avatarSize: Dp) {
    val displayName = state.displayName ?: stringResource(CommonStrings.common_voice_call)
    Box(modifier = Modifier.size(avatarSize + 48.dp), contentAlignment = Alignment.Center) {
        PhoneAvatarHalo(avatarSize, if (state.status == NativePhoneCallStatus.Connected) state.peerAudioLevel else 0f, accent)
        Avatar(
            avatarData = AvatarData(
                id = state.peerId.orEmpty(),
                name = displayName,
                url = state.avatarUrl,
                size = AvatarSize.IncomingCall,
            ),
            avatarType = AvatarType.User,
            forcedAvatarSize = avatarSize,
        )
    }
}

@Composable
internal fun PhoneAvatarHalo(avatarSize: Dp, audioLevel: Float, accent: Color) {
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val level = if (motion?.scaleFactor == 0f) 0f else (audioLevel * 16).toInt() / 16f
    val voice = animateFloatAsState(level, tween(110), label = "Voice attack")
    val tail = animateFloatAsState(level, tween(340), label = "Voice falloff")
    val secondary = ElementTheme.colors.iconInfoPrimary
    val scaleFactor = minOf(1f, avatarSize / 96.dp)
    Spacer(
        Modifier.size(avatarSize + 48.dp * scaleFactor).drawWithCache {
                val radius = size.minDimension / 2f
                if (radius <= 0f) return@drawWithCache onDrawBehind {}
                val portrait = avatarSize.toPx() / 2f
                val glow = Brush.radialGradient(
                    0f to accent,
                    0.72f to accent.copy(alpha = 0.48f),
                    1f to accent.copy(alpha = 0f),
                    radius = radius,
                )
                val rim = Brush.linearGradient(listOf(secondary, accent, secondary))
                val unit = 1.dp.toPx() * scaleFactor
                onDrawBehind {
                    val peak = voice.value
                    val sustain = tail.value
                    drawCircle(glow, radius, alpha = 0.32f + 0.68f * sustain)
                    // Opposing lobes follow different envelopes; the portrait itself stays still.
                    scale(1f + 0.07f * sustain, 1f + 0.04f * peak) {
                        drawCircle(
                            brush = rim,
                            radius = portrait + unit * (3f + 8f * sustain),
                            center = center + Offset(-4f, 3f) * (unit * sustain),
                            alpha = 0.15f + 0.22f * sustain,
                        )
                    }
                    drawCircle(
                        brush = rim,
                        radius = portrait + unit * (1f + 7f * peak),
                        center = center + Offset(3f, -3f) * (unit * peak),
                        alpha = 0.44f + 0.36f * peak,
                    )
                }
            }
    )
}

@Composable
private fun PhoneCallDetails(state: NativePhoneCallState, accent: Color, showStats: Boolean, onToggleStats: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val displayName = state.displayName ?: stringResource(CommonStrings.common_voice_call)
        Text(
            text = displayName,
            style = ElementTheme.typography.fontHeadingMdBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        state.peerId?.takeUnless { it == displayName }?.let { peerId ->
            Text(
                text = peerId,
                color = ElementTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Crossfade(
            targetState = state.status to state.connectedAtElapsedMs,
            animationSpec = tween(180),
            label = "Call status",
        ) { (phase, connectedAt) ->
            val label = when (phase) {
                NativePhoneCallStatus.Calling -> R.string.screen_native_phone_call_calling_android
                NativePhoneCallStatus.WaitingForAnswer -> R.string.screen_native_phone_call_waiting_android
                NativePhoneCallStatus.Connecting -> R.string.screen_native_phone_call_connecting_android
                NativePhoneCallStatus.Connected -> when (state.reception) {
                    PhoneReception.Waiting -> R.string.screen_native_phone_call_waiting_audio_android
                    PhoneReception.Muted -> R.string.screen_native_phone_call_peer_muted_android
                    PhoneReception.Stalled -> R.string.screen_native_phone_call_audio_stalled_android
                    PhoneReception.Receiving -> R.string.screen_native_phone_call_connected_android
                }
                NativePhoneCallStatus.Reconnecting -> R.string.screen_native_phone_call_reconnecting_android
            }
            FlowRow(
                modifier = Modifier.background(ElementTheme.colors.bgSubtlePrimary, RoundedCornerShape(percent = 50))
                    .then(
                        if (phase == NativePhoneCallStatus.Connected && (state.peerTileId != null || showStats)) {
                            Modifier.clickable(onClickLabel = stringResource(R.string.a11y_native_call_toggle_stats_android), onClick = onToggleStats)
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(6.dp).background(accent, RoundedCornerShape(percent = 50)))
                val status = stringResource(label)
                val timerOnly = phase == NativePhoneCallStatus.Connected && connectedAt != null && state.reception == PhoneReception.Receiving
                if (!timerOnly) PhoneCallStatusLabel(status)
                if (connectedAt != null && (timerOnly || phase == NativePhoneCallStatus.Reconnecting || state.reception == PhoneReception.Muted)) {
                    Text(
                        text = rememberElapsedCallTime(connectedAt),
                        modifier = if (timerOnly) Modifier.semantics { stateDescription = status } else Modifier,
                        style = ElementTheme.typography.fontBodyMdMedium,
                        color = if (timerOnly) ElementTheme.colors.textPrimary else ElementTheme.colors.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (state.isServerUnreachable) {
            Text(
                text = stringResource(R.string.screen_native_phone_call_server_unreachable_android),
                color = ElementTheme.colors.iconWarningPrimary,
                textAlign = TextAlign.Center,
            )
        }
        if (showStats && (state.peerTileId != null || state.audioStats != null)) {
            val sample = state.audioStats
            val percent = state.lossPercent
            Text(
                text = if (sample != null && percent != null) {
                    stringResource(R.string.screen_native_phone_call_stats_android, sample.jitterMs, percent)
                } else {
                    stringResource(R.string.screen_native_phone_call_stats_pending_android)
                },
                color = ElementTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PhoneCallStatusLabel(label: String) {
    val activity = LocalActivity.current as? ComponentActivity
    val text = if (activity != null && label.endsWith('…') && !LocalInspectionMode.current) {
        val dots by produceState(3, activity, label) {
            val motion = currentCoroutineContext()[MotionDurationScale]
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { motion?.scaleFactor != 0f }.collectLatest { enabled ->
                    value = 3
                    while (enabled) {
                        delay(400L)
                        value = value % 3 + 1
                    }
                }
            }
        }
        // Keep the text width fixed so neither the status nor the adjacent timer moves.
        buildAnnotatedString {
            append(label.dropLast(1))
            append(".".repeat(dots))
            withStyle(SpanStyle(color = Color.Transparent)) { append(".".repeat(3 - dots)) }
        }
    } else {
        AnnotatedString(label)
    }
    Text(
        text = text,
        modifier = Modifier.clearAndSetSemantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = label
        },
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun rememberElapsedCallTime(connectedAtElapsedMs: Long): String {
    if (LocalInspectionMode.current) return DateUtils.formatElapsedTime(0L)
    fun elapsedSeconds() = (SystemClock.elapsedRealtime() - connectedAtElapsedMs).coerceAtLeast(0L) / 1000L

    val activity = LocalActivity.current as? ComponentActivity
    val seconds by produceState(elapsedSeconds(), connectedAtElapsedMs, activity) {
        activity?.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = elapsedSeconds()
                delay(1000L)
            }
        }
    }
    return DateUtils.formatElapsedTime(seconds)
}

@Composable
private fun PhoneCallButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    isSelected: Boolean = false,
    currentValue: String? = null,
) {
    val view = LocalView.current
    FilledIconButton(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
        enabled = enabled,
        modifier = Modifier.size(52.dp).semantics {
            if (currentValue != null) stateDescription = currentValue
        },
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = when {
                isDestructive -> ElementTheme.colors.bgCriticalPrimary
                isSelected -> ElementTheme.colors.bgAccentSelected
                else -> ElementTheme.colors.bgActionSecondaryRest
            },
            contentColor = if (isDestructive) ElementTheme.colors.iconOnSolidPrimary else ElementTheme.colors.iconPrimary,
        ),
    ) {
        Icon(imageVector = icon, contentDescription = label)
    }
}
