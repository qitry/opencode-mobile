package ai.opencode.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * A glass menu anchored to the layout this is placed in (call it inside a box the button's size),
 * lined up with the button's leading edge and opening above it when there is room, else below.
 * It renders in the root overlay host without taking focus, so the keyboard stays up.
 * [initialScroll] gets the height its rows scroll in, in px, and answers where they start scrolled.
 */
@Composable
fun OpenCodeButtonMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    fitContent: Boolean = false,
    initialScroll: (viewportPx: Int) -> Int = { 0 },
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassMenuAnchor(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier,
        maxHeight = null,
        initialScroll = initialScroll,
        contentModifier = modifier,
        menuWidth = width,
        fitContent = fitContent,
        content = content,
    )
}
