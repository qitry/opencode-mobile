package ai.opencode.feature.transcript.rows

import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.feature.media.TranscriptMetrics
import ai.opencode.feature.transcript.LocalTranscriptRowContext
import ai.opencode.feature.transcript.R
import ai.opencode.feature.transcript.TranscriptDisclosureState
import ai.opencode.feature.transcript.TranscriptEntry
import ai.opencode.feature.transcript.markdown.rememberMarkdownBlocks
import ai.opencode.feature.transcript.markdown.ui.DisclosedContent
import ai.opencode.feature.transcript.markdown.ui.LocalMarkdownSecondary
import ai.opencode.feature.transcript.markdown.ui.MarkdownBlocksView
import ai.opencode.server.model.OpenCodeTranscriptItem
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

private val ThoughtMaxHeight = 220.dp

internal fun thoughtShouldAutoCollapse(previousInProgress: Boolean, inProgress: Boolean, manuallyToggled: Boolean): Boolean =
    previousInProgress && !inProgress && !manuallyToggled

@Composable
internal fun ThoughtGroupView(entry: TranscriptEntry, groupKey: String, items: List<OpenCodeTranscriptItem>) {
    Column(
        Modifier.fillMaxWidth().padding(end = TranscriptMetrics.compact, bottom = TranscriptMetrics.clustered),
        verticalArrangement = Arrangement.spacedBy(TranscriptMetrics.clustered),
    ) {
        for (item in items) {
            val thought = item as? OpenCodeTranscriptItem.Reasoning ?: continue
            key(groupKey, thought.id) { ThoughtCard(entry, thought) }
        }
    }
}

@Composable
private fun ThoughtCard(entry: TranscriptEntry, item: OpenCodeTranscriptItem.Reasoning) {
    val disclosure = LocalTranscriptRowContext.current.disclosure
    val colors = OpenCodeTheme.colors
    val reduceMotion = rememberReduceMotion()
    val expanded = disclosure.isOpen(TranscriptDisclosureState.Kind.Thoughts, item.id, startsOpen = item.inProgress)
    val full = disclosure.isOpen(TranscriptDisclosureState.Kind.Thoughts, fullKey(item.id), startsOpen = false)
    var wasInProgress by remember(item.id) { mutableStateOf(item.inProgress) }
    LaunchedEffect(item.inProgress) {
        if (thoughtShouldAutoCollapse(wasInProgress, item.inProgress, disclosure.isThoughtManuallyToggled(item.id))) {
            disclosure.finishThought(item.id)
        }
        wasInProgress = item.inProgress
    }
    val scroll = rememberScrollState()
    val toggle = {
        disclosure.toggle(TranscriptDisclosureState.Kind.Thoughts, item.id, entry.id, crossFades = true, startsOpen = item.inProgress)
    }
    val metaStyle = TranscriptFonts.metaFont()
    val label = stringResource(if (item.inProgress) R.string.transcript_thinking else R.string.transcript_thought)
    val title = if (item.inProgress) InlineToolRow.summaryTitle(item.text) else InlineToolRow.thoughtTitle(item.text)
    val spoken = if (title != null) stringResource(R.string.transcript_spoken_pair, label, title) else label
    val expandedLabel = stringResource(R.string.transcript_thought_expanded)
    val collapsedLabel = stringResource(R.string.transcript_thought_collapsed)
    val hideLabel = stringResource(R.string.transcript_thought_hide_click_label)
    val showLabel = stringResource(R.string.transcript_thought_show_click_label)
    val rotation by animateFloatAsState(
        if (!reduceMotion && expanded) 90f else 0f,
        if (reduceMotion) snap() else DisclosureMotion.animation(expanded),
        label = "ThoughtChevron",
    )
    val shape = RoundedCornerShape(TranscriptMetrics.controlCornerRadius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.canvas)
            .border(0.5.dp, colors.border, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = TranscriptMetrics.minimumHitSide)
                .rowClickable(onClick = toggle)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    stateDescription = if (expanded) expandedLabel else collapsedLabel
                    role = Role.Button
                    onClick(if (expanded) hideLabel else showLabel) { toggle(); true }
                }
                .padding(horizontal = TranscriptMetrics.standard),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TranscriptGlyphMetrics.spacing),
        ) {
            TranscriptGlyph(
                ToolGlyph.Thought,
                style = metaStyle,
                color = colors.secondaryText,
                modifier = Modifier.inlineRowPulse(item.inProgress),
            )
            Text(
                label,
                Modifier.inlineRowPulse(item.inProgress),
                style = metaStyle,
                color = colors.secondaryText,
                maxLines = 1,
                softWrap = false,
            )
            if (title != null) {
                Text(
                    title,
                    Modifier.weight(1f, fill = false),
                    style = OpenCodeTextStyles.footnote,
                    color = colors.tertiaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            OpenCodeIcon(
                if (reduceMotion && expanded) "chevron.down" else "chevron.right",
                contentDescription = null,
                modifier = Modifier.graphicsLayer { rotationZ = rotation },
                size = 16.dp,
                tint = colors.tertiaryText,
            )
        }
        DisclosedContent(expanded) {
            ThoughtCardBody(entry, item, full, disclosure, scroll)
        }
    }
}

