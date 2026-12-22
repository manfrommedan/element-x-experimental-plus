/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.share.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.share.api.ShareIntentData
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

@AssistedInject
class SharePresenter(
    @Assisted private val sessionId: SessionId,
    @Assisted private val shareIntentData: ShareIntentData,
    @Assisted private val targetRoomId: RoomId?,
    @AppCoroutineScope
    private val appCoroutineScope: CoroutineScope,
    private val matrixClientProvider: MatrixClientProvider,
    private val shareDataSender: ShareDataSender,
) : Presenter<ShareState> {
    @AssistedFactory
    fun interface Factory {
        fun create(sessionId: SessionId, shareIntentData: ShareIntentData, targetRoomId: RoomId?): SharePresenter
    }

    private val shareActionState: MutableState<AsyncAction<ShareResult>> = mutableStateOf(AsyncAction.Uninitialized)
    private val pendingMultiRoomCaptionState: MutableState<PendingMultiRoomCaption?> = mutableStateOf(null)

    init {
        targetRoomId?.let { roomId ->
            if (shareIntentData is ShareIntentData.PlainText) {
                shareActionState.value = AsyncAction.Success(
                    ShareResult.Preview(
                        sessionId = sessionId,
                        roomId = roomId,
                        shareIntentData = shareIntentData,
                    )
                )
            } else {
                onRoomSelected(sessionId, listOf(roomId))
            }
        }
    }

    /**
     * Share the data to the rooms with [roomIds], which belong to the session [sessionId]. It can be another session than the current one.
     */
    fun onRoomSelected(sessionId: SessionId, roomIds: List<RoomId>) {
        if (!shareActionState.value.isUninitialized()) return
        if (shareIntentData is ShareIntentData.Uris && shareIntentData.uris.isNotEmpty()) {
            val singleRoomId = roomIds.singleOrNull()
            if (singleRoomId != null) {
                // Single-room media share: open the room's attachment preview so the user can
                // inspect/edit media, pick optimization quality, and add a caption before sending.
                shareActionState.value = AsyncAction.Success(
                    ShareResult.Preview(
                        sessionId = sessionId,
                        roomId = singleRoomId,
                        shareIntentData = shareIntentData,
                    )
                )
            } else {
                // Multi-room media share: let the user add/edit a caption before sending.
                pendingMultiRoomCaptionState.value = PendingMultiRoomCaption(
                    sessionId = sessionId,
                    roomIds = roomIds,
                    initialCaption = shareIntentData.text.orEmpty(),
                )
            }
            return
        }
        sendNow(sessionId = sessionId, roomIds = roomIds, data = shareIntentData)
    }

    private fun sendNow(sessionId: SessionId, roomIds: List<RoomId>, data: ShareIntentData) {
        // Close the sheet immediately; sending continues on the app scope after this presenter is gone.
        appCoroutineScope.launch {
            runCatching {
                val client = matrixClientProvider.getOrRestore(sessionId).getOrThrow()
                shareDataSender.send(client, data, roomIds).getOrThrow()
            }.onFailure { Timber.e(it, "Failed to share content in the background") }
        }
        shareActionState.value = AsyncAction.Success(ShareResult.Sent(sessionId = sessionId, roomIds = roomIds))
    }

    @Composable
    override fun present(): ShareState {
        fun handleEvent(event: ShareEvent) {
            when (event) {
                ShareEvent.ClearError -> shareActionState.value = AsyncAction.Uninitialized
                ShareEvent.DismissMultiRoomCaption -> pendingMultiRoomCaptionState.value = null
                is ShareEvent.ConfirmMultiRoomShare -> {
                    val pending = pendingMultiRoomCaptionState.value ?: return
                    val data = when (shareIntentData) {
                        is ShareIntentData.Uris -> shareIntentData.copy(
                            text = event.caption.takeIf { it.isNotEmpty() },
                        )
                        is ShareIntentData.PlainText -> shareIntentData
                    }
                    Snapshot.withMutableSnapshot {
                        pendingMultiRoomCaptionState.value = null
                        sendNow(sessionId = pending.sessionId, roomIds = pending.roomIds, data = data)
                    }
                }
            }
        }

        return ShareState(
            shareAction = shareActionState.value,
            pendingMultiRoomCaption = pendingMultiRoomCaptionState.value,
            eventSink = ::handleEvent,
        )
    }
}
