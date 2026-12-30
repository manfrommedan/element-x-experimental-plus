/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LockedAnswerTest {
    @Test
    fun `web and Native Plus wait for unlock when requested and reject cancelled or expired answers`() = runTest {
        for (native in listOf(false, true)) {
            val flags = FakeFeatureFlagService()
            flags.setFeatureEnabled(FeatureFlags.NativeCall, native)
            flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, true)
            flags.setFeatureEnabled(FeatureFlags.AnswerCallOnLockScreen, false)
            assertThat(flags.allowLockedAnswer({ true }) { false }).isFalse()
            assertThat(flags.allowLockedAnswer({ true }) { true }).isTrue()
            assertThat(flags.allowLockedAnswer({ false }) { error("Expired ring") }).isFalse()
            var ringing = true
            val asked = CompletableDeferred<Unit>()
            val unlocked = CompletableDeferred<Boolean>()
            val answer = async {
                flags.allowLockedAnswer({ ringing }) {
                    asked.complete(Unit)
                    unlocked.await()
                }
            }
            asked.await()
            assertThat(answer.isCompleted).isFalse()
            ringing = false
            unlocked.complete(true)
            assertThat(answer.await()).isFalse()
        }
    }

    @Test
    fun `standard native keeps upstream behaviour and explicit lock screen answers do not dismiss the keyguard`() = runTest {
        val flags = FakeFeatureFlagService()
        flags.setFeatureEnabled(FeatureFlags.NativeCall, true)
        flags.setFeatureEnabled(FeatureFlags.AnswerCallOnLockScreen, false)
        assertThat(flags.allowLockedAnswer({ true }) { error("Unexpected unlock") }).isTrue()
        flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, true)
        flags.setFeatureEnabled(FeatureFlags.AnswerCallOnLockScreen, true)
        assertThat(flags.allowLockedAnswer({ true }) { error("Unexpected unlock") }).isTrue()
    }
}
