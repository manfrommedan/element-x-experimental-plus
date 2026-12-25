/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.timeline.components.event

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.messages.impl.timeline.ComposeLocalTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.LocalTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.urlpreview.LocalPermalinkParser
import io.element.android.features.messages.impl.urlpreview.LocalUrlPreviewService
import io.element.android.features.messages.impl.urlpreview.UrlPreviewData
import io.element.android.features.messages.impl.urlpreview.UrlPreviewService
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import io.element.android.libraries.htmlrenderer.api.DocumentNode
import io.element.android.libraries.matrix.api.permalink.PermalinkData
import io.element.android.libraries.matrix.test.permalink.FakePermalinkParser
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test

class TimelineItemTextViewTest : RobolectricTest() {
    @Test
    fun `compose renderer displays url preview`() = runAndroidComposeUiTest {
        var requests = 0
        val previewService = object : UrlPreviewService {
            override suspend fun getPreview(url: String): Result<UrlPreviewData?> {
                requests++
                return Result.success(
                    UrlPreviewData(
                        url = url,
                        title = "Preview title",
                        description = "Preview description",
                        imageUrl = null,
                        siteName = null,
                        hostName = "example.org",
                    )
                )
            }
        }
        setSafeContent {
            CompositionLocalProvider(
                LocalTimelineEventRendererConfig provides ComposeLocalTimelineEventRendererConfig(
                    isComposeRendererEnabled = true,
                    currentUserId = null,
                    fontScale = 1f,
                ),
                LocalUrlPreviewService provides previewService,
                LocalPermalinkParser provides FakePermalinkParser { PermalinkData.FallbackLink(Uri.parse(it)) },
                LocalUiTestMode provides false,
            ) {
                TimelineItemTextView(
                    content = aTimelineItemTextContent(body = "https://example.org").copy(
                        messageTree = DocumentNode(persistentListOf()),
                    ),
                    showUrlPreviews = true,
                    onLinkClick = {},
                    onLinkLongClick = {},
                )
            }
        }

        com.google.common.truth.Truth.assertThat(requests).isEqualTo(1)
        waitUntil {
            onAllNodesWithText("Preview title", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("Preview title", useUnmergedTree = true).assertIsDisplayed()
    }
}
