/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.circlemessages.composer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.circlerecorder.api.CircleRecorderState
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import java.io.File
import kotlin.time.Duration

class CircleMessagePreviewDialogTest : RobolectricTest() {
    @Test
    fun `finished preview replays from the beginning`() {
        assertThat(previewPlaybackAction(isPlaying = false, playbackState = Player.STATE_ENDED)).isEqualTo(PreviewPlaybackAction.Replay)
        assertThat(previewPlaybackAction(isPlaying = false, playbackState = Player.STATE_READY)).isEqualTo(PreviewPlaybackAction.Play)
        assertThat(previewPlaybackAction(isPlaying = true, playbackState = Player.STATE_READY)).isEqualTo(PreviewPlaybackAction.Pause)
    }

    @Test
    fun `preview has playback and send actions without a caption field`() = runAndroidComposeUiTest {
        var sends = 0
        var deletes = 0
        setSafeContent {
            CircleMessagePreviewDialog(
                recording = CircleRecorderState.Finished(
                    file = File("preview.mp4"),
                    mimeType = "video/mp4",
                    duration = Duration.ZERO,
                ),
                onSend = { sends++ },
                onDelete = { deletes++ },
            )
        }

        val preview = onNodeWithContentDescription(getString(CommonStrings.a11y_play))
            .assertIsDisplayed()
            .assertHasClickAction()
        val bounds = preview.getUnclippedBoundsInRoot()
        assertThat((bounds.right - bounds.left) / (bounds.bottom - bounds.top)).isEqualTo(1f)
        preview.performClick()
        onNodeWithText(getString(CommonStrings.action_add_caption)).assertDoesNotExist()
        onNodeWithContentDescription(getString(CommonStrings.action_close)).assertIsDisplayed()
        onNodeWithText(getString(CommonStrings.action_send)).assertIsDisplayed().performClick()
        onNodeWithText(getString(CommonStrings.action_delete)).assertIsDisplayed().performClick()
        assertThat(sends).isEqualTo(1)
        assertThat(deletes).isEqualTo(1)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.getString(resId: Int): String {
        return activity!!.getString(resId)
    }
}
