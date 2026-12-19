package ai.opencode.feature.session

import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.feature.composer.EscapeHandler
import ai.opencode.feature.composer.modelpicker.ModelLevelScale
import ai.opencode.feature.session.SessionFeature.Action
import ai.opencode.feature.session.header.SessionContextRing
import ai.opencode.feature.session.header.SessionContextText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties

/**
 * The composer's context window gauge: a circular progress ring around the used percentage.
 * Tapping it opens a non-focusable menu with the context summary and the current model's
 * thinking levels.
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
                    .size(40.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 3.dp.toPx()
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
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (fraction != null) tint else colors.secondaryText,
                    maxLines = 1,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = false),
        ) {
            val summary = if (tokens != null) {
                SessionContextText.summary(tokens, limit)
            } else {
                stringResource(R.string.session_context_unknown_description)
            }
            Text(
                text = summary,
                style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.Medium),
                color = OpenCodeTheme.colors.secondaryText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            HorizontalDivider()
            val levels = if (scale.isAdjustable) scale.levels else listOf<String?>(null)
            for (level in levels) {
                val isCurrent = scale.index(level) == currentIndex
                val check: (@Composable () -> Unit)? = if (isCurrent) {
                    { OpenCodeIcon(SFSymbol.Checkmark, contentDescription = null, size = 18.dp) }
                } else {
                    null
                }
                DropdownMenuItem(
                    text = { Text(ModelLevelScale.label(level)) },
                    trailingIcon = check,
                    enabled = scale.isAdjustable,
                    onClick = {
                        expanded = false
                        if (scale.isAdjustable) store.send(Action.VariantPicked(level))
                    },
                    modifier = Modifier.semantics { selected = isCurrent },
                )
            }
        }
    }
}
