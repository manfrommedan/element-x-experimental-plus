/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.preferences.impl.accentcolor

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.preferences.impl.R
import io.element.android.libraries.preferences.api.store.AccentColor
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

class AccentColorSettingsViewTest : RobolectricTest() {
    @Test
    fun `every option maps to its own label`() {
        val ids = AccentColor.entries.map { accentColorLabelRes(it) }
        assertThat(ids.toSet()).hasSize(AccentColor.entries.size)
    }

    @Test
    @Config(qualifiers = "h1080dp")
    fun `clicking on an option emits the expected event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<AccentColorSettingsEvent>()
        setSafeContent {
            AccentColorSettingsView(
                state = aAccentColorSettingsState(accentColor = AccentColor.Default, eventSink = eventsRecorder),
                onBackClick = {},
            )
        }

        clickOn(R.string.screen_accent_color_option_teal)
        eventsRecorder.assertSingle(AccentColorSettingsEvent.SetAccentColor(AccentColor.Teal))
    }

    @Test
    fun `pressing back invokes onBackClick`() = runAndroidComposeUiTest {
        var backClicks = 0
        setSafeContent {
            AccentColorSettingsView(
                state = aAccentColorSettingsState(),
                onBackClick = { backClicks++ },
            )
        }

        pressBack()
        waitForIdle()
        assertThat(backClicks).isEqualTo(1)
    }
}
