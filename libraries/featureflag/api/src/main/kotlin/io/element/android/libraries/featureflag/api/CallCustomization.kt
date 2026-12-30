/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.featureflag.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class CallCustomization(val isEnabled: Boolean) {
    StandardNative(false),
    NativePlus(true),
    Enabled(true),
    Disabled(false),
}

/** Apply call preferences without overwriting them or changing the WebView path. */
fun FeatureFlagService.callCustomizationFlow(feature: FeatureFlags): Flow<CallCustomization> = combine(
    isFeatureEnabledFlow(FeatureFlags.NativeCall),
    isFeatureEnabledFlow(FeatureFlags.NativeCallPlus),
    isFeatureEnabledFlow(feature),
) { native, plus, preference ->
    when {
        native && !plus -> CallCustomization.StandardNative
        feature == FeatureFlags.RoomListCallShortcut && !feature.isInLabs -> CallCustomization.Disabled
        native && preference -> CallCustomization.NativePlus
        preference -> CallCustomization.Enabled
        else -> CallCustomization.Disabled
    }
}.distinctUntilChanged()

fun FeatureFlagService.callCustomizationEnabledFlow(feature: FeatureFlags): Flow<Boolean> =
    callCustomizationFlow(feature).map { it.isEnabled }.distinctUntilChanged()
