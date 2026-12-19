package ai.opencode.feature.session

import ai.opencode.core.ui.OpenCodeSheetHandle
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.openCodeGlassBlur
import ai.opencode.core.ui.openCodeHairline
import ai.opencode.feature.composer.OpenCodeBottomSheet
import ai.opencode.server.model.OpenCodeContextUsage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The session's context usage in a half-height glass sheet over the Session sheet: the summary and
 * the token breakdown. Dismissing it returns to the Session sheet underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionContextDetailSheet(
    details: SessionSheetDetails,
    onDismissRequest: () -> Unit,
    providerIcon: (@Composable (providerID: String, canonicalProviderID: String?, size: Dp) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    OpenCodeBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = {},
    ) {
        SessionContextDetailContent(details, providerIcon)
    }
}

@Composable
private fun SessionContextDetailContent(
    details: SessionSheetDetails,
    providerIcon: (@Composable (String, String?, Dp) -> Unit)?,
) {
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val sheetHeight = with(density) { (windowHeight * 0.58f).toDp() }
    val shape = sessionSheetShape
    val usage = details.contextUsage
    val limit = details.contextLimit
    Box(
        Modifier
            .fillMaxWidth()
            .height(sheetHeight)
            .clip(shape)
            .openCodeGlassBlur(shape = shape, tint = sheetGlassTint(), hairline = true)
            .testTag("session-context-sheet")
            .semantics { isTraversalGroup = true },
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Box(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                OpenCodeSheetHandle()
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ContextDetailHeader(details, providerIcon)
                ContextBreakdown(
                    tokens = usage?.tokens,
                    limit = limit,
                    input = usage?.input ?: 0,
                    output = usage?.output ?: 0,
                    reasoning = usage?.reasoning ?: 0,
                    cacheRead = usage?.cacheRead ?: 0,
                    cacheWrite = usage?.cacheWrite ?: 0,
                    modifier = Modifier.fillMaxWidth().testTag("session-context-breakdown"),
                )
                if (usage == null) {
                    ContextUnknownCard(limit)
                } else {
                    ContextUsageSummaryCard(usage, limit)
                    ContextBreakdownCard(usage, limit)
                    Text(
                        stringResource(R.string.session_context_total_note),
                        style = OpenCodeTextStyles.footnote,
                        color = OpenCodeTheme.colors.tertiaryText,
                        modifier = Modifier.testTag("session-context-total-note"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ContextDetailCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = OpenCodeTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(cardFill(), cardShape)
            .openCodeHairline(cardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = colors.secondaryText,
        )
        content()
    }
}

@Composable
private fun ContextUnknownCard(limit: Int?) {
    ContextDetailCard(
        title = stringResource(R.string.session_context_usage_title),
        modifier = Modifier.testTag("session-context-unknown"),
    ) {
        Text(
            stringResource(R.string.session_context_details_unavailable),
            style = OpenCodeTextStyles.callout,
            color = OpenCodeTheme.colors.secondaryText,
        )
        ContextSummaryRow(
            label = stringResource(R.string.session_context_limit),
            count = limit?.takeIf { it > 0 },
            percent = null,
            modifier = Modifier.testTag("session-context-summary-limit"),
        )
    }
}

@Composable
private fun ContextUsageSummaryCard(usage: OpenCodeContextUsage, limit: Int?) {
    val amounts = contextBreakdownAmounts(
        tokens = usage.tokens,
        limit = limit,
        input = usage.input,
        output = usage.output,
        reasoning = usage.reasoning,
        cacheRead = usage.cacheRead,
        cacheWrite = usage.cacheWrite,
    )
    ContextDetailCard(
        title = stringResource(R.string.session_context_usage_title),
        modifier = Modifier.testTag("session-context-summary"),
    ) {
        ContextSummaryRow(
            label = stringResource(R.string.session_context_used),
            count = usage.tokens,
            percent = contextPercent(usage.tokens, limit),
            modifier = Modifier.testTag("session-context-summary-used"),
        )
        ContextSummaryRow(
            label = stringResource(R.string.session_context_limit),
            count = limit?.takeIf { it > 0 },
            percent = null,
            modifier = Modifier.testTag("session-context-summary-limit"),
        )
        ContextSummaryRow(
            label = stringResource(R.string.session_context_remaining),
            count = amounts.free,
            percent = amounts.free?.let { contextPercent(it, limit) },
            modifier = Modifier.testTag("session-context-summary-remaining"),
        )
    }
}

@Composable
private fun ContextBreakdownCard(usage: OpenCodeContextUsage, limit: Int?) {
    val amounts = contextBreakdownAmounts(
        tokens = usage.tokens,
        limit = limit,
        input = usage.input,
        output = usage.output,
        reasoning = usage.reasoning,
        cacheRead = usage.cacheRead,
        cacheWrite = usage.cacheWrite,
    )
    ContextDetailCard(
        title = stringResource(R.string.session_context_breakdown_title),
        modifier = Modifier.testTag("session-context-details"),
    ) {
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_input),
            count = amounts.input,
            percent = contextPercent(amounts.input, limit),
            color = ContextSegmentColors.input,
            modifier = Modifier.testTag("session-context-detail-input"),
        )
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_cache_read),
            count = amounts.cacheRead,
            percent = contextPercent(amounts.cacheRead, limit),
            color = ContextSegmentColors.cacheRead,
            modifier = Modifier.testTag("session-context-detail-cache-read"),
        )
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_cache_write),
            count = amounts.cacheWrite,
            percent = contextPercent(amounts.cacheWrite, limit),
            color = ContextSegmentColors.cacheWrite,
            modifier = Modifier.testTag("session-context-detail-cache-write"),
        )
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_output),
            count = amounts.output,
            percent = contextPercent(amounts.output, limit),
            color = ContextSegmentColors.output,
            modifier = Modifier.testTag("session-context-detail-output"),
        )
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_reasoning),
            count = amounts.reasoning,
            percent = contextPercent(amounts.reasoning, limit),
            color = ContextSegmentColors.reasoning,
            modifier = Modifier.testTag("session-context-detail-reasoning"),
        )
        ContextBreakdownRow(
            label = stringResource(R.string.session_context_free),
            count = amounts.free,
            percent = amounts.free?.let { contextPercent(it, limit) },
            color = ContextSegmentColors.free,
            modifier = Modifier.testTag("session-context-detail-free"),
        )
    }
}

