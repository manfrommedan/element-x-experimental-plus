/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.textcomposer.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.utils.time.formatShort
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun CircleMessageRecording(
    remainingSeconds: Int,
    modifier: Modifier = Modifier,
) {
    val elapsedSeconds = (60 - remainingSeconds).coerceIn(0, 60)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = ElementTheme.colors.bgSubtleSecondary,
                shape = MaterialTheme.shapes.medium,
            )
            .padding(start = 12.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RedRecordingDot()
        Spacer(Modifier.size(8.dp))
        Text(
            text = "${elapsedSeconds.seconds.formatShort()} / 1:00",
            color = ElementTheme.colors.textSecondary,
            style = ElementTheme.typography.fontBodySmMedium,
        )
        Spacer(Modifier.size(20.dp))
        LinearProgressIndicator(
            progress = { elapsedSeconds / 60f },
            modifier = Modifier.weight(1f),
            color = ElementTheme.colors.iconAccentTertiary,
            trackColor = ElementTheme.colors.bgSubtlePrimary,
        )
    }
}
