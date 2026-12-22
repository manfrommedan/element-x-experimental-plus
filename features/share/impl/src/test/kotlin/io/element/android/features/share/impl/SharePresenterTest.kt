/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.share.impl

import android.net.Uri
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.share.api.ShareIntentData
import io.element.android.features.share.api.UriToShare
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_MESSAGE
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SharePresenterTest : RobolectricTest() {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createSharePresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.shareAction.isUninitialized()).isTrue()
        }
    }

    @Test
    fun `present - on room selected dismisses immediately even when sending fails`() = runTest {
        val presenter = createSharePresenter(
            shareDataSender = FakeShareDataSender { _, _, _ -> Result.failure(AN_EXCEPTION) },
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.shareAction.isUninitialized()).isTrue()
            presenter.onRoomSelected(A_SESSION_ID, listOf(A_ROOM_ID))
            assertThat(awaitItem().shareAction).isEqualTo(AsyncAction.Success(ShareResult.Sent(A_SESSION_ID, listOf(A_ROOM_ID))))
            advanceUntilIdle()
        }
    }

    @Test
    fun `present - on room selected ok`() = runTest {
        val client = FakeMatrixClient(sessionId = A_SESSION_ID)
        val shareIntentData = ShareIntentData.PlainText(A_MESSAGE)
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val presenter = createSharePresenter(
            shareIntentData = shareIntentData,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.shareAction.isUninitialized()).isTrue()
            presenter.onRoomSelected(A_SESSION_ID, listOf(A_ROOM_ID))
            val success = awaitItem()
            assertThat(success.shareAction).isEqualTo(AsyncAction.Success(ShareResult.Sent(A_SESSION_ID, listOf(A_ROOM_ID))))
            advanceUntilIdle()
            sendResult.assertions().isCalledOnce().with(value(client), value(shareIntentData), value(listOf(A_ROOM_ID)))
        }
    }

    @Test
    fun `present - on room selected from another session ok`() = runTest {
        val getClient = lambdaRecorder<SessionId, Result<MatrixClient>> { sessionId -> Result.success(FakeMatrixClient(sessionId = sessionId)) }
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { client, _, _ ->
            assertThat(client.sessionId).isEqualTo(A_SESSION_ID_2)
            Result.success(Unit)
        }
        val presenter = createSharePresenter(
            matrixClientProvider = FakeMatrixClientProvider { getClient(it) },
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            skipItems(1)
            presenter.onRoomSelected(A_SESSION_ID_2, listOf(A_ROOM_ID))
            val success = awaitItem()
            assertThat(success.shareAction).isEqualTo(AsyncAction.Success(ShareResult.Sent(A_SESSION_ID_2, listOf(A_ROOM_ID))))
            advanceUntilIdle()
            getClient.assertions().isCalledOnce().with(value(A_SESSION_ID_2))
            sendResult.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - on room selected, failure to get the client`() = runTest {
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val presenter = createSharePresenter(
            matrixClientProvider = FakeMatrixClientProvider { Result.failure(AN_EXCEPTION) },
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            skipItems(1)
            presenter.onRoomSelected(A_SESSION_ID_2, listOf(A_ROOM_ID))
            assertThat(awaitItem().shareAction).isEqualTo(AsyncAction.Success(ShareResult.Sent(A_SESSION_ID_2, listOf(A_ROOM_ID))))
            advanceUntilIdle()
            sendResult.assertions().isNeverCalled()
        }
    }

    @Test
    fun `present - on room selected while sharing is ignored`() = runTest {
        val completable = CompletableDeferred<Result<Unit>>()
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val presenter = createSharePresenter(
            shareDataSender = object : ShareDataSender {
                override suspend fun send(client: MatrixClient, shareIntentData: ShareIntentData, roomIds: List<RoomId>): Result<Unit> {
                    sendResult(client, shareIntentData, roomIds)
                    return completable.await()
                }
            },
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            skipItems(1)
            presenter.onRoomSelected(A_SESSION_ID, listOf(A_ROOM_ID))
            val success = awaitItem()
            assertThat(success.shareAction).isEqualTo(AsyncAction.Success(ShareResult.Sent(A_SESSION_ID, listOf(A_ROOM_ID))))
            presenter.onRoomSelected(A_SESSION_ID_2, listOf(A_ROOM_ID))
            completable.complete(Result.success(Unit))
            advanceUntilIdle()
            // The second selection has been ignored
            sendResult.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - sharing media to a single room opens preview instead of auto-sending`() = runTest {
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val shareIntentData = ShareIntentData.Uris(
            text = "Check this out",
            uris = listOf(UriToShare(uri = Uri.EMPTY, mimeType = "image/jpeg")),
        )
        val presenter = createSharePresenter(
            shareIntentData = shareIntentData,
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            skipItems(1)
            presenter.onRoomSelected(A_SESSION_ID, listOf(A_ROOM_ID))
            val previewState = awaitItem()
            assertThat(previewState.shareAction).isEqualTo(
                AsyncAction.Success(
                    ShareResult.Preview(
                        sessionId = A_SESSION_ID,
                        roomId = A_ROOM_ID,
                        shareIntentData = shareIntentData,
                    )
                )
            )
            advanceUntilIdle()
            sendResult.assertions().isNeverCalled()
        }
    }

    @Test
    fun `present - direct share text opens preview in the target room`() = runTest {
        val client = FakeMatrixClient(sessionId = A_SESSION_ID)
        val shareIntentData = ShareIntentData.PlainText(A_MESSAGE)
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val presenter = createSharePresenter(
            shareIntentData = shareIntentData,
            targetRoomId = A_ROOM_ID,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().shareAction).isEqualTo(
                AsyncAction.Success(
                    ShareResult.Preview(
                        sessionId = A_SESSION_ID,
                        roomId = A_ROOM_ID,
                        shareIntentData = shareIntentData,
                    )
                )
            )
            advanceUntilIdle()
            sendResult.assertions().isNeverCalled()
        }
    }

    @Test
    fun `present - direct share file opens preview in the target room`() = runTest {
        val shareIntentData = ShareIntentData.Uris(
            text = null,
            uris = listOf(UriToShare(uri = Uri.EMPTY, mimeType = "application/pdf")),
        )
        val presenter = createSharePresenter(
            shareIntentData = shareIntentData,
            targetRoomId = A_ROOM_ID,
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().shareAction).isEqualTo(
                AsyncAction.Success(
                    ShareResult.Preview(
                        sessionId = A_SESSION_ID,
                        roomId = A_ROOM_ID,
                        shareIntentData = shareIntentData,
                    )
                )
            )
        }
    }

    @Test
    fun `present - sharing media to multiple rooms prompts for caption before sending`() = runTest {
        val client = FakeMatrixClient(sessionId = A_SESSION_ID)
        val sendResult = lambdaRecorder<MatrixClient, ShareIntentData, List<RoomId>, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val uris = listOf(UriToShare(uri = Uri.EMPTY, mimeType = "image/jpeg"))
        val shareIntentData = ShareIntentData.Uris(text = "Initial", uris = uris)
        val presenter = createSharePresenter(
            shareIntentData = shareIntentData,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
            shareDataSender = FakeShareDataSender(sendResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            skipItems(1)
            presenter.onRoomSelected(A_SESSION_ID, listOf(A_ROOM_ID, A_ROOM_ID_2))
            val promptState = awaitItem()
            assertThat(promptState.shareAction.isUninitialized()).isTrue()
            assertThat(promptState.pendingMultiRoomCaption).isEqualTo(
                PendingMultiRoomCaption(
                    sessionId = A_SESSION_ID,
                    roomIds = listOf(A_ROOM_ID, A_ROOM_ID_2),
                    initialCaption = "Initial",
                )
            )
            sendResult.assertions().isNeverCalled()

            promptState.eventSink(ShareEvent.ConfirmMultiRoomShare("Edited caption"))
            val sentState = awaitItem()
            assertThat(sentState.pendingMultiRoomCaption).isNull()
            assertThat(sentState.shareAction).isEqualTo(
                AsyncAction.Success(ShareResult.Sent(A_SESSION_ID, listOf(A_ROOM_ID, A_ROOM_ID_2)))
            )
            advanceUntilIdle()
            sendResult.assertions().isCalledOnce().with(
                value(client),
                value(ShareIntentData.Uris(text = "Edited caption", uris = uris)),
                value(listOf(A_ROOM_ID, A_ROOM_ID_2)),
            )
        }
    }
}

internal fun TestScope.createSharePresenter(
    shareIntentData: ShareIntentData = ShareIntentData.PlainText(A_MESSAGE),
    targetRoomId: RoomId? = null,
    matrixClientProvider: FakeMatrixClientProvider = FakeMatrixClientProvider(),
    shareDataSender: ShareDataSender = FakeShareDataSender(),
): SharePresenter {
    return SharePresenter(
        sessionId = A_SESSION_ID,
        shareIntentData = shareIntentData,
        targetRoomId = targetRoomId,
        appCoroutineScope = this,
        matrixClientProvider = matrixClientProvider,
        shareDataSender = shareDataSender,
    )
}
