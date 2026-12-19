package ai.opencode.feature.drawer.usage

import ai.opencode.core.R as CoreR
import ai.opencode.core.store.Store
import ai.opencode.core.store.collectState
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeIconButton
import ai.opencode.core.ui.OpenCodeIconButtonStyle
import ai.opencode.core.ui.OpenCodeSecondaryButton
import ai.opencode.core.ui.OpenCodeShape
import ai.opencode.core.ui.OpenCodeSurfaces
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.OpenCodeTopBar
import ai.opencode.core.ui.OpenCodeTopBarBackButton
import ai.opencode.core.ui.ProviderIcon
import ai.opencode.core.ui.SFSymbol
import ai.opencode.core.ui.appFormattingLocale
import ai.opencode.core.ui.openCodeGlassBlur
import ai.opencode.feature.drawer.R
import ai.opencode.feature.drawer.motion.DrawerTimestamp
import ai.opencode.feature.drawer.style.DrawerMetrics
import ai.opencode.feature.drawer.style.DrawerPinnedEntryRow
import ai.opencode.feature.drawer.style.drawerGlassTint
import ai.opencode.server.OpenCodeServer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

/** The pinned Usage Insights row under the drawer's title and search. */
@Composable
internal fun UsageInsightsEntryRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.drawer_usage_insights_title)
    DrawerPinnedEntryRow(
        title = title,
        systemImage = SFSymbol.Waveform.sfName,
        onClick = onClick,
        modifier = modifier.testTag("drawer-usage-insights"),
    )
}

/**
 * Usage Insights as a full-screen page: totals, token distribution, per-model and per-day usage,
 * and the recent sessions. The page owns its store and reads every session on [server].
 */
