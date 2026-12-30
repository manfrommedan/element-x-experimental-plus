/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.labs

import androidx.annotation.StringRes
import io.element.android.features.preferences.impl.R
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.ui.model.FeatureUiModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

data class LabsState(
    val sections: ImmutableList<LabsSection>,
    val isApplyingChanges: Boolean,
    val showSaveError: Boolean,
    val showLoadError: Boolean,
    val eventSink: (LabsEvent) -> Unit,
) {
    val features: ImmutableList<FeatureUiModel>
        get() = sections.flatMap { it.features }.toImmutableList()
}

data class LabsSection(
    val category: LabsCategory,
    val features: ImmutableList<FeatureUiModel>,
) {
    internal fun isEnabled(flag: FeatureFlags) = features.any { it.key == flag.key && it.isEnabled }

    @get:StringRes
    internal val headingResId: Int
        get() = when {
            category != LabsCategory.Calls -> category.titleResId
            !isEnabled(FeatureFlags.NativeCall) -> R.string.screen_labs_mode_web_android
            isEnabled(FeatureFlags.NativeCallPlus) -> R.string.screen_labs_mode_native_plus_android
            else -> R.string.screen_labs_mode_native_android
        }
}

enum class LabsCategory(@StringRes val titleResId: Int, vararg flags: FeatureFlags) {
    Calls(
        R.string.screen_labs_section_calls,
        FeatureFlags.NativeCall,
        FeatureFlags.NativeCallPlus,
        FeatureFlags.PhoneVoiceLayout,
        FeatureFlags.PhoneIncomingCall,
        FeatureFlags.AnswerCallOnLockScreen,
        FeatureFlags.RoomListCallShortcut,
    ),
    Messages(
        R.string.screen_labs_section_messages_android,
        FeatureFlags.MessageMultiSelect,
        FeatureFlags.VideoNotes,
        FeatureFlags.ProximityEarpiecePlayback,
        FeatureFlags.SendMediaAsSeparateMessages,
        FeatureFlags.SendGalleryMessages,
    ),
    Interface(
        R.string.screen_labs_section_interface_android,
        FeatureFlags.FavoritesPinnedToTop,
        FeatureFlags.ShareMxidShortcut,
        FeatureFlags.BuiltInPush,
    ),
    Upstream(R.string.screen_labs_section_upstream);

    internal val keys = flags.map { it.key }
}

internal fun List<FeatureUiModel>.labsSections(): ImmutableList<LabsSection> {
    val remaining = associateByTo(linkedMapOf()) { it.key }
    return LabsCategory.entries.mapNotNull { category ->
        val items = if (category == LabsCategory.Upstream) remaining.values.toList() else category.keys.mapNotNull(remaining::remove)
        if (items.isEmpty()) null else LabsSection(category, items.toImmutableList())
    }.toImmutableList()
}

internal enum class LabsRestriction(@StringRes val reasonResId: Int, val effectiveValue: Boolean) {
    RequiresNative(R.string.screen_labs_requires_native_android, false),
    RequiresNativePlus(R.string.screen_labs_requires_native_plus_android, false),
    StandardLockScreen(R.string.screen_labs_standard_lock_screen_android, true),
    SeparateMessages(R.string.screen_labs_requires_grouped_media_android, false),
}

internal inline fun labsRestriction(key: String, enabled: (FeatureFlags) -> Boolean): LabsRestriction? {
    return when (key) {
        FeatureFlags.NativeCallPlus.key ->
            if (!enabled(FeatureFlags.NativeCall)) LabsRestriction.RequiresNative else null
        FeatureFlags.PhoneVoiceLayout.key,
        FeatureFlags.PhoneIncomingCall.key,
        FeatureFlags.AnswerCallOnLockScreen.key,
        FeatureFlags.RoomListCallShortcut.key -> when {
            !enabled(FeatureFlags.NativeCall) || enabled(FeatureFlags.NativeCallPlus) -> null
            key == FeatureFlags.AnswerCallOnLockScreen.key -> LabsRestriction.StandardLockScreen
            else -> LabsRestriction.RequiresNativePlus
        }
        FeatureFlags.SendGalleryMessages.key ->
            if (enabled(FeatureFlags.SendMediaAsSeparateMessages)) LabsRestriction.SeparateMessages else null
        else -> null
    }
}
