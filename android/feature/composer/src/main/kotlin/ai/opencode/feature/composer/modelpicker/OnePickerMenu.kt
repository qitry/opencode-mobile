package ai.opencode.feature.composer.modelpicker

import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeTextFieldDefaults
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.core.ui.openCodeFieldContainer
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.feature.composer.R
import ai.opencode.server.model.ModelSearch
import ai.opencode.server.model.OpenCodeModel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/**
 * One Picker as an anchored glass menu: search at the top, then Favorites, Recent and provider
 * sections of 44 dp rows. Picking a row hands its model and remembered level to [onPickModel];
 * the menu's owner closes it and forwards the pick.
 */
@Composable
fun OnePickerMenu(
    state: ModelPickerState,
    onEvent: (ModelPickerEvent) -> Unit,
    onPickModel: (OpenCodeModel, String?) -> Unit,
    modifier: Modifier = Modifier,
    openGeneration: Int = 0,
) {
    val currentModelID = state.currentModelInfo?.id
    val currentLevel = state.currentLevel
    val modelVariants = state.modelVariants
    val sections = remember(
        state.pickerModels,
        state.favoriteModelIDs,
        state.recentModelIDs,
        currentModelID,
        state.modelFilter,
        state.showsAllModels,
    ) {
        OnePickerCatalog.sections(
            models = state.pickerModels,
            favorites = state.favoriteModelIDs,
            recents = state.recentModelIDs,
            currentModelID = currentModelID,
            filter = state.modelFilter,
            recentLimit = OnePickerTunables.RECENTS,
            showsAllModels = OnePickerTunables.SHOWS_ALL_MODELS,
        )
    }
    val snapshots = remember(sections, currentModelID, currentLevel, modelVariants, state.favoriteModelIDs, state.modelFilter) {
        state.onePickerSnapshotSections(sections)
    }
    val hiddenModelCount = state.hiddenModelCount
    val footer = if (hiddenModelCount > 0) OnePickerFooterSnapshot(hiddenModelCount, state.showsAllModels) else null
    val showsSpinner = state.isLoadingModels && state.models.isEmpty()
    val showsEmpty = snapshots.isEmpty() && !state.isLoadingModels && hiddenModelCount == 0
    val isSearching = state.isFilteringModels
    val actions = remember { OnePickerListActions() }
    actions.onPickModel = { item -> onPickModel(item.model, item.shownLevel) }
    actions.onToggleFavorite = { onEvent(ModelPickerEvent.ToggleFavoriteModel(it)) }
    actions.onToggleShowAllModels = { onEvent(ModelPickerEvent.ShowAllModelsToggled) }

    val submit = {
        val pick = ModelSearch.resolvePick(state.pickerModels, state.modelFilter, state.favoriteModelIDs, state.recentModelIDs)
        if (pick != null) {
            val level = if (pick.hasExplicitLevel) pick.variant else state.rememberedLevel(pick.model)
            onPickModel(pick.model, level)
        }
    }

    Column(modifier.width(320.dp).testTag("model-list")) {
        OnePickerMenuSearchField(
            state = state,
            onEvent = onEvent,
            onSubmit = submit,
            modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider(color = OpenCodeTheme.colors.border)
        if (showsSpinner) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp))
            }
        } else if (showsEmpty) {
            Box(Modifier.fillMaxWidth().height(160.dp)) {
                ModelListEmptyState(
                    state = state,
                    includesLoadError = true,
                    onTryAgain = { onEvent(ModelPickerEvent.ModelListOpened) },
                )
            }
        } else {
            OnePickerListView(
                sections = snapshots,
                openGeneration = openGeneration,
                isSearching = isSearching,
                scrollDisabled = false,
                bottomFooterRow = footer,
                actions = actions,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                rowContainerColor = Color.Transparent,
            )
        }
    }
}

@Composable
private fun OnePickerMenuSearchField(
    state: ModelPickerState,
    onEvent: (ModelPickerEvent) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val fieldColors = OpenCodeTextFieldDefaults.colors()
    val text = state.modelFilter
    var focused by remember { mutableStateOf(false) }
    val searchModelsText = stringResource(R.string.composer_model_search_placeholder)
    val clearSearchText = stringResource(R.string.composer_model_clear_search_description)
    Row(
        modifier
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .height(44.dp)
            .openCodeFieldContainer(isFocused = focused)
            .padding(start = 10.dp, end = if (text.isNotEmpty()) 2.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OpenCodeIcon(SFSymbol.Magnifyingglass, null, size = OpenCodeTextFieldDefaults.iconSize, tint = fieldColors.icon)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                Text(
                    searchModelsText,
                    style = OpenCodeTextFieldDefaults.textStyle,
                    color = fieldColors.placeholder,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = text,
                onValueChange = { onEvent(ModelPickerEvent.FilterChanged(it)) },
                singleLine = true,
                textStyle = OpenCodeTextFieldDefaults.textStyle.copy(color = colors.text),
                cursorBrush = SolidColor(fieldColors.cursor),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onAny = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = searchModelsText }
                    .testTag("model-search"),
            )
        }
        if (text.isNotEmpty()) {
            Box(
                Modifier
                    .clickable(role = Role.Button) { onEvent(ModelPickerEvent.FilterChanged("")) }
                    .openCodeTapTarget()
                    .semantics { contentDescription = clearSearchText }
                    .testTag("model-search-clear"),
                contentAlignment = Alignment.Center,
            ) {
                OpenCodeIcon(SFSymbol.XmarkCircleFill, null, size = 20.dp, tint = colors.tertiaryText)
            }
        }
    }
}
