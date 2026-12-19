package ai.opencode.feature.session

import ai.opencode.core.ui.accessibilityFocusTarget
import ai.opencode.core.R as CoreR
import ai.opencode.feature.composer.ComposerKeyboardReveal
import ai.opencode.feature.composer.LocalComposerKeyboardMorph
import ai.opencode.feature.composer.RequestBar
import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.MotionPhase
import ai.opencode.core.motion.MotionSwap
import ai.opencode.core.motion.motionPress
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.OpenCodeGlassMenu
import ai.opencode.core.ui.OpenCodeShape
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.accessibilityFocusRequest
import ai.opencode.core.ui.openCodeTapTarget
import ai.opencode.core.ui.rememberAccessibilityFocusRequest
import ai.opencode.feature.session.SessionFeature.Action
import ai.opencode.feature.composer.AttachmentPickerButton
import ai.opencode.feature.composer.ComposerAgentChip
import ai.opencode.feature.composer.EscapeHandler
import ai.opencode.core.store.observe
import ai.opencode.feature.composer.RequestDockMetrics
import ai.opencode.feature.composer.SelectionMark
import ai.opencode.feature.composer.SelectionMarkWidth
import ai.opencode.feature.composer.modelpicker.ModelPickerEvent
import ai.opencode.feature.composer.modelpicker.OnePickerChip
import ai.opencode.feature.composer.modelpicker.OnePickerMenu
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Port of iOS `Session/SessionView+ComposerControls.swift`: the composer's leading and trailing
// controls and the request bar's controls.

/** iOS's 44 pt control slot; Android's targets are 48 dp. */
private const val SLOT = 48f

/** Local leading-control spacing: keeps +, the agent chip and the model chip as one tight group. */
private val LeadingControlGap = 2.dp

/**
 * iOS `composerLeadingControls(expanded:fading:)`: +, then the expanded row's agent and model
 * chips, revealed with the keyboard morph's expansion ([ComposerKeyboardReveal]).
 */
@Composable
internal fun SessionComposerEnv.ComposerLeadingControls(expanded: Boolean) {
    val morph = LocalComposerKeyboardMorph.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LeadingControlGap, Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AttachmentButton()
        val chips = @Composable {
            Row(
                horizontalArrangement = Arrangement.spacedBy(LeadingControlGap, Alignment.Start),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The composer survives a server switch; the new detail needs its own chip mount to request agents.
                if (agentSelection) key(s.taskIdentity) { AgentButton() }
                ModelButton(enabled = expanded)
            }
        }
        if (morph != null) {
            ComposerKeyboardReveal(morph, recording = false) { chips() }
        } else if (expanded) {
            chips()
        }
        Spacer(Modifier.weight(1f))
    }
}

/**
 * iOS `ComposerAgentChip` (Agent Selection): the current agent's name, opening a
 * menu of the server's primary agents; mounted as the composer expands, which refreshes the list.
 */
@Composable
private fun SessionComposerEnv.AgentButton() {
    // A pick in a session changes only the shared `sessionAgents`, which the store's states don't follow.
    val picks by remember(store) { store.state.agentSelection.sessionAgents.flow }.collectAsState(store.state.sessionAgents)
    val name by key(picks) { store.observe { it.currentAgentName } }
    val currentID by key(picks) { store.observe { it.currentAgentID } }
    val agents by store.observe { it.primaryAgents }
    ComposerAgentChip(
        isEnabled = true,
        name = name,
        currentID = currentID,
        agents = agents,
        onOpen = { store.send(Action.AgentsRequested) },
        onPick = { store.send(Action.AgentPicked(it)) },
        targetDrop = ComposerLayoutMetrics.pickerTargetDrop.dp,
    )
}

/**
 * The model control (iOS `modelButton`): One Picker's [OnePickerChip]; a tap opens the anchored
 * glass [OnePickerMenu] above it.
 */
