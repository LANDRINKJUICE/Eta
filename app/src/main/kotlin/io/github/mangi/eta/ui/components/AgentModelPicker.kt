package io.github.mangi.eta.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBottomSheet
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.model.AgentModelOptionUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.modelCount
import io.github.mangi.eta.ui.model.filterGroups

/**
 * 聊天首页顶栏的复合标题与模型切换入口。
 * 弹层统一走 EtaDialog / EtaBottomSheet：少量模型直接列表选择，大量模型进入可搜索底部面板。
 */
@Composable
internal fun AgentTopBarChatHeader(
    conversationTitle: String?,
    character: RoleplayChatUi?,
    state: AgentModelPickerUiState,
    isStreaming: Boolean,
    onModelSelected: (String) -> Unit,
    onOpenCharacter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var sheetSession by remember { mutableIntStateOf(0) }
    val selected = state.selectedModel
    val enabled = !isStreaming && state.providerGroups.isNotEmpty()
    val canTriggerPicker = enabled && !state.isChanging
    LaunchedEffect(enabled) {
        if (!enabled) {
            showPopup = false
            showSheet = false
        }
    }

    val currentModel = selected?.displayName ?: stringResource(R.string.model_not_selected)
    val switchModelDescription = stringResource(R.string.model_switch_current, currentModel)
    val ink = Eta.colors.foreground
    val subtitleColor = Eta.colors.mutedForeground
    val chevronColor = Eta.colors.mutedForeground
    val haptics = LocalHapticFeedback.current

    val triggerModelPicker: () -> Unit = {
        if (canTriggerPicker) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            if (state.modelCount <= ModelPopupLimit) {
                showPopup = true
            } else {
                sheetSession += 1
                showSheet = true
            }
        }
    }

    Box(modifier = modifier) {
        when {
            character != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = onOpenCharacter,
                            )
                            .semantics { contentDescription = character.characterName }
                            .padding(EtaSpacing.xxs),
                    ) {
                        CharacterAvatar(
                            name = character.characterName,
                            avatarPath = character.avatarPath,
                            size = EtaDimens.icon + EtaSpacing.xs * 2,
                            shape = CircleShape,
                            borderWidth = EtaDimens.border / 2,
                            borderColor = Eta.colors.border,
                        )
                    }
                    Spacer(modifier = Modifier.width(EtaSpacing.xs))
                    EtaTopBarModelTrigger(
                        enabled = enabled,
                        description = switchModelDescription,
                        onClick = triggerModelPicker,
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs)) {
                            val headerTitle = conversationTitle?.takeIf(String::isNotBlank) ?: character.characterName
                            EtaText(
                                text = headerTitle,
                                style = Eta.typography.body1Strong,
                                color = ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ModelSubtitleRow(
                                selected = selected,
                                modelName = currentModel,
                                textColor = subtitleColor,
                                chevronColor = chevronColor,
                                showChevron = enabled,
                            )
                        }
                    }
                }
            }

            !conversationTitle.isNullOrBlank() -> {
                EtaTopBarModelTrigger(
                    enabled = enabled,
                    description = switchModelDescription,
                    onClick = triggerModelPicker,
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
                    ) {
                        EtaText(
                            text = conversationTitle,
                            style = Eta.typography.body1Strong,
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ModelSubtitleRow(
                            selected = selected,
                            modelName = currentModel,
                            textColor = subtitleColor,
                            chevronColor = chevronColor,
                            showChevron = enabled,
                        )
                    }
                }
            }

            else -> {
                EtaTopBarModelTrigger(
                    enabled = enabled,
                    description = switchModelDescription,
                    onClick = triggerModelPicker,
                    restingBackground = Eta.colors.secondary,
                    showBorder = true,
                    contentPadding = PaddingValues(
                        start = EtaSpacing.m,
                        top = EtaSpacing.xxs,
                        end = if (enabled) EtaSpacing.s + EtaSpacing.xs else EtaSpacing.m + EtaSpacing.xs,
                        bottom = EtaSpacing.xxs,
                    ),
                ) {
                    ModelBrandMark(
                        modelId = selected?.modelId,
                        sourceType = selected?.providerSourceType,
                        size = EtaDimens.icon - EtaSpacing.xs,
                    )
                    Spacer(modifier = Modifier.width(EtaSpacing.xs))
                    EtaText(
                        text = currentModel,
                        style = Eta.typography.body1,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = EtaSpacing.xxxl * 6),
                    )
                    if (enabled) {
                        Spacer(modifier = Modifier.width(EtaSpacing.xxs))
                        EtaIcon(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            size = EtaDimens.icon - EtaSpacing.xs,
                            tint = chevronColor,
                        )
                    }
                }
            }
        }

        val select = rememberConfirmedSelection { modelId ->
            showPopup = false
            if (modelId != null) onModelSelected(modelId)
        }
        val selectedId = select.pending?.modelId ?: state.selectedModel?.id
        val showGroupLabels = state.providerGroups.size > 1

            EtaDialog(onDismissRequest = { showPopup = false }, show = showPopup) {
                EtaDialogTitle(text = stringResource(R.string.model_picker_sheet_title))
                EtaDialogContent(scrollable = false) {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = EtaDimens.selectMaxHeight),
                        contentPadding = PaddingValues(vertical = EtaSpacing.xs),
                    ) {
                        state.providerGroups.forEachIndexed { groupIndex, group ->
                            items(
                                group.models,
                                key = { it.id },
                                contentType = { "model_option_row" },
                            ) { model ->
                                ModelPickerRow(
                                    title = model.displayName,
                                    subtitle = if (showGroupLabels) group.providerName else null,
                                    modelId = model.modelId,
                                    sourceType = model.providerSourceType,
                                    selected = model.id == selectedId,
                                    onClick = {
                                        // pending 期间 select 会忽略点击，重复点当前项也不算确认。
                                        if (select.pending == null && model.id != selectedId) {
                                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                        }
                                        select(model.id)
                                    },
                                    horizontalPadding = EtaDimens.zero,
                                )
                            }
                        }
                    }
                }
            }

        EtaBottomSheet(
            show = showSheet,
            title = null,
            onDismissRequest = { showSheet = false },
        ) {
            key(sheetSession) {
                ModelSheetContent(
                    state = state,
                    onModelSelected = { modelId ->
                        showSheet = false
                        onModelSelected(modelId)
                    },
                )
            }
        }
    }
}

