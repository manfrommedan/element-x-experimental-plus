/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.circlemessages.composer

import android.view.LayoutInflater
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.messages.impl.R
import io.element.android.libraries.circlerecorder.api.CircleRecorderState
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun CircleMessagePreviewDialog(
    recording: CircleRecorderState.Finished,
    onSend: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val inspectionMode = LocalInspectionMode.current
    val player = remember(recording.file, inspectionMode) {
        if (inspectionMode) return@remember null
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(recording.file.toURI().toString()))
            prepare()
            playWhenReady = true
        }
    }
    var isPlaying by remember { mutableStateOf(player?.isPlaying == true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) {
                isPlaying = value
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player?.pause()
        }
        player?.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            player?.removeListener(listener)
            player?.release()
        }
    }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (isActive) {
            if (player != null) {
                progress = (player.currentPosition.toFloat() / player.duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
            }
            delay(100)
        }
    }
    val playbackDescription = stringResource(if (isPlaying) CommonStrings.a11y_pause else CommonStrings.a11y_play)
    AlertDialog(
        onDismissRequest = onDelete,
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(CircleShape)
                    .background(ElementTheme.colors.bgSubtlePrimary)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = playbackDescription,
                    ) {
                        player?.let { currentPlayer ->
                            when (previewPlaybackAction(currentPlayer.isPlaying, currentPlayer.playbackState)) {
                                PreviewPlaybackAction.Pause -> currentPlayer.pause()
                                PreviewPlaybackAction.Play -> currentPlayer.play()
                                PreviewPlaybackAction.Replay -> {
                                    currentPlayer.seekToDefaultPosition()
                                    currentPlayer.play()
                                }
                            }
                        }
                    }
                    .semantics { contentDescription = playbackDescription },
            ) {
                if (!inspectionMode) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            (LayoutInflater.from(viewContext).inflate(R.layout.view_circle_player, null) as PlayerView).apply {
                                this.player = player
                            }
                        },
                        update = { playerView -> playerView.player = player },
                    )
                }
                val progressColor = ElementTheme.colors.iconAccentTertiary
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 2.dp.toPx()
                    drawArc(
                        color = progressColor,
                        startAngle = -90f,
                        sweepAngle = progress * 360f,
                        useCenter = false,
                        topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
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

internal enum class PreviewPlaybackAction { Pause, Play, Replay }

internal fun previewPlaybackAction(isPlaying: Boolean, playbackState: Int): PreviewPlaybackAction = when {
    isPlaying -> PreviewPlaybackAction.Pause
    playbackState == Player.STATE_ENDED -> PreviewPlaybackAction.Replay
    else -> PreviewPlaybackAction.Play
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
        onSend = {},
        onDelete = {},
    )
}
