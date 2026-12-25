/*
 * Copyright (c) 2026 Element Creations Ltd.
 * Copyright 2026 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.textcomposer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.textcomposer.model.ComposerMediaMode
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.libraries.textcomposer.model.VoiceMessageRecorderEvent
import io.element.android.libraries.textcomposer.model.VoiceMessageState
import io.element.android.libraries.textcomposer.model.aTextEditorStateMarkdown
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.wysiwyg.display.TextDisplay
import org.junit.Test

class TextComposerEndButtonTest : RobolectricTest() {
    @Test
    fun `editing a message with text shows the send edited message button`() = runAndroidComposeUiTest {
        setTextComposer(text = "Some text", composerMode = aMessageComposerModeEdit())
        onNodeWithContentDescription(getString(CommonStrings.action_send_edited_message)).assertIsDisplayed()
    }

    @Test
    fun `emptying the composer while editing keeps the send edited message button`() = runAndroidComposeUiTest {
        setTextComposer(text = "", composerMode = aMessageComposerModeEdit())
        onNodeWithContentDescription(getString(CommonStrings.action_send_edited_message)).assertIsDisplayed()
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).assertDoesNotExist()
    }

    @Test
    fun `emptying the composer while editing a caption keeps the send edited message button`() = runAndroidComposeUiTest {
        setTextComposer(text = "", composerMode = aMessageComposerModeEditCaption(content = "An existing caption"))
        onNodeWithContentDescription(getString(CommonStrings.action_send_edited_message)).assertIsDisplayed()
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).assertDoesNotExist()
    }

    @Test
    fun `an empty composer outside of edition still offers to record a voice message`() = runAndroidComposeUiTest {
        setTextComposer(text = "", composerMode = MessageComposerMode.Normal)
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).assertIsDisplayed()
    }

    @Test
    fun `disabled video notes do not react to the media mode swipe`() = runAndroidComposeUiTest {
        val recorderEvents = mutableListOf<VoiceMessageRecorderEvent>()
        setTextComposer(
            text = "",
            composerMode = MessageComposerMode.Normal,
            videoNotesEnabled = { false },
            onVoiceRecorderEvent = recorderEvents::add,
        )
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).performTouchInput {
            swipeUp()
        }
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).assertIsDisplayed()
        onNodeWithContentDescription(getString(CommonStrings.a11y_circle_message_record)).assertDoesNotExist()
        recorderEvents.clear()
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).performClick()
        assertThat(recorderEvents).containsExactly(VoiceMessageRecorderEvent.Start)
    }

    @Test
    fun `enabling video notes after composition restores the mode switch`() = runAndroidComposeUiTest {
        var videoNotesEnabled by mutableStateOf(false)
        var composerMediaMode by mutableStateOf(ComposerMediaMode.Voice)
        setTextComposer(
            text = "",
            composerMode = MessageComposerMode.Normal,
            videoNotesEnabled = { videoNotesEnabled },
            composerMediaMode = { composerMediaMode },
            onComposerMediaModeChange = { composerMediaMode = it },
        )
        runOnIdle { videoNotesEnabled = true }
        onNodeWithContentDescription(getString(CommonStrings.a11y_voice_message_record)).performTouchInput {
            swipeUp()
        }
        onNodeWithContentDescription(getString(CommonStrings.a11y_circle_message_record)).assertIsDisplayed()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.getString(resId: Int): String {
        return activity!!.getString(resId)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setTextComposer(
        text: String,
        composerMode: MessageComposerMode,
        videoNotesEnabled: () -> Boolean = { true },
        onVoiceRecorderEvent: (VoiceMessageRecorderEvent) -> Unit = {},
        composerMediaMode: () -> ComposerMediaMode = { ComposerMediaMode.Voice },
        onComposerMediaModeChange: (ComposerMediaMode) -> Unit = {},
    ) {
        setContent {
            TextComposer(
                state = aTextEditorStateMarkdown(initialText = text, initialFocus = true),
                voiceMessageState = VoiceMessageState.Idle,
                composerMode = composerMode,
                onRequestFocus = {},
                onSendMessage = {},
                onResetComposerMode = {},
                onAddAttachment = {},
                onDismissTextFormatting = {},
                onVoiceRecorderEvent = onVoiceRecorderEvent,
                onVoicePlayerEvent = {},
                onSendVoiceMessage = {},
                onDeleteVoiceMessage = {},
                onError = {},
                onTyping = {},
                onReceiveSuggestion = {},
                onSelectRichContent = null,
                resolveMentionDisplay = { _, _ -> TextDisplay.Plain },
                resolveAtRoomMentionDisplay = { TextDisplay.Plain },
                videoNotesEnabled = videoNotesEnabled(),
                composerMediaMode = composerMediaMode(),
                onComposerMediaModeChange = onComposerMediaModeChange,
            )
        }
    }
}
