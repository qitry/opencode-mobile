package ai.opencode.feature.composer.modelpicker

import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.MotionRollDirection
import ai.opencode.core.motion.MotionTransition
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeSurfaces
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.core.ui.excludedFromDrawerPan
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.feature.composer.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One Picker's composer chip: the provider's mark, the short model name and a chevron in a subtle
 * rounded background. A tap opens One Picker. The name rolls (a few dp of travel, a slight scale
 * and blur) only when [ModelKey] changes, and the chip's width eases with it; neither animates
 * while the picker is shown. Its root-dp frame goes to [OnePickerController.chipFrame].
 *
 * TalkBack: one "Choose model" button whose value is the model name.
 *
 * [targetDrop]: how far its target sits below its ink (the composer's `pickerTargetDrop`).
 */
@Composable
fun OnePickerChip(
    state: ModelPickerState,
    controller: OnePickerController? = null,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    targetDrop: Dp = 0.dp,
) {
    val reduceMotion = rememberReduceMotion()
    val density = LocalDensity.current
    val chooseModelDescription = stringResource(R.string.composer_model_choose_description)
    val key = OnePickerChip.ModelKey(state)
    val animates = controller?.isShown != true
    val model = state.currentModelInfo

    Box(
        modifier
            .excludedFromDrawerPan()
            .onGloballyPositioned { coordinates ->
                val active = controller ?: return@onGloballyPositioned
                val bounds = coordinates.boundsInRoot()
                if (bounds.width > 0f) {
                    active.chipFrame = Rect(
                        bounds.left / density.density,
                        bounds.top / density.density,
                        bounds.right / density.density,
                        bounds.bottom / density.density,
                    )
                }
            }
            // The target sits [targetDrop] below the ink: the chip's touch and TalkBack bounds move
            // down and its ink moves back up.
            .offset(y = targetDrop)
            .clickable(enabled = isEnabled, role = Role.Button) { onOpen() }
            .openCodeTapTarget()
            .heightIn(min = 48.dp)
            .animateContentSize(if (animates) Motion.layout.animation(reduceMotion = reduceMotion) else snap())
            .clearAndSetSemantics {
                contentDescription = chooseModelDescription
                stateDescription = key.shortName
                role = Role.Button
                onClick { if (isEnabled) onOpen(); isEnabled }
            }
            .testTag("composer-model")
            .offset(y = -targetDrop),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(OpenCodeSurfaces.neutralFill)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(ChipGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // When the name alone doesn't fit, it's measured after the chevron and ellipsizes into
            // what's left.
            OnePickerChipRoll(key, animates, reduceMotion, label = "onePickerName", modifier = Modifier.weight(1f, fill = false)) { rolled ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (OnePickerTunables.CHIP_SHOWS_LOGO && (state.currentModel != null || model != null)) {
                        OnePickerProviderMark(
                            providerID = state.currentModel?.providerID ?: "opencode",
                            canonical = model?.canonicalProviderID,
                            size = 15.dp,
                            tint = OpenCodeTheme.colors.secondaryText,
                        )
                    }
                    Text(
                        rolled.shortName,
                        style = ChipTextStyle,
                        color = OpenCodeTheme.colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            if (OnePickerTunables.CHIP_SHOWS_CHEVRON) {
                OpenCodeIcon(SFSymbol.ChevronDown, null, size = ChevronSize, tint = OpenCodeTheme.colors.secondaryText)
            }
        }
    }
}

/** Names [OnePickerChip]'s identity: what changes it rolls the name. */
object OnePickerChip {
    /**
     * The chip rolls its name only when the model, its label or its mark changes, never for a level
     * change or the catalogue arriving with the same label.
     */
    data class ModelKey(val id: String, val shortName: String, val icon: String) {
        constructor(state: ModelPickerState) : this(
            id = state.currentModel?.let { "${it.providerID}/${it.id}" } ?: "none",
            shortName = state.currentModelShortName,
            icon = (state.currentModel?.providerID ?: "opencode").let { providerID ->
                OnePickerProviderMark.resolvedAssetName(providerID, state.currentModelInfo?.canonicalProviderID)
                    ?: "fallback:${OnePickerProviderMark.fallbackInitial(providerID)}"
            },
        )
    }
}

private val ChipTextStyle: TextStyle get() = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium)
private val ChipGap = 4.dp
private val ChevronSize = 11.dp

/**
 * The incoming label rolls up from below on the frame the outgoing one rolls away
 * (`motionRoll`), its width following on `layout`; under Reduce Motion, a cross-fade. Not
 * animated ([animates] false: the picker is open) the value is swapped at once.
 */
@Composable
internal fun <T> OnePickerChipRoll(
    target: T,
    animates: Boolean,
    reduceMotion: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val density = LocalDensity.current
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            if (!animates) {
                (fadeIn(snap()) togetherWith fadeOut(snap())).using(SizeTransform(clip = false) { _, _ -> snap() })
            } else {
                val size = SizeTransform(clip = false) { _, _ -> Motion.layout.animation(reduceMotion = reduceMotion) }
                MotionTransition.roll(MotionRollDirection.Up, reduceMotion, density).content.using(size)
            }
        },
        contentAlignment = Alignment.CenterStart,
        label = label,
    ) { value ->
        content(value)
    }
}