@Composable
private fun SessionComposerEnv.ModelButton(enabled: Boolean) {
    val picker = rememberModelPickerState(store)
    var open by remember { mutableStateOf(false) }
    var wasOpen by remember { mutableStateOf(false) }
    var openGeneration by remember { mutableIntStateOf(0) }
    var seenIdentity by remember { mutableStateOf(s.taskIdentity) }
    val onEvent: (ModelPickerEvent) -> Unit = { event -> modelPickerAction(event)?.let(store::send) }
    val close = { open = false }
    LaunchedEffect(open) {
        if (wasOpen && !open) store.send(Action.ModelListClosed)
        wasOpen = open
    }
    LaunchedEffect(s.taskIdentity) {
        if (seenIdentity != s.taskIdentity) {
            seenIdentity = s.taskIdentity
            close()
        }
    }
    if (open) BackHandler { close() }
    EscapeHandler(enabled = open) { close() }
    Box {
        OnePickerChip(
            state = picker,
            onOpen = {
                if (composerTextTakesDoubleTap()) return@OnePickerChip
                store.send(Action.ModelListClosed)
                store.send(Action.ModelListOpened)
                openGeneration += 1
                open = true
            },
            isEnabled = enabled && !open,
            targetDrop = ComposerLayoutMetrics.pickerTargetDrop.dp,
        )
        OpenCodeGlassMenu(
            expanded = open,
            onDismissRequest = { close() },
            modifier = Modifier.matchParentSize(),
            maxHeight = 420.dp,
            scrollable = false,
        ) {
            OnePickerMenu(
                state = picker,
                onEvent = onEvent,
                onPickModel = { model, level ->
                    close()
                    onEvent(ModelPickerEvent.ModelPickedWithLevel(model, level))
                },
                openGeneration = openGeneration,
            )
        }
    }
}

/**
 * iOS `composerTextTakesDoubleTap`: a chip's or the composer's own tap that's really a double
 * tap's second half on the text ([ai.opencode.feature.composer.ComposerSwipeInput.takesDoubleTap]).
 */
internal fun SessionComposerEnv.composerTextTakesDoubleTap(): Boolean = host.fieldLink.input?.takesDoubleTap() == true

/**
 * iOS `attachmentButton`: :feature:composer's [AttachmentPickerButton]. + opens the attachment
 * menu, which hangs from it.
 */
@Composable
private fun SessionComposerEnv.AttachmentButton() {
    val menu = LocalSessionAttachmentMenu.current
    AttachmentPickerButton(
        isLoading = host.isImportingAttachments,
        isOpen = host.isAttachmentMenuOpen,
        onToggle = { host.onPlusTapped?.invoke() },
        // Its ink as far from the surface's leading edge as from its top; the expanded text inset starts on the same line.
        glyphOffset = ComposerTunables.plusInkOffset,
        modifier = if (menu != null) Modifier.accessibilityFocusTarget(menu.plusButton) else Modifier,
        menu = host.attachmentDropdown,
    )
}

/**
 * iOS `answerLeadingControls(_:fading:)`: answering a request, your own answer's mark takes +'s
 * place.
 */
@Composable
internal fun SessionComposerEnv.AnswerLeadingControls(bar: RequestBar) {
    val ownAnswerDescription = stringResource(R.string.session_answer_own_description)
    Box(Modifier.size(SLOT.dp), contentAlignment = Alignment.Center) {
        if (bar is RequestBar.Answer) {
            val draftEmpty = !s.draftShape.hasText
            Box(
                Modifier
                    .size(SLOT.dp)
                    .clickable(
                        role = Role.Button,
                        // iOS `accessibilityHint`: TalkBack's click label.
                        onClickLabel = when {
                            draftEmpty -> stringResource(R.string.session_answer_own_type_label)
                            bar.isCustom -> stringResource(R.string.session_answer_own_clear_label)
                            else -> stringResource(R.string.session_answer_own_choose_label)
                        },
                    ) {
                        if (!s.draftShape.hasText) focus() else store.send(Action.requestCustomMarkTapped)
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = ownAnswerDescription
                        selected = bar.isCustom
                        testTag = "request-custom"
                    },
                contentAlignment = Alignment.Center,
            ) {
                // On the choices' marks, 20 dp in from the surface.
                Box(Modifier.offset(x = RequestDockMetrics.edge - 6.dp - (SLOT.dp - SelectionMarkWidth) / 2)) {
                    SelectionMark(selected = bar.isCustom, multiple = bar.multiple)
                }
            }
        }
    }
}

