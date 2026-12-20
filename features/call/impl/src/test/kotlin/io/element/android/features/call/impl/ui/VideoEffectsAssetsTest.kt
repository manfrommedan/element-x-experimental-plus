/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class VideoEffectsAssetsTest : RobolectricTest() {
    @Test
    fun `embedded call entry point is packaged`() {
        RuntimeEnvironment.getApplication().assets.open("element-call-plus/index.html").use { input ->
            check(input.read() >= 0)
        }
    }

    @Test
    fun `embedded call entry point is served from app assets`() {
        val context = RuntimeEnvironment.getApplication()
        val response = createElementCallAssetLoader(context).shouldInterceptRequest(
            Uri.parse("https://appassets.androidplatform.net/element-call-plus/index.html")
        )

        assertThat(response).isNotNull()
        assertThat(response?.mimeType).isEqualTo("text/html")
    }
}
