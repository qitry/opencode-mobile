package ai.opencode.feature.session

import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.appFormattingLocale
import ai.opencode.feature.session.header.SessionContextRing
import ai.opencode.feature.session.header.SessionContextText
import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

/**
 * The context window's summary, segmented usage bar and token legend. Shared by the composer's
 * context popup and the session sheet's context detail.
 */
@Composable
internal fun ContextBreakdown(
    tokens: Int?,
    limit: Int?,
    input: Int,
    output: Int,
    reasoning: Int,
    cacheRead: Int,
    cacheWrite: Int,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val fraction = if (tokens != null && limit != null && limit > 0) tokens.toDouble() / limit.toDouble() else null
    val tint = if (fraction != null) {
        SessionContextRing.tint(fraction, colors.isDark, colors.text, colors.destructive)
    } else {
        colors.secondaryText
    }
    val summary = if (tokens != null) {
        SessionContextText.summary(tokens, limit)
    } else {
        stringResource(R.string.session_context_unknown_description)
    }
    val percent = if (fraction != null) {
        stringResource(R.string.session_context_percent, SessionContextRing.percent(fraction))
    } else {
        stringResource(R.string.session_context_unknown_value)
    }
    val inputLabel = stringResource(R.string.session_context_input)
    val cacheReadLabel = stringResource(R.string.session_context_cache_read)
    val cacheWriteLabel = stringResource(R.string.session_context_cache_write)
    val outputLabel = stringResource(R.string.session_context_output)
    val reasoningLabel = stringResource(R.string.session_context_reasoning)
    val freeLabel = stringResource(R.string.session_context_free)

    val amounts = contextBreakdownAmounts(
        tokens = tokens,
        limit = limit,
        input = input,
        output = output,
        reasoning = reasoning,
        cacheRead = cacheRead,
        cacheWrite = cacheWrite,
    )
    val free = amounts.free ?: 0
    val breakdownTotal = amounts.input + cacheRead + cacheWrite + output + reasoning + free
    val segments = buildList {
        if (amounts.input > 0) add(ContextSegment(inputLabel, amounts.input, ContextSegmentColors.input))
        if (cacheRead > 0) add(ContextSegment(cacheReadLabel, cacheRead, ContextSegmentColors.cacheRead))
        if (cacheWrite > 0) add(ContextSegment(cacheWriteLabel, cacheWrite, ContextSegmentColors.cacheWrite))
        if (output > 0) add(ContextSegment(outputLabel, output, ContextSegmentColors.output))
        if (reasoning > 0) add(ContextSegment(reasoningLabel, reasoning, ContextSegmentColors.reasoning))
        if (free > 0) add(ContextSegment(freeLabel, free, ContextSegmentColors.free))
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = summary,
                style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.Medium),
                color = colors.secondaryText,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = percent,
                style = OpenCodeTextStyles.subheadline.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = tint,
                maxLines = 1,
            )
        }
        if (tokens != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.text.copy(alpha = if (colors.highContrast) 0.25f else 0.12f))
                    .clearAndSetSemantics {},
            ) {
                if (breakdownTotal > 0) {
                    for (segment in segments) {
                        Box(
                            Modifier
                                .weight(segment.value.toFloat())
                                .fillMaxHeight()
                                .background(segment.color),
                        )
                    }
                }
            }
            if (segments.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (row in segments.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (segment in row) {
                                ContextLegendCell(segment, Modifier.weight(1f))
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private data class ContextSegment(val label: String, val value: Int, val color: Color)

internal data class ContextBreakdownAmounts(
    val input: Int,
    val cacheRead: Int,
    val cacheWrite: Int,
    val output: Int,
    val reasoning: Int,
    val free: Int?,
)

internal fun contextBreakdownAmounts(
    tokens: Int?,
    limit: Int?,
    input: Int,
    output: Int,
    reasoning: Int,
    cacheRead: Int,
    cacheWrite: Int,
): ContextBreakdownAmounts {
    val rawTotal = input + cacheRead + cacheWrite + output + reasoning
    val shownInput = if (rawTotal <= 0 && tokens != null && tokens > 0) tokens else input
    val free = if (limit != null && limit > 0) {
        val used = tokens ?: 0
        if (limit > used) limit - used else 0
    } else {
        null
    }
    return ContextBreakdownAmounts(shownInput, cacheRead, cacheWrite, output, reasoning, free)
}

internal fun contextPercent(value: Int, limit: Int?): Int? =
    if (limit != null && limit > 0) SessionContextRing.percent(value.toDouble() / limit.toDouble()) else null

internal fun exactTokenCount(value: Int, locale: Locale = appFormattingLocale()): String =
    NumberFormat.getIntegerInstance(locale).format(value.toLong())

internal object ContextSegmentColors {
    val input = Color(0xFF3B82F6)
    val cacheRead = Color(0xFF14B8A6)
    val cacheWrite = Color(0xFF8B5CF6)
    val output = Color(0xFFF59E0B)
    val reasoning = Color(0xFF22C55E)
    val free = Color(0xFF94A3B8)
}

@Composable
private fun ContextLegendCell(segment: ContextSegment, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(segment.color),
        )
        Text(
            text = segment.label,
            style = OpenCodeTextStyles.footnote,
            color = OpenCodeTheme.colors.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = compactTokenCount(segment.value),
            style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
            color = OpenCodeTheme.colors.tertiaryText,
            maxLines = 1,
        )
    }
}

private fun compactTokenCount(value: Int, locale: Locale = appFormattingLocale()): String =
    CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT).format(value.toLong())
