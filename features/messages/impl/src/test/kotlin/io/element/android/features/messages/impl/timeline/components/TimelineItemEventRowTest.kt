/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components

import android.content.res.Configuration
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class TimelineItemEventRowTest : RobolectricTest() {
    @Test
    fun `bubble message x centers horizontally when requested`() {
        assertThat(bubbleMessageX(800, 180, 32, 16, isMine = false, centerHorizontally = true)).isEqualTo(310)
        assertThat(bubbleMessageX(800, 180, 32, 16, isMine = true, centerHorizontally = true)).isEqualTo(310)
    }

    @Test
    fun `bubble message x keeps sender side when not centered`() {
        assertThat(bubbleMessageX(360, 216, 32, 16, isMine = false, centerHorizontally = false)).isEqualTo(32)
        assertThat(bubbleMessageX(360, 216, 32, 16, isMine = true, centerHorizontally = false)).isEqualTo(128)
    }

    @Test
    fun `bubble message x never goes negative on narrow rows`() {
        assertThat(bubbleMessageX(100, 180, 32, 16, isMine = false, centerHorizontally = true)).isEqualTo(0)
    }

    @Test
    fun `bubble reactions x matches legacy edges when not centered`() {
        assertThat(bubbleReactionsX(32, 216, 240, 32, 16, isMine = false)).isEqualTo(0)
        assertThat(bubbleReactionsX(128, 216, 240, 32, 16, isMine = true)).isEqualTo(120)
        assertThat(bubbleReactionsX(128, 216, 240, 32, 16, isMine = true) + 240 - 16).isEqualTo(344)
    }

    @Test
    fun `bubble reactions x stays attached to bubble edges when centered and wider than bubble`() {
        assertThat(bubbleReactionsX(310, 180, 260, 32, 16, isMine = false)).isEqualTo(278)
        assertThat(bubbleReactionsX(310, 180, 260, 32, 16, isMine = true)).isEqualTo(246)
        assertThat(bubbleReactionsX(310, 180, 260, 32, 16, isMine = true) + 260 - 16).isEqualTo(490)
    }

    @Test
    fun `landscape configuration is detected by orientation or window aspect`() {
        val landscapeByFlag = Configuration().apply { orientation = Configuration.ORIENTATION_LANDSCAPE }
        val landscapeBySize = Configuration().apply {
            orientation = Configuration.ORIENTATION_UNDEFINED
            screenWidthDp = 800
            screenHeightDp = 360
        }
        val portrait = Configuration().apply {
            orientation = Configuration.ORIENTATION_PORTRAIT
            screenWidthDp = 360
            screenHeightDp = 780
        }

        assertThat(isLandscapeConfiguration(landscapeByFlag)).isTrue()
        assertThat(isLandscapeConfiguration(landscapeBySize)).isTrue()
        assertThat(isLandscapeConfiguration(portrait)).isFalse()
    }
}
