package ai.opencode.feature.session

import ai.opencode.core.ui.OpenCodeSheetHandle
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.openCodeGlassBlur
import ai.opencode.feature.composer.OpenCodeBottomSheet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The session's context usage in a half-height glass sheet over the Session sheet: the summary and
 * the token breakdown. Dismissing it returns to the Session sheet underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionContextDetailSheet(
    details: SessionSheetDetails,
    onDismissRequest: () -> Unit,
    providerIcon: (@Composable (providerID: String, canonicalProviderID: String?, size: Dp) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    OpenCodeBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = {},
    ) {
        SessionContextDetailContent(details, providerIcon)
    }
}

@Composable
private fun SessionContextDetailContent(
    details: SessionSheetDetails,
    providerIcon: (@Composable (String, String?, Dp) -> Unit)?,
) {
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val sheetHeight = with(density) { (windowHeight * 0.58f).toDp() }
    val shape = sessionSheetShape
    Box(
        Modifier
            .fillMaxWidth()
            .height(sheetHeight)
            .clip(shape)
            .openCodeGlassBlur(shape = shape, tint = sheetGlassTint(), hairline = true)
            .testTag("session-context-sheet")
            .semantics { isTraversalGroup = true },
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Box(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                OpenCodeSheetHandle()
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ContextDetailHeader(details, providerIcon)
                val usage = details.contextUsage
                ContextBreakdown(
                    tokens = usage?.tokens,
                    limit = details.contextLimit,
                    input = usage?.input ?: 0,
                    output = usage?.output ?: 0,
                    reasoning = usage?.reasoning ?: 0,
                    cacheRead = usage?.cacheRead ?: 0,
                    cacheWrite = usage?.cacheWrite ?: 0,
                    modifier = Modifier.fillMaxWidth().testTag("session-context-breakdown"),
                )
            }
        }
    }
}

@Composable
private fun ContextDetailHeader(
    details: SessionSheetDetails,
    providerIcon: (@Composable (String, String?, Dp) -> Unit)?,
) {
    val colors = OpenCodeTheme.colors
    val title = details.session?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.session_untitled_title)
    val iconSize = with(LocalDensity.current) { (18 * fontScale).dp }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.session_sheet_context),
            style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = colors.secondaryText,
        )
        Text(
            title,
            style = OpenCodeTextStyles.title2.copy(fontWeight = FontWeight.Bold),
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }.testTag("session-context-title"),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val providerID = details.currentModel?.providerID
            if (providerID != null && providerIcon != null) providerIcon(providerID, details.currentModelInfo?.canonicalProviderID, iconSize)
            Text(
                stringResource(R.string.session_sheet_model),
                style = OpenCodeTextStyles.callout,
                color = colors.secondaryText,
            )
            Text(
                details.currentModelName,
                style = OpenCodeTextStyles.callout,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag("session-context-model"),
            )
        }
    }
}
