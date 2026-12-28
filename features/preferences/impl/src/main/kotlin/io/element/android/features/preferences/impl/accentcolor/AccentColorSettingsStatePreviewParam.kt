/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.accentcolor

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.libraries.preferences.api.store.AccentColor

class AccentColorSettingsStatePreviewParam : PreviewParameterProvider<AccentColorSettingsState> {
    override val values: Sequence<AccentColorSettingsState>
        get() = sequenceOf(
            aAccentColorSettingsState(),
            aAccentColorSettingsState(accentColor = AccentColor.Purple),
            aAccentColorSettingsState(accentColor = AccentColor.Teal),
        )
}

fun aAccentColorSettingsState(
    accentColor: AccentColor = AccentColor.Default,
    eventSink: (AccentColorSettingsEvent) -> Unit = {},
) = AccentColorSettingsState(
    accentColor = accentColor,
    eventSink = eventSink,
)