/**
 * iOS `answerTrailingControls(_:)`: answering a request, the context control, then Send (quiet until
 * the page has an answer), Next on an earlier page, or Deny/Dismiss.
 */
@Composable
internal fun SessionComposerEnv.AnswerTrailingControls(bar: RequestBar) {
    val responding = s.dockResponding
    val retryLabel = stringResource(CoreR.string.common_retry)
    val sendLabel = stringResource(CoreR.string.common_send)
    val nextLabel = stringResource(CoreR.string.common_next)
    val answerRequiredState = stringResource(R.string.session_answer_required_description)
    Row(horizontalArrangement = Arrangement.spacedBy(ComposerTunables.trailingSpacing.dp), verticalAlignment = Alignment.CenterVertically) {
        ContextUsageButton()
        when (bar) {
            is RequestBar.Decline -> {
                val interactions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .padding(end = 5.dp)
                        .heightIn(min = 48.dp)
                        .clickable(
                            interactionSource = interactions,
                            indication = LocalIndication.current,
                            role = Role.Button,
                            onClickLabel = if (!s.draftShape.isEmpty) stringResource(R.string.session_answer_decline_with_words_label) else null,
                        ) {
                            dismissKeyboard()
                            store.send(Action.SendTapped)
                        }
                        .clearAndSetSemantics {
                            contentDescription = bar.verb.title
                            testTag = if (bar.verb == RequestBar.Verb.Deny) "request-deny" else "request-decline"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .motionPress(interactions)
                            .widthIn(min = 64.dp)
                            .heightIn(min = 34.dp)
                            .background(OpenCodeTheme.colors.variant.surfaceStrong.color, OpenCodeShape.control)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MotionSwap(responding) { shown ->
                            if (shown) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text(bar.verb.title, style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.SemiBold), color = OpenCodeTheme.colors.text)
                            }
                        }
                    }
                }
            }
            is RequestBar.Answer, is RequestBar.Choose -> {
                val ready = bar.isReady
                val control = ComposerTrailingControl.Send(enabled = ready)
                // The last send didn't reach the server: Send becomes Retry.
                val retries = bar.isLast && s.requestRetries
                // Settled on the server already: nothing more can send (× clears it).
                val settled = s.requestSettled
                val enabled = ready && !responding && !settled
                val blend = Motion.swap.animation<Color>(MotionPhase.Enter, rememberReduceMotion())
                val foreground by animateColorAsState(control.foreground(), blend, label = "answerForeground")
                val background by animateColorAsState(
                    if (ready) control.background() else OpenCodeTheme.colors.variant.surfaceStrong.color,
                    blend,
                    label = "answerBackground",
                )
                val interactions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .clickable(
                            enabled = enabled,
                            interactionSource = interactions,
                            indication = ripple(bounded = false, radius = 22.dp),
                            role = Role.Button,
                        ) {
                            if (bar.isLast) dismissKeyboard()
                            store.send(Action.SendTapped)
                        }
                        .openCodeTapTarget(accessibility = false)
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (retries) retryLabel else if (bar.isLast) sendLabel else nextLabel
                            // iOS `accessibilityHint` on a disabled control: TalkBack reads no click
                            // label there, so the reason is its state.
                            if (!ready) stateDescription = answerRequiredState
                            testTag = if (bar.isLast) "request-send" else "request-next"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerControlLabel(
                        systemImage = if (retries) "arrow.clockwise" else if (bar.isLast) "arrow.up" else "chevron.right",
                        showsProgress = responding,
                        foreground = foreground,
                        background = background,
                        faceDiameter = ComposerTunables.faceDiameter,
                        glyphSize = 20.dp,
                        modifier = Modifier.motionPress(interactions),
                    )
                }
            }
        }
    }
}

/**
 * iOS `trailingButton(_:)`: Send (or, mid-run, Steer with a hold for Queue), or Stop. Each control
 * is its own composable, so a press can't change meaning when a run starts or ends under the finger.
 */
