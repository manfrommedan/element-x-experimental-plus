/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.share.impl

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import io.element.android.libraries.designsystem.components.async.AsyncActionView
import io.element.android.libraries.designsystem.components.dialogs.TextFieldDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
fun ShareView(
    state: ShareState,
    onShareSuccess: (ShareResult) -> Unit,
) {
    state.pendingMultiRoomCaption?.let { pending ->
        TextFieldDialog(
            title = stringResource(CommonStrings.action_add_caption),
            value = pending.initialCaption,
            placeholder = stringResource(CommonStrings.action_add_caption),
            submitText = stringResource(CommonStrings.action_send),
            minLines = 1,
            maxLines = 4,
            onSubmit = { caption ->
                state.eventSink(ShareEvent.ConfirmMultiRoomShare(caption))
            },
            onDismissRequest = {
                state.eventSink(ShareEvent.DismissMultiRoomCaption)
            },
        )
    }

    AsyncActionView(
        async = state.shareAction,
        onSuccess = {
            onShareSuccess(it)
        },
        onErrorDismiss = {
            state.eventSink(ShareEvent.ClearError)
        },
    )
}

@PreviewsDayNight
@Composable
internal fun ShareViewPreview(@PreviewParameter(ShareStatePreviewParam::class) state: ShareState) = ElementPreview {
    ShareView(
        state = state,
        onShareSuccess = {}
    )
}