/** 三种顶栏入口原先各写一套外壳，热区与按压反馈会漂移；这里只统一外壳，内容差异留在调用点。 */
@Composable
private fun EtaTopBarModelTrigger(
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    restingBackground: Color = Color.Transparent,
    showBorder: Boolean = false,
    contentAlignment: Alignment = Alignment.CenterStart,
    contentPadding: PaddingValues = PaddingValues(horizontal = EtaSpacing.xs, vertical = EtaSpacing.xxs),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = rememberEtaPressScale(pressed, enabled)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = restingBackground,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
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
            .semantics { contentDescription = description },
        contentAlignment = contentAlignment,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = EtaDimens.controlHeight)
                .clip(EtaShapes.xlarge)
                .background(background)
                .then(
                    if (showBorder) {
                        Modifier.border(EtaDimens.border, colors.border, EtaShapes.xlarge)
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun ModelSubtitleRow(
    selected: AgentModelOptionUi?,
    modelName: String,
    textColor: Color,
    chevronColor: Color,
    showChevron: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (selected != null) {
            ModelBrandMark(
                modelId = selected.modelId,
                sourceType = selected.providerSourceType,
                size = EtaDimens.icon - EtaSpacing.xs,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.xs))
        }
        EtaText(
            text = modelName,
            style = Eta.typography.caption1,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (showChevron) {
            Spacer(modifier = Modifier.width(EtaSpacing.xxs))
            EtaIcon(
                icon = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                size = EtaDimens.icon - EtaSpacing.s,
                tint = chevronColor,
            )
        }
    }
}

internal data class ModelPickerFollowOption(
    val title: String,
    val subtitle: String?,
    val modelId: String?,
    val sourceType: String?,
)

private sealed interface ModelSheetEntry {
    val key: String

    data class Follow(val option: ModelPickerFollowOption) : ModelSheetEntry {
        override val key: String get() = "follow_primary"
    }

    data class Header(val providerId: String, val name: String) : ModelSheetEntry {
        override val key: String get() = "header:$providerId"
    }

    data class Option(val model: AgentModelOptionUi) : ModelSheetEntry {
        override val key: String get() = "model:${model.providerId}:${model.id}"
    }
}

@Composable
private fun ModelSheetContent(
    state: AgentModelPickerUiState,
    onModelSelected: (String) -> Unit,
) {
    ModelPickerSheetContent(
        pickerState = state,
        selectedModelId = state.selectedModel?.id,
        followOption = null,
        onSelectModel = { modelId ->
            if (modelId != null) onModelSelected(modelId)
        },
        title = stringResource(R.string.model_picker_sheet_title),
    )
}

@Composable
internal fun ModelPickerSheetContent(
    pickerState: AgentModelPickerUiState,
    selectedModelId: String?,
    followOption: ModelPickerFollowOption?,
    onSelectModel: (String?) -> Unit,
    title: String? = null,
) {
    val queryState = remember { TextFieldState() }
    var providerFilter by remember { mutableStateOf<String?>(null) }
    val query = queryState.text.toString()
    val entries = remember(pickerState.providerGroups, query, providerFilter, followOption) {
        val followEntries = if (followOption != null && query.isBlank() && providerFilter == null) {
            listOf(ModelSheetEntry.Follow(followOption))
        } else {
            emptyList()
        }
        val groupEntries = pickerState.filterGroups(query)
            .filter { providerFilter == null || it.providerId == providerFilter }
            .flatMap { group ->
                val header = if (providerFilter == null) {
                    listOf(ModelSheetEntry.Header(group.providerId, group.providerName))
                } else {
                    emptyList()
                }
                header + group.models.map(ModelSheetEntry::Option)
            }
        followEntries + groupEntries
    }
    val selectedIndex = entries.indexOfFirst { entry ->
        when (entry) {
            is ModelSheetEntry.Follow -> selectedModelId == null
            is ModelSheetEntry.Option -> entry.model.id == selectedModelId
            is ModelSheetEntry.Header -> false
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0))
    LaunchedEffect(listState) {
        snapshotFlow { queryState.text to providerFilter }.drop(1).collect { listState.scrollToItem(0) }
    }
    val select = rememberConfirmedSelection(onSelectModel)
    val haptics = LocalHapticFeedback.current
    val effectiveSelectedId = select.pending?.modelId ?: selectedModelId
    val isFollowSelected = if (select.pending != null) {
        select.pending?.modelId == null
    } else {
        selectedModelId == null
    }
    val density = LocalDensity.current
    val sheetHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.68f
    val searchLabel = stringResource(R.string.ui_search_model_df5586)

    // 面板是满屏宽的 sheet，搜索框跟着铺满会显得过宽突兀：内容收进 dialogMaxWidth 并居中，
    // 与 EtaDialog 的 340 上限同网格，两侧留出对称留白。
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = EtaDimens.dialogMaxWidth)
                .fillMaxWidth()
                .height(sheetHeight),
        ) {
            // 外壳标题从屏边起算，搜索框从限宽列起算；窄屏上会差 10dp，所以标题也放进这一列。
            if (title != null) {
                EtaText(
                    text = title,
                    style = Eta.typography.subtitle1,
                    color = Eta.colors.foreground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.l)
                        .padding(top = EtaSpacing.s, bottom = EtaSpacing.xs),
                )
            }
            EtaInputField(
                state = queryState,
                label = searchLabel,
                placeholder = searchLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaSpacing.l)
                    .padding(top = EtaSpacing.xs, bottom = EtaSpacing.s),
            )
            if (pickerState.providerGroups.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = EtaSpacing.l),
                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    modifier = Modifier.padding(bottom = EtaSpacing.s),
                ) {
                    item(key = "all") {
                        ChoiceChip(
                            text = stringResource(R.string.model_picker_filter_all),
                            selected = providerFilter == null,
                            onClick = { providerFilter = null },
                        )
                    }
                    items(
                        pickerState.providerGroups,
                        key = { it.providerId },
                        contentType = { "provider_filter_chip" },
                    ) { group ->
                        ChoiceChip(
                            text = group.providerName,
                            selected = providerFilter == group.providerId,
                            onClick = {
                                providerFilter = if (providerFilter == group.providerId) null else group.providerId
                            },
                        )
                    }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = EtaSpacing.xs),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (entries.isEmpty()) {
                    item(key = "empty") {
                        EtaText(
                            text = stringResource(R.string.page_no_matching_model_found_ae7e96),
                            style = Eta.typography.body1,
                            color = Eta.colors.mutedForeground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EtaSpacing.xl, vertical = EtaSpacing.xxxl * 2),
                        )
                    }
                }
                items(entries, key = { it.key }, contentType = { it::class }) { entry ->
                    when (entry) {
                        is ModelSheetEntry.Follow -> ModelPickerRow(
                            title = entry.option.title,
                            subtitle = entry.option.subtitle,
                            modelId = entry.option.modelId,
                            sourceType = entry.option.sourceType,
                            selected = isFollowSelected,
                            onClick = {
                                // pending 期间 select 会忽略点击，重复点当前项也不算确认。
                                if (select.pending == null && !isFollowSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                }
                                select(null)
                            },
                        )

                        is ModelSheetEntry.Header -> ModelProviderLabel(entry.name)
                        is ModelSheetEntry.Option -> ModelPickerRow(
                            title = entry.model.displayName,
                            subtitle = entry.model.modelId.takeIf {
                                !it.equals(entry.model.displayName, ignoreCase = true)
                            },
                            modelId = entry.model.modelId,
                            sourceType = entry.model.providerSourceType,
                            selected = entry.model.id == effectiveSelectedId,
                            onClick = {
                                val modelId = entry.model.id
                                if (select.pending == null && modelId != effectiveSelectedId) {
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                }
                                select(modelId)
                            },
                        )
                    }
                }
            }
        }
    }
}

