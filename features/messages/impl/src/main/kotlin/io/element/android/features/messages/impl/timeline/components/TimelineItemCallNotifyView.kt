/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.call.api.CallSummary
import io.element.android.features.call.api.CallSummaryStore
import io.element.android.features.messages.impl.timeline.TimelineRoomInfo
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.aTimelineItemReadReceipts
import io.element.android.features.messages.impl.timeline.aTimelineRoomInfo
import io.element.android.features.messages.impl.timeline.components.receipt.ReadReceiptViewState
import io.element.android.features.messages.impl.timeline.components.receipt.TimelineItemReadReceiptView
import io.element.android.features.messages.impl.timeline.components.receipt.aReadReceiptData
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.RtcNotificationState
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemRtcNotificationContent
import io.element.android.libraries.designsystem.components.avatar.Avatar
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.modifiers.onKeyboardContextMenuAction
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.text.toDp
import io.element.android.libraries.matrix.api.notification.CallIntent
import io.element.android.libraries.ui.strings.CommonStrings

internal val LocalCallSummaryStore = staticCompositionLocalOf<CallSummaryStore?> { null }

@Composable
internal fun TimelineItemCallNotifyView(
    timelineRoomInfo: TimelineRoomInfo,
    event: TimelineItem.Event,
    content: TimelineItemRtcNotificationContent,
    state: RtcNotificationState.Tombstoned,
    isLastOutgoingMessage: Boolean,
    onLongClick: (TimelineItem.Event) -> Unit,
    onReadReceiptsClick: (TimelineItem.Event) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                .border(1.dp, ElementTheme.colors.borderInteractiveSecondary, RoundedCornerShape(8.dp))
                .combinedClickable(
                    enabled = true,
                    onClick = {},
                    onLongClick = { onLongClick(event) },
                    onLongClickLabel = stringResource(CommonStrings.action_open_context_menu),
                )
                .onKeyboardContextMenuAction { onLongClick(event) }
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val phoneVoiceLayoutEnabled = LocalPhoneVoiceLayoutEnabled.current
            val isAudio = content.callIntent == CallIntent.AUDIO
            val baseLabel = getTextRes(timelineRoomInfo, state)
            val summaryStore = LocalCallSummaryStore.current
            val eventId = event.eventId
            val summary = if (summaryStore != null && eventId != null) {
                produceState<CallSummary?>(null, eventId, summaryStore) {
                    summaryStore.observe(eventId).collect { value = it }
                }.value
            } else {
                null
            }
            val labelRes = when (summary) {
                CallSummary.NoAnswer -> CommonStrings.common_call_no_answer
                is CallSummary.Connected -> CommonStrings.common_call_duration
                null -> if (phoneVoiceLayoutEnabled && isAudio && baseLabel == CommonStrings.common_call_started) {
                    CommonStrings.common_voice_call
                } else {
                    baseLabel
                }
            }
            val labelText = if (summary is CallSummary.Connected) {
                stringResource(labelRes, formatCallDuration(summary.durationSeconds))
            } else {
                stringResource(labelRes)
            }
            if (phoneVoiceLayoutEnabled) {
                Avatar(
                    avatarData = event.senderAvatar,
                    avatarType = AvatarType.User,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = event.safeSenderName,
                        style = ElementTheme.typography.fontBodyLgMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            modifier = Modifier.size(20.sp.toDp()),
                            imageVector = getIcon(timelineRoomInfo, content),
                            contentDescription = null,
                            tint = ElementTheme.colors.iconSecondary,
                        )
                        Text(
                            text = labelText,
                            style = ElementTheme.typography.fontBodyMdRegular,
                            color = ElementTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Icon(
                    modifier = Modifier.size(20.sp.toDp()),
                    imageVector = getIcon(timelineRoomInfo, content),
                    contentDescription = null,
                    tint = ElementTheme.colors.iconSecondary,
                )
                Text(
                    modifier = Modifier.weight(1f),
                    text = labelText,
                    style = ElementTheme.typography.fontBodyMdRegular,
                    color = ElementTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = event.sentTime,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ElementTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        TimelineItemReadReceiptView(
            state = ReadReceiptViewState(
                sendState = event.localSendState,
                isLastOutgoingMessage = isLastOutgoingMessage,
                renderReadReceipts = timelineRoomInfo.renderReadReceipts,
                knownReceipts = event.readReceiptState.receipts,
            ),
            onReadReceiptsClick = { onReadReceiptsClick(event) },
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@StringRes
private fun getTextRes(
    timelineRoomInfo: TimelineRoomInfo,
    state: RtcNotificationState.Tombstoned
): Int = if (timelineRoomInfo.isDm) {
    when (state) {
        is RtcNotificationState.Declined -> {
            if (state.byMe) CommonStrings.common_call_you_declined else CommonStrings.common_call_declined
        }
        else -> CommonStrings.common_call_started
    }
} else {
    // In Rooms, do not show declined info.
    CommonStrings.common_call_started
}

private fun formatCallDuration(durationSeconds: Long): String {
    val hours = durationSeconds / 3600
    val minutes = (durationSeconds % 3600) / 60
    val seconds = durationSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun getIcon(
    timelineRoomInfo: TimelineRoomInfo,
    content: TimelineItemRtcNotificationContent
): ImageVector {
    val showAsDeclined = timelineRoomInfo.isDm && content.state is RtcNotificationState.Declined
    val icon = if (showAsDeclined) {
        if (content.callIntent == CallIntent.AUDIO) CompoundIcons.VoiceCallDeclinedSolid() else CompoundIcons.VideoCallDeclinedSolid()
    } else {
        if (content.callIntent == CallIntent.AUDIO) CompoundIcons.VoiceCallSolid() else CompoundIcons.VideoCallSolid()
    }
    return icon
}

@PreviewsDayNight
@Composable
internal fun TimelineItemCallNotifyViewPreview() = ElementPreview {
    val readReceiptState = mutableListOf(
        aTimelineItemReadReceipts(
            receipts = List(3) { aReadReceiptData(it) },
        )
    )
    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        listOf(false, true).forEach { isDm ->
            listOf(CallIntent.AUDIO, CallIntent.VIDEO).forEach { callIntent ->
                listOf(
                    RtcNotificationState.Started,
                    RtcNotificationState.Declined(byMe = false),
                    RtcNotificationState.Declined(byMe = true),
                ).forEach { state ->
                    val content = TimelineItemRtcNotificationContent(callIntent, state)
                    TimelineItemCallNotifyView(
                        timelineRoomInfo = aTimelineRoomInfo(isDm = isDm),
                        event = aTimelineItemEvent(
                            content = content,
                            // Only display read receipts for the first item
                            readReceiptState = readReceiptState.removeFirstOrNull() ?: aTimelineItemReadReceipts(),
                        ),
                        content = content,
                        state,
                        isLastOutgoingMessage = false,
                        onLongClick = {},
                        onReadReceiptsClick = {},
                    )
                }
            }
        }
    }
}
