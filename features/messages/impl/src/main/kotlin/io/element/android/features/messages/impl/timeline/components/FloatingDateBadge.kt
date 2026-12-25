/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemDaySeparatorModel
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Surface
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.floatingDateBadgeBackground
import io.element.android.libraries.designsystem.utils.animateScrollToItemTop
import io.element.android.libraries.matrix.api.core.UniqueId
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun BoxScope.FloatingDateBadgeOverlay(
    lazyListState: LazyListState,
    timelineItems: ImmutableList<TimelineItem>,
    isLive: Boolean,
    topOffset: Dp = 0.dp,
) {
    val updatedTimelineItems by rememberUpdatedState(timelineItems)
    val scope = rememberCoroutineScope()
    var scrollJob: Job? by remember { mutableStateOf(null) }

    val lastVisibleItemWithTimestamp by remember {
        derivedStateOf {
            var index = lazyListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf null
            while (index >= 0) {
                when (val item = updatedTimelineItems.getOrNull(index)) {
                    is TimelineItem.Event -> return@derivedStateOf item
                    is TimelineItem.Virtual -> if (item.model is TimelineItemDaySeparatorModel) return@derivedStateOf item
                    is TimelineItem.GroupedEvents -> return@derivedStateOf item.events.firstOrNull()
                    null -> Unit
                }
                index--
            }
            null
        }
    }

    var formattedDate: String? by remember { mutableStateOf(null) }
    var activeTapScrolls by remember { mutableIntStateOf(0) }
    val suppressBadgeUpdates by remember { derivedStateOf { activeTapScrolls > 0 } }
    LaunchedEffect(lastVisibleItemWithTimestamp, suppressBadgeUpdates) {
        if (!suppressBadgeUpdates) {
            lastVisibleItemWithTimestamp?.formattedDate()?.let { formattedDate = it }
        }
    }

    val isAtBottom by remember {
        derivedStateOf {
            lazyListState.firstVisibleItemIndex < 3 && isLive
        }
    }

    var isBadgeVisible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        snapshotFlow { lazyListState.isScrollInProgress }
            .collectLatest { isScrolling ->
                if (isScrolling) {
                    isBadgeVisible = true
                } else {
                    delay(2000.milliseconds)
                    isBadgeVisible = false
                }
            }
    }

    val showBadge = isBadgeVisible && !isAtBottom && formattedDate != null

    AnimatedVisibility(
        visible = showBadge,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 8.dp + topOffset)
            .clearAndSetSemantics {
                hideFromAccessibility()
            },
        enter = fadeIn(animationSpec = tween(150)),
        exit = fadeOut(animationSpec = tween(300)),
    ) {
        formattedDate?.let { dateText ->
            FloatingDateBadge(
                modifier = Modifier.padding(8.dp),
                dateText = dateText,
                onClick = {
                    scrollJob?.cancel()
                    scrollJob = scope.launch {
                        activeTapScrolls++
                        try {
                            val tracker = DateJumpPaginationTracker()
                            while (true) {
                                val divider = findDayDividerIndex(updatedTimelineItems, dateText)
                                if (divider >= 0) {
                                    lazyListState.animateScrollToItemTop(divider)
                                    return@launch
                                }
                                if (tracker.shouldStop(oldestEventMarker(updatedTimelineItems))) return@launch
                                lazyListState.scrollToItem(updatedTimelineItems.lastIndex)
                                delay(500.milliseconds)
                            }
                        } finally {
                            activeTapScrolls--
                        }
                    }
                },
            )
        }
    }
}

internal fun oldestEventMarker(items: List<TimelineItem>): UniqueId? {
    for (item in items.asReversed()) {
        when (item) {
            is TimelineItem.Event -> return item.id
            is TimelineItem.GroupedEvents -> item.events.firstOrNull()?.let { return it.id }
            is TimelineItem.Virtual -> Unit
        }
    }
    return null
}

internal class DateJumpPaginationTracker {
    private var previousOldest: UniqueId? = null
    private var unchangedIterations = 0

    fun shouldStop(oldestMarker: UniqueId?): Boolean {
        if (oldestMarker == null) return true
        if (oldestMarker == previousOldest) {
            unchangedIterations++
            return unchangedIterations >= 6
        }
        previousOldest = oldestMarker
        unchangedIterations = 0
        return false
    }
}

internal fun findDayDividerIndex(items: List<TimelineItem>, formattedDate: String): Int =
    items.indexOfFirst { item ->
        item is TimelineItem.Virtual &&
            (item.model as? TimelineItemDaySeparatorModel)?.formattedDate == formattedDate
    }

@Composable
internal fun FloatingDateBadge(
    dateText: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = if (onClick != null) {
            modifier.clickable(onClick = onClick)
        } else {
            modifier
        },
        shape = RoundedCornerShape(16.dp),
        color = ElementTheme.colors.floatingDateBadgeBackground,
        shadowElevation = 4.dp,
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            text = dateText,
            style = ElementTheme.typography.fontBodyMdMedium,
            color = ElementTheme.colors.textPrimary,
        )
    }
}

@PreviewsDayNight
@Composable
internal fun FloatingDateBadgePreview() = ElementPreview {
    Box(modifier = Modifier.padding(16.dp)) {
        FloatingDateBadge(dateText = "March 9, 2026")
    }
}