private class PendingModelSelection(val modelId: String?)

/** 点选后先把对勾移到新模型上，停留片刻再收起弹层，让人看清选中了谁。 */
private class ConfirmedSelection(
    private val onConfirm: (String?) -> Unit,
    private val launch: (suspend () -> Unit) -> Unit,
) {
    var pending by mutableStateOf<PendingModelSelection?>(null)
        private set

    operator fun invoke(modelId: String?) {
        if (pending != null) return
        pending = PendingModelSelection(modelId)
        launch {
            try {
                delay(SelectionConfirmMs)
                onConfirm(modelId)
                delay(SheetDismissMs)
            } finally {
                pending = null
            }
        }
    }
}

@Composable
private fun rememberConfirmedSelection(onConfirm: (String?) -> Unit): ConfirmedSelection {
    val scope = rememberCoroutineScope()
    val currentOnConfirm by rememberUpdatedState(onConfirm)
    return remember { ConfirmedSelection({ currentOnConfirm(it) }) { block -> scope.launch { block() } } }
}

@Composable
private fun ModelProviderLabel(name: String) {
    EtaText(
        text = name,
        style = Eta.typography.caption1Strong,
        color = Eta.colors.mutedForeground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.m, bottom = EtaSpacing.xs),
    )
}

@Composable
private fun ModelPickerRow(
    title: String,
    subtitle: String?,
    modelId: String?,
    sourceType: String?,
    selected: Boolean,
    onClick: () -> Unit,
    horizontalPadding: Dp = EtaSpacing.l,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = if (selected) Eta.colors.primarySubtle else Color.Transparent,
        pressedColor = Eta.colors.accent,
    )
    val scale = rememberEtaPressScale(pressed)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.itemMinHeight)
            .clip(EtaShapes.medium)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.itemMinHeight)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.medium)
                .background(background)
                .padding(horizontal = horizontalPadding, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelBrandMark(
                modelId = modelId,
                sourceType = sourceType,
                size = EtaDimens.icon,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.m))
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = title,
                    style = Eta.typography.body1Strong,
                    color = if (selected) Eta.colors.primarySubtleForeground else Eta.colors.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    EtaText(
                        text = subtitle,
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Spacer(modifier = Modifier.width(EtaSpacing.s))
                EtaIcon(
                    icon = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.ui_current_model_a0af8f),
                    size = EtaDimens.icon - EtaSpacing.xs,
                    tint = Eta.colors.primarySubtleForeground,
                )
            }
        }
    }
}

@Composable
internal fun ModelBrandMark(
    modelId: String?,
    sourceType: String?,
    size: Dp,
) {
    val logo = modelOrProviderBrandLogoRes(modelId, sourceType)
    if (logo != null) {
        Image(
            painter = painterResource(logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(Eta.colors.primarySubtle, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = Icons.Rounded.Dns,
                contentDescription = null,
                size = size * 0.56f,
                tint = Eta.colors.primarySubtleForeground,
            )
        }
    }
}

private const val ModelPopupLimit = 8
private const val SelectionConfirmMs = 140L
private const val SheetDismissMs = 400L
