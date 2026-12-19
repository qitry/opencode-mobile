package ai.opencode.feature.session.header

import ai.opencode.core.ui.OpenCodeTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.max

/** Reaches the resting content top (`SessionHeaderStyle.RESTING_GAP`) so nothing rests under the band. */
private val HEADER_BLUR_TAIL = 8.dp

/**
 * The progressive-blur band behind the session header: full blur through the status bar, fading
 * to none at the bottom of the band, with a canvas scrim over it for legibility.
 *
 * It takes no touches and is hidden from TalkBack. When transparency is reduced (high contrast),
 * an opaque canvas band replaces the blur and scrim.
 *
 * @param hazeState the transcript's haze source.
 * @param header the header row's height below [safeTop] (dp).
 * @param safeTop the screen's top inset (status bar) above the header; 0 in an inset card.
 * @param reduceTransparency draw the opaque canvas fallback instead of blur.
 */
@Composable
fun SessionHeaderBackdrop(
    hazeState: HazeState,
    header: Float,
    safeTop: Dp,
    reduceTransparency: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val canvas = colors.canvas
    val bandHeight = safeTop + max(header, 0f).dp + HEADER_BLUR_TAIL
    val baseModifier = modifier
        .fillMaxWidth()
        .height(bandHeight)
        .clearAndSetSemantics {}
    if (reduceTransparency) {
        Box(baseModifier.background(canvas))
        return
    }
    val bandHeightPx = with(LocalDensity.current) { bandHeight.toPx() }
    val blurStyle = remember(bandHeightPx) {
        HazeBlurStyle {
            blurRadius(24.dp)
            progressive(
                HazeProgressive.verticalGradient(
                    startY = 0f,
                    startIntensity = 1f,
                    endY = bandHeightPx,
                    endIntensity = 0f,
                ),
            )
        }
    }
    val input = remember(hazeState) { HazeInput.Sources(hazeState) }
    val scrim = remember(canvas, colors.isDark) {
        val top = if (colors.isDark) 0.68f else 0.78f
        val mid = if (colors.isDark) 0.38f else 0.48f
        Brush.verticalGradient(
            0f to canvas.copy(alpha = top),
            0.6f to canvas.copy(alpha = mid),
            1f to canvas.copy(alpha = 0f),
        )
    }
    Box(
        baseModifier
            .hazeBlur(input = input, style = blurStyle)
            .drawBehind { drawRect(brush = scrim) },
    )
}
