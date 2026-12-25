/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.circlemessages.timeline.CircleMessageEvent
import io.element.android.features.messages.impl.circlemessages.timeline.CircleMessageState
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemCircleContent
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test

class TimelineItemCircleViewTest : RobolectricTest() {
    @Test
    fun `circle captions are hidden`() {
        assertThat(shouldShowCaption(aTimelineItemCircleContent().copy(caption = "Caption"))).isFalse()
    }

    @Test
    fun `play size fills the column minus the progress ring`() {
        assertThat(circlePlayMediaSize(281f)).isEqualTo(271f)
        assertThat(circlePlayMediaSize(Float.POSITIVE_INFINITY)).isEqualTo(240f)
    }

    @Test
    fun `playback does not change circle bounds`() = runAndroidComposeUiTest {
        var state by mutableStateOf(
            CircleMessageState(
                button = CircleMessageState.Button.Play,
                progress = 0f,
                isPlaying = false,
                durationMs = 1_000,
                isExpanded = false,
                lastFrame = null,
                exoPlayer = null,
                eventSink = {},
            )
        )
        setSafeContent {
            TimelineItemCircleView(state = state, content = aTimelineItemCircleContent())
        }
        val description = activity!!.getString(CommonStrings.screen_room_circle_message)
        val idleBounds = onNodeWithContentDescription(description).getUnclippedBoundsInRoot()

        runOnIdle {
            state = state.copy(
                button = CircleMessageState.Button.Pause,
                progress = 0.5f,
                isPlaying = true,
                isExpanded = true,
            )
        }
        val playingBounds = onNodeWithContentDescription(description).getUnclippedBoundsInRoot()

        assertThat(playingBounds).isEqualTo(idleBounds)
    }

    @Test
    fun `long press opens the message menu without starting playback`() = runAndroidComposeUiTest {
        var longClicks = 0
        var playClicks = 0
        setSafeContent {
            TimelineItemCircleView(
                state = CircleMessageState(
                    button = CircleMessageState.Button.Play,
                    progress = 0f,
                    isPlaying = false,
                    durationMs = 1_000,
                    isExpanded = false,
                    lastFrame = null,
                    exoPlayer = null,
                    eventSink = { playClicks++ },
                ),
                content = aTimelineItemCircleContent(),
                onLongClick = { longClicks++ },
            )
        }

        onNodeWithContentDescription(activity!!.getString(CommonStrings.screen_room_circle_message)).performTouchInput { longClick() }

        assertThat(longClicks).isEqualTo(1)
        assertThat(playClicks).isEqualTo(0)
    }

    @Test
    fun `playback keeps one player attached during progress updates`() = runAndroidComposeUiTest {
        val exoPlayer = ExoPlayer.Builder(activity!!).build()
        val events = mutableListOf<CircleMessageEvent>()
        var state by mutableStateOf(
            CircleMessageState(
                button = CircleMessageState.Button.Pause,
                progress = 0.1f,
                isPlaying = true,
                durationMs = 1_000,
                isExpanded = true,
                lastFrame = null,
                exoPlayer = exoPlayer,
                eventSink = events::add,
            )
        )
        setSafeContent {
            TimelineItemCircleView(
                state = state,
                content = aTimelineItemCircleContent(),
            )
        }

        waitForIdle()
        runOnIdle { state = state.copy(progress = 0.5f) }
        waitForIdle()

        assertThat(events.filterIsInstance<CircleMessageEvent.BindPlayerView>().map { it.view }.distinct()).hasSize(1)
        assertThat(events.filterIsInstance<CircleMessageEvent.UnbindPlayerView>()).isEmpty()
        runOnIdle { exoPlayer.release() }
    }
}
