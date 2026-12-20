package ai.opencode.core.ui

import ai.opencode.core.motion.MotionPhase
import ai.opencode.core.motion.MotionRole
import ai.opencode.core.motion.rememberReduceMotion
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object OpenCodeGlassDefaults {
    val blurRadius: Dp = 28.dp
    val menuBlurRadius: Dp = 24.dp
    val menuShape: Shape = RoundedCornerShape(16.dp)
    val hairline: Dp = 0.5.dp
}

@Stable
private class GlassMenuEntry(
    initialContent: @Composable ColumnScope.() -> Unit,
    initialDismiss: () -> Unit,
) {
    var anchor by mutableStateOf(Rect.Zero)
    var maxHeight by mutableStateOf<Dp?>(null)
    var menuWidth by mutableStateOf<Dp?>(null)
    var fitContent by mutableStateOf(false)
    var scrollable by mutableStateOf(true)
    var onDismiss by mutableStateOf(initialDismiss)
    var content: @Composable ColumnScope.() -> Unit by mutableStateOf(initialContent)
    var initialScroll by mutableStateOf<((Int) -> Int)?>(null)
    var contentModifier by mutableStateOf<Modifier>(Modifier)
}

@Stable
private class GlassBackdrop(val hazeState: HazeState) {
    val menus = mutableStateListOf<GlassMenuEntry>()

    fun register(entry: GlassMenuEntry) {
        if (menus.none { it === entry }) menus += entry
    }

    fun unregister(entry: GlassMenuEntry) {
        menus.remove(entry)
    }
}

private val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }
private val LocalGlassInsideSource = staticCompositionLocalOf { false }
private val LocalLocalBlurState = staticCompositionLocalOf<HazeState?> { null }

private fun defaultGlassTint(colors: OpenCodeColors): Color =
    if (colors.isDark) colors.floating.copy(alpha = 0.46f) else Color.White.copy(alpha = 0.44f)

/**
 * Wraps the app's root once: provides the shared [HazeState] for [openCodeGlassBlur] and hosts
 * in-window [OpenCodeGlassMenu] cards above the app content.
 */
@Composable
fun OpenCodeGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val hazeState = rememberHazeState()
    val backdrop = remember(hazeState) { GlassBackdrop(hazeState) }
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
        Box(modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalGlassInsideSource provides true) {
                Box(Modifier.matchParentSize().hazeSource(hazeState)) { content() }
            }
            GlassOverlayHost(backdrop, Modifier.matchParentSize())
        }
    }
}

/**
 * Splits a screen into a Haze source [background] and an [overlay] layer above it.
 * `Modifier.openCodeGlassBlur` called from inside [overlay] blurs [background] with real Haze blur
 * (the source is a sibling, not an ancestor of the effect), even though the whole screen sits
 * inside OpenCodeGlassBackdrop's root source.
 */
@Composable
fun OpenCodeGlassBlurHost(
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val localState = rememberHazeState()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().hazeSource(localState)) { background() }
        CompositionLocalProvider(
            LocalLocalBlurState provides localState,
            LocalGlassInsideSource provides false,
        ) {
            Box(Modifier.matchParentSize()) { overlay() }
        }
    }
}

/**
 * Blurs the backdrop behind this element and overlays a translucent glass tint. Uses the enclosing
 * [OpenCodeGlassBlurHost]'s local source when present, otherwise the root backdrop outside the
 * root source subtree. Falls back to an opaque surface with a hairline without a backdrop or under
 * high contrast. Inside the root source subtree without a local host, Haze cannot sample its
 * ancestor source, so only the tint and optional hairline draw.
 */
