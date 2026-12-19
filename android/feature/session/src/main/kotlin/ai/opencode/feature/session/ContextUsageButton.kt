package ai.opencode.feature.session

import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.OpenCodeSurfaces
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.appFormattingLocale
import ai.opencode.core.ui.openCodeHairline
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.feature.composer.EscapeHandler
import ai.opencode.feature.composer.modelpicker.ModelLevelScale
import ai.opencode.feature.session.SessionFeature.Action
import ai.opencode.feature.session.header.SessionContextRing
import ai.opencode.feature.session.header.SessionContextText
import android.icu.text.CompactDecimalFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The composer's context window gauge: a circular progress ring around the used percentage.
 * Tapping it opens a non-focusable card with the context breakdown and the current model's
 * thinking-level slider.
 */
@Composable
internal fun SessionComposerEnv.ContextUsageButton(modifier: Modifier = Modifier) {
    val fraction = s.contextFraction
    val tokens = s.contextTokens
    val limit = s.contextLimit
    val colors = OpenCodeTheme.colors
    val tint = if (fraction != null) {
        SessionContextRing.tint(fraction, colors.isDark, colors.text, colors.destructive)
    } else {
        colors.secondaryText
    }
    val percentLabel = if (fraction != null) {
        stringResource(R.string.session_context_percent, SessionContextRing.percent(fraction))
    } else {
        stringResource(R.string.session_context_unknown_value)
    }
    val usageDescription = if (tokens != null) {
        stringResource(
            R.string.session_context_button_description,
            SessionContextText.accessibilityValue(tokens, limit),
        )
    } else {
        stringResource(R.string.session_context_unknown_description)
    }
    val scale = remember(s.modelVariants) { ModelLevelScale(s.modelVariants) }
    val currentIndex = scale.index(s.modelLevel)
    val levelLabel = ModelLevelScale.label(scale.level(currentIndex))
    var expanded by remember { mutableStateOf(false) }
    if (expanded) BackHandler { expanded = false }
    EscapeHandler(enabled = expanded) { expanded = false }
    val density = LocalDensity.current
    val position = remember(density) {
        ContextPopupPosition(
            gapPx = with(density) { 8.dp.roundToPx() },
            marginPx = with(density) { 8.dp.roundToPx() },
        )
    }
    Box(modifier) {
        Box(
            Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = { expanded = true })
                .semantics {
                    contentDescription = usageDescription
                    if (scale.isAdjustable) stateDescription = levelLabel
                    testTag = "context-usage"
                }
                .openCodeTapTarget(accessibility = false),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 2.5.dp.toPx()
                    val radius = (size.minDimension - stroke) / 2
                    val center = Offset(size.width / 2, size.height / 2)
                    val track = colors.text.copy(alpha = if (colors.highContrast) 0.4f else 0.2f)
                    drawCircle(color = track, radius = radius, center = center, style = Stroke(stroke))
                    if (fraction != null) {
                        drawArc(
                            color = tint,
                            startAngle = -90f,
                            sweepAngle = 360f * fraction.coerceIn(0.0, 1.0).toFloat(),
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(radius * 2, radius * 2),
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = percentLabel,
                    style = OpenCodeTextStyles.caption2.copy(
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (fraction != null) tint else colors.secondaryText,
                    maxLines = 1,
                )
            }
        }
        if (expanded) {
            Popup(
                popupPositionProvider = position,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(
                    focusable = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = true,
                ),
            ) {
                ContextUsageCard(
                    fraction = fraction,
                    tokens = tokens,
                    limit = limit,
                    input = s.contextInput,
                    cacheRead = s.contextCacheRead,
                    cacheWrite = s.contextCacheWrite,
                    output = s.contextOutput,
                    reasoning = s.contextReasoning,
                    scale = scale,
                    level = s.modelLevel,
                    onPickLevel = { store.send(Action.VariantPicked(it)) },
                )
            }
        }
    }
}

