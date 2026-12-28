/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.accentcolor

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.preferences.impl.R
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.components.preferences.PreferencePage
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.swatchColor
import io.element.android.libraries.preferences.api.store.AccentColor

@Composable
fun AccentColorSettingsView(
    state: AccentColorSettingsState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreferencePage(
        modifier = modifier,
        title = stringResource(R.string.screen_accent_color_settings_title),
        onBackClick = onBackClick,
    ) {
        AccentColor.entries.forEach { option ->
            ListItem(
                content = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(option.swatchColor(isLight = ElementTheme.colors.isLight)),
                        )
                        Text(text = stringResource(accentColorLabelRes(option)))
                    }
                },
                leadingContent = ListItemContent.RadioButton(
                    selected = state.accentColor == option,
                    compact = true,
                ),
                onClick = {
                    state.eventSink(AccentColorSettingsEvent.SetAccentColor(option))
                },
            )
        }
    }
}

@StringRes
internal fun accentColorLabelRes(accentColor: AccentColor): Int = when (accentColor) {
    AccentColor.Default -> R.string.screen_accent_color_option_default
    AccentColor.SoftBlue -> R.string.screen_accent_color_option_soft_blue
    AccentColor.Indigo -> R.string.screen_accent_color_option_indigo
    AccentColor.Graphite -> R.string.screen_accent_color_option_graphite
    AccentColor.Green -> R.string.screen_accent_color_option_green
    AccentColor.Purple -> R.string.screen_accent_color_option_purple
    AccentColor.Orange -> R.string.screen_accent_color_option_orange
    AccentColor.Blue -> R.string.screen_accent_color_option_blue
    AccentColor.Pink -> R.string.screen_accent_color_option_pink
    AccentColor.Teal -> R.string.screen_accent_color_option_teal
}

@PreviewsDayNight
@Composable
internal fun AccentColorSettingsViewPreview(
    @PreviewParameter(AccentColorSettingsStatePreviewParam::class) state: AccentColorSettingsState,
) = ElementPreview {
    AccentColorSettingsView(
        state = state,
        onBackClick = {},
    )
}
