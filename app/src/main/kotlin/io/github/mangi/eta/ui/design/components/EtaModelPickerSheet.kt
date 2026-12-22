package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.ModelBrandMark
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.model.AgentModelOptionUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.filterGroups
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Eta 版模型选择底部面板。只负责选择与筛选，状态回落由调用方通过 [onSelectModel] 处理：
 * 跟随主对话回传 null，选择模型回传 modelId。
 */
@Composable
internal fun EtaModelPickerSheet(
    show: Boolean,
    title: String,
    pickerState: AgentModelPickerUiState,
    selectedModelId: String?,
    followTitle: String,
    followSubtitle: String,
    onSelectModel: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Eta.colors
    // 面板关闭时保留组合播退出动画，所以搜索/筛选必须在每次打开时手动归零，
    // 否则上一次的搜索词会留在下一次打开的模型面板里。
    val searchState = rememberTextFieldState()
    val query = searchState.text.toString()
    var providerFilter by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(show) {
        if (show) {
            searchState.setTextAndPlaceCursorAtEnd("")
            providerFilter = null
        }
    }
    val selection = rememberEtaModelSelection(onSelectModel)
    val effectiveSelectedId = if (selection.pending != null) selection.pending?.modelId else selectedModelId
    val isFollowSelected = if (selection.pending != null) {
        selection.pending?.modelId == null
    } else {
        selectedModelId == null
    }

    val entries = remember(pickerState.providerGroups, query, providerFilter, followTitle, followSubtitle) {
        buildList {
            if (query.isBlank() && providerFilter == null) {
                add(EtaModelPickerEntry.Follow(followTitle, followSubtitle))
            }
            pickerState.filterGroups(query)
                .filter { providerFilter == null || it.providerId == providerFilter }
                .forEach { group ->
                    if (providerFilter == null) {
                        add(EtaModelPickerEntry.Header(group.providerId, group.providerName))
                    }
                    group.models.forEach { model ->
                        add(EtaModelPickerEntry.Option(model))
                    }
                }
        }
    }
    val selectedIndex = entries.indexOfFirst { entry ->
        when (entry) {
            is EtaModelPickerEntry.Follow -> selectedModelId == null
            is EtaModelPickerEntry.Option -> entry.model.id == effectiveSelectedId
            is EtaModelPickerEntry.Header -> false
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0))
    var skipFirstScrollReset by remember { mutableStateOf(true) }
    LaunchedEffect(query, providerFilter) {
        if (skipFirstScrollReset) {
            skipFirstScrollReset = false
            return@LaunchedEffect
        }
        listState.scrollToItem(0)
    }

    EtaSheetDialog(onDismiss = onDismiss, title = null, show = show, modifier = Modifier.imePadding()) {
        // 面板是满屏宽的 sheet，搜索框跟着铺满会显得过宽突兀：内容收进 dialogMaxWidth 并居中，
        // 与 EtaDialog 的 340 上限同网格，两侧留出对称留白。
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .widthIn(max = EtaDimens.dialogMaxWidth)
                    .fillMaxWidth(),
            ) {
                // 标题放进与搜索框同一个限宽 Column：外壳标题从屏边 16dp 起，这里从限宽列 16dp 起，
                // 窄屏上两者会差 10dp，看起来像标题没对齐。
                EtaText(
                    text = title,
                    style = Eta.typography.subtitle1,
                    color = colors.foreground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.l)
                        .padding(top = EtaSpacing.s, bottom = EtaSpacing.xs),
                )
                EtaModelSearchField(
                    state = searchState,
                    label = stringResource(R.string.ui_search_model_df5586),
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.xs),
                )
                if (pickerState.providerGroups.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = EtaSpacing.l),
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                        modifier = Modifier.padding(bottom = EtaSpacing.s),
                    ) {
                        item(key = "all") {
                            EtaChip(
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
                            EtaChip(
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
                    contentPadding = PaddingValues(top = EtaSpacing.xxs, bottom = EtaSpacing.l),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = EtaDimens.selectMaxHeight),
                ) {
                    if (entries.isEmpty()) {
                        item(key = "empty") {
                            EtaText(
                                text = stringResource(R.string.page_no_matching_model_found_ae7e96),
                                style = Eta.typography.body1.copy(textAlign = TextAlign.Center),
                                color = colors.mutedForeground,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = EtaSpacing.xl, vertical = EtaSpacing.xxxl),
                            )
                        }
                    }
                    items(entries, key = { it.key }, contentType = { it::class }) { entry ->
                        when (entry) {
                            is EtaModelPickerEntry.Follow -> EtaModelPickerOptionRow(
                                title = entry.title,
                                subtitle = entry.subtitle,
                                selected = isFollowSelected,
                                onClick = { selection(null) },
                                // 跟随行用「被跟随的主模型」的品牌图标，与其他模型行的 20dp 图标槽同宽；
                                // 没有主模型时下面 EtaModelFollowMark 的通用跟随图标兜底。
                                modelId = pickerState.selectedModel?.modelId,
                                sourceType = pickerState.selectedModel?.providerSourceType,
                            )
                            is EtaModelPickerEntry.Header -> EtaModelProviderHeader(name = entry.name)
                            is EtaModelPickerEntry.Option -> EtaModelPickerOptionRow(
                                title = entry.model.displayName,
                                subtitle = entry.model.modelId.takeIf {
                                    !it.equals(entry.model.displayName, ignoreCase = true)
                                },
                                modelId = entry.model.modelId,
                                sourceType = entry.model.providerSourceType,
                                selected = entry.model.id == effectiveSelectedId,
                                onClick = { selection(entry.model.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface EtaModelPickerEntry {
    val key: String

    data class Follow(val title: String, val subtitle: String?) : EtaModelPickerEntry {
        override val key: String get() = "follow_primary"
    }

    data class Header(val providerId: String, val name: String) : EtaModelPickerEntry {
        override val key: String get() = "header:$providerId"
    }

    data class Option(val model: AgentModelOptionUi) : EtaModelPickerEntry {
        override val key: String get() = "model:${model.providerId}:${model.id}"
    }
}

private class EtaPendingModelSelection(val modelId: String?)

/** 先移动对勾，再提交并收起面板；面板销毁时作用域取消，不会回写已关闭的页面。 */
private class EtaModelSelection(
    private val onConfirm: (String?) -> Unit,
    private val launch: (suspend () -> Unit) -> Unit,
) {
    var pending by mutableStateOf<EtaPendingModelSelection?>(null)
        private set

    operator fun invoke(modelId: String?) {
        if (pending != null) return
        pending = EtaPendingModelSelection(modelId)
        launch {
            try {
                delay(EtaMotion.fast.toLong())
                onConfirm(modelId)
                delay(EtaMotion.normal.toLong() * 2)
            } finally {
                pending = null
            }
        }
    }
}

@Composable
private fun rememberEtaModelSelection(onConfirm: (String?) -> Unit): EtaModelSelection {
    val scope = rememberCoroutineScope()
    val currentOnConfirm by rememberUpdatedState(onConfirm)
    return remember { EtaModelSelection({ currentOnConfirm(it) }) { block -> scope.launch { block() } } }
}

@Composable
private fun EtaModelSearchField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.touchTarget)
            .clip(EtaShapes.medium)
            .background(colors.card)
            .border(EtaDimens.border, colors.input, EtaShapes.medium)
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EtaIcon(
                icon = Icons.Rounded.Search,
                tint = colors.mutedForeground,
                size = EtaDimens.iconSmallButton,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.text.isEmpty()) {
                    EtaText(
                        text = label,
                        style = Eta.typography.body1,
                        color = colors.mutedForeground,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    state = state,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = Eta.typography.body1.copy(color = colors.foreground),
                    cursorBrush = SolidColor(colors.brandCompound),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label }
                        .onFocusChanged { focused = it.isFocused },
                )
            }
        }
    }
}

@Composable
private fun EtaModelProviderHeader(name: String) {
    EtaText(
        text = name,
        style = Eta.typography.caption1Strong,
        color = Eta.colors.mutedForeground,
        maxLines = 1,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.m, bottom = EtaSpacing.xs),
    )
}


/** 跟随模型行的兜底图标：20dp 圆底与 ModelBrandMark 同槽同尺寸，SyncAlt 表示「跟随/同步主模型」。 */
@Composable
private fun EtaModelFollowMark() {
    Box(
        modifier = Modifier
            .size(EtaDimens.icon)
            .clip(EtaShapes.full)
            .background(Eta.colors.primarySubtle),
        contentAlignment = Alignment.Center,
    ) {
        EtaIcon(
            icon = Icons.Rounded.SyncAlt,
            contentDescription = null,
            tint = Eta.colors.primarySubtleForeground,
            size = EtaDimens.icon - EtaSpacing.xs,
        )
    }
}

@Composable
private fun EtaModelPickerOptionRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modelId: String? = null,
    sourceType: String? = null,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale = rememberEtaPressScale(pressed)
    val pressedBg = rememberEtaPressedColor(
        pressed = pressed,
        resting = if (selected) colors.primarySubtle else Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.itemMinHeight)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            // 缩放放在 selectable 之后的内层视觉上：热区不缩。
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(EtaShapes.medium)
            .background(pressedBg)
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Follow 行没有品牌图标，但保留同宽图标槽，文字起点才和模型行落在同一条竖线上。
        if (modelId != null) {
            ModelBrandMark(
                modelId = modelId,
                sourceType = sourceType,
                size = EtaDimens.icon,
            )
        } else {
            EtaModelFollowMark()
        }
        Spacer(modifier = Modifier.width(EtaSpacing.m))
        Column(modifier = Modifier.weight(1f)) {
            EtaText(
                text = title,
                style = Eta.typography.body1Strong,
                color = if (selected) colors.primarySubtleForeground else colors.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                EtaText(
                    text = subtitle,
                    style = Eta.typography.caption1,
                    color = colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            EtaIcon(
                icon = Icons.Rounded.Check,
                tint = colors.primarySubtleForeground,
                contentDescription = stringResource(R.string.ui_current_model_a0af8f),
                size = EtaDimens.icon - EtaSpacing.xs,
            )
        }
    }
}
