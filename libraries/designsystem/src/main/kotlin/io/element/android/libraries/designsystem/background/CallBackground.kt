/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.background

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalInspectionMode
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.colors.AvatarColorsProvider

/** A slow pulse until pickup, then only the other person's voice moves the light. */
@Composable
fun CallBackground(
    peerId: String?,
    accent: Color,
    isRinging: Boolean,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
) {
    val peer = peerId?.let { AvatarColorsProvider.provide(it).foreground } ?: accent
    val motion = if (isRinging && !LocalInspectionMode.current) {
        rememberInfiniteTransition(label = "Call pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
            label = "Ringing",
        )
    } else {
        animateFloatAsState(audioLevel, tween(240), label = "Voice glow")
    }
    Spacer(
        modifier.fillMaxSize().background(ElementTheme.colors.bgCanvasDefault).drawWithCache {
            val radius = size.maxDimension
            if (radius <= 0f) return@drawWithCache onDrawBehind {}
            val first = Offset(size.width * 0.24f, size.height * 0.30f)
            val second = Offset(size.width * 0.83f, size.height * 0.70f)
            val primary = Brush.radialGradient(listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0f)), first, radius * 0.73f)
            val secondary = Brush.radialGradient(listOf(peer.copy(alpha = 0.26f), peer.copy(alpha = 0f)), second, radius * 0.55f)
            onDrawBehind {
                val progress = motion.value
                val drift = size.minDimension * 0.12f * progress
                translate(drift, drift) { drawCircle(primary, radius * 0.73f, first, alpha = 0.78f + 0.22f * progress) }
                translate(-drift, -drift) { drawCircle(secondary, radius * 0.55f, second, alpha = 0.7f + 0.3f * progress) }
            }
        }
    )
}