@Composable
internal fun SessionComposerEnv.TrailingButton(control: ComposerTrailingControl) {
    val steers = s.isRunning && control == ComposerTrailingControl.Send(enabled = true)
    val visualOffset = (ComposerTunables.innerHorizontal + (44 - ComposerTunables.buttonDiameter) / 2) - ComposerTunables.trailingGap
    val disabled = (host.isImportingImages && control == ComposerTrailingControl.Send(enabled = true)) ||
        (control is ComposerTrailingControl.Send && !control.enabled)
    val accessibilityLabel = when {
        s.isWaitingForUploads -> stringResource(R.string.session_send_waiting_for_uploads_description)
        steers -> stringResource(R.string.session_steer_message_description)
        else -> control.accessibilityLabel
    }
    // VoiceOver stays in the trailing slot when the Send just pressed turns into Stop, or
    // the Stop into Send: iOS swaps the control inside one slot whose accessibility element keeps
    // its frame (SessionView+ComposerControls.swift:400-447). Here each control is its own node,
    // so TalkBack lost its focus with the pressed one and fell back to the screen's first element
    // ("Open sessions"); the control that replaces it within a few seconds takes it instead.
    val kind = when (control) {
        ComposerTrailingControl.Stop -> true
        is ComposerTrailingControl.Send -> false
    }
    var follows by remember { mutableIntStateOf(0) }
    var following by remember { mutableStateOf(false) }
    LaunchedEffect(kind) {
        val press = host.trailingPress ?: return@LaunchedEffect
        if (press.first == kind) return@LaunchedEffect
        host.trailingPress = null
        if (System.nanoTime() - press.second > TRAILING_FOCUS_FOLLOW_NANOS) return@LaunchedEffect
        follows += 1
        following = true
        delay(1_000)
        following = false
    }
    val followFocus = rememberAccessibilityFocusRequest(follows.takeIf { following })
    val stoppingState = stringResource(R.string.session_stopping_description)
    val showsProgress = s.isWaitingForUploads || (control == ComposerTrailingControl.Stop && s.isInterrupting)
    // One face for the slot: it moves with whichever control owns the touch, so its motion carries across.
    val face = remember {
        movableContentOf<ComposerTrailingControl, Boolean, Float> { shown, progress, offset ->
            ComposerTrailingLabel(control = shown, showsProgress = progress, visualOffsetX = offset)
        }
    }
    val label: @Composable () -> Unit = { face(control, showsProgress, visualOffset) }
    val semantics = Modifier.accessibilityFocusRequest(followFocus).semantics(mergeDescendants = true) {
        contentDescription = accessibilityLabel
        testTag = control.accessibilityLabel
        if (control == ComposerTrailingControl.Stop && s.isInterrupting) stateDescription = stoppingState
        if (disabled) disabled()
    }
    when {
        steers -> DeliveryMenu(
            onSend = { sendMessage(if (it == ai.opencode.server.model.OpenCodeDelivery.Queue) Action.QueueTapped else Action.SendTapped) },
            enabled = !disabled,
            // iOS `accessibilityHint` “Steers at the next step. Touch and hold to queue after this response.”
            clickLabel = stringResource(R.string.session_delivery_steer_label),
            longClickLabel = stringResource(R.string.session_delivery_queue_label),
        ) { menuModifier ->
            Box(menuModifier.openCodeTapTarget(accessibility = false).then(semantics), contentAlignment = Alignment.Center) { label() }
        }
        control == ComposerTrailingControl.Stop -> ComposerStopButton(
            onStop = {
                host.trailingPress = true to System.nanoTime()
                store.send(Action.InterruptTapped)
            },
            modifier = semantics,
        ) { label() }
        else -> Box(
            Modifier
                .clickable(
                    enabled = !disabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, radius = 22.dp),
                    role = Role.Button,
                ) {
                    host.trailingPress = false to System.nanoTime()
                    sendMessage()
                }
                .openCodeTapTarget(accessibility = false)
                .then(semantics),
            contentAlignment = Alignment.Center,
        ) { label() }
    }
}

/** How long a pressed Send or Stop waits for the control that replaces it to take TalkBack's focus. */
private const val TRAILING_FOCUS_FOLLOW_NANOS = 10_000_000_000L