@Composable
fun Modifier.openCodeGlassBlur(
    shape: Shape = RectangleShape,
    tint: Color? = null,
    blurRadius: Dp = OpenCodeGlassDefaults.blurRadius,
    hairline: Boolean = false,
): Modifier {
    val localState = LocalLocalBlurState.current
    val backdrop = LocalGlassBackdrop.current
    val insideSource = LocalGlassInsideSource.current
    val colors = OpenCodeTheme.colors
    val resolvedTint = tint ?: defaultGlassTint(colors)
    val clipped = this.clip(shape)
    if (colors.highContrast) {
        return clipped
            .background(colors.canvas, shape)
            .border(OpenCodeGlassDefaults.hairline, colors.border, shape)
    }
    val state = localState ?: backdrop?.hazeState?.takeUnless { insideSource }
    if (state == null) {
        if (backdrop == null) {
            return clipped
                .background(colors.floating, shape)
                .border(OpenCodeGlassDefaults.hairline, colors.border, shape)
        }
        val filled = clipped.background(resolvedTint, shape)
        return if (hairline) filled.border(OpenCodeGlassDefaults.hairline, colors.border, shape) else filled
    }
    val radius = blurRadius
    val style = remember(radius) {
        HazeBlurStyle {
            blurRadius(radius)
            noiseFactor(0f)
        }
    }
    val input = remember(state) { HazeInput.Sources(state) }
    val filled = clipped
        .hazeBlur(input = input, style = style, expandLayerBounds = false)
        .background(resolvedTint, shape)
    return if (hairline) filled.border(OpenCodeGlassDefaults.hairline, colors.border, shape) else filled
}

/** A rounded glass card surface. */
@Composable
fun Modifier.openCodeGlassSurface(
    shape: Shape = OpenCodeGlassDefaults.menuShape,
    tint: Color? = null,
    blurRadius: Dp = OpenCodeGlassDefaults.blurRadius,
    hairline: Boolean = true,
): Modifier = openCodeGlassBlur(shape = shape, tint = tint, blurRadius = blurRadius, hairline = hairline)

/** A rounded glass card containing [content]. */
@Composable
fun OpenCodeGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = OpenCodeGlassDefaults.menuShape,
    tint: Color? = null,
    blurRadius: Dp = OpenCodeGlassDefaults.blurRadius,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.openCodeGlassBlur(shape = shape, tint = tint, blurRadius = blurRadius, hairline = true),
        content = content,
    )
}

/**
 * An anchored glass menu drawn in the root overlay host above the app content, so it blurs the
 * real background without opening a popup window. Place it in a Box wrapping the anchor; it
 * captures that box's bounds via [onGloballyPositioned].
 */
@Composable
fun OpenCodeGlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp? = null,
    scrollable: Boolean = true,
    width: Dp? = null,
    fitContent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassMenuAnchor(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        maxHeight = maxHeight,
        initialScroll = null,
        contentModifier = Modifier,
        scrollable = scrollable,
        menuWidth = width,
        fitContent = fitContent,
        content = content,
    )
}

@Composable
internal fun GlassMenuAnchor(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp? = null,
    initialScroll: ((viewportPx: Int) -> Int)? = null,
    contentModifier: Modifier = Modifier,
    scrollable: Boolean = true,
    menuWidth: Dp? = null,
    fitContent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalGlassBackdrop.current
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val currentContent by rememberUpdatedState(content)
    val currentInitialScroll by rememberUpdatedState(initialScroll)
    val currentContentModifier by rememberUpdatedState(contentModifier)
    val entry = remember { GlassMenuEntry(content, onDismissRequest) }
    if (backdrop != null) {
        SideEffect {
            entry.anchor = anchor
            entry.maxHeight = maxHeight
            entry.menuWidth = menuWidth
            entry.fitContent = fitContent
            entry.scrollable = scrollable
            entry.onDismiss = { currentDismiss() }
            entry.content = currentContent
            entry.initialScroll = currentInitialScroll
            entry.contentModifier = currentContentModifier
        }
        DisposableEffect(backdrop, entry, expanded) {
            if (expanded) backdrop.register(entry)
            onDispose { if (expanded) backdrop.unregister(entry) }
        }
        if (expanded && LocalOnBackPressedDispatcherOwner.current != null) {
            BackHandler { currentDismiss() }
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                if (bounds != anchor) anchor = bounds
            },
    )
}

