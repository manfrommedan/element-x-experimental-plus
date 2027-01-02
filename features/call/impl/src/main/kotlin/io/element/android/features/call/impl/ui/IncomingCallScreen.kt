/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.call.impl.R
import io.element.android.features.call.impl.notifications.CallNotificationData
import io.element.android.libraries.designsystem.background.CallBackground
import io.element.android.libraries.designsystem.background.OnboardingBackground
import io.element.android.libraries.designsystem.components.avatar.Avatar
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings

/**
 * Ref: https://www.figma.com/design/0MMNu7cTOzLOlWb7ctTkv3/Element-X?node-id=16501-5740
 */
@Composable
internal fun IncomingCallScreen(
    notificationData: CallNotificationData,
    onAnswer: (CallNotificationData) -> Unit,
    onCancel: () -> Unit,
    onAnswerWithoutCamera: ((CallNotificationData) -> Unit)?,
    phoneStyleIncomingCall: Boolean = false,
    nativePlus: Boolean = false,
) {
    if (nativePlus) {
        CallBackground(peerId = notificationData.senderId.value, accent = ElementTheme.colors.bgAccentRest, isRinging = true)
    } else {
        OnboardingBackground()
    }
    val compact = nativePlus && LocalConfiguration.current.screenHeightDp < 500
    Column(
        modifier = Modifier.fillMaxSize().then(if (nativePlus) Modifier.safeDrawingPadding() else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f)
                .then(if (nativePlus) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 20.dp)
                .padding(top = if (nativePlus) 12.dp else 124.dp),
            verticalArrangement = if (nativePlus) Arrangement.Center else Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Avatar(
                avatarData = AvatarData(
                    id = notificationData.senderId.value,
                    name = notificationData.senderName,
                    url = notificationData.avatarUrl,
                    size = AvatarSize.IncomingCall,
                ),
                avatarType = AvatarType.User,
                forcedAvatarSize = if (compact) 64.dp else null,
            )
            Spacer(modifier = Modifier.height(if (compact) 8.dp else 24.dp))
            Text(
                text = notificationData.senderName ?: notificationData.senderId.value,
                style = ElementTheme.typography.fontHeadingMdBold,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            val subtitleRes = if (phoneStyleIncomingCall) {
                if (notificationData.audioOnly) {
                    R.string.screen_incoming_call_subtitle_audio_android
                } else {
                    R.string.screen_incoming_call_subtitle_video_android
                }
            } else {
                R.string.screen_incoming_call_subtitle_android
            }
            Text(
                text = stringResource(subtitleRes),
                style = ElementTheme.typography.fontBodyLgRegular,
                color = ElementTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        val privateAnswer = onAnswerWithoutCamera?.takeIf { phoneStyleIncomingCall && !notificationData.audioOnly }
        if (nativePlus && privateAnswer != null) {
            BoxWithConstraints(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = if (compact) 8.dp else 24.dp)) {
                val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale > 1.35f
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (stacked) {
                        AnswerWithoutCameraButton(onClick = { privateAnswer(notificationData) })
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        val action = Modifier.weight(1f)
                        val size = if (compact || stacked) 52.dp else 64.dp
                        ActionButton(
                                size = size,
                                onClick = onCancel,
                                icon = CompoundIcons.EndCall(),
                                title = stringResource(CommonStrings.action_reject),
                                backgroundColor = ElementTheme.colors.iconCriticalPrimary,
                                borderColor = ElementTheme.colors.borderCriticalSubtle,
                            modifier = action,
                        )
                        if (!stacked) {
                            ActionButton(
                                size = size,
                                onClick = { privateAnswer(notificationData) },
                                icon = CompoundIcons.VoiceCallSolid(),
                                title = stringResource(R.string.screen_incoming_call_no_camera_android),
                                backgroundColor = ElementTheme.colors.bgActionSecondaryRest,
                                borderColor = ElementTheme.colors.textSecondary,
                                iconColor = ElementTheme.colors.iconPrimary,
                                contentDescription = stringResource(R.string.screen_incoming_call_answer_without_camera_android),
                                modifier = action,
                            )
                        }
                        ActionButton(
                            size = size,
                            onClick = { onAnswer(notificationData) },
                            icon = CompoundIcons.VideoCallSolid(),
                            title = stringResource(R.string.screen_incoming_call_with_camera_android),
                            backgroundColor = ElementTheme.colors.iconSuccessPrimary,
                            borderColor = ElementTheme.colors.borderSuccessSubtle,
                            modifier = action,
                        )
                    }
                }
            }
            return@Column
        }
        if (phoneStyleIncomingCall && !notificationData.audioOnly && onAnswerWithoutCamera != null) {
            AnswerWithoutCameraButton(
                onClick = { onAnswerWithoutCamera(notificationData) },
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
        Row(
            modifier = Modifier.padding(bottom = if (compact) 8.dp else 64.dp),
            horizontalArrangement = Arrangement.spacedBy(if (nativePlus) 24.dp else 48.dp),
        ) {
            ActionButton(
                size = 64.dp,
                onClick = { onAnswer(notificationData) },
                icon = if (notificationData.audioOnly) CompoundIcons.VoiceCallSolid() else CompoundIcons.VideoCallSolid(),
                title = stringResource(CommonStrings.action_accept),
                backgroundColor = ElementTheme.colors.iconSuccessPrimary,
                borderColor = ElementTheme.colors.borderSuccessSubtle
            )
            ActionButton(
                size = 64.dp,
                onClick = onCancel,
                icon = CompoundIcons.EndCall(),
                title = stringResource(CommonStrings.action_reject),
                backgroundColor = ElementTheme.colors.iconCriticalPrimary,
                borderColor = ElementTheme.colors.borderCriticalSubtle
            )
        }
    }
}

@Composable
private fun AnswerWithoutCameraButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(ElementTheme.colors.bgActionSecondaryRest)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            imageVector = CompoundIcons.VideoCallDeclinedSolid(),
            contentDescription = null,
            tint = ElementTheme.colors.iconPrimary,
        )
        Text(
            text = stringResource(R.string.screen_incoming_call_answer_without_camera_android),
            style = ElementTheme.typography.fontBodyMdMedium,
            color = ElementTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun ActionButton(
    size: Dp,
    onClick: () -> Unit,
    icon: ImageVector,
    title: String,
    backgroundColor: Color,
    borderColor: Color,
    contentDescription: String? = title,
    borderSize: Dp = 1.33.dp,
    modifier: Modifier = Modifier.width(120.dp),
    iconColor: Color = ElementTheme.colors.iconOnSolidPrimary,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FilledIconButton(
            modifier = Modifier
                .size(size + borderSize)
                .border(borderSize, borderColor, CircleShape),
            onClick = onClick,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = backgroundColor,
                contentColor = iconColor,
            )
        ) {
            Icon(
                modifier = Modifier.size(32.dp),
                imageVector = icon,
                contentDescription = contentDescription
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            textAlign = TextAlign.Center,
            style = ElementTheme.typography.fontBodyLgMedium,
            color = ElementTheme.colors.textPrimary,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal data class IncomingCallScenario(val data: CallNotificationData, val nativePlus: Boolean)

internal class IncomingCallScenarioPreviewParam : PreviewParameterProvider<IncomingCallScenario> {
    override val values = sequenceOf(false, true).flatMap { nativePlus ->
        CallNotificationDataPreviewParam().values.map { IncomingCallScenario(it, nativePlus) }
    }
}

@PreviewsDayNight
@Composable
internal fun IncomingCallScreenPreview(
    @PreviewParameter(IncomingCallScenarioPreviewParam::class) scenario: IncomingCallScenario,
) = ElementPreview {
    IncomingCallScreen(
        notificationData = scenario.data,
        onAnswer = {},
        onCancel = {},
        onAnswerWithoutCamera = if (scenario.nativePlus) ({ _ -> }) else null,
        phoneStyleIncomingCall = scenario.nativePlus,
        nativePlus = scenario.nativePlus,
    )
}
