package ai.opencode.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Menu metrics shared by the app's dropdowns and glass menus. */
object OpenCodeMenuDefaults {
    val itemHeight: Dp = 44.dp
    val contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val iconSize: Dp = 20.dp
    val iconGap: Dp = 12.dp
    val containerPadding: Dp = 6.dp
    val dividerPadding: Dp = 4.dp
}

private val MenuItemShape = RoundedCornerShape(10.dp)

/** A menu row with an optional leading icon, subtitle and trailing accessory. */
@Composable
fun OpenCodeMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean? = null,
    contentPadding: PaddingValues = OpenCodeMenuDefaults.contentPadding,
    subtitle: String? = null,
    destructive: Boolean = false,
) = OpenCodeMenuItem(
    text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    onClick = onClick,
    modifier = modifier,
    leading = leading,
    trailing = trailing,
    enabled = enabled,
    selected = selected,
    contentPadding = contentPadding,
    subtitle = subtitle,
    destructive = destructive,
)

/** A menu row whose label is composed by the caller. */
@Composable
fun OpenCodeMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean? = null,
    contentPadding: PaddingValues = OpenCodeMenuDefaults.contentPadding,
    subtitle: String? = null,
    destructive: Boolean = false,
) {
    val colors = OpenCodeTheme.colors
    val contentColor = when {
        !enabled -> colors.tertiaryText
        destructive -> colors.destructive
        else -> colors.text
    }
    val subtitleColor = when {
        !enabled -> colors.tertiaryText
        destructive -> colors.destructive.copy(alpha = 0.85f)
        else -> colors.secondaryText
    }
    val titleStyle = OpenCodeTextStyles.callout.copy(fontWeight = FontWeight.Medium)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val highlight = if (pressed && enabled) colors.text.copy(alpha = 0.08f) else Color.Transparent
    val semanticsModifier = if (selected != null) {
        Modifier.semantics { this.selected = selected }
    } else {
        Modifier
    }
    val resolvedTrailing: (@Composable () -> Unit)? = trailing ?: if (selected == true) {
        {
            Box(Modifier.size(OpenCodeMenuDefaults.iconSize), contentAlignment = Alignment.Center) {
                OpenCodeIcon(
                    SFSymbol.Checkmark,
                    contentDescription = null,
                    size = 18.dp,
                    tint = if (enabled) colors.selection else colors.tertiaryText,
                )
            }
        }
    } else {
        null
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = OpenCodeMenuDefaults.itemHeight)
            .then(semanticsModifier)
            .background(highlight, MenuItemShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OpenCodeMenuDefaults.iconGap),
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                Box(Modifier.size(OpenCodeMenuDefaults.iconSize), contentAlignment = Alignment.Center) {
                    leading()
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CompositionLocalProvider(
                LocalContentColor provides contentColor,
                LocalTextStyle provides titleStyle,
            ) {
                text()
            }
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = OpenCodeTextStyles.footnote,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (resolvedTrailing != null) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { resolvedTrailing() }
        }
    }
}

@Composable
fun OpenCodeMenuDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(
            horizontal = OpenCodeSpacing.s14,
            vertical = OpenCodeMenuDefaults.dividerPadding,
        ),
        thickness = 0.5.dp,
        color = OpenCodeTheme.colors.border.copy(alpha = 0.5f),
    )
}