@Composable
private fun GlassOverlayHost(backdrop: GlassBackdrop, modifier: Modifier = Modifier) {
    val reduceMotion = rememberReduceMotion()
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val bottomInset = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.ime.getBottom(density))
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    val slots = remember { mutableStateListOf<GlassMenuEntry>() }
    val activeMenus = backdrop.menus.toList()
    SideEffect {
        activeMenus.forEach { entry ->
            if (slots.none { it === entry }) slots += entry
        }
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { hostOrigin = it.positionInRoot() }) {
        if (slots.isNotEmpty()) {
            val dismiss: () -> Unit = { activeMenus.lastOrNull()?.onDismiss?.invoke() }
            // Transparent outside-tap catcher: menus blur only their own card, never the page.
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null, onClick = dismiss)
                    .clearAndSetSemantics {},
            )
            slots.forEach { entry ->
                key(entry) {
                    GlassMenuSlot(
                        entry = entry,
                        active = activeMenus.any { it === entry },
                        hostOrigin = hostOrigin,
                        statusTop = statusTop,
                        bottomInset = bottomInset,
                        reduceMotion = reduceMotion,
                        onExited = { slots.remove(entry) },
                    )
                }
            }
        }
    }
}

private class TransformOriginHolder {
    var value: TransformOrigin = TransformOrigin.Center
}

@Composable
private fun GlassMenuSlot(
    entry: GlassMenuEntry,
    active: Boolean,
    hostOrigin: Offset,
    statusTop: Int,
    bottomInset: Int,
    reduceMotion: Boolean,
    onExited: () -> Unit,
) {
    val colors = OpenCodeTheme.colors
    val scroll = remember(entry) { ScrollState(0) }
    val alphaAnim = remember(entry) { Animatable(0f) }
    val scaleAnim = remember(entry) { Animatable(if (reduceMotion) 1f else 0.92f) }
    val origin = remember(entry) { TransformOriginHolder() }
    val enterSpec: FiniteAnimationSpec<Float> = MotionRole.PanelOpen.animation<Float>(MotionPhase.Enter, reduceMotion)
    val exitSpec: FiniteAnimationSpec<Float> = MotionRole.PanelClose.animation<Float>(MotionPhase.Exit, reduceMotion)
    LaunchedEffect(entry, active, reduceMotion) {
        if (active) {
            coroutineScope {
                launch { alphaAnim.animateTo(1f, enterSpec) }
                launch { scaleAnim.animateTo(1f, enterSpec) }
            }
        } else {
            coroutineScope {
                launch { alphaAnim.animateTo(0f, exitSpec) }
                launch { scaleAnim.animateTo(if (reduceMotion) 1f else 0.92f, exitSpec) }
            }
            onExited()
        }
    }
    val initialScroll = entry.initialScroll
    LaunchedEffect(scroll, initialScroll) {
        if (initialScroll == null) return@LaunchedEffect
        snapshotFlow { scroll.viewportSize to scroll.maxValue }
            .filter { (viewport, max) -> viewport > 0 && (max > 0 || initialScroll(viewport) <= 0) }
            .first()
            .let { (viewport, max) -> scroll.scrollTo(initialScroll(viewport).coerceIn(0, max)) }
    }
    val tint = if (colors.isDark) colors.floating.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.46f)
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val hostWidth = constraints.maxWidth
        val hostHeight = constraints.maxHeight
        val anchor = entry.anchor
        if (anchor.width <= 0f || anchor.height <= 0f) {
            return@SubcomposeLayout layout(hostWidth, hostHeight) {}
        }
        val anchorLeft = anchor.left - hostOrigin.x
        val anchorTop = anchor.top - hostOrigin.y
        val anchorRight = anchor.right - hostOrigin.x
        val anchorBottom = anchor.bottom - hostOrigin.y
        val margin = OpenCodeSpacing.s8.toPx()
        val gap = OpenCodeSpacing.s6.toPx()
        val topLimit = statusTop.toFloat() + margin
        val bottomLimit = hostHeight.toFloat() - bottomInset - margin
        val aboveRoom = (anchorTop - gap - topLimit).coerceAtLeast(0f).toInt()
        val belowRoom = (bottomLimit - anchorBottom - gap).coerceAtLeast(0f).toInt()
        val explicitMax = entry.maxHeight?.roundToPx() ?: Int.MAX_VALUE
        val maxCardHeight = minOf(explicitMax, maxOf(aboveRoom, belowRoom)).coerceAtLeast(0)
        val maxCardWidth = minOf(340.dp.roundToPx(), (hostWidth - 2f * margin).toInt().coerceAtLeast(0))
        val placeable = subcompose(entry) {
            GlassMenuCard(
                entry = entry,
                scroll = scroll,
                shape = OpenCodeGlassDefaults.menuShape,
                tint = tint,
                opaque = colors.highContrast,
                menuWidth = entry.menuWidth,
                fitContent = entry.fitContent,
                modifier = Modifier.graphicsLayer {
                    transformOrigin = origin.value
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    this.alpha = alphaAnim.value
                },
            )
        }.first().measure(
            Constraints(minWidth = 0, maxWidth = maxCardWidth, minHeight = 0, maxHeight = maxCardHeight),
        )
        val width = placeable.width
        val height = placeable.height
        val above = height <= aboveRoom
        val desiredY = if (above) anchorTop - gap - height else anchorBottom + gap
        val minY = topLimit.roundToInt()
        val maxY = maxOf(minY, bottomLimit.roundToInt() - height)
        val y = desiredY.roundToInt().coerceIn(minY, maxY)
        val minX = margin.roundToInt()
        val maxX = maxOf(minX, hostWidth - width - margin.roundToInt())
        val desiredX = if (layoutDirection == LayoutDirection.Ltr) anchorLeft else anchorRight - width
        val x = desiredX.roundToInt().coerceIn(minX, maxX)
        origin.value = TransformOrigin(
            pivotFractionX = if (layoutDirection == LayoutDirection.Ltr) 0f else 1f,
            pivotFractionY = if (above) 1f else 0f,
        )
        layout(hostWidth, hostHeight) { placeable.place(x, y) }
    }
}