@Composable
private fun ContextSummaryRow(
    label: String,
    count: Int?,
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val stacked = isAccessibilityFontScale(LocalDensity.current.fontScale)
    val value = contextDetailValueText(count, percent)
    val rowModifier = modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {}
    if (stacked) {
        Column(rowModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = OpenCodeTextStyles.callout, color = colors.secondaryText)
            Text(
                value,
                style = OpenCodeTextStyles.callout.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                color = colors.text,
            )
        }
    } else {
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label, style = OpenCodeTextStyles.callout, color = colors.secondaryText, modifier = Modifier.weight(1f))
            Text(
                value,
                style = OpenCodeTextStyles.callout.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                color = colors.text,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ContextBreakdownRow(
    label: String,
    count: Int?,
    percent: Int?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val stacked = isAccessibilityFontScale(LocalDensity.current.fontScale)
    val value = contextDetailValueText(count, percent)
    val rowModifier = modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {}
    val marker: @Composable () -> Unit = {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    }
    if (stacked) {
        Column(rowModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                marker()
                Text(label, style = OpenCodeTextStyles.callout, color = colors.text)
            }
            Text(
                value,
                style = OpenCodeTextStyles.callout.copy(fontFeatureSettings = "tnum"),
                color = colors.secondaryText,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
    } else {
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            marker()
            Text(label, style = OpenCodeTextStyles.callout, color = colors.text, modifier = Modifier.weight(1f))
            Text(
                value,
                style = OpenCodeTextStyles.callout.copy(fontFeatureSettings = "tnum"),
                color = colors.secondaryText,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun contextDetailValueText(count: Int?, percent: Int?): String {
    if (count == null) return stringResource(R.string.session_context_unknown_value)
    val countText = stringResource(R.string.session_context_tokens_value, exactTokenCount(count))
    return if (percent != null) {
        stringResource(R.string.session_context_value_with_percent, countText, percent)
    } else {
        countText
    }
}

@Composable
private fun ContextDetailHeader(
    details: SessionSheetDetails,
    providerIcon: (@Composable (String, String?, Dp) -> Unit)?,
) {
    val colors = OpenCodeTheme.colors
    val title = details.session?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.session_untitled_title)
    val iconSize = with(LocalDensity.current) { (18 * fontScale).dp }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.session_sheet_context),
            style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = colors.secondaryText,
        )
        Text(
            title,
            style = OpenCodeTextStyles.title2.copy(fontWeight = FontWeight.Bold),
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }.testTag("session-context-title"),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val providerID = details.currentModel?.providerID
            if (providerID != null && providerIcon != null) providerIcon(providerID, details.currentModelInfo?.canonicalProviderID, iconSize)
            Text(
                stringResource(R.string.session_sheet_model),
                style = OpenCodeTextStyles.callout,
                color = colors.secondaryText,
            )
            Text(
                details.currentModelName,
                style = OpenCodeTextStyles.callout,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag("session-context-model"),
            )
        }
    }
}
