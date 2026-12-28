/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.accentcolor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.zacsweers.metro.Inject
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.preferences.api.store.AccentColor
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Inject
class AccentColorSettingsPresenter(
    private val appPreferencesStore: AppPreferencesStore,
    @SessionCoroutineScope
    private val sessionCoroutineScope: CoroutineScope,
) : Presenter<AccentColorSettingsState> {
    @Composable
    override fun present(): AccentColorSettingsState {
        val accentColor by remember {
            appPreferencesStore.getAccentColorFlow()
        }.collectAsState(initial = AccentColor.Default)

        fun handleEvent(event: AccentColorSettingsEvent) {
            when (event) {
                is AccentColorSettingsEvent.SetAccentColor -> sessionCoroutineScope.launch {
                    appPreferencesStore.setAccentColor(event.value)
                }
            }
        }

        return AccentColorSettingsState(
            accentColor = accentColor,
            eventSink = ::handleEvent,
        )
    }
}
