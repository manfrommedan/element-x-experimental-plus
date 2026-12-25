/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import android.text.Layout
import android.text.SpannedString
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.messages.impl.timeline.LocalTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.model.event.AN_EMOJI_ONLY_TEXT
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextBasedContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextBasedContentPreviewParam
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.urlpreview.LocalPermalinkParser
import io.element.android.features.messages.impl.urlpreview.LocalUrlPreviewService
import io.element.android.features.messages.impl.urlpreview.UrlPreviewData
import io.element.android.features.messages.impl.urlpreview.findFirstPreviewableUrl
import io.element.android.features.messages.impl.utils.containsOnlyEmojis
import io.element.android.libraries.androidutils.text.LinkifyHelper
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.text.roundToPx
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import io.element.android.libraries.htmlrenderer.api.DocumentNode
import io.element.android.libraries.htmlrenderer.api.MentionNodeContent
import io.element.android.libraries.htmlrenderer.api.ui.HtmlMessageContent
import io.element.android.libraries.textcomposer.ElementRichTextEditorStyle
import io.element.android.libraries.textcomposer.mentions.LocalMentionSpanUpdater
import io.element.android.libraries.textcomposer.mentions.limitMentionPillWidth
import io.element.android.libraries.ui.common.layout.ContentAvoidingLayout
import io.element.android.libraries.ui.common.layout.ContentAvoidingLayoutData
import io.element.android.wysiwyg.compose.EditorStyledText
import io.element.android.wysiwyg.link.Link

@Composable
fun TimelineItemTextView(
    content: TimelineItemTextBasedContent,
    showUrlPreviews: Boolean,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    modifier: Modifier = Modifier,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit = {},
) {
    // The View <-> Compose interop is not working well with Compose UI tests (it loops indefinitely), so we skip it in the UI test mode.
    if (LocalUiTestMode.current) return

    val isInPreview = LocalInspectionMode.current
    val emojiOnly = remember(content.body, content.formattedBody, isInPreview) {
        content.formattedBody.toString() == content.body &&
            content.body.replace(" ", "").let { body ->
                if (isInPreview) body == AN_EMOJI_ONLY_TEXT else body.containsOnlyEmojis()
            }
    }
    val textStyle = when {
        emojiOnly -> ElementTheme.typography.fontHeadingXlRegular
        else -> ElementTheme.typography.fontBodyLgRegular
    }

    CompositionLocalProvider(
        LocalContentColor provides ElementTheme.colors.textPrimary,
        LocalTextStyle provides textStyle,
    ) {
        // When the new timeline event renderer is enabled and the message has a parsed tree, render it
        // natively with Compose. Otherwise fall back to the legacy rich text editor view below.
        val messageTree = content.messageTree
        if (LocalTimelineEventRendererConfig.current.isComposeRendererEnabled && messageTree != null) {
            NewRendererTextView(
                content = content,
                messageTree = messageTree,
                showUrlPreviews = showUrlPreviews,
                onLinkClick = onLinkClick,
                onLinkLongClick = onLinkLongClick,
                modifier = modifier,
                onContentLayoutChange = onContentLayoutChange
            )
        } else {
            LegacyRendererTextView(
                content = content,
                showUrlPreviews = showUrlPreviews,
                onLinkClick = onLinkClick,
                onLinkLongClick = onLinkLongClick,
                modifier = modifier,
                onContentLayoutChange = onContentLayoutChange
            )
        }
    }
}