@Composable
private fun ContextUsageCard(
    fraction: Double?,
    tokens: Int?,
    limit: Int?,
    input: Int,
    cacheRead: Int,
    cacheWrite: Int,
    output: Int,
    reasoning: Int,
    scale: ModelLevelScale,
    level: String?,
    onPickLevel: (String?) -> Unit,
) {
    val colors = OpenCodeTheme.colors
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
    val shape = RoundedCornerShape(16.dp)
    val inputLabel = stringResource(R.string.session_context_input)
    val cacheReadLabel = stringResource(R.string.session_context_cache_read)
    val cacheWriteLabel = stringResource(R.string.session_context_cache_write)
    val outputLabel = stringResource(R.string.session_context_output)
    val reasoningLabel = stringResource(R.string.session_context_reasoning)
    val freeLabel = stringResource(R.string.session_context_free)

    val rawInput = input
    val rawTotal = rawInput + cacheRead + cacheWrite + output + reasoning
    val shownInput = if (rawTotal <= 0 && tokens != null && tokens > 0) tokens else rawInput
    val used = tokens ?: 0
    val free = if (limit != null && limit > used) limit - used else 0
    val breakdownTotal = shownInput + cacheRead + cacheWrite + output + reasoning + free
    val segments = buildList {
        if (shownInput > 0) add(ContextSegment(inputLabel, shownInput, ContextSegmentColors.input))
        if (cacheRead > 0) add(ContextSegment(cacheReadLabel, cacheRead, ContextSegmentColors.cacheRead))
        if (cacheWrite > 0) add(ContextSegment(cacheWriteLabel, cacheWrite, ContextSegmentColors.cacheWrite))
        if (output > 0) add(ContextSegment(outputLabel, output, ContextSegmentColors.output))
        if (reasoning > 0) add(ContextSegment(reasoningLabel, reasoning, ContextSegmentColors.reasoning))
        if (free > 0) add(ContextSegment(freeLabel, free, ContextSegmentColors.free))
    }

    Box(
        Modifier
            .width(260.dp)
            .shadow(OpenCodeSurfaces.popoverShadow, shape, clip = false)
            .clip(shape)
            .background(OpenCodeSurfaces.color)
            .openCodeHairline(shape)
            .padding(12.dp)
            .semantics { testTag = "context-usage-popup" },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        .background(colors.text.copy(alpha = if (colors.highContrast) 0.25f else 0.12f)),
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
            HorizontalDivider(color = colors.border)
            ThinkingLevelSection(
                scale = scale,
                level = level,
                onPickLevel = onPickLevel,
            )
        }
    }
}

private data class ContextSegment(val label: String, val value: Int, val color: Color)

