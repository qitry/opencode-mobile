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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import kotlin.math.cos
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
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = defaultLabel
                    disabled()
                    testTag = "context-thinking-level"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium),
                color = colors.secondaryText,
                modifier = Modifier.weight(1f),
            )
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
    val thumbRadius = 11.dp
    val nodeInset = thumbRadius + 2.dp
    val trackHeight = 26.dp
    val centerY = 17.dp
    val blue = if (colors.isDark) Color(0xFF4C9DFF) else Color(0xFF1E6FE0)
    val blueLight = if (colors.isDark) Color(0xFF8BC4FF) else Color(0xFF5AA7FF)
    val indigo = if (colors.isDark) Color(0xFF7B7CFF) else Color(0xFF4F46E5)
    val violet = if (colors.isDark) Color(0xFFB388FF) else Color(0xFF7C3AED)
    val isTop = previewIndex == count - 1 && count > 1
    val isHigh = previewIndex > 0
    val accent = if (isTop) violet else blue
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
            animation = tween(durationMillis = if (isTop) 3600 else 4400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "particlePhase",
    )
    val dragRing by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = Motion.layout.animation(reduceMotion = reduceMotion),
        label = "thinkingDragRing",
    )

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
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium),
                color = colors.secondaryText,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = levelText,
                style = bigStyle,
                color = levelColor,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { trackWidthPx = it.width }
                .pointerInput(scale, trackWidthPx) {
                    val levelCount = scale.count
                    if (levelCount <= 1) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = trackWidthPx
                        if (width <= 0) return@awaitEachGesture
                        val insetPx = nodeInset.toPx()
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
            val width = size.width
            val cy = centerY.toPx()
            val trackH = trackHeight.toPx()
            val radius = trackH / 2f
            val insetPx = nodeInset.toPx()
            val nodeStart = insetPx
            val nodeEnd = width - insetPx
            val thumbPosition = (if (dragging) dragPosition else position.value).coerceIn(0f, (count - 1).toFloat())
            val fraction = if (count > 1) thumbPosition / (count - 1) else 0f
            val thumbX = nodeStart + (nodeEnd - nodeStart) * fraction
            val trackColor = colors.text.copy(alpha = if (colors.highContrast) 0.40f else if (colors.isDark) 0.24f else 0.16f)
            val capsule = Path().apply {
                addRoundRect(RoundRect(left = 0f, top = cy - radius, right = width, bottom = cy + radius, cornerRadius = CornerRadius(radius, radius)))
            }
            val thumbR = thumbRadius.toPx()
            val phase = if (reduceMotion) 0f else particlePhase

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, cy - radius),
                size = Size(width, trackH),
                cornerRadius = CornerRadius(radius, radius),
            )

            // The fill is always a rounded capsule ending at the thumb's right cap (full width at max),
            // so both ends stay semicircular at every level rather than only when pulled to the top.
            val fillEnd = (thumbX + radius).coerceAtMost(width)
            clipPath(capsule) {
                if (fillEnd > 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = if (isTop) listOf(blue, indigo, violet) else listOf(blue, blueLight),
                            startX = 0f,
                            endX = width,
                        ),
                        topLeft = Offset(0f, cy - radius),
                        size = Size(fillEnd, trackH),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                    if (isHigh && !colors.highContrast && fillEnd > 18.dp.toPx()) {
                        val starCount = if (isTop) 16 else 10
                        val edge = 2.dp.toPx()
                        val maxX = (fillEnd - edge).coerceAtLeast(edge)
                        for (i in 0 until starCount) {
                            val seed = (i * 0.6180339f + 0.17f) % 1f
                            val drift = if (reduceMotion) 0f else phase * (if (i % 2 == 0) 1f else -1f) * 0.05f
                            val nx = ((seed + drift) % 1f + 1f) % 1f
                            val px = (nx * fillEnd).coerceIn(edge, maxX)
                            val wave = sin((seed * 6.283f + phase * 6.283f + i * 0.9f).toDouble()).toFloat()
                            val py = cy + wave * radius * 0.55f
                            val twinkle = if (reduceMotion) 0.78f else 0.52f + 0.34f * sin((phase * 6.283f + i * 1.7f).toDouble()).toFloat()
                            val alpha = (if (isTop) twinkle else twinkle * 0.78f).coerceIn(0.20f, 0.78f)
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = (if (i % 5 == 0) 0.85f else 0.5f).dp.toPx(),
                                center = Offset(px, py),
                            )
                        }
                    }
                }
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (colors.isDark) 0.12f else 0.22f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = if (colors.isDark) 0.24f else 0.12f),
                        startY = cy - radius,
                        endY = cy + radius,
                    ),
                    topLeft = Offset(0f, cy - radius),
                    size = Size(width, trackH),
                    cornerRadius = CornerRadius(radius, radius),
                )
                val hairlineInset = 0.5.dp.toPx()
                drawRoundRect(
                    color = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f),
                    topLeft = Offset(hairlineInset, cy - radius + hairlineInset),
                    size = Size(width - hairlineInset * 2, trackH - hairlineInset * 2),
                    cornerRadius = CornerRadius(radius - hairlineInset, radius - hairlineInset),
                    style = Stroke(width = 1.dp.toPx()),
                )
                if (count > 1) {
                    for (index in 0 until count) {
                        val x = nodeStart + (nodeEnd - nodeStart) * (index.toFloat() / (count - 1))
                        val filled = index <= previewIndex
                        val nodeColor = when {
                            filled -> Color.White.copy(alpha = 0.92f)
                            colors.highContrast -> colors.text.copy(alpha = 0.65f)
                            colors.isDark -> Color.White.copy(alpha = 0.42f)
                            else -> colors.text.copy(alpha = 0.30f)
                        }
                        drawCircle(
                            color = nodeColor,
                            radius = if (index == previewIndex) 1.5.dp.toPx() else 1.1.dp.toPx(),
                            center = Offset(x, cy),
                        )
                    }
                }
                val ringRadius = thumbR + 1.25.dp.toPx()
                if (dragRing > 0.01f) {
                    drawCircle(
                        color = accent.copy(alpha = 0.14f * dragRing),
                        radius = ringRadius,
                        center = Offset(thumbX, cy),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f * dragRing),
                        radius = ringRadius,
                        center = Offset(thumbX, cy),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                }
                drawCircle(
                    color = Color.Black.copy(alpha = if (colors.isDark) 0.30f else 0.18f),
                    radius = thumbR + 0.5.dp.toPx(),
                    center = Offset(thumbX, cy + 0.8.dp.toPx()),
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbR,
                    center = Offset(thumbX, cy),
                )
                val thumbClip = Path().apply {
                    addOval(Rect(thumbX - thumbR, cy - thumbR, thumbX + thumbR, cy + thumbR))
                }
                clipPath(thumbClip) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = if (isTop) 0.20f else 0.13f),
                                accent.copy(alpha = 0.06f),
                                Color.Transparent,
                            ),
                            center = Offset(thumbX - thumbR * 0.25f, cy - thumbR * 0.3f),
                            radius = thumbR * 1.35f,
                        ),
                        radius = thumbR,
                        center = Offset(thumbX, cy),
                    )
                    val starCount = if (isTop) 14 else if (isHigh) 11 else 9
                    val starColors = listOf(blue, violet, accent)
                    for (i in 0 until starCount) {
                        val angle = i * 2.399f + phase * PI.toFloat()
                        val distance = thumbR * (0.24f + 0.60f * ((i * 0.618f) % 1f))
                        val sx = thumbX + cos(angle) * distance
                        val sy = cy + sin(angle) * distance
                        val twinkle = if (reduceMotion) 0.78f else 0.52f + 0.38f * sin((phase * 6.283f + i * 1.9f).toDouble()).toFloat()
                        val alpha = twinkle.coerceIn(0.35f, 0.92f)
                        if (i % 5 == 2) {
                            drawSparkle(
                                center = Offset(sx, sy),
                                outer = (if (isTop) 1.9f else 1.6f).dp.toPx(),
                                inner = 0.5f.dp.toPx(),
                                color = (if (isTop) starColors[i % starColors.size] else violet).copy(alpha = alpha),
                                rotation = angle,
                            )
                        } else {
                            val dotColor = if (i % 6 == 0 && isTop) {
                                starColors[i % starColors.size].copy(alpha = alpha)
                            } else {
                                Color.White.copy(alpha = alpha.coerceAtLeast(0.5f))
                            }
                            drawCircle(
                                color = dotColor,
                                radius = (if (i % 4 == 0) 0.95f else 0.6f).dp.toPx(),
                                center = Offset(sx, sy),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A four-point star sparkle used for the thinking meter's star field and drag-disc galaxy. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSparkle(
    center: Offset,
    outer: Float,
    inner: Float,
    color: Color,
    rotation: Float,
) {
    val path = Path()
    for (i in 0 until 8) {
        val angle = rotation + i * (PI.toFloat() / 4f)
        val radius = if (i % 2 == 0) outer else inner
        val x = center.x + kotlin.math.cos(angle) * radius
        val y = center.y + sin(angle) * radius
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color = color)
}
