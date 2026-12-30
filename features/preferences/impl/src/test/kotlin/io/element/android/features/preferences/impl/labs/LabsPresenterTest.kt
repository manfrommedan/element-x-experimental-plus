/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.labs

import com.google.common.truth.Truth.assertThat
import io.element.android.features.preferences.impl.R
import io.element.android.features.preferences.impl.tasks.ClearCacheUseCase
import io.element.android.features.preferences.impl.tasks.FakeClearCacheUseCase
import io.element.android.libraries.featureflag.api.CallCustomization
import io.element.android.libraries.featureflag.api.Feature
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.api.callCustomizationFlow
import io.element.android.libraries.featureflag.test.FakeFeature
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.services.toolbox.test.strings.FakeStringProvider
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LabsPresenterTest {
    @Test
    fun `retry after a read failure restores the ongoing subscription`() = runTest {
        val flag = FeatureFlags.NativeCall
        val store = FakeFeatureFlagService(getAvailableFeaturesResult = { _, _ -> listOf(flag) })
        val service = object : FeatureFlagService by store {
            var failed = false
            override fun isFeatureEnabledFlow(feature: Feature) = flow {
                if (!failed) {
                    failed = true
                    error("Read failed")
                }
                store.isFeatureEnabledFlow(feature).collect { emit(it) }
            }
        }
        createLabsPresenter(featureFlagService = service).test {
            skipItems(1)
            val failed = awaitItem()
            assertThat(failed.showLoadError).isTrue()
            failed.eventSink(LabsEvent.RetryLoad)
            assertThat(awaitItem().showLoadError).isFalse()
            assertThat(awaitItem().features.single().isEnabled).isFalse()
            store.setFeatureEnabled(flag, true)
            assertThat(awaitItem().features.single().isEnabled).isTrue()
        }
    }

    @Test
    fun `external changes update the open category and rejected writes leave it unchanged`() = runTest {
        val flag = FeatureFlags.NativeCall
        val store = FakeFeatureFlagService(getAvailableFeaturesResult = { _, _ -> listOf(flag) })
        val service = object : FeatureFlagService by store {
            override suspend fun setFeatureEnabled(feature: Feature, enabled: Boolean) = false
        }
        createLabsPresenter(featureFlagService = service).test {
            skipItems(1)
            assertThat(awaitItem().features.single().isEnabled).isFalse()
            store.setFeatureEnabled(flag, true)
            val updated = awaitItem()
            assertThat(updated.features.single().isEnabled).isTrue()
            updated.eventSink(LabsEvent.ToggleFeature(updated.features.single()))
            val rejected = awaitItem()
            assertThat(rejected.showSaveError).isTrue()
            assertThat(rejected.features.single().isEnabled).isTrue()
            rejected.eventSink(LabsEvent.DismissSaveError)
            assertThat(awaitItem().showSaveError).isFalse()
        }
    }

    @Test
    fun `call switches display the effective call policy in every engine mode`() = runTest {
        val flags = FakeFeatureFlagService()
        val choices = listOf(FeatureFlags.PhoneVoiceLayout, FeatureFlags.PhoneIncomingCall, FeatureFlags.AnswerCallOnLockScreen)
        val values = listOf(false, true)
        for (native in values) {
            flags.setFeatureEnabled(FeatureFlags.NativeCall, native)
            for (plus in values) {
                flags.setFeatureEnabled(FeatureFlags.NativeCallPlus, plus)
                val enabled = mapOf(FeatureFlags.NativeCall to native, FeatureFlags.NativeCallPlus to plus)
                for (choice in choices) {
                    val restriction = labsRestriction(choice.key) { enabled.getValue(it) }
                    for (saved in values) {
                        flags.setFeatureEnabled(choice, saved)
                        val policy = flags.callCustomizationFlow(choice).first()
                        val effective = if (choice == FeatureFlags.AnswerCallOnLockScreen) policy != CallCustomization.Disabled else policy.isEnabled
                        assertThat(restriction?.effectiveValue ?: saved).isEqualTo(effective)
                    }
                }
            }
        }
    }

    @Test
    fun `rapid taps while a write is pending use the last saved value`() = runTest {
        val flag = FeatureFlags.NativeCall
        val store = FakeFeatureFlagService(getAvailableFeaturesResult = { _, _ -> listOf(flag) })
        val firstWrite = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val writes = mutableListOf<Boolean>()
        val service = object : FeatureFlagService by store {
            override suspend fun setFeatureEnabled(feature: Feature, enabled: Boolean): Boolean {
                writes.add(enabled)
                if (writes.size == 1) {
                    firstWrite.complete(Unit)
                    release.await()
                }
                val result = store.setFeatureEnabled(feature, enabled)
                if (writes.size == 2) finished.complete(Unit)
                return result
            }
        }
        createLabsPresenter(featureFlagService = service).test {
            skipItems(1)
            val initial = awaitItem()
            val toggle = LabsEvent.ToggleFeature(initial.features.single())
            initial.eventSink(toggle)
            firstWrite.await()
            initial.eventSink(toggle)
            release.complete(Unit)
            finished.await()
            assertThat(writes).containsExactly(true, false).inOrder()
            assertThat(store.isFeatureEnabled(flag)).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `every available flag appears once and hidden call shortcuts stay hidden`() = runTest {
        val available = FeatureFlags.entries.filter { it.isInLabs && !it.isFinished }
        createLabsPresenter(getAvailableFeaturesResult = { _, _ -> available }).test {
            skipItems(1)
            val state = awaitItem()
            assertThat(state.features.map { it.key }).containsExactlyElementsIn(available.map { it.key })
            assertThat(state.sections.map { it.category }).containsExactlyElementsIn(LabsCategory.entries).inOrder()
            val calls = state.sections.single { it.category == LabsCategory.Calls }
            assertThat(calls.features.map { it.key }).containsExactly(
                FeatureFlags.NativeCall.key,
                FeatureFlags.NativeCallPlus.key,
                FeatureFlags.PhoneVoiceLayout.key,
                FeatureFlags.PhoneIncomingCall.key,
                FeatureFlags.AnswerCallOnLockScreen.key,
            ).inOrder()
        }
    }

    @Test
    fun `call settings follow the selected engine without clearing saved choices`() = runTest {
        val flags = listOf(FeatureFlags.NativeCall, FeatureFlags.NativeCallPlus, FeatureFlags.PhoneIncomingCall)
        createLabsPresenter(getAvailableFeaturesResult = { _, _ -> flags }).test {
            skipItems(1)
            val initial = awaitItem()
            val (native, plus, incoming) = initial.features
            assertThat(initial.sections.single().headingResId).isEqualTo(R.string.screen_labs_mode_web_android)
            initial.eventSink(LabsEvent.ToggleFeature(plus))
            initial.eventSink(LabsEvent.ToggleFeature(native))
            val standard = awaitItem()
            assertThat(standard.sections.single().headingResId).isEqualTo(R.string.screen_labs_mode_native_android)
            assertThat(standard.features[0].isEnabled).isTrue()
            assertThat(standard.features[1].isEnabled).isFalse()
            standard.eventSink(LabsEvent.ToggleFeature(incoming))
            standard.eventSink(LabsEvent.ToggleFeature(plus))
            val upgraded = awaitItem()
            assertThat(upgraded.sections.single().headingResId).isEqualTo(R.string.screen_labs_mode_native_plus_android)
            assertThat(upgraded.features[1].isEnabled).isTrue()
            assertThat(upgraded.features[2].isEnabled).isTrue()
            upgraded.eventSink(LabsEvent.ToggleFeature(native))
            val web = awaitItem()
            assertThat(web.sections.single().headingResId).isEqualTo(R.string.screen_labs_mode_web_android)
            assertThat(web.features[1].isEnabled).isTrue()
            web.eventSink(LabsEvent.ToggleFeature(incoming))
            assertThat(awaitItem().features[2].isEnabled).isFalse()
        }
    }

    @Test
    fun `gallery cannot be toggled while separate messages take priority`() = runTest {
        val flags = listOf(FeatureFlags.SendGalleryMessages, FeatureFlags.SendMediaAsSeparateMessages)
        createLabsPresenter(getAvailableFeaturesResult = { _, _ -> flags }).test {
            skipItems(1)
            val initial = awaitItem()
            val (separate, gallery) = initial.features
            initial.eventSink(LabsEvent.ToggleFeature(gallery))
            initial.eventSink(LabsEvent.ToggleFeature(separate))
            val grouped = awaitItem()
            assertThat(grouped.features.last().isEnabled).isFalse()
            grouped.eventSink(LabsEvent.ToggleFeature(gallery))
            assertThat(awaitItem().features.last().isEnabled).isTrue()
        }
    }

    @Test
    fun `present - ensures features are displayed in the correct order`() = runTest {
        val availableFeatures = listOf(
            FakeFeature(
                key = "feature_1",
                title = "Feature 1",
                isInLabs = true,
            ),
            FakeFeature(
                key = "feature_2",
                title = "Feature 3",
                isInLabs = true,
            )
        )
        val getAvailableFeaturesResult = lambdaRecorder<Boolean, Boolean, List<Feature>> { _, _ ->
            availableFeatures
        }
        createLabsPresenter(
            getAvailableFeaturesResult = getAvailableFeaturesResult,
        ).test {
            skipItems(1)
            val receivedFeatures = awaitItem().features
            assertThat(receivedFeatures).hasSize(2)
            assertThat(receivedFeatures[0].key).isEqualTo(availableFeatures[0].key)
            assertThat(receivedFeatures[1].key).isEqualTo(availableFeatures[1].key)
            getAvailableFeaturesResult.assertions().isCalledOnce()
                .with(value(false), value(true))
        }
    }

    @Test
    fun `present - ToggleFeature actually toggles the value`() = runTest {
        val availableFeatures = listOf(
            FakeFeature(
                key = "feature_1",
                title = "Feature 1",
                isInLabs = true,
            ),
        )
        createLabsPresenter(
            getAvailableFeaturesResult = { _, _ -> availableFeatures },
        ).test {
            skipItems(1)
            val initialItem = awaitItem()
            val feature = initialItem.features.first()
            assertThat(feature.isEnabled).isFalse()
            // Toggle the feature, should be true now
            initialItem.eventSink(LabsEvent.ToggleFeature(feature))
            assertThat(awaitItem().features.first().isEnabled).isTrue()
            // Toggle the feature, should be false now
            initialItem.eventSink(LabsEvent.ToggleFeature(feature))
            assertThat(awaitItem().features.first().isEnabled).isFalse()
        }
    }

    @Test
    fun `present - ToggleFeature with the 'Threads' feature resets the cache`() = runTest {
        val availableFeatures = listOf(
            FakeFeature(
                key = FeatureFlags.Threads.key,
                title = "Threads",
                isInLabs = true,
            ),
        )

        val clearCacheUseCase = FakeClearCacheUseCase()
        createLabsPresenter(
            getAvailableFeaturesResult = { _, _ -> availableFeatures },
            clearCacheUseCase = clearCacheUseCase,
        ).test {
            skipItems(1)
            val initialItem = awaitItem()
            val feature = initialItem.features.first()
            assertThat(feature.isEnabled).isFalse()
            assertThat(initialItem.isApplyingChanges).isFalse()
            // Toggle the feature
            initialItem.eventSink(LabsEvent.ToggleFeature(feature))
            assertThat(awaitItem().features.first().isEnabled).isTrue()
            // The clear cache use case should have been called
            assertThat(awaitItem().isApplyingChanges).isTrue()
            assertThat(clearCacheUseCase.executeHasBeenCalled).isTrue()
        }
    }

    private fun createLabsPresenter(
        getAvailableFeaturesResult: (Boolean, Boolean) -> List<Feature> = { _, _ -> emptyList() },
        clearCacheUseCase: ClearCacheUseCase = FakeClearCacheUseCase(),
        featureFlagService: FeatureFlagService = FakeFeatureFlagService(getAvailableFeaturesResult = getAvailableFeaturesResult),
    ): LabsPresenter {
        return LabsPresenter(
            stringProvider = FakeStringProvider(),
            featureFlagService = featureFlagService,
            clearCacheUseCase = clearCacheUseCase,
        )
    }
}
