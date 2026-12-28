/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.accentcolor

import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.preferences.api.store.AccentColor
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import io.element.android.tests.testutils.WarmUpRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class AccentColorSettingsPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createPresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().accentColor).isEqualTo(AccentColor.Default)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - setting accent color updates preferences`() = runTest {
        val store = InMemoryAppPreferencesStore(accentColor = AccentColor.Purple)
        val presenter = createPresenter(appPreferencesStore = store)
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            with(awaitItem()) {
                assertThat(accentColor).isEqualTo(AccentColor.Purple)
                eventSink(AccentColorSettingsEvent.SetAccentColor(AccentColor.Teal))
            }
            with(awaitItem()) {
                assertThat(accentColor).isEqualTo(AccentColor.Teal)
            }
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(store.getAccentColorFlow().first()).isEqualTo(AccentColor.Teal)
    }

    private fun CoroutineScope.createPresenter(
        appPreferencesStore: AppPreferencesStore = InMemoryAppPreferencesStore(),
    ) = AccentColorSettingsPresenter(
        appPreferencesStore = appPreferencesStore,
        sessionCoroutineScope = this,
    )
}