private object ContextSegmentColors {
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
        modifier,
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
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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

@Composable
private fun ThinkingLevelSection(
    scale: ModelLevelScale,
    level: String?,
    onPickLevel: (String?) -> Unit,
) {
    val colors = OpenCodeTheme.colors
    val label = stringResource(R.string.session_context_thinking_level)
    if (!scale.isAdjustable) {
        val defaultLabel = ModelLevelScale.label(null)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = defaultLabel
                    disabled()
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = OpenCodeTextStyles.footnote,
                color = colors.secondaryText,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = defaultLabel,
                style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.Medium),
                color = colors.tertiaryText,
            )
        }
        return
    }
    val currentIndex = scale.index(level)
    val count = scale.count
    val reduceMotion = rememberReduceMotion()
    val currentOnPick by rememberUpdatedState(onPickLevel)
    val currentScale by rememberUpdatedState(scale)
    val currentLabel by rememberUpdatedState(label)
    var previewIndex by remember(scale) { mutableIntStateOf(currentIndex) }
    var committed by remember(scale) { mutableIntStateOf(currentIndex) }
    var pendingPick by remember(scale) { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember(scale) { mutableFloatStateOf(currentIndex.toFloat()) }
    val position = remember(scale) { Animatable(currentIndex.toFloat()) }
    val scope = rememberCoroutineScope()
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val levelText = ModelLevelScale.label(scale.level(previewIndex))
    val inset = 8.dp
    val accent = colors.accent
    val track = colors.text.copy(alpha = if (colors.highContrast) 0.35f else 0.2f)
    val dot = colors.secondaryText.copy(alpha = 0.5f)

    LaunchedEffect(currentIndex, scale, dragging) {
        if (!dragging) {
            if (currentIndex == committed) {
                pendingPick = false
            } else if (!pendingPick) {
                committed = currentIndex
                previewIndex = currentIndex
            }
            val target = if (pendingPick) committed else currentIndex
            previewIndex = target
            position.animateTo(
                targetValue = target.toFloat(),
                animationSpec = Motion.layout.animation(reduceMotion = reduceMotion),
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = OpenCodeTextStyles.footnote,
                color = colors.secondaryText,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = levelText,
                style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = colors.text,
                maxLines = 1,
            )
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .onSizeChanged { trackWidthPx = it.width }
                .pointerInput(scale, trackWidthPx) {
                    val levelCount = scale.count
                    if (levelCount <= 1) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = trackWidthPx
                        if (width <= 0) return@awaitEachGesture
                        val insetPx = inset.toPx()
                        val usable = (width - 2 * insetPx).coerceAtLeast(1f)
                        fun positionAt(x: Float): Float {
                            val fraction = ((x - insetPx) / usable).coerceIn(0f, 1f)
                            return fraction * (levelCount - 1)
                        }
                        dragging = true
                        val start = positionAt(down.position.x)
                        dragPosition = start
                        val startIndex = start.roundToInt().coerceIn(0, levelCount - 1)
                        previewIndex = startIndex
                        if (startIndex != committed) {
                            committed = startIndex
                            pendingPick = true
                            currentOnPick(currentScale.level(startIndex))
                        }
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val nextPosition = positionAt(change.position.x)
                            dragPosition = nextPosition
                            val snapped = nextPosition.roundToInt().coerceIn(0, levelCount - 1)
                            if (snapped != previewIndex) {
                                previewIndex = snapped
                                if (snapped != committed) {
                                    committed = snapped
                                    pendingPick = true
                                    currentOnPick(currentScale.level(snapped))
                                }
                            }
                            change.consume()
                        }
                        val release = dragPosition
                        scope.launch {
                            position.snapTo(release)
                            dragging = false
                        }
                    }
                }
                .semantics {
                    contentDescription = currentLabel
                    stateDescription = levelText
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = previewIndex.toFloat(),
                        range = 0f..(count - 1).toFloat(),
                        steps = (count - 2).coerceAtLeast(0),
                    )
                    setProgress { target ->
                        val next = target.roundToInt().coerceIn(0, count - 1)
                        if (next == committed) return@setProgress false
                        committed = next
                        previewIndex = next
                        pendingPick = true
                        currentOnPick(scale.level(next))
                        true
                    }
                    testTag = "context-thinking-level"
                },
        ) {
            val stroke = 3.dp.toPx()
            val startX = inset.toPx()
            val endX = size.width - inset.toPx()
            val centerY = size.height / 2f
            val thumbPosition = (if (dragging) dragPosition else position.value).coerceIn(0f, (count - 1).toFloat())
            val fraction = if (count > 1) thumbPosition / (count - 1) else 0f
            val thumbX = startX + (endX - startX) * fraction
            drawLine(
                color = track,
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accent,
                start = Offset(startX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            if (count > 1) {
                for (index in 0 until count) {
                    val x = startX + (endX - startX) * (index.toFloat() / (count - 1))
                    drawCircle(
                        color = if (index <= previewIndex) accent else dot,
                        radius = 2.dp.toPx(),
                        center = Offset(x, centerY),
                    )
                }
            }
            drawCircle(
                color = accent,
                radius = 7.dp.toPx(),
                center = Offset(thumbX, centerY),
            )
        }
    }
}

/** Places the card above the gauge, trailing-aligned and kept inside the window. */
private class ContextPopupPosition(
    private val gapPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rawX = if (layoutDirection == LayoutDirection.Rtl) {
            anchorBounds.left
        } else {
            anchorBounds.right - popupContentSize.width
        }
        val maxX = maxOf(marginPx, windowSize.width - popupContentSize.width - marginPx)
        val x = rawX.coerceIn(marginPx, maxX)
        val above = anchorBounds.top - gapPx - popupContentSize.height
        val rawY = if (above >= marginPx) above else anchorBounds.bottom + gapPx
        val maxY = maxOf(marginPx, windowSize.height - popupContentSize.height - marginPx)
        val y = rawY.coerceIn(marginPx, maxY)
        return IntOffset(x, y)
    }
}
