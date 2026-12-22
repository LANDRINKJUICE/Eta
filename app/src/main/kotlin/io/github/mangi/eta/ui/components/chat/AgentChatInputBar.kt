package io.github.mangi.eta.ui.components.chat
import androidx.compose.material.icons.rounded.Image
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.components.SpeechDictationButton
import io.github.mangi.eta.ui.components.SpeechInputFeedback
import io.github.mangi.eta.ui.components.rememberSpeechInput
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalRoleplayChat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.mangi.eta.ui.design.components.etaMotionMs


/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    input: String,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    presetLabel: String? = null,
    onOpenPresets: () -> Unit = {},
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    focusInputOnSync: Boolean = true,
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onSubmit: (String) -> Unit,
    onInterruptAndSubmit: (String) -> Unit = onSubmit,
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val textFieldState = rememberTextFieldState(initialText = input)
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val dictation = rememberSpeechInput(
        onHoldResult = { recognized ->
            val spoken = recognized.trim()
            if (spoken.isEmpty()) return@rememberSpeechInput
            val draft = textFieldState.text.toString()
            val toSubmit = if (draft.isBlank()) {
                spoken
            } else {
                textFieldState.edit {
                    val range = selection
                    replace(range.min, range.max, spoken)
                    selection = TextRange(range.min + spoken.length)
                }
                textFieldState.text.toString().trim()
            }
            textFieldState.clearText()
            onSubmit(toSubmit)
        },
        onResult = { recognized ->
            textFieldState.edit {
                val range = selection
                replace(range.min, range.max, recognized)
                selection = TextRange(range.min + recognized.length)
            }
        },
    )
    val dictationState by dictation.state.collectAsStateWithLifecycle()
    var holdCancelling by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val isHoldingSpeech =
        dictationState.active && dictationState.holdToTalk &&
            dictationState.phase != io.github.mangi.eta.agent.voice.ui.EtaSpeechPhase.RECOGNIZING
    LaunchedEffect(isHoldingSpeech) {
        if (!isHoldingSpeech) holdCancelling = false
    }
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val canSend = textFieldState.text.isNotBlank() ||
        pendingImages.isNotEmpty() ||
        pendingFileReferences.isNotEmpty()
    val fastMs = etaMotionMs(EtaMotion.fast)
    val normalMs = etaMotionMs(EtaMotion.normal)
    val closeMs = etaMotionMs(EtaMotion.closeMs)
    val pressMs = etaMotionMs(EtaMotion.pressMs)

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        if (isEditingMessage || wasEditingMessage || versionChanged) {
            textFieldState.setTextAndPlaceCursorAtEnd(input)
        }
        if (isEditingMessage || (versionChanged && input.isNotEmpty() && focusInputOnSync)) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        wasEditingMessage = isEditingMessage
        syncedVersion = inputSyncVersion
    }

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation, holdCancelling = holdCancelling)
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(fastMs, easing = EtaMotion.easeOut)) + expandVertically(
                animationSpec = EtaMotion.settle(),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                shrinkVertically(tween(closeMs, easing = EtaMotion.easeIn)),
        ) {
            AgentChatQueueStrip(
                queuedMessages = queuedMessages,
                isStreaming = isStreaming,
                onSteer = onSteerQueuedMessage,
                onRecall = { id -> onRecallQueuedMessage(id, textFieldState.text.toString()) },
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = EtaSpacing.s),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(normalMs, easing = EtaMotion.easeOut)) + expandVertically(
                animationSpec = EtaMotion.settle(),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) + shrinkVertically(
                animationSpec = EtaMotion.settle(),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = EtaSpacing.s),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(normalMs, easing = EtaMotion.easeOut)) + expandVertically(
                animationSpec = EtaMotion.settle(),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) + shrinkVertically(
                animationSpec = EtaMotion.settle(),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(bottom = EtaSpacing.s),
            )
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(fastMs, easing = EtaMotion.easeOut)),
            exit = fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                shrinkVertically(tween(closeMs, easing = EtaMotion.easeIn)),
        ) {
            EtaText(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                // 与输入框正文同为 16dp 起点：容器 8dp + 文本 8dp，避免编辑提示漂移。
                modifier = Modifier.padding(
                    start = EtaSpacing.s + EtaSpacing.s,
                    end = EtaSpacing.s + EtaSpacing.s,
                    bottom = EtaSpacing.s,
                ),
            )
        }

        // 外层 etaHazeBlur 已经负责模糊；胶囊本身保留半实底（78%）才能在模糊层上读出“这是一个输入框”，
        // 太透明（14%）会像没有容器，太实（100%）又会把模糊盖死。
        val inputBg = Eta.colors.popover.copy(alpha = 0.78f)
        val inputBorderColor by animateColorAsState(
            targetValue = when {
                fieldFocused -> Eta.colors.ring
                isHoldingSpeech && holdCancelling -> Eta.colors.destructive.copy(alpha = 0.45f)
                isHoldingSpeech -> Eta.colors.brandForeground.copy(alpha = 0.38f)
                else -> Eta.colors.borderSubtle
            },
            animationSpec = tween(fastMs, easing = EtaMotion.easeOut),
            label = "input_container_border",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.xlarge)
                    .background(color = inputBg)
                    .border(width = EtaDimens.border, color = inputBorderColor, EtaShapes.xlarge)
                    .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xs),
            ) {
                // 输入快捷入口轨道：与正文同为胶囊内 8dp + 8dp = 16dp 起点；
                // 以后新增快捷入口直接往这个 rail 里加 item，条目变多时左右滑动，不锁宽度。
                if (!isEditingMessage) {
                    InputShortcutRail(
                        modifier = Modifier.padding(bottom = EtaSpacing.xs),
                    ) {
                        if (availableReasoningEfforts.isNotEmpty()) {
                            item(key = "thinking_effort") {
                                ThinkingEffortChip(
                                    effort = reasoningEffort,
                                    options = availableReasoningEfforts,
                                    enabled = !isStreaming,
                                    onEffortChange = onReasoningEffortChange,
                                )
                            }
                        }
                        item(key = "preset") {
                            PresetChip(
                                label = presetLabel,
                                onClick = onOpenPresets,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EtaDimens.itemMinHeight)
                        .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xs),
                    contentAlignment = Alignment.TopStart,
                ) {
                    // 占位文字与输入正文共用同一行高，首字输入时基线不跳动。
                    val inputTextStyle = Eta.typography.body1.copy(
                        lineHeight = Eta.typography.body2.lineHeight,
                        lineHeightStyle = EditorialLineHeightStyle,
                    )
                    val character = LocalRoleplayChat.current
                    if (textFieldState.text.isBlank()) {
                        val hintColor by animateColorAsState(
                            targetValue = when {
                                isHoldingSpeech && holdCancelling -> Eta.colors.destructive
                                isHoldingSpeech -> Eta.colors.brandForeground
                                else -> Eta.colors.mutedForeground
                            },
                            animationSpec = tween(fastMs, easing = EtaMotion.easeOut),
                            label = "input_hint_color",
                        )
                        EtaText(
                            text = when {
                                isHoldingSpeech && holdCancelling ->
                                    stringResource(R.string.speech_hold_release_to_cancel)
                                isHoldingSpeech -> stringResource(R.string.voice_release_to_send)
                                // 角色对话的占位文字跟随角色，避免“交给 Eta”打断沉浸感。
                                character != null && isStreaming ->
                                    stringResource(R.string.chat_character_typing, character.characterName)
                                character != null -> stringResource(R.string.chat_character_input_hint, character.characterName)
                                isStreaming -> stringResource(R.string.chat_eta_working)
                                else -> stringResource(R.string.chat_input_hint)
                            },
                            style = inputTextStyle,
                            color = hintColor,
                        )
                    }
                    BasicTextField(
                        state = textFieldState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { fieldFocused = it.isFocused },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                        textStyle = inputTextStyle.copy(color = Eta.colors.foreground),
                        cursorBrush = SolidColor(Eta.colors.brandForeground),
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 1,
                            maxHeightInLines = 6,
                        ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                        if (isEditingMessage) {
                            EtaIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                onClick = onCancelMessageEdit,
                            )
                        } else {
                            AgentAttachmentPickerButton(
                                onAttachImage = onAttachImage,
                                onAttachFiles = onAttachFiles,
                                onAttachFolder = onAttachFolder,
                                onAttachFilePath = onAttachFilePath,
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        // shadcn InputGroupAddon(inline-end) / Fluent ToolbarGroup：
                        // 三个动作统一 32dp 视觉圆 + 16dp 图标 + 48dp 热区，组内 0 间距；
                        // offset 抵消胶囊内缩，视觉圆右缘落在 Fluent Toolbar 的 8px 内边距上。
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.offset(x = EtaSpacing.s),
                        ) {
                            if (showContextUsage && contextUsage.contextTokens != null) {
                                AgentContextUsageButton(
                                    usage = contextUsage,
                                    onCompact = onCompactContext,
                                    canCompact = canCompactContext && !isStreaming,
                                )
                            }

                            if (recognitionEnabled) {
                                SpeechDictationButton(
                                    controller = dictation,
                                    enabled = !isCompacting,
                                    holdCancelling = holdCancelling,
                                    onHoldCancellingChange = { holdCancelling = it },
                                )
                            }

                            val showStreamingSend = isStreaming && !isCompacting && canSend
                            val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                                if (canSend) {
                                    dictation.cancel()
                                    val submittedText = textFieldState.text.toString()
                                    textFieldState.clearText()
                                    if (interrupt) {
                                        onInterruptAndSubmit(submittedText)
                                    } else {
                                        onSubmit(submittedText)
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = showStreamingSend,
                                enter = fadeIn(tween(fastMs, easing = EtaMotion.easeOut)) +
                                    scaleIn(tween(fastMs, easing = EtaMotion.easeOut), initialScale = 0.78f) +
                                    expandHorizontally(tween(fastMs, easing = EtaMotion.easeOut)),
                                exit = fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                                    scaleOut(tween(closeMs, easing = EtaMotion.easeIn), targetScale = 0.78f) +
                                    shrinkHorizontally(tween(closeMs, easing = EtaMotion.easeIn)),
                            ) {
                                EtaIconButton(
                                    icon = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.chat_stop),
                                    onClick = onStop,
                                )
                            }

                            val showPrimaryStop = isStreaming && !showStreamingSend
                            val sendInteraction = remember { MutableInteractionSource() }
                            val sendPressed by sendInteraction.collectIsPressedAsState()
                            val sendFocused by sendInteraction.collectIsFocusedAsState()
                            val sendScale = rememberEtaPressScale(
                                sendPressed,
                                isStreaming || canSend,
                            )
                            val sendRestingColor = when {
                                showPrimaryStop -> Eta.colors.foreground
                                canSend -> Eta.colors.primary
                                else -> Eta.colors.disabledBackground
                            }
                            val sendButtonColor = rememberEtaPressedColor(
                                pressed = sendPressed,
                                resting = sendRestingColor,
                                pressedColor = if (canSend || showPrimaryStop) {
                                    Eta.colors.primaryPressed
                                } else {
                                    Eta.colors.disabledBackground
                                },
                                enabled = isStreaming || canSend,
                            )
                            Box(
                                modifier = Modifier
                                    .size(EtaDimens.touchTarget)
                                    .combinedClickable(
                                        interactionSource = sendInteraction,
                                        indication = null,
                                        enabled = isStreaming || canSend,
                                        onClick = {
                                            if (showPrimaryStop) {
                                                onStop()
                                            } else {
                                                submitCurrentDraft(false)
                                            }
                                        },
                                        onLongClick = if (showStreamingSend) {
                                            {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                submitCurrentDraft(true)
                                            }
                                        } else {
                                            null
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(EtaDimens.touchTarget)
                                        .graphicsLayer { scaleX = sendScale; scaleY = sendScale }
                                        .clip(CircleShape)
                                        .then(Modifier.etaFocusRing(sendFocused, CircleShape)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(EtaDimens.controlHeight)
                                            .clip(CircleShape)
                                            .background(sendButtonColor),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AnimatedContent(
                                            targetState = showPrimaryStop,
                                            transitionSpec = {
                                                (fadeIn(tween(pressMs, easing = EtaMotion.easeOut)) +
                                                    scaleIn(tween(fastMs, easing = EtaMotion.easeOut), initialScale = 0.72f))
                                                    .togetherWith(
                                                        fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                                                            scaleOut(tween(closeMs, easing = EtaMotion.easeIn), targetScale = 0.72f)
                                                    )
                                            },
                                            label = "send_stop_icon",
                                        ) { stopIcon ->
                                            EtaIcon(
                                                icon = if (stopIcon) {
                                                    Icons.Rounded.Stop
                                                } else {
                                                    Icons.Rounded.ArrowUpward
                                                },
                                                contentDescription = when {
                                                    stopIcon -> stringResource(R.string.chat_stop)
                                                    isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                                    else -> stringResource(R.string.chat_send)
                                                },
                                                modifier = Modifier.size(EtaDimens.iconSmallButton),
                                                tint = when {
                                                    stopIcon -> Eta.colors.primaryForeground
                                                    canSend -> Eta.colors.primaryForeground
                                                    else -> Eta.colors.disabled
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                }
            }
        }
    }

}

/**
 * 输入快捷入口的统一横向轨道：胶囊内全宽可滑，左右 contentPadding 用 EtaSpacing.s，
 * 与输入正文 16dp 起点对齐；以后新增快捷入口直接往这个 rail 里加 item，不设宽度上限。
 */
@Composable
private fun InputShortcutRail(
    state: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    LazyRow(
        state = state,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = EtaSpacing.s),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * 思考强度胶囊：仅含开关两态时单击直接切换，支持多档强度时展开菜单并在胶囊上直接标明英文档位。
 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    enabled: Boolean,
    onEffortChange: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    val active = effort != ReasoningEffort.OFF
    val interactive = enabled && options.size > 1
    val binaryToggleTarget = remember(options, effort) {
        if (options.size == 2 && ReasoningEffort.OFF in options) {
            options.firstOrNull { it != effort }
        } else {
            null
        }
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(interactive) {
        if (!interactive) showPopup = false
    }

    val chipLabel = when (effort) {
        ReasoningEffort.OFF -> stringResource(R.string.reasoning_chip_off)
        ReasoningEffort.DEFAULT -> stringResource(R.string.reasoning_chip_default)
        else -> effort.displayName
    }
    Box(modifier = modifier) {
        InputToolChip(
            text = chipLabel,
            icon = ImageVector.vectorResource(R.drawable.ic_atom),
            selected = active,
            enabled = interactive,
            accessibilityLabel = stringResource(R.string.chat_reasoning_effort, effort.displayName),
            onClick = {
                if (binaryToggleTarget != null) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onEffortChange(binaryToggleTarget)
                } else {
                    showPopup = true
                }
            },
        )
        if (binaryToggleTarget == null) {
            EtaActionMenu(
                show = showPopup && interactive,
                title = null,
                items = options.map { EtaActionMenuItem(text = it.displayName) },
                onSelect = { index ->
                    showPopup = false
                    onEffortChange(options[index])
                },
                onDismiss = { showPopup = false },
            )
        }
    }
}

@Composable
private fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val closeMs = etaMotionMs(EtaMotion.closeMs)
    val imagePreviewer = LocalChatImagePreviewer.current
    val itemBounds = remember { HashMap<String, Rect>() }
    var previousCount by remember { mutableIntStateOf(images.size) }
    LaunchedEffect(images.size) {
        if (images.size > previousCount && images.isNotEmpty()) {
            listState.animateScrollToItem(images.lastIndex)
        }
        previousCount = images.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(
            items = images,
            key = { _, item -> item.id },
        ) { index, image ->
            Box(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = EtaMotion.settle(),
                        fadeOutSpec = tween(closeMs, easing = EtaMotion.easeIn),
                    )
                    .attachmentItemEntrance()
                    .size(EtaSpacing.xxxl * 2)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) itemBounds[image.id] = coords.boundsInWindow()
                    }
                    .graphicsLayer {
                        alpha = if (imagePreviewer?.isPresenting(PendingImagesGroupKey, index) == true) 0f else 1f
                    }
                    .clip(EtaShapes.medium)
                    .background(Eta.colors.muted)
                    .border(
                        width = EtaDimens.hairline,
                        color = Eta.colors.divider,
                        shape = EtaShapes.medium,
                    )
                    .then(
                        if (imagePreviewer != null) {
                            Modifier.clickable {
                                imagePreviewer.open(
                                    images = images.map { it.dataUrl },
                                    initialIndex = index,
                                    groupKey = PendingImagesGroupKey,
                                    sourceBoundsProvider = { page -> images.getOrNull(page)?.let { itemBounds[it.id] } },
                                    sourceCornerRadius = EtaSpacing.s,
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                val bitmap = rememberDataUrlBitmap(image.dataUrl)
                when {
                    bitmap != null -> Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.chat_view_image),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    else -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator(size = EtaDimens.progressSize)
                    }
                }
                // 可见圆点保持小巧，触控区放大到 48dp（触控目标下限），避免误触缩略图。
                val removeInteraction = remember { MutableInteractionSource() }
                val removePressed by removeInteraction.collectIsPressedAsState()
                val removeScale = rememberEtaPressScale(removePressed)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(EtaDimens.touchTarget)
                        .clickable(
                            interactionSource = removeInteraction,
                            indication = null,
                            role = Role.Button,
                        ) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(EtaSpacing.xs)
                            .graphicsLayer { scaleX = removeScale; scaleY = removeScale }
                            .size(EtaDimens.switchThumb)
                            .clip(CircleShape)
                            .background(Eta.colors.popover.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaIcon(
                            icon = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(EtaDimens.iconSmall),
                            tint = Eta.colors.popoverForeground,
                        )
                    }
                }
            }
        }
    }
}

private const val PendingImagesGroupKey = "pending_images_strip"

/**
 * 会话预设入口：显示当前会话绑定的预设名，点击进入预设页。
 * 没有绑定预设时显示中性文案，样式与思考档位 Chip 保持一致。
 */
@Composable
private fun PresetChip(
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InputToolChip(
        text = label ?: stringResource(R.string.preset_chip_idle),
        icon = Icons.Rounded.Tune,
        selected = !label.isNullOrBlank(),
        enabled = true,
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * 输入区工具胶囊共用一个骨架：48dp 热区、32dp 视觉高、按压缩放与焦点环。
 * 选中态只用 primarySubtle/ring，不靠透明度堆叠，避免浅色下发灰、深色下发亮。
 */
@Composable
private fun InputToolChip(
    text: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accessibilityLabel: String? = null,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed, enabled)
    val contentColor = if (selected) colors.primarySubtleForeground else colors.mutedForeground
    val restingBackground = when {
        !enabled -> colors.disabledBackground
        selected -> colors.primarySubtle
        else -> colors.secondary
    }
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = restingBackground,
        pressedColor = colors.accent,
        enabled = enabled,
    )
    val borderColor = when {
        !enabled -> colors.borderSubtle
        selected -> colors.ring
        else -> colors.borderSubtle
    }
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
                if (accessibilityLabel != null) this.contentDescription = accessibilityLabel
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = EtaDimens.controlHeight)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.full)
                .background(background)
                .border(EtaDimens.border / 2f, borderColor, EtaShapes.full)
                .then(Modifier.etaFocusRing(focused, EtaShapes.full))
                .padding(horizontal = EtaSpacing.m),
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.xs))
            EtaText(
                text = text,
                style = Eta.typography.caption1Strong,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = EtaDimens.dropdownValueMaxWidth),
            )
        }
    }
}
