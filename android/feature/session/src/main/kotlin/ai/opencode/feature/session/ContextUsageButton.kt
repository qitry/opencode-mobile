package ai.opencode.feature.session

import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.OpenCodeGlassMenu
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.feature.composer.EscapeHandler
import ai.opencode.feature.composer.modelpicker.ModelLevelScale
import ai.opencode.feature.session.SessionFeature.Action
import ai.opencode.feature.session.header.SessionContextRing
import ai.opencode.feature.session.header.SessionContextText
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The composer's context window gauge: a circular progress ring around the used percentage.
 * Pressing it opens a glass card with the context breakdown and the current model's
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
    Box(modifier) {
        Box(
            Modifier
                .size(48.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        expanded = true
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
                .semantics {
                    role = Role.Button
                    contentDescription = usageDescription
                    if (scale.isAdjustable) stateDescription = levelLabel
                    onClick {
                        expanded = true
                        true
                    }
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
        OpenCodeGlassMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.matchParentSize(),
            maxHeight = 420.dp,
        ) {
            ContextUsageCard(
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

@Composable
private fun ContextUsageCard(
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
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .width(268.dp)
            .clip(shape)
            .background(colors.text.copy(alpha = if (colors.isDark) 0.03f else 0.015f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = "context-usage-popup" },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ContextBreakdown(
                tokens = tokens,
                limit = limit,
                input = input,
                output = output,
                reasoning = reasoning,
                cacheRead = cacheRead,
                cacheWrite = cacheWrite,
            )
            HorizontalDivider(color = colors.border)
            ThinkingLevelSection(
                scale = scale,
                level = level,
                onPickLevel = onPickLevel,
            )
        }
    }
}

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
    val halo = remember(scale) { Animatable(0.35f) }
    val bubble = remember(scale) { Animatable(0f) }
    val ripple = remember(scale) { Animatable(1f) }
    var lastRippleIndex by remember(scale) { mutableIntStateOf(currentIndex) }
    val scope = rememberCoroutineScope()
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val levelText = ModelLevelScale.label(scale.level(previewIndex))
    val inset = 8.dp
    val accent = colors.accent
    val onAccent = colors.onSelection
    val track = colors.text.copy(alpha = if (colors.highContrast) 0.35f else 0.2f)
    val dot = colors.text.copy(alpha = if (colors.highContrast) 0.5f else 0.25f)
    val textMeasurer = rememberTextMeasurer()
    val stopLabelStyle = remember {
        OpenCodeTextStyles.caption2.copy(
            fontSize = 9.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    val stopLabels = remember(scale, textMeasurer, stopLabelStyle) {
        (0 until count).map { index ->
            textMeasurer.measure(ModelLevelScale.label(scale.level(index)), stopLabelStyle)
        }
    }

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
    LaunchedEffect(dragging) {
        halo.animateTo(
            targetValue = if (dragging) 1f else 0.35f,
            animationSpec = Motion.layout.animation(reduceMotion = reduceMotion),
        )
    }
    LaunchedEffect(dragging) {
        bubble.animateTo(
            targetValue = if (dragging) 1f else 0f,
            animationSpec = Motion.layout.animation(reduceMotion = reduceMotion),
        )
    }
    LaunchedEffect(previewIndex, scale) {
        if (previewIndex == lastRippleIndex) return@LaunchedEffect
        lastRippleIndex = previewIndex
        if (reduceMotion) return@LaunchedEffect
        ripple.snapTo(0f)
        ripple.animateTo(1f, Motion.layout.animation(reduceMotion = false))
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                .height(68.dp)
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
                        currentOnPick(currentScale.level(next))
                        true
                    }
                    testTag = "context-thinking-level"
                },
        ) {
            val stroke = 3.5.dp.toPx()
            val startX = inset.toPx()
            val endX = size.width - inset.toPx()
            val centerY = 38.dp.toPx()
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
            if (thumbX > startX + 0.5f) {
                val brush = Brush.horizontalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.30f),
                        accent.copy(alpha = 0.82f),
                        accent,
                    ),
                    startX = startX,
                    endX = endX,
                )
                drawLine(
                    color = accent.copy(alpha = 0.16f),
                    start = Offset(startX, centerY),
                    end = Offset(thumbX, centerY),
                    strokeWidth = stroke * 3.2f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    brush = brush,
                    start = Offset(startX, centerY),
                    end = Offset(thumbX, centerY),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            if (count > 1) {
                for (index in 0 until count) {
                    val x = startX + (endX - startX) * (index.toFloat() / (count - 1))
                    if (index == previewIndex) {
                        drawCircle(
                            color = accent.copy(alpha = 0.22f),
                            radius = 6.dp.toPx(),
                            center = Offset(x, centerY),
                        )
                    }
                    drawCircle(
                        color = if (index <= previewIndex) accent else dot,
                        radius = if (index == previewIndex) 3.2.dp.toPx() else 2.4.dp.toPx(),
                        center = Offset(x, centerY),
                    )
                    if (index == previewIndex) {
                        drawCircle(
                            color = colors.canvas,
                            radius = 1.2.dp.toPx(),
                            center = Offset(x, centerY),
                        )
                    }
                }
            }
            val rippleValue = ripple.value
            if (rippleValue < 1f) {
                drawCircle(
                    color = accent.copy(alpha = (1f - rippleValue) * 0.35f),
                    radius = 8.dp.toPx() + 16.dp.toPx() * rippleValue,
                    center = Offset(thumbX, centerY),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
            val haloValue = halo.value
            if (haloValue > 0.01f) {
                drawCircle(
                    color = accent.copy(alpha = 0.06f + 0.12f * haloValue),
                    radius = 9.dp.toPx() + 5.dp.toPx() * haloValue,
                    center = Offset(thumbX, centerY),
                )
            }
            drawCircle(
                color = colors.canvas.copy(alpha = 0.85f),
                radius = 9.dp.toPx(),
                center = Offset(thumbX, centerY),
            )
            drawCircle(
                color = accent,
                radius = 7.dp.toPx(),
                center = Offset(thumbX, centerY),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = 2.dp.toPx(),
                center = Offset(thumbX - 2.dp.toPx(), centerY - 2.2.dp.toPx()),
            )
            if (count > 1) {
                for (index in 0 until count) {
                    val layout = stopLabels[index]
                    val x = startX + (endX - startX) * (index.toFloat() / (count - 1))
                    val left = (x - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                    drawText(
                        textLayoutResult = layout,
                        color = if (index == previewIndex) colors.text else colors.tertiaryText,
                        topLeft = Offset(left, centerY + 12.dp.toPx()),
                    )
                }
            }
            val bubbleValue = bubble.value
            if (bubbleValue > 0.01f) {
                val layout = stopLabels[previewIndex]
                val padH = 8.dp.toPx()
                val bubbleHeight = layout.size.height + 8.dp.toPx()
                val bubbleWidth = layout.size.width + padH * 2
                val bx = (thumbX - bubbleWidth / 2f).coerceIn(0f, (size.width - bubbleWidth).coerceAtLeast(0f))
                val by = (centerY - 9.dp.toPx() - 6.dp.toPx() - bubbleHeight).coerceAtLeast(0f)
                drawRoundRect(
                    color = accent.copy(alpha = bubbleValue),
                    topLeft = Offset(bx, by),
                    size = Size(bubbleWidth, bubbleHeight),
                    cornerRadius = CornerRadius(bubbleHeight / 2f, bubbleHeight / 2f),
                )
                val pointer = Path().apply {
                    moveTo(thumbX, by + bubbleHeight + 5.dp.toPx())
                    lineTo(thumbX - 4.dp.toPx(), by + bubbleHeight)
                    lineTo(thumbX + 4.dp.toPx(), by + bubbleHeight)
                    close()
                }
                drawPath(pointer, color = accent.copy(alpha = bubbleValue))
                drawText(
                    textLayoutResult = layout,
                    color = onAccent.copy(alpha = bubbleValue),
                    topLeft = Offset(bx + padH, by + 4.dp.toPx()),
                )
            }
        }
    }
}
