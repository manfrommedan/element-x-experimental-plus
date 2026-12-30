/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import io.element.android.call.api.ElementCallController
import io.element.android.call.api.ElementCallData
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.libraries.featureflag.api.FeatureFlagService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// One decision per attempt: changing Labs cannot remove an active background mid-call.
internal const val SUPPORTS_CAMERA_OFF_ANSWER = true

internal val ElementCallSnapshot.nativeAttemptId: String? get() = attemptId

internal fun ElementCallData.withNativePlus(startVideoMuted: Boolean = false): ElementCallData = copy(
    isNativePlusEnabled = true,
    startVideoMuted = startVideoMuted,
    enableScreenSharing = true,
)

@Composable
internal fun FeatureFlagService.nativePlusEnabled(controller: ElementCallController): Boolean {
    // Use the current attempt immediately instead of mounting the standard screen for one frame.
    return remember(controller) {
        controller.state.map { it?.callData?.isNativePlusEnabled == true }.distinctUntilChanged()
    }.collectAsState(initial = controller.state.value?.callData?.isNativePlusEnabled == true).value
}
