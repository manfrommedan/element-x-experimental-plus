/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.featureflag.impl

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.featureflag.api.CallCustomization
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.api.callCustomizationEnabledFlow
import io.element.android.libraries.featureflag.api.callCustomizationFlow
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CallCustomizationTest {
    @Test
    fun `standard native calls ignore saved customisations without clearing them`() = runTest {
        val flags = FakeFeatureFlagService()
        flags.setFeatureEnabled(FeatureFlags.NativeCall, true)
        assertThat(flags.isFeatureEnabled(FeatureFlags.NativeCallPlus)).isFalse()
        val overrides = mapOf(
            FeatureFlags.PhoneIncomingCall to true,
            FeatureFlags.PhoneVoiceLayout to true,
            FeatureFlags.AnswerCallOnLockScreen to false,
        )
        for ((feature, saved) in overrides) {
            flags.setFeatureEnabled(feature, saved)
            flags.callCustomizationFlow(feature).test {
                assertThat(awaitItem()).isEqualTo(CallCustomization.StandardNative)
                flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, true)
                assertThat(awaitItem()).isEqualTo(if (saved) CallCustomization.NativePlus else CallCustomization.Disabled)
                flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, false)
                assertThat(awaitItem()).isEqualTo(CallCustomization.StandardNative)
            }
            assertThat(flags.isFeatureEnabled(feature)).isEqualTo(saved)
        }
    }

    @Test
    fun `hidden room shortcut stays inactive even with a saved opt in`() = runTest {
        val flags = FakeFeatureFlagService()
        val shortcut = FeatureFlags.RoomListCallShortcut
        flags.setFeatureEnabled(shortcut, true)
        for (native in listOf(false, true)) {
            flags.setFeatureEnabled(FeatureFlags.NativeCall, native)
            for (plus in listOf(false, true)) {
                flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, plus)
                assertThat(flags.callCustomizationEnabledFlow(shortcut).first()).isFalse()
            }
        }
        assertThat(flags.isFeatureEnabled(shortcut)).isTrue()
    }

    @Test
    fun `web calls respect preferences with or without Native Plus`() = runTest {
        val flags = FakeFeatureFlagService()
        flags.setFeatureEnabled(FeatureFlags.NativeCall, false)
        for (plus in listOf(false, true)) {
            flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, plus)
            for (saved in listOf(false, true)) {
                flags.setFeatureEnabled(FeatureFlags.PhoneIncomingCall, saved)
                assertThat(flags.callCustomizationEnabledFlow(FeatureFlags.PhoneIncomingCall).first()).isEqualTo(saved)
            }
        }
    }
}
