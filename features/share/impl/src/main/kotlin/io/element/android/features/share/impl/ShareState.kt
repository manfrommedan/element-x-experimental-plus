/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.share.impl

import io.element.android.features.share.api.ShareIntentData
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId

data class ShareState(
    val shareAction: AsyncAction<ShareResult>,
    val pendingMultiRoomCaption: PendingMultiRoomCaption? = null,
    val eventSink: (ShareEvent) -> Unit,
)

data class PendingMultiRoomCaption(
    val sessionId: SessionId,
    val roomIds: List<RoomId>,
    val initialCaption: String,
)

/**
 * The result of a completed room selection in the share flow.
 */
sealed interface ShareResult {
    data class Sent(
        val sessionId: SessionId,
        val roomIds: List<RoomId>,
    ) : ShareResult

    data class Preview(
        val sessionId: SessionId,
        val roomId: RoomId,
        val shareIntentData: ShareIntentData.Uris,
    ) : ShareResult
}
