/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.labs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.preferences.impl.R
import io.element.android.features.preferences.impl.model.EnabledFeature
import io.element.android.features.preferences.impl.tasks.ClearCacheUseCase
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.designsystem.icons.CompoundDrawables
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.ui.model.FeatureUiModel
import io.element.android.services.toolbox.api.strings.StringProvider
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Inject
class LabsPresenter(
    private val stringProvider: StringProvider,
    private val featureFlagService: FeatureFlagService,
    private val clearCacheUseCase: ClearCacheUseCase,
) : Presenter<LabsState> {
    @Composable
    override fun present(): LabsState {
        val coroutineScope = rememberCoroutineScope()
        val writes = remember { Mutex() }
        var enabledFeatures by remember { mutableStateOf(emptyList<EnabledFeature>()) }
        var showSaveError by remember { mutableStateOf(false) }
        var showLoadError by remember { mutableStateOf(false) }
        LaunchedEffect(showLoadError) {
            if (showLoadError) return@LaunchedEffect
            runCatchingExceptions {
                val features = featureFlagService.getAvailableFeatures(isInLabs = true)
                val flows = features.map { feature ->
                    featureFlagService.isFeatureEnabledFlow(feature).map { EnabledFeature(feature, it) }
                }
                combine(flows) { it.toList() }.collect { enabledFeatures = it }
            }.onFailure {
                enabledFeatures = emptyList()
                showLoadError = true
            }
        }
        var isApplyingChanges by remember { mutableStateOf(false) }
        val featureUiModels = createUiModels(enabledFeatures)
        val sections = remember(featureUiModels) {
            featureUiModels.labsSections()
        }

        fun handleEvent(event: LabsEvent) {
            when (event) {
                LabsEvent.RetryLoad -> showLoadError = false
                LabsEvent.DismissSaveError -> showSaveError = false
                is LabsEvent.ToggleFeature -> coroutineScope.launch {
                    writes.withLock {
                        if (isApplyingChanges || showSaveError) return@withLock
                        val feature = enabledFeatures.firstOrNull { it.feature.key == event.feature.key }?.feature ?: return@withLock
                        // A queued tap can run before the previous write reaches the UI.
                        val saved = runCatchingExceptions {
                            if (labsRestriction(feature.key) { featureFlagService.isFeatureEnabled(it) } != null) return@withLock
                            val target = !featureFlagService.isFeatureEnabled(feature)
                            featureFlagService.setFeatureEnabled(feature, target) && featureFlagService.isFeatureEnabled(feature) == target
                        }.getOrDefault(false)
                        if (!saved) {
                            showSaveError = true
                            return@withLock
                        }
                        if (feature.key == FeatureFlags.Threads.key) {
                            clearCacheUseCase()
                            isApplyingChanges = true
                        }
                    }
                }
            }
        }
        return LabsState(
            sections = sections,
            isApplyingChanges = isApplyingChanges,
            showSaveError = showSaveError,
            showLoadError = showLoadError,
            eventSink = ::handleEvent,
        )
    }

    @Composable
    private fun createUiModels(
        enabledFeatures: List<EnabledFeature>,
    ): ImmutableList<FeatureUiModel> {
        return enabledFeatures.map { enabledFeature ->
            key(enabledFeature.feature.key) {
                val title = when (enabledFeature.feature) {
                    FeatureFlags.VideoNotes -> stringProvider.getString(R.string.screen_labs_enable_video_notes)
                    FeatureFlags.ProximityEarpiecePlayback -> stringProvider.getString(R.string.screen_labs_enable_proximity_earpiece)
                    FeatureFlags.Threads -> stringProvider.getString(R.string.screen_labs_enable_threads)
                    FeatureFlags.PhoneVoiceLayout ->
                        stringProvider.getString(R.string.screen_labs_enable_phone_voice_layout)
                    FeatureFlags.SendMediaAsSeparateMessages ->
                        stringProvider.getString(R.string.screen_labs_enable_send_media_as_separate_messages)
                    FeatureFlags.ShareMxidShortcut ->
                        stringProvider.getString(R.string.screen_labs_enable_share_mxid_shortcut)
                    FeatureFlags.MessageMultiSelect ->
                        stringProvider.getString(R.string.screen_labs_enable_message_multi_select)
                    FeatureFlags.FavoritesPinnedToTop ->
                        stringProvider.getString(R.string.screen_labs_enable_favorites_pinned_to_top)
                    FeatureFlags.PhoneIncomingCall ->
                        stringProvider.getString(R.string.screen_labs_enable_phone_incoming_call)
                    FeatureFlags.RoomListCallShortcut ->
                        stringProvider.getString(R.string.screen_labs_enable_room_list_call_shortcut)
                    FeatureFlags.AnswerCallOnLockScreen ->
                        stringProvider.getString(R.string.screen_labs_enable_answer_call_on_lock_screen)
                    FeatureFlags.SendGalleryMessages -> stringProvider.getString(R.string.screen_labs_enable_gallery)
                    FeatureFlags.Knock -> stringProvider.getString(R.string.screen_labs_enable_knocking)
                    FeatureFlags.BuiltInPush -> stringProvider.getString(R.string.screen_labs_enable_builtin_push)
                    FeatureFlags.NativeCall -> stringProvider.getString(R.string.screen_labs_enable_native_calls)
                    else -> enabledFeature.feature.title
                }
                val description = when (enabledFeature.feature) {
                    FeatureFlags.VideoNotes -> stringProvider.getString(R.string.screen_labs_enable_video_notes_description)
                    FeatureFlags.ProximityEarpiecePlayback -> stringProvider.getString(R.string.screen_labs_enable_proximity_earpiece_description)
                    FeatureFlags.Threads -> stringProvider.getString(R.string.screen_labs_enable_threads_description)
                    FeatureFlags.PhoneVoiceLayout ->
                        stringProvider.getString(R.string.screen_labs_enable_phone_voice_layout_description)
                    FeatureFlags.SendMediaAsSeparateMessages ->
                        stringProvider.getString(R.string.screen_labs_enable_send_media_as_separate_messages_description)
                    FeatureFlags.ShareMxidShortcut ->
                        stringProvider.getString(R.string.screen_labs_enable_share_mxid_shortcut_description)
                    FeatureFlags.MessageMultiSelect ->
                        stringProvider.getString(R.string.screen_labs_enable_message_multi_select_description)
                    FeatureFlags.FavoritesPinnedToTop ->
                        stringProvider.getString(R.string.screen_labs_enable_favorites_pinned_to_top_description)
                    FeatureFlags.PhoneIncomingCall ->
                        stringProvider.getString(R.string.screen_labs_enable_phone_incoming_call_description)
                    FeatureFlags.RoomListCallShortcut ->
                        stringProvider.getString(R.string.screen_labs_enable_room_list_call_shortcut_description)
                    FeatureFlags.AnswerCallOnLockScreen ->
                        stringProvider.getString(R.string.screen_labs_enable_answer_call_on_lock_screen_description)
                    FeatureFlags.SendGalleryMessages -> stringProvider.getString(R.string.screen_labs_enable_gallery_separate_note)
                    FeatureFlags.Knock -> stringProvider.getString(R.string.screen_labs_enable_knocking_description)
                    FeatureFlags.BuiltInPush -> stringProvider.getString(R.string.screen_labs_enable_builtin_push_description)
                    FeatureFlags.NativeCall -> stringProvider.getString(R.string.screen_labs_enable_native_calls_description_android)
                    FeatureFlags.NativeCallPlus -> stringProvider.getString(R.string.screen_labs_native_plus_description_android)
                    else -> enabledFeature.feature.description
                }
                val icon = when (enabledFeature.feature) {
                    FeatureFlags.VideoNotes, FeatureFlags.NativeCall, FeatureFlags.NativeCallPlus -> CompoundDrawables.ic_compound_video_call
                    FeatureFlags.ProximityEarpiecePlayback, FeatureFlags.PhoneVoiceLayout -> CompoundDrawables.ic_compound_voice_call
                    FeatureFlags.Threads -> CompoundDrawables.ic_compound_threads
                    FeatureFlags.ShareMxidShortcut -> CompoundDrawables.ic_compound_copy
                    FeatureFlags.MessageMultiSelect -> CompoundDrawables.ic_compound_check_circle
                    FeatureFlags.FavoritesPinnedToTop -> CompoundDrawables.ic_compound_favourite
                    FeatureFlags.PhoneIncomingCall -> CompoundDrawables.ic_compound_voice_call_solid
                    FeatureFlags.RoomListCallShortcut -> CompoundDrawables.ic_compound_video_call_solid
                    FeatureFlags.AnswerCallOnLockScreen -> CompoundDrawables.ic_compound_lock_off
                    FeatureFlags.SendMediaAsSeparateMessages, FeatureFlags.SendGalleryMessages -> CompoundDrawables.ic_compound_image
                    FeatureFlags.Knock -> CompoundDrawables.ic_compound_ask_to_join
                    FeatureFlags.BuiltInPush -> CompoundDrawables.ic_compound_notifications_solid
                    else -> null
                }
                remember(enabledFeature, title, description) {
                    FeatureUiModel(
                        key = enabledFeature.feature.key,
                        title = title,
                        description = description,
                        icon = icon?.let(IconSource::Resource),
                        isEnabled = enabledFeature.isEnabled
                    )
                }
            }
        }.toImmutableList()
    }
}