@Composable
internal fun UsageInsightsPage(
    server: OpenCodeServer,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val store = remember(server) { Store(UsageInsightsFeature.State(server = server), UsageInsightsFeature()) }
    DisposableEffect(store) { onDispose { store.close() } }
    LaunchedEffect(store) { store.send(UsageInsightsFeature.Action.LoadRequested) }
    val state by store.collectState()
    val snapshot = state.snapshot
    Column(
        modifier
            .fillMaxSize()
            .openCodeGlassBlur(shape = RectangleShape, tint = colors.drawerGlassTint, blurRadius = 28.dp),
    ) {
        OpenCodeTopBar(
            title = {
                Text(
                    stringResource(R.string.drawer_usage_insights_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigation = { OpenCodeTopBarBackButton(onClick = onBack) },
            actions = {
                if (state.isLoading) {
                    OpenCodeIconButton(
                        symbol = SFSymbol.Xmark,
                        contentDescription = stringResource(R.string.drawer_usage_insights_cancel),
                        onClick = { store.send(UsageInsightsFeature.Action.CancelTapped) },
                        style = OpenCodeIconButtonStyle.Standard,
                        modifier = Modifier.testTag("usage-insights-cancel"),
                    )
                } else {
                    OpenCodeIconButton(
                        symbol = SFSymbol.ArrowClockwise,
                        contentDescription = stringResource(R.string.drawer_usage_insights_refresh),
                        onClick = { store.send(UsageInsightsFeature.Action.RefreshTapped) },
                        style = OpenCodeIconButtonStyle.Standard,
                        modifier = Modifier.testTag("usage-insights-refresh"),
                    )
                }
            },
            containerColor = Color.Transparent,
        )
        if (state.isLoading && snapshot != null) {
            LoadingBar(state.progress, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        Box(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    snapshot == null && state.phase == UsageInsightsFeature.Phase.Loading ->
                        LoadingState(state.progress, onCancel = { store.send(UsageInsightsFeature.Action.CancelTapped) })
                    snapshot == null && state.phase == UsageInsightsFeature.Phase.Failed ->
                        OpenCodeContentUnavailable(
                            symbol = SFSymbol.ExclamationmarkTriangle,
                            title = stringResource(R.string.drawer_usage_insights_load_failed_title),
                            description = state.errorMessage ?: stringResource(R.string.drawer_usage_insights_load_failed_message),
                            action = stringResource(CoreR.string.common_try_again),
                            onAction = { store.send(UsageInsightsFeature.Action.LoadRequested) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    snapshot == null ->
                        OpenCodeContentUnavailable(
                            symbol = SFSymbol.Waveform,
                            title = stringResource(R.string.drawer_usage_insights_empty_title),
                            description = stringResource(R.string.drawer_usage_insights_empty_message),
                            action = stringResource(R.string.drawer_usage_insights_refresh),
                            onAction = { store.send(UsageInsightsFeature.Action.LoadRequested) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    snapshot.sessionCount == 0 ->
                        OpenCodeContentUnavailable(
                            symbol = SFSymbol.Waveform,
                            title = stringResource(R.string.drawer_usage_insights_empty_title),
                            description = stringResource(R.string.drawer_usage_insights_empty_message),
                            action = stringResource(R.string.drawer_usage_insights_refresh),
                            onAction = { store.send(UsageInsightsFeature.Action.RefreshTapped) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    else -> UsageContent(snapshot, state.errorMessage, onOpenSession)
                }
            }
        }
    }
}

@Composable
private fun LoadingState(progress: UsageInsightsFeature.Progress, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator()
        Text(progressText(progress), style = OpenCodeTextStyles.subheadline, color = OpenCodeTheme.colors.secondaryText)
        OpenCodeSecondaryButton(
            text = stringResource(R.string.drawer_usage_insights_cancel),
            onClick = onCancel,
            modifier = Modifier.testTag("usage-insights-cancel"),
        )
    }
}

@Composable
private fun LoadingBar(progress: UsageInsightsFeature.Progress, modifier: Modifier = Modifier) {
    val fraction = progress.fraction
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(progressText(progress), style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText)
    }
}

@Composable
private fun progressText(progress: UsageInsightsFeature.Progress): String =
    if (progress.total > 0) {
        stringResource(R.string.drawer_usage_insights_progress, progress.completed, progress.total)
    } else {
        stringResource(R.string.drawer_usage_insights_loading)
    }

@Composable
private fun UsageContent(
    snapshot: UsageSnapshot,
    errorMessage: String?,
    onOpenSession: (String) -> Unit,
) {
    val colors = OpenCodeTheme.colors
    val locale = appFormattingLocale()
    val now = remember { Instant.now() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(
            label = stringResource(R.string.drawer_usage_insights_total_tokens),
            value = UsageInsightsFormat.tokens(snapshot.totalTokens, locale),
            modifier = Modifier.weight(1f),
        )
        StatCard(
            label = stringResource(R.string.drawer_usage_insights_total_cost),
            value = UsageInsightsFormat.cost(snapshot.totalCost, locale),
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(
            label = stringResource(R.string.drawer_usage_insights_sessions),
            value = NumberFormat.getIntegerInstance(locale).format(snapshot.sessionCount),
            modifier = Modifier.weight(1f),
        )
        StatCard(
            label = stringResource(R.string.drawer_usage_insights_models),
            value = NumberFormat.getIntegerInstance(locale).format(snapshot.models.size),
            modifier = Modifier.weight(1f),
        )
    }
    if (snapshot.estimatedSessions > 0) {
        Text(
            stringResource(R.string.drawer_usage_insights_estimated_note),
            style = OpenCodeTextStyles.footnote,
            color = colors.secondaryText,
        )
    }
    if (!snapshot.pricingAvailable && snapshot.unpricedSessions > 0) {
        Text(
            stringResource(R.string.drawer_usage_insights_pricing_unavailable),
            style = OpenCodeTextStyles.footnote,
            color = colors.secondaryText,
        )
    }
    if (snapshot.pricingAvailable && snapshot.unknownModels > 0) {
        Text(
            pluralStringResource(R.plurals.drawer_usage_insights_unknown_models, snapshot.unknownModels, snapshot.unknownModels),
            style = OpenCodeTextStyles.footnote,
            color = colors.warning,
        )
    }
    if (snapshot.pricingAvailable && snapshot.unpricedSessions > 0) {
        Text(
            pluralStringResource(R.plurals.drawer_usage_insights_unpriced_sessions, snapshot.unpricedSessions, snapshot.unpricedSessions),
            style = OpenCodeTextStyles.footnote,
            color = colors.secondaryText,
        )
    }
    SectionHeader(stringResource(R.string.drawer_usage_insights_token_distribution))
    if (snapshot.totalTokens > 0) {
        TokenDistribution(snapshot, locale)
    } else {
        Text(
            stringResource(R.string.drawer_usage_insights_no_tokens),
            style = OpenCodeTextStyles.subheadline,
            color = colors.secondaryText,
        )
    }
    if (snapshot.models.isNotEmpty()) {
        SectionHeader(stringResource(R.string.drawer_usage_insights_by_model))
        ModelUsageList(snapshot.models, locale)
    }
    if (snapshot.days.any { it.tokens > 0 }) {
        SectionHeader(stringResource(R.string.drawer_usage_insights_daily_usage))
        DailyChart(snapshot.days, locale)
    }
    if (snapshot.sessions.isNotEmpty()) {
        SectionHeader(stringResource(R.string.drawer_usage_insights_recent_sessions))
        RecentSessions(snapshot.sessions.take(10), now, locale, onOpenSession)
    }
    if (snapshot.failedSessions > 0) {
        Text(
            pluralStringResource(R.plurals.drawer_usage_insights_failed_sessions, snapshot.failedSessions, snapshot.failedSessions),
            style = OpenCodeTextStyles.footnote,
            color = colors.warning,
        )
    }
    if (snapshot.partialSessions > 0) {
        Text(
            stringResource(R.string.drawer_usage_insights_partial_note),
            style = OpenCodeTextStyles.footnote,
            color = colors.secondaryText,
        )
    }
    if (errorMessage != null) {
        Text(errorMessage, style = OpenCodeTextStyles.footnote, color = colors.warning)
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    val shape = OpenCodeShape.card
    Surface(
        modifier = modifier,
        shape = shape,
        color = OpenCodeSurfaces.color.copy(alpha = 0.78f),
        border = OpenCodeSurfaces.border,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                label,
                style = OpenCodeTextStyles.footnote,
                color = OpenCodeTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                style = OpenCodeTextStyles.title3.copy(fontWeight = FontWeight.SemiBold),
                color = OpenCodeTheme.colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = OpenCodeTextStyles.headline,
        color = OpenCodeTheme.colors.text,
        modifier = Modifier.semantics { heading() },
    )
}

private data class TokenSegment(val label: String, val tokens: Long, val color: Color)

@Composable
private fun TokenDistribution(snapshot: UsageSnapshot, locale: Locale) {
    val colors = OpenCodeTheme.colors
    val total = snapshot.totalTokens
    val segments = listOf(
        TokenSegment(stringResource(R.string.drawer_usage_insights_input), snapshot.input, colors.accent),
        TokenSegment(stringResource(R.string.drawer_usage_insights_cache_read), snapshot.cacheRead, colors.signal),
        TokenSegment(stringResource(R.string.drawer_usage_insights_cache_write), snapshot.cacheWrite, colors.warning),
        TokenSegment(stringResource(R.string.drawer_usage_insights_output), snapshot.output, colors.syntaxString),
        TokenSegment(stringResource(R.string.drawer_usage_insights_reasoning), snapshot.reasoning, colors.syntaxType),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp).clip(OpenCodeShape.capsule)) {
            if (total > 0) {
                var x = 0f
                for (segment in segments) {
                    if (segment.tokens <= 0) continue
                    val width = size.width * (segment.tokens.toFloat() / total.toFloat())
                    drawRect(color = segment.color, topLeft = Offset(x, 0f), size = Size(width, size.height))
                    x += width
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (segment in segments) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(OpenCodeShape.circle).background(segment.color))
                    Text(segment.label, style = OpenCodeTextStyles.footnote, color = colors.text, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(R.string.drawer_usage_insights_tokens_value, UsageInsightsFormat.tokens(segment.tokens, locale)),
                        style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.secondaryText,
                    )
                    Text(
                        stringResource(R.string.drawer_usage_insights_percent, UsageInsightsFormat.percent(segment.tokens, total)),
                        style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.tertiaryText,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(min = 36.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelUsageList(models: List<ModelUsage>, locale: Locale) {
    val colors = OpenCodeTheme.colors
    val max = (models.maxOfOrNull { it.tokens } ?: 1L).coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (model in models) {
            val name = model.modelID.ifEmpty { stringResource(R.string.drawer_usage_insights_unknown_model) }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (model.providerID != null) {
                    ProviderIcon(model.providerID, Modifier.size(18.dp), tint = colors.secondaryText)
                } else {
                    OpenCodeIcon(SFSymbol.Cpu, contentDescription = null, size = 18.dp, tint = colors.secondaryText)
                }
                Text(
                    name,
                    style = OpenCodeTextStyles.subheadline,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!model.priced) {
                    Text(
                        stringResource(R.string.drawer_usage_insights_unpriced_model),
                        style = OpenCodeTextStyles.caption1,
                        color = colors.warning,
                        maxLines = 1,
                    )
                }
                Text(
                    stringResource(R.string.drawer_usage_insights_tokens_value, UsageInsightsFormat.tokens(model.tokens, locale)),
                    style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                    color = colors.secondaryText,
                )
            }
            UsageBar(
                fraction = (model.tokens.toFloat() / max.toFloat()).coerceIn(0f, 1f),
                color = colors.signal,
            )
        }
    }
}

@Composable
private fun UsageBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val colors = OpenCodeTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(OpenCodeShape.capsule)
            .background(colors.border.copy(alpha = 0.35f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(color),
        )
    }
}

@Composable
private fun DailyChart(days: List<DayUsage>, locale: Locale) {
    val colors = OpenCodeTheme.colors
    val max = (days.maxOfOrNull { it.tokens } ?: 1L).coerceAtLeast(1L)
    val description = stringResource(R.string.drawer_usage_insights_daily_chart_description, days.size)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clearAndSetSemantics { contentDescription = description },
        ) {
            if (days.isNotEmpty()) {
                val gap = 4.dp.toPx()
                val barWidth = ((size.width - gap * (days.size - 1)) / days.size).coerceAtLeast(1f)
                val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                for ((index, day) in days.withIndex()) {
                    val fraction = (day.tokens.toFloat() / max.toFloat()).coerceIn(0f, 1f)
                    val height = maxOf(size.height * fraction, if (day.tokens > 0) 2.dp.toPx() else 0f)
                    if (height <= 0f) continue
                    val x = index * (barWidth + gap)
                    drawRoundRect(
                        color = colors.signal,
                        topLeft = Offset(x, size.height - height),
                        size = Size(barWidth, height),
                        cornerRadius = radius,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            days.firstOrNull()?.let { day ->
                Text(
                    UsageInsightsFormat.dayLabel(day.epochDay, locale),
                    style = OpenCodeTextStyles.caption2,
                    color = colors.tertiaryText,
                )
            }
            days.lastOrNull()?.let { day ->
                Text(
                    UsageInsightsFormat.dayLabel(day.epochDay, locale),
                    style = OpenCodeTextStyles.caption2,
                    color = colors.tertiaryText,
                )
            }
        }
    }
}

@Composable
private fun RecentSessions(
    sessions: List<SessionUsageSummary>,
    now: Instant,
    locale: Locale,
    onOpenSession: (String) -> Unit,
) {
    val colors = OpenCodeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (session in sessions) {
            val updated = DrawerTimestamp.text(Instant.ofEpochMilli(session.updatedAtMillis), now = now, locale = locale)
            val tokens = stringResource(R.string.drawer_usage_insights_tokens_value, UsageInsightsFormat.tokens(session.tokens, locale))
            val actual = session.cost?.takeIf { it > 0.0 }
            val cost = when {
                actual != null -> UsageInsightsFormat.cost(actual, locale)
                session.costEstimated && session.estimatedCost != null ->
                    stringResource(R.string.drawer_usage_insights_estimated_cost, UsageInsightsFormat.cost(session.estimatedCost, locale))
                session.tokens == 0L -> UsageInsightsFormat.cost(0.0, locale)
                else -> stringResource(R.string.drawer_usage_insights_cost_unavailable)
            }
            val meta = stringResource(R.string.drawer_usage_insights_session_meta, updated, tokens, cost)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(DrawerMetrics.rowCornerRadius))
                    .clickable(role = Role.Button) { onOpenSession(session.id) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("usage-insights-session-${session.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val model = session.model
                if (model != null) {
                    ProviderIcon(model.providerID, Modifier.size(20.dp), tint = colors.secondaryText)
                } else {
                    OpenCodeIcon(SFSymbol.Cpu, contentDescription = null, size = 20.dp, tint = colors.secondaryText)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        session.title,
                        style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        meta,
                        style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Number, cost and date text for Usage Insights. */
object UsageInsightsFormat {
    fun tokens(value: Long, locale: Locale = appFormattingLocale()): String =
        NumberFormat.getIntegerInstance(locale).format(value)

    fun cost(value: Double, locale: Locale = appFormattingLocale()): String =
        NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance("USD") }.format(value)

    fun percent(value: Long, total: Long): Int =
        if (total <= 0) 0 else ((value.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

    fun dayLabel(epochDay: Long, locale: Locale = appFormattingLocale()): String =
        LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("MMM d", locale))
}
