/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.impl.store

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.preferences.api.store.AccentColor
import org.junit.Test

class AccentColorTest {
    @Test
    fun `fromStored maps known values and falls back to default`() {
        AccentColor.entries.forEach { accent ->
            assertThat(AccentColor.fromStored(accent.storedValue)).isEqualTo(accent)
        }
        assertThat(AccentColor.fromStored(null)).isEqualTo(AccentColor.Default)
        assertThat(AccentColor.fromStored("unknown-color")).isEqualTo(AccentColor.Default)
    }
}