@Composable
private fun NewRendererTextView(
    content: TimelineItemTextBasedContent,
    messageTree: DocumentNode,
    showUrlPreviews: Boolean,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit,
    modifier: Modifier = Modifier,
) {
    val urlPreviewService = LocalUrlPreviewService.current
    val permalinkParser = LocalPermalinkParser.current
    val previewUrl = remember(content.formattedBody, content.htmlDocument, permalinkParser, showUrlPreviews) {
        if (showUrlPreviews) {
            findFirstPreviewableUrl(content.formattedBody, content.htmlDocument, permalinkParser)
        } else {
            null
        }
    }
    val preview by produceState<UrlPreviewData?>(null, previewUrl, urlPreviewService) {
        value = previewUrl?.let { urlPreviewService.getPreview(it).getOrNull() }
    }
    Column(modifier.semantics { contentDescription = content.plainText }) {
        preview?.let { data ->
            TimelineItemUrlPreviewView(
                preview = data,
                onClick = onLinkClick,
                onLongClick = onLinkLongClick,
                cardWidth = 244.dp,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        HtmlMessageContent(
            node = messageTree,
            currentUserId = LocalTimelineEventRendererConfig.current.currentUserId,
            onLinkClick = { url, text -> onLinkClick(Link(url = url, text = text)) },
            onLinkLongClick = { url, text -> onLinkLongClick(Link(url = url, text = text)) },
            onMentionClick = { mention ->
                when (mention) {
                    is MentionNodeContent.Room -> onLinkClick(Link(url = mention.permalinkUrl, text = mention.displayText))
                    is MentionNodeContent.User -> onLinkClick(Link(url = mention.permalinkUrl, text = mention.displayText))
                    is MentionNodeContent.Everyone -> { /* No action for @room mentions */ }
                }
            },
            onContentLayoutChange = { data ->
                onContentLayoutChange(
                    ContentAvoidingLayoutData(
                        contentWidth = data.contentWidth,
                        contentHeight = data.contentHeight,
                        nonOverlappingContentWidth = data.nonOverlappingContentWidth,
                        nonOverlappingContentHeight = data.nonOverlappingContentHeight,
                    )
                )
            },
        )
    }
}

@Composable
private fun LegacyRendererTextView(
    content: TimelineItemTextBasedContent,
    showUrlPreviews: Boolean,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = getTextWithResolvedMentions(content)
    val fontScale = LocalTimelineEventRendererConfig.current.fontScale
    val urlPreviewService = LocalUrlPreviewService.current
    val permalinkParser = LocalPermalinkParser.current
    // Only look for a previewable url when the feature is on, so with previews disabled the timeline
    // does no preview-specific work and behaves like upstream.
    val previewUrl = remember(content.formattedBody, content.htmlDocument, permalinkParser, showUrlPreviews) {
        if (showUrlPreviews) {
            findFirstPreviewableUrl(content.formattedBody, content.htmlDocument, permalinkParser)
        } else {
            null
        }
    }
    val urlPreview by produceState<UrlPreviewData?>(null, previewUrl, urlPreviewService) {
        value = previewUrl?.let { urlPreviewService.getPreview(it).getOrNull() }
    }
    val preview = urlPreview
    if (preview != null) {
        val density = LocalDensity.current
        var previewSize by remember { mutableStateOf(Size.Zero) }
        var textLayout by remember { mutableStateOf<Layout?>(null) }
        val spacingPx = with(density) { 6.dp.roundToPx() }
        val minPreviewWidthPx = with(density) { 244.dp.roundToPx() }
        val maxPreviewWidthPx = with(density) { 296.dp.roundToPx() }
        var previewCardWidthPx by remember(minPreviewWidthPx) { mutableIntStateOf(minPreviewWidthPx) }

        fun updateLayoutData() {
            val currentTextLayout = textLayout ?: return
            previewCardWidthPx = currentTextLayout.width.coerceIn(minPreviewWidthPx, maxPreviewWidthPx)
            val previewWidth = previewSize.width.toInt()
            val previewHeight = previewSize.height.toInt()
            val textWidth = currentTextLayout.width
            val textHeight = currentTextLayout.height
            val lastLineWidth = currentTextLayout.getLineWidth(currentTextLayout.lineCount - 1).toInt()
            val lastLineHeight = currentTextLayout.getLineBottom(currentTextLayout.lineCount - 1)
            onContentLayoutChange(
                ContentAvoidingLayoutData(
                    contentWidth = maxOf(previewWidth, textWidth),
                    contentHeight = previewHeight + spacingPx + textHeight,
                    nonOverlappingContentWidth = lastLineWidth,
                    nonOverlappingContentHeight = previewHeight + spacingPx + lastLineHeight,
                )
            )
        }

        Column(
            modifier = modifier
                .semantics { contentDescription = content.plainText }
                .limitMentionPillWidth(text)
        ) {
            TimelineItemUrlPreviewView(
                preview = preview,
                onClick = onLinkClick,
                onLongClick = onLinkLongClick,
                cardWidth = with(density) { previewCardWidthPx.toDp() },
                modifier = Modifier.onSizeChanged { size ->
                    previewSize = Size(size.width.toFloat(), size.height.toFloat())
                    updateLayoutData()
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            EditorStyledText(
                text = text,
                onLinkClickedListener = onLinkClick,
                onLinkLongClickedListener = onLinkLongClick,
                style = ElementRichTextEditorStyle.textStyle(fontScale = fontScale),
                onTextLayout = { layout ->
                    textLayout = layout
                    updateLayoutData()
                },
                releaseOnDetach = false,
            )
        }
    } else {
        Box(
            modifier
                .semantics { contentDescription = content.plainText }
                .limitMentionPillWidth(text)
        ) {
            EditorStyledText(
                text = text,
                onLinkClickedListener = onLinkClick,
                onLinkLongClickedListener = onLinkLongClick,
                style = ElementRichTextEditorStyle.textStyle(fontScale = fontScale),
                onTextLayout = ContentAvoidingLayout.measureLegacyLastTextLine(onContentLayoutChange = onContentLayoutChange),
                releaseOnDetach = false,
            )
        }
    }
}

@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
@Composable
internal fun getTextWithResolvedMentions(content: TimelineItemTextBasedContent): CharSequence {
    val mentionSpanUpdater = LocalMentionSpanUpdater.current
    val bodyWithResolvedMentions = mentionSpanUpdater.rememberMentionSpans(content.formattedBody)
    return SpannedString.valueOf(bodyWithResolvedMentions)
}

@PreviewsDayNight
@Composable
internal fun TimelineItemTextViewPreview(
    @PreviewParameter(TimelineItemTextBasedContentPreviewParam::class) content: TimelineItemTextBasedContent
) = ElementPreview {
    TimelineItemTextView(
        content = content,
        showUrlPreviews = false,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}

@Preview
@Composable
internal fun TimelineItemTextViewWithLinkifiedUrlPreview() = ElementPreview {
    val content = aTimelineItemTextContent(
        formattedBody = LinkifyHelper.linkify("The link should end after the first '?' (url: github.com/element-hq/element-x-android/README?)?.")
    )
    TimelineItemTextView(
        content = content,
        showUrlPreviews = false,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}

@Preview
@Composable
internal fun TimelineItemTextViewWithLinkifiedUrlAndNestedParenthesisPreview() = ElementPreview {
    val content = aTimelineItemTextContent(
        formattedBody = LinkifyHelper.linkify("The link should end after the '(ME)' ((url: github.com/element-hq/element-x-android/READ(ME)))!")
    )
    TimelineItemTextView(
        content = content,
        showUrlPreviews = false,
        onLinkClick = {},
        onLinkLongClick = {},
    )
}
