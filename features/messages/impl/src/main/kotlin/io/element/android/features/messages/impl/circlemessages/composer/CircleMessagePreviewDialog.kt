/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.circlemessages.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.circlerecorder.api.CircleRecorderState
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
internal fun CircleMessagePreviewDialog(
    recording: CircleRecorderState.Finished,
    caption: String,
    onCaptionChange: (String) -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(recording.file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(recording.file.toURI().toString()))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    val captionState = rememberTextFieldState(caption)
    LaunchedEffect(captionState, onCaptionChange) {
        snapshotFlow { captionState.text.toString() }.collect(onCaptionChange)
    }
    AlertDialog(
        onDismissRequest = onDelete,
        title = { Text(stringResource(CommonStrings.screen_room_circle_message)) },
        text = {
            Column {
                if (LocalInspectionMode.current) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(ElementTheme.colors.bgSubtlePrimary),
                    )
                } else {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                useController = true
                                this.player = player
                            }
                        },
                    )
                }
                TextField(
                    state = captionState,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(CommonStrings.action_add_caption),
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSend) {
                Text(stringResource(CommonStrings.action_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) {
                Text(stringResource(CommonStrings.action_delete))
            }
        },
    )
}

@PreviewsDayNight
@Composable
internal fun CircleMessagePreviewDialogPreview() = ElementPreview {
    CircleMessagePreviewDialog(
        recording = CircleRecorderState.Finished(
            file = java.io.File("preview.mp4"),
            mimeType = "video/mp4",
            duration = kotlin.time.Duration.ZERO,
        ),
        caption = "",
        onCaptionChange = {},
        onSend = {},
        onDelete = {},
    )
}
