/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.api

import android.net.Uri
import android.os.Parcelable
import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.Node
import com.bumble.appyx.core.plugin.Plugin
import io.element.android.libraries.architecture.FeatureEntryPoint
import io.element.android.libraries.architecture.NodeInputs
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.ThreadId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.permalink.PermalinkData
import kotlinx.parcelize.Parcelize

interface MessagesEntryPoint : FeatureEntryPoint {
    sealed interface InitialTarget : Parcelable {
        @Parcelize
        data class Messages(
            val focusedEventId: EventId?,
        ) : InitialTarget

        @Parcelize
        data object PinnedMessages : InitialTarget
    }

    interface Callback : Plugin {
        fun navigateToRoomDetails()
        fun navigateToRoomMemberDetails(userId: UserId)
        fun handlePermalinkClick(data: PermalinkData, pushToBackstack: Boolean)
        fun forwardEvent(eventId: EventId)
        fun navigateToRoom(roomId: RoomId)
        fun navigateToDeveloperSettings()

        /** Open message search scoped to the room currently being displayed. */
        fun navigateToMessageSearch()
    }

    data class Params(val initialTarget: InitialTarget) : NodeInputs

    fun createNode(
        parentNode: Node,
        buildContext: BuildContext,
        params: Params,
        callback: Callback,
    ): Node

    @Parcelize
    data class SharedMedia(
        val uri: Uri,
        val mimeType: String,
    ) : Parcelable

    /**
     * Lets callers outside this feature drive an already created messages node, for navigation that has to happen after it is attached.
     */
    interface NodeProxy {
        /**
         * Opens a thread on top of the messages screen, suspending until the thread node is attached.
         *
         * @param threadId the thread to open.
         * @param focusedEventId the event to scroll to within the thread, or `null` to open at the latest message.
         */
        suspend fun attachThread(threadId: ThreadId, focusedEventId: EventId?)

        /**
         * Places text shared from another app in the composer for review before sending.
         */
        suspend fun attachSharedText(text: String)

        /**
         * Opens the attachment preview screen on top of the messages screen for media shared from another app,
         * allowing the user to review, pick quality, and add/edit a caption before sending.
         */
        suspend fun attachSharedMedia(media: List<SharedMedia>, initialCaption: String?)
    }
}
