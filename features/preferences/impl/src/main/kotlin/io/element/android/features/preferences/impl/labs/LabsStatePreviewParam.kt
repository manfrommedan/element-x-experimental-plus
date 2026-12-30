/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.labs

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.libraries.designsystem.icons.CompoundDrawables
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.ui.model.FeatureUiModel

internal data class LabsStatePreview(val state: LabsState, val category: LabsCategory? = null)

internal class LabsStatePreviewParam : PreviewParameterProvider<LabsStatePreview> {
    override val values: Sequence<LabsStatePreview>
        get() = sequenceOf(
            LabsStatePreview(aLabsState(features = aFeatureList())),
            LabsStatePreview(aLabsState(features = aFeatureList(), isApplyingChanges = true)),
            LabsStatePreview(aLabsState(features = previewFeatures())),
            LabsStatePreview(aLabsState(features = previewFeatures()), LabsCategory.Calls),
            LabsStatePreview(aLabsState(features = previewFeatures(FeatureFlags.NativeCall)), LabsCategory.Calls),
            LabsStatePreview(aLabsState(features = previewFeatures(FeatureFlags.NativeCall, FeatureFlags.NativeCallPlus)), LabsCategory.Calls),
            LabsStatePreview(aLabsState(features = previewFeatures(FeatureFlags.SendMediaAsSeparateMessages)), LabsCategory.Messages),
            LabsStatePreview(aLabsState(features = previewFeatures()), LabsCategory.Interface),
            LabsStatePreview(aLabsState(features = previewFeatures()).copy(showSaveError = true), LabsCategory.Calls),
            LabsStatePreview(aLabsState().copy(showLoadError = true)),
        )

    private fun previewFeatures(vararg enabled: FeatureFlags) = FeatureFlags.entries.filter { it.isInLabs }.map {
        FeatureUiModel(key = it.key, title = it.title, description = it.description, isEnabled = it in enabled, icon = null)
    }
}

internal fun aLabsState(
    features: List<FeatureUiModel> = emptyList(),
    isApplyingChanges: Boolean = false,
) = LabsState(
    sections = features.labsSections(),
    isApplyingChanges = isApplyingChanges,
    showSaveError = false,
    showLoadError = false,
    eventSink = {},
)

internal fun aFeatureList() = listOf(
    FeatureUiModel(
        key = "feature_1",
        title = "Feature 1",
        description = "This is a description of feature 1.",
        isEnabled = true,
        icon = IconSource.Resource(CompoundDrawables.ic_compound_threads),
    ),
    FeatureUiModel(
        key = "feature_2",
        title = "Feature 2",
        description = "This is a description of feature 2.",
        isEnabled = false,
        icon = IconSource.Resource(CompoundDrawables.ic_compound_video_call),
    )
)
