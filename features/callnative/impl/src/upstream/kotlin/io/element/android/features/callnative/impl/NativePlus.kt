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
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags

// Upstream has no per-attempt extensions. Only the host's UI can opt in.
internal fun ElementCallData.withNativePlus(): ElementCallData = this

@Composable
internal fun FeatureFlagService.nativePlusEnabled(controller: ElementCallController): Boolean =
    remember(controller) { isFeatureEnabledFlow(FeatureFlags.NativeCallPlus) }.collectAsState(initial = false).value
