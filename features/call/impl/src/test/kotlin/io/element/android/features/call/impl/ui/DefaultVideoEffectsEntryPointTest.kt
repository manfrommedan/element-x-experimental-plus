/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import android.content.Intent
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class DefaultVideoEffectsEntryPointTest : RobolectricTest() {
    @Test
    fun `startVideoEffects - launches the activity from the application context`() {
        val application = RuntimeEnvironment.getApplication()

        DefaultVideoEffectsEntryPoint(application).startVideoEffects()

        val intent = shadowOf(application).nextStartedActivity
        assertThat(intent.component?.className).isEqualTo(VideoEffectsActivity::class.java.name)
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
