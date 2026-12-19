package ai.opencode.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text

/** Compact menu metrics shared by the app's dropdowns. */
object OpenCodeMenuDefaults {
    val itemHeight: Dp = 40.dp
    val contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    val iconSize: Dp = 18.dp
    val iconGap: Dp = 10.dp
    val containerPadding: Dp = 4.dp
    val dividerPadding: Dp = 4.dp
}

/** A compact menu row with an optional leading icon and trailing accessory. */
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
) = OpenCodeMenuItem(
    text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    onClick = onClick,
    modifier = modifier,
    leading = leading,
    trailing = trailing,
    enabled = enabled,
    selected = selected,
    contentPadding = contentPadding,
)

/** A compact menu row whose label is composed by the caller. */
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
) {
    val colors = OpenCodeTheme.colors
    val contentColor = if (enabled) colors.text else colors.tertiaryText
    val semanticsModifier = if (selected != null) {
        Modifier.semantics { this.selected = selected }
    } else {
        Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = OpenCodeMenuDefaults.itemHeight)
            .then(semanticsModifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OpenCodeMenuDefaults.iconGap),
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { leading() }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { text() }
        }
        if (trailing != null) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { trailing() }
        }
    }
}

@Composable
fun OpenCodeMenuDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(vertical = OpenCodeMenuDefaults.dividerPadding),
        color = OpenCodeTheme.colors.border,
    )
}
