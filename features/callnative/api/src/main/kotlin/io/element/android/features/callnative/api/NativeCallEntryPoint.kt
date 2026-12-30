/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.api

import io.element.android.features.call.api.CallData

/**
 * Starts a call on the native MatrixRTC stack instead of the Element Call WebView.
 *
 * Experimental: gated behind `FeatureFlags.NativeCall` and reached only through
 * [io.element.android.features.call.api.ElementCallEntryPoint], so nothing else in the app has to know
 * it exists.
 *
 * The implementation starts a session-owned native call or brings that session's existing room call
 * back to the screen.
 */
fun interface NativeCallEntryPoint {
    fun startCall(callData: CallData)

    /** True only when the bundled controller can enforce a camera-off video answer. */
    fun supportsCameraOffAnswer(): Boolean = false

    suspend fun answerIncoming(callData: CallData, isStillRinging: () -> Boolean): Boolean = false
}