@Composable
private fun GlassMenuCard(
    entry: GlassMenuEntry,
    scroll: ScrollState,
    shape: Shape,
    tint: Color,
    opaque: Boolean,
    menuWidth: Dp?,
    fitContent: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val fill = if (opaque) colors.floating else tint
    val hazeState = LocalGlassBackdrop.current?.hazeState
    val blurStyle = remember(hazeState) {
        HazeBlurStyle {
            blurRadius(OpenCodeGlassDefaults.menuBlurRadius)
            noiseFactor(0f)
        }
    }
    val input = remember(hazeState) { hazeState?.let { HazeInput.Sources(it) } }
    var base = modifier
        .then(entry.contentModifier)
        .clip(shape)
    if (!opaque && input != null) {
        base = base.hazeBlur(input = input, style = blurStyle, expandLayerBounds = false)
    }
    base = base
        .background(fill, shape)
        .border(OpenCodeGlassDefaults.hairline, colors.border, shape)
        .pointerInput(entry) { detectTapGestures { } }
        .then(
            when {
                menuWidth != null -> Modifier.width(menuWidth)
                fitContent -> Modifier.widthIn(min = 112.dp, max = 150.dp).width(IntrinsicSize.Max)
                entry.scrollable -> Modifier.widthIn(min = 200.dp, max = 340.dp).width(IntrinsicSize.Max)
                else -> Modifier.widthIn(min = 200.dp, max = 340.dp)
            },
        )
        .padding(vertical = OpenCodeMenuDefaults.containerPadding)
    Column(
        modifier = if (entry.scrollable) base.verticalScroll(scroll) else base,
    ) {
        entry.content.invoke(this)
    }
}
