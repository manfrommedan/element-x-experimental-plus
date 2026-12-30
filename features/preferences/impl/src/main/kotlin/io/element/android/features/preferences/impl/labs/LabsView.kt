/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.labs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.preferences.impl.R
import io.element.android.libraries.designsystem.atomic.molecules.IconTitleSubtitleMolecule
import io.element.android.libraries.designsystem.atomic.pages.HeaderFooterPage
import io.element.android.libraries.designsystem.components.BigIcon
import io.element.android.libraries.designsystem.components.ProgressDialog
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.components.list.SwitchListItem
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.ui.strings.CommonStrings

/**
 * The contents of the Labs screen.
 * Design: https://www.figma.com/design/V0dkfRAW6T3yCQKjahpzkX/ER-46-EX--Threads?node-id=2004-27319&t=yssy1yYYigsGON3s-0
 */
@Composable
fun LabsView(
    state: LabsState,
    category: LabsCategory?,
    onOpenCategory: (LabsCategory) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.isApplyingChanges) {
        ProgressDialog()
    }
    if (state.showLoadError) {
        ErrorDialog(
            content = stringResource(R.string.error_labs_load_android),
            submitText = stringResource(CommonStrings.action_retry),
            onSubmit = { state.eventSink(LabsEvent.RetryLoad) },
            onDismiss = onBack,
        )
    } else if (state.showSaveError) {
        ErrorDialog(
            content = stringResource(R.string.error_labs_save_android),
            onSubmit = { state.eventSink(LabsEvent.DismissSaveError) },
        )
    }

    BackHandler(
        enabled = !state.isApplyingChanges,
        onBack = onBack,
    )

    HeaderFooterPage(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding(),
        topBar = {
            TopAppBar(
                titleStr = stringResource(category?.titleResId ?: R.string.screen_labs_title),
                navigationIcon = {
                    BackButton(onClick = onBack, enabled = !state.isApplyingChanges)
                }
            )
        },
        header = {
            if (category == null) {
                IconTitleSubtitleMolecule(
                    modifier = Modifier.padding(top = 24.dp, start = 24.dp, end = 24.dp),
                    title = stringResource(R.string.screen_labs_header_title),
                    subTitle = stringResource(R.string.screen_labs_header_description),
                    iconStyle = BigIcon.Style.Default(CompoundIcons.Labs())
                )
            }
        },
        contentPadding = PaddingValues(),
        content = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 20.dp),
            ) {
                if (category == null) {
                    val categories = state.sections.filterNot { it.category == LabsCategory.Upstream }
                    items(categories, key = { it.category.name }) { section ->
                        val icon = when (section.category) {
                            LabsCategory.Calls -> CompoundIcons.VideoCall()
                            LabsCategory.Messages -> CompoundIcons.Image()
                            LabsCategory.Interface -> CompoundIcons.Settings()
                            LabsCategory.Upstream -> CompoundIcons.Labs()
                        }
                        ListItem(
                            content = { Text(stringResource(section.category.titleResId)) },
                            leadingContent = ListItemContent.Icon(IconSource.Vector(icon)),
                            trailingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.ChevronRight())),
                            onClick = { onOpenCategory(section.category) },
                        )
                    }
                }
                val section = state.sections.firstOrNull { it.category == (category ?: LabsCategory.Upstream) }
                if (section != null) {
                    if (category == null || category == LabsCategory.Calls) {
                        item(key = "section-title") {
                            Text(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
                                text = stringResource(section.headingResId),
                                style = ElementTheme.typography.fontBodyLgMedium,
                                color = ElementTheme.colors.textSecondary,
                            )
                        }
                    }
                    items(items = section.features, key = { it.key }) { feature ->
                        val restriction = labsRestriction(feature.key, section::isEnabled)
                        SwitchListItem(
                            leadingContent = feature.icon?.let { ListItemContent.Icon(it) },
                            headline = feature.title,
                            supportingText = restriction?.let { stringResource(it.reasonResId) } ?: feature.description,
                            value = restriction?.effectiveValue ?: feature.isEnabled,
                            enabled = restriction == null,
                            onChange = {
                                state.eventSink(LabsEvent.ToggleFeature(feature))
                            }
                        )
                    }
                }
            }
        }
    )
}

@PreviewsDayNight
@Composable
internal fun LabsViewPreview(@PreviewParameter(LabsStatePreviewParam::class) preview: LabsStatePreview) {
    ElementPreview {
        LabsView(state = preview.state, category = preview.category, onOpenCategory = {}, onBack = {})
    }
}
