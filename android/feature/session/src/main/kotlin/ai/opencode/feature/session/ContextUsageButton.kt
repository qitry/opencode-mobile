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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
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
    val bigStyle = OpenCodeTextStyles.title3.copy(fontWeight = FontWeight.Bold)
    if (!scale.isAdjustable) {
        val defaultLabel = ModelLevelScale.label(null)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = defaultLabel
                    disabled()
                    testTag = "context-thinking-level"
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = defaultLabel,
                style = bigStyle,
                color = colors.text,
                maxLines = 1,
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
    val inset = 4.dp
    val trackHeight = 26.dp
    val centerY = 34.dp
    val blue = if (colors.isDark) Color(0xFF4C9DFF) else Color(0xFF1F7AF0)
    val blueLight = if (colors.isDark) Color(0xFF8BC4FF) else Color(0xFF5AA7FF)
    val violet = if (colors.isDark) Color(0xFFB388FF) else Color(0xFF7C3AED)
    val pink = if (colors.isDark) Color(0xFFE879F9) else Color(0xFFC026D3)
    val isTop = previewIndex == count - 1 && count > 1
    val isHigh = previewIndex > 0
    val glowColor = if (isTop) violet else blue
    val levelColor = when {
        colors.highContrast -> colors.text
        isTop -> if (colors.isDark) Color(0xFFC4A6FF) else Color(0xFF6D28D9)
        else -> colors.text
    }
    val particleTransition = rememberInfiniteTransition(label = "thinkingParticles")
    val particlePhase by particleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isTop) 2600 else 3400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "particlePhase",
    )
    val pulse = if (reduceMotion) 0f else sin(particlePhase * 2f * PI.toFloat())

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

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = levelText,
            style = bigStyle,
            color = levelColor,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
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
            val startX = inset.toPx()
            val endX = size.width - inset.toPx()
            val cy = centerY.toPx()
            val trackH = trackHeight.toPx()
            val radius = trackH / 2f
            val thumbPosition = (if (dragging) dragPosition else position.value).coerceIn(0f, (count - 1).toFloat())
            val fraction = if (count > 1) thumbPosition / (count - 1) else 0f
            val thumbX = startX + (endX - startX) * fraction
            val trackColor = colors.text.copy(alpha = if (colors.highContrast) 0.32f else if (colors.isDark) 0.18f else 0.10f)

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(startX, cy - radius),
                size = Size(endX - startX, trackH),
                cornerRadius = CornerRadius(radius, radius),
            )
            if (thumbX > startX + 1f) {
                val fillWidth = thumbX - startX
                if (isHigh && !colors.highContrast) {
                    val glowAlpha = if (isTop) 0.28f + 0.10f * pulse else 0.14f
                    drawRoundRect(
                        color = glowColor.copy(alpha = glowAlpha.coerceIn(0f, 0.5f)),
                        topLeft = Offset(startX - 3.dp.toPx(), cy - radius - 3.dp.toPx()),
                        size = Size((fillWidth + 6.dp.toPx()).coerceAtMost(endX - startX + 6.dp.toPx()), trackH + 6.dp.toPx()),
                        cornerRadius = CornerRadius(radius + 3.dp.toPx(), radius + 3.dp.toPx()),
                    )
                }
                val brush = Brush.horizontalGradient(
                    colors = if (isTop) {
                        listOf(blue, Color(0xFF6C8CFF), violet, pink)
                    } else if (isHigh) {
                        listOf(blue, blueLight)
                    } else {
                        listOf(blue, blueLight)
                    },
                    startX = startX,
                    endX = startX + fillWidth.coerceAtLeast(1f),
                )
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(startX, cy - radius),
                    size = Size(fillWidth.coerceAtLeast(trackH * 0.5f).coerceAtMost(endX - startX), trackH),
                    cornerRadius = CornerRadius(radius, radius),
                )
                // Flowing light streak on the top tier.
                if (isTop && !reduceMotion && !colors.highContrast && fillWidth > 18.dp.toPx()) {
                    val sweep = ((particlePhase + 0.15f) % 1f)
                    val sweepX = startX + fillWidth * sweep
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        radius = 5.dp.toPx(),
                        center = Offset(sweepX, cy),
                    )
                }
                // Floating particles inside the filled portion: sparse on high tiers, denser at max.
                if (isHigh && !colors.highContrast && fillWidth > 12.dp.toPx()) {
                    val particleCount = if (isTop) 18 else 10
                    for (i in 0 until particleCount) {
                        val seed = (i * 0.6180339f) % 1f
                        val drift = if (reduceMotion) 0f else (particlePhase + i * 0.137f) % 1f
                        val px = startX + fillWidth * ((seed + drift * 0.22f) % 1f)
                        val wave = sin((seed * 6.283f + particlePhase * 6.283f + i).toDouble()).toFloat()
                        val py = cy + wave * radius * 0.62f
                        val twinkle = 0.45f + 0.35f * sin((particlePhase * 6.283f + i * 1.7f).toDouble()).toFloat()
                        val alpha = (if (isTop) twinkle + 0.12f else twinkle * 0.8f).coerceIn(0.15f, 0.85f)
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = (if (i % 4 == 0) 1.7f else 1.05f).dp.toPx(),
                            center = Offset(px, py),
                        )
                    }
                }
            }
            if (count > 1) {
                for (index in 0 until count) {
                    val x = startX + (endX - startX) * (index.toFloat() / (count - 1))
                    val filled = index <= previewIndex
                    drawCircle(
                        color = if (filled) Color.White.copy(alpha = 0.72f) else colors.text.copy(alpha = if (colors.isDark) 0.34f else 0.24f),
                        radius = if (index == previewIndex) 2.4.dp.toPx() else 1.8.dp.toPx(),
                        center = Offset(x, cy),
                    )
                }
            }
            // Soft glow + white thumb.
            if (!colors.highContrast) {
                drawCircle(
                    color = glowColor.copy(alpha = (if (isTop) 0.34f else if (isHigh) 0.22f else 0.16f) + if (isTop && !reduceMotion) 0.06f * pulse else 0f),
                    radius = 16.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
            }
            drawCircle(
                color = Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.16f),
                radius = 11.5.dp.toPx(),
                center = Offset(thumbX, cy + 1.5.dp.toPx()),
            )
            drawCircle(
                color = Color.White,
                radius = 11.dp.toPx(),
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = glowColor.copy(alpha = 0.55f),
                radius = 2.2.dp.toPx(),
                center = Offset(thumbX, cy),
            )
        }
    }
}
