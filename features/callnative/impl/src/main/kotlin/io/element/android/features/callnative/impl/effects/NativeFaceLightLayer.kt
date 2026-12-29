/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.callnative.impl.R
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconToggleButton

internal fun ElementCallSnapshot.supportsFaceLight(isFloating: Boolean): Boolean {
    val phase = connection
    val canPreview = phase == ElementCallConnection.Connected || phase is ElementCallConnection.Lobby && !phase.isLoading
    return canPreview &&
        isMaximized && !isFloating && isCameraPermissionGranted && isCameraEnabled && isFrontCamera
}

@Composable
internal fun NativeFaceLightLayer(
    isAvailable: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var enabled by rememberSaveable { mutableStateOf(false) }
    NativeFaceLightContent(isAvailable, enabled, { enabled = it }, modifier, content)
}

@Composable
private fun NativeFaceLightContent(
    isAvailable: Boolean,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        content()
        if (isAvailable) {
            // This emits light from the display, like the web effect. It neither reads nor
            // modifies camera frames, and the layer does not intercept gestures on video.
            if (enabled) Spacer(Modifier.matchParentSize().faceLightEdge())
            Box(modifier = Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 8.dp)) {
                IconToggleButton(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    colors = IconButtonDefaults.iconToggleButtonColors(
                        containerColor = ElementTheme.colors.bgSubtlePrimary,
                        contentColor = ElementTheme.colors.iconPrimary,
                        checkedContainerColor = ElementTheme.colors.bgAccentRest,
                        checkedContentColor = ElementTheme.colors.iconOnSolidPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = CompoundIcons.SpotlightView(),
                        contentDescription = stringResource(R.string.a11y_native_call_face_light_android),
                    )
                }
            }
        }
    }
}

private fun Modifier.faceLightEdge(): Modifier = drawWithCache {
    val depth = (minOf(size.width, size.height) * 0.26f).coerceIn(1f, 104.dp.toPx())
    val right = size.width - depth
    val bottom = size.height - depth
    // Warm white, not a theme accent: this colour physically illuminates the caller.
    val warmWhite = Color(0xFFFFF5E9)
    val stops = arrayOf(0f to warmWhite, 0.16f to warmWhite.copy(alpha = 0.88f), 1f to warmWhite.copy(alpha = 0f))
    val leftBrush = Brush.horizontalGradient(*stops, endX = depth)
    val rightBrush = Brush.horizontalGradient(*stops, startX = size.width, endX = right)
    val topBrush = Brush.verticalGradient(*stops, endY = depth)
    val bottomBrush = Brush.verticalGradient(*stops, startY = size.height, endY = bottom)
    onDrawBehind {
        drawRect(leftBrush, size = Size(depth, size.height))
        drawRect(rightBrush, topLeft = Offset(right, 0f), size = Size(depth, size.height))
        drawRect(topBrush, size = Size(size.width, depth))
        drawRect(bottomBrush, topLeft = Offset(0f, bottom), size = Size(size.width, depth))
    }
}

internal class NativeFaceLightPreviewProvider : PreviewParameterProvider<Boolean> {
    override val values = sequenceOf(false, true)
}

@PreviewsDayNight
@Composable
internal fun NativeFaceLightContentPreview(@PreviewParameter(NativeFaceLightPreviewProvider::class) enabled: Boolean) {
    ElementPreview(fillMaxSize = true) {
        NativeFaceLightContent(
            isAvailable = true,
            enabled = enabled,
            onEnabledChange = {},
            modifier = Modifier,
            content = {},
        )
    }
}