private fun fullKey(id: String): String = "full:$id"

@Composable
private fun ThoughtCardBody(
    entry: TranscriptEntry,
    item: OpenCodeTranscriptItem.Reasoning,
    full: Boolean,
    disclosure: TranscriptDisclosureState,
    scroll: ScrollState,
) {
    val colors = OpenCodeTheme.colors
    val density = LocalDensity.current
    val body = remember(item.text, item.inProgress) { InlineToolRow.thoughtBody(item.text, item.inProgress) }
    val savedScroll = remember(item.id) { mutableIntStateOf(0) }
    val maxHeightPx = with(density) { ThoughtMaxHeight.roundToPx() }
    var contentHeight by remember(item.id) { mutableIntStateOf(0) }
    val overflows = contentHeight > maxHeightPx
    val toggleFull = {
        if (!full) savedScroll.intValue = scroll.value
        disclosure.toggle(TranscriptDisclosureState.Kind.Thoughts, fullKey(item.id), entry.id, crossFades = true, startsOpen = false)
    }
    LaunchedEffect(full) {
        if (!full && savedScroll.intValue > 0) {
            snapshotFlow { scroll.maxValue }.first { it > 0 }
            scroll.scrollTo(savedScroll.intValue.coerceAtMost(scroll.maxValue))
        }
    }
    if (body.isEmpty()) return
    val blocks = rememberMarkdownBlocks(item.id, body, isStreaming = item.inProgress)
    Column(Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides colors.secondaryText, LocalMarkdownSecondary provides true) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (full) Modifier else Modifier.heightIn(max = ThoughtMaxHeight))
                    .verticalScroll(scroll),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = TranscriptMetrics.standard, end = TranscriptMetrics.standard, bottom = TranscriptMetrics.standard)
                        .onSizeChanged { contentHeight = it.height },
                ) {
                    MarkdownBlocksView(
                        blocks,
                        Modifier.fillMaxWidth(),
                        rowID = item.id,
                        isGrowing = item.inProgress,
                        revealItem = item.id,
                    )
                }
            }
        }
        if (overflows) {
            val label = stringResource(if (full) R.string.transcript_thought_collapse else R.string.transcript_thought_expand)
            val state = stringResource(if (full) R.string.transcript_thought_expanded else R.string.transcript_thought_collapsed)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TranscriptMetrics.minimumHitSide)
                    .rowClickable(role = Role.Button, onClick = toggleFull)
                    .clearAndSetSemantics {
                        contentDescription = label
                        stateDescription = state
                        role = Role.Button
                        onClick { toggleFull(); true }
                    }
                    .padding(horizontal = TranscriptMetrics.standard),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.Medium),
                    color = colors.secondaryText,
                )
            }
        }
    }
}
