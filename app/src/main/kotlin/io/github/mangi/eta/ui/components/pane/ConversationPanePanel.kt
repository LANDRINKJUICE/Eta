package io.github.mangi.eta.ui.components.pane
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.design.components.etaHazeBlur

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.components.CharacterAvatar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Stable
private class PaneBarInsets {
    var top by mutableStateOf(EtaDimens.zero)
    var bottom by mutableStateOf(EtaDimens.zero)
}

@Composable
internal fun ConversationPanePanel(
    state: ConversationPaneUiState,
    width: Dp,
    listState: LazyListState,
    isRevealed: Boolean,
    searchExpanded: Boolean,
    onSearchExpandedChange: (Boolean) -> Unit,
    activeModelLabel: String?,
    hasPermissionAttention: Boolean,
    onSearchChange: (String) -> Unit,
    onNewConversation: () -> Unit,
    onConversationSelected: (String) -> Unit,
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModelProviders: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
    onOpenCharacters: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    // state.conversations 已由 AgentAppState 按标题、预览与消息内容过滤。
    val query = state.searchQuery.trim()
    val isSearching = query.isNotBlank()
    val groups = remember(state.conversations) { state.conversations.groupForDrawer() }
    val containerColor = conversationPaneContainerColor()
    // 首页那份 hazeState 的源在侧栏右侧，侧栏底部 dock 取不到；这里给会话列表单独建源，
    // 让搜索框与两个图标按钮模糊的是它们真正压住的内容，不改首页顶栏/输入栏的语义。
    val dockHazeState = rememberHazeState()
    val barInsets = remember { PaneBarInsets() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) keyboard?.hide()
    }
    val flingBehavior = androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior()

    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .background(containerColor),
    ) {
        if (hazeState != null) {
            // 首页的 Haze 源（消息流）在侧栏打开时被整体推到面板右侧，不在面板下方——
            // 所以这层 blur 当前取不到任何 source，真正让面板不像实底的只有上面 0.86 的半透底。
            // 仍按首页同一套参数挂上：日后侧栏改成覆盖式布局（源在面板下）时它自动生效。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .etaHazeBlur(hazeState, blurRadius = EtaDimens.glassBlur),
            )
        }
        Box(modifier = Modifier.fillMaxSize()) {
            // 测量顶栏与底栏真实高度（含安全区与 IME），同步给滚动画布的 contentPadding，
            // 使列表自然穿梭于顶底浮层之下并分别被各自 backdrop 采样，同时避免 Subcompose 重组开销。
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    // 不在这里再铺一层容器色：面板顶层已是半透明玻璃面，再叠一层 alpha 会叠到接近实底。
                    Box(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
                                .hazeSource(dockHazeState)
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                                ),
                            contentPadding = PaddingValues(
                                top = barInsets.top + EtaSpacing.xxs * 5,
                                bottom = barInsets.bottom + EtaSpacing.xxs * 5,
                            ),
                            verticalArrangement = Arrangement.spacedBy(ConversationPanelMetrics.RowGap),
                            flingBehavior = flingBehavior,
                            overscrollEffect = null,
                        ) {
                            if (!isSearching) {
                                item(key = "pane_workbench") {
                                    PaneWorkbenchSection(
                                        activeModelLabel = activeModelLabel,
                                        onOpenModelProviders = onOpenModelProviders,
                                        onOpenCharacters = onOpenCharacters,
                                        onOpenTools = onOpenTools,
                                        onOpenSkills = onOpenSkills,
                                        onOpenScheduledTasks = onOpenScheduledTasks,
                                    )
                                }
                            }

                            if (state.conversations.isEmpty()) {
                                item(key = "pane_empty_conversations") {
                                    EmptyConversations(isSearching = isSearching)
                                }
                            } else {
                                groups.forEachIndexed { groupIndex, group ->
                                    item(key = "section-${group.section}") {
                                        ConversationSectionHeader(
                                            group = group,
                                            isFirstSection = groupIndex == 0,
                                            hasWorkbenchAbove = !isSearching,
                                        )
                                    }
                                    items(
                                        items = group.items,
                                        key = { it.id },
                                    ) { conversation ->
                                        ConversationHistoryRow(
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(EtaMotion.fast, easing = EtaMotion.easeOut),
                                                placementSpec = EtaMotion.layout(),
                                                fadeOutSpec = tween(EtaMotion.closeMs, easing = EtaMotion.easeIn),
                                            ),
                                            conversation = conversation,
                                            selected = conversation.id == state.selectedConversationId,
                                            onClick = { onConversationSelected(conversation.id) },
                                            onTogglePin = { onConversationTogglePin(conversation) },
                                            onRename = { onConversationRename(conversation) },
                                            onExport = { onConversationExport(conversation) },
                                            onDelete = { onConversationDelete(conversation) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    ConversationPaneTopBar(
                        containerColor = containerColor,
                        onNewConversation = onNewConversation,
                    )
                    ConversationPaneBottomDock(
                        query = state.searchQuery,
                        isRevealed = isRevealed,
                        searchExpanded = searchExpanded,
                        onSearchExpandedChange = onSearchExpandedChange,
                        hasPermissionAttention = hasPermissionAttention,
                        containerColor = containerColor,
                        hazeState = dockHazeState,
                        onSearchChange = onSearchChange,
                        onOpenPermissions = onOpenPermissions,
                        onOpenSettings = onOpenSettings,
                    )
                },
            ) { measurables, constraints ->
                val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val topBar = measurables[1].measure(looseConstraints)
                val bottomDock = measurables[2].measure(looseConstraints)
                val topDp = topBar.height.toDp()
                val bottomDp = bottomDock.height.toDp()
                if (barInsets.top != topDp) barInsets.top = topDp
                if (barInsets.bottom != bottomDp) barInsets.bottom = bottomDp
                val body = measurables[0].measure(constraints)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    body.placeRelative(0, 0)
                    topBar.placeRelative(0, 0)
                    bottomDock.placeRelative(0, constraints.maxHeight - bottomDock.height)
                }
            }

            // 侧栏物理右侧细微收边，保证浅/深/纯黑模式下与右侧聊天舞台始终保持利落边界。
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(EtaDimens.border / 2f)
                    .background(conversationPaneEdgeBorderColor()),
            )
        }
    }
}

private data class WorkbenchEntry(
    val icon: ImageVector,
    val title: String,
    val trailingValue: String? = null,
    val onClick: () -> Unit,
)

@Composable
private fun PaneWorkbenchSection(
    activeModelLabel: String?,
    onOpenModelProviders: () -> Unit,
    onOpenCharacters: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
) {
    val modelSummary = activeModelLabel?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.conversation_model_unconfigured)
    val entries = listOf(
        WorkbenchEntry(
            icon = Icons.Rounded.Memory,
            title = stringResource(R.string.conversation_dock_models),
            trailingValue = modelSummary,
            onClick = onOpenModelProviders,
        ),
        WorkbenchEntry(
            icon = Icons.Rounded.Contacts,
            title = stringResource(R.string.conversation_dock_characters),
            onClick = onOpenCharacters,
        ),
        WorkbenchEntry(
            icon = Icons.Rounded.GridView,
            title = stringResource(R.string.route_tools),
            onClick = onOpenTools,
        ),
        WorkbenchEntry(
            icon = Icons.Rounded.MenuBook,
            title = stringResource(R.string.route_skills),
            onClick = onOpenSkills,
        ),
        WorkbenchEntry(
            icon = Icons.Rounded.History,
            title = stringResource(R.string.route_scheduled_tasks),
            onClick = onOpenScheduledTasks,
        ),
    )

    EtaCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding),
    ) {
        entries.forEach { entry ->
            WorkbenchRow(entry = entry)
        }
    }
}

@Composable
private fun WorkbenchRow(entry: WorkbenchEntry) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = entry.onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = ConversationPanelMetrics.WorkbenchRowMinHeight)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .background(background)
                .then(Modifier.etaFocusRing(focused, EtaShapes.large))
                .padding(
                    horizontal = ConversationPanelMetrics.WorkbenchRowHorizontalPadding,
                    vertical = EtaSpacing.xxs * 11 / 2,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIcon(
                icon = entry.icon,
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.WorkbenchIconSize),
                tint = colors.foreground.copy(alpha = 0.85f),
            )
            Spacer(Modifier.width(ConversationPanelMetrics.WorkbenchIconGap))
            EtaText(
                text = entry.title,
                style = Eta.typography.body1,
                color = colors.foreground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!entry.trailingValue.isNullOrEmpty()) {
                EtaText(
                    text = entry.trailingValue,
                    style = Eta.typography.caption1,
                    color = colors.mutedForeground,
                    modifier = Modifier
                        .widthIn(max = EtaSpacing.xxs * 68)
                        .padding(start = EtaSpacing.xxs * 4),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            EtaIcon(
                icon = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier
                    .padding(start = EtaSpacing.xxs * 2)
                    .size(EtaSpacing.xxs * 15 / 2),
                tint = colors.mutedForeground,
            )
        }
    }
}

@Composable
private fun ConversationSectionHeader(
    group: ConversationDrawerGroup,
    isFirstSection: Boolean,
    hasWorkbenchAbove: Boolean,
) {
    val label = group.localizedLabel()
    val topPadding = when {
        isFirstSection && hasWorkbenchAbove -> ConversationPanelMetrics.FirstSectionTopPadding
        isFirstSection -> EtaSpacing.xxs * 4
        else -> ConversationPanelMetrics.SectionTopPadding
    }
    val horizontalInset = ConversationPanelMetrics.PaneHorizontalPadding +
        ConversationPanelMetrics.RowHorizontalPadding

    EtaText(
        text = label,
        style = Eta.typography.caption1,
        color = Eta.colors.mutedForeground,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = horizontalInset,
                top = topPadding,
                end = horizontalInset,
                bottom = ConversationPanelMetrics.SectionBottomPadding,
            )
            .semantics { heading() },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationHistoryRow(
    modifier: Modifier = Modifier,
    conversation: ConversationSummaryUi,
    selected: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var showActionMenu by remember { mutableStateOf(false) }
    val hapticFeedback = LocalHapticFeedback.current
    val colors = Eta.colors
    val isDark = colors.card.luminance() < 0.5f
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    val rowScale = rememberEtaPressScale(rowPressed)
    val rowBackground = rememberEtaPressedColor(
        pressed = rowPressed,
        resting = if (selected) colors.primarySubtle else Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    val rowModifier = Modifier
        .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
        .clip(EtaShapes.large)
        .background(color = rowBackground)
        .then(Modifier.etaFocusRing(rowFocused, EtaShapes.large))

    val titleColor = colors.foreground
    val summaryColor = colors.mutedForeground
    val accentColor = colors.primary
    val avatarBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        showActionMenu = true
                    },
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ConversationPanelMetrics.RowMinHeight)
                    .then(rowModifier)
                    .padding(
                        start = ConversationPanelMetrics.RowHorizontalPadding,
                        end = if (selected) EtaSpacing.xxs * 4 else ConversationPanelMetrics.RowHorizontalPadding,
                        top = ConversationPanelMetrics.RowVerticalPadding,
                        bottom = ConversationPanelMetrics.RowVerticalPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
        ) {
            if (conversation.characterName != null) {
                CharacterAvatar(
                    name = conversation.characterName,
                    avatarPath = conversation.characterAvatarPath,
                    size = ConversationPanelMetrics.CharacterAvatarSize,
                    shape = CircleShape,
                    borderWidth = EtaDimens.border / 2f,
                    borderColor = avatarBorderColor,
                )
                Spacer(Modifier.width(ConversationPanelMetrics.CharacterAvatarGap))
            }

            Column(modifier = Modifier.weight(1f)) {
                val title = conversation.title.ifBlank { conversation.preview }
                EtaText(
                    text = title,
                    color = titleColor,
                    style = Eta.typography.body1Strong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 标题与角色名相同（如尚未发起首轮对话的角色会话）时不再重复第二行。
                conversation.characterName?.takeIf { it != title }?.let { name ->
                    EtaText(
                        text = name,
                        style = Eta.typography.caption1,
                        color = summaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = EtaSpacing.xxs * 1),
                    )
                }
                conversation.runStatus?.let { status ->
                    EtaText(
                        text = status,
                        style = Eta.typography.caption1,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = EtaSpacing.xxs * 1),
                    )
                }
            }

            if (conversation.isActiveRun) {
                Box(
                    modifier = Modifier
                        .padding(start = ConversationPanelMetrics.ActiveDotGap)
                        .size(ConversationPanelMetrics.ActiveDotSize)
                        .clip(CircleShape)
                        .background(accentColor),
                )
            } else if (conversation.isPinned) {
                EtaIcon(
                    icon = Icons.Rounded.PushPin,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(start = EtaSpacing.xxs * 3)
                        .size(EtaSpacing.xxs * 8),
                    tint = summaryColor.copy(alpha = 0.72f),
                )
            }

            if (selected) {
                val moreLabel = stringResource(R.string.action_more)
                Box(
                    modifier = Modifier
                        // 48dp 热区内居中放 28dp 视觉图标；用 offset（padding 不能为负）抵消内缩，图标原位不动。
                        .offset(x = EtaSpacing.xxs * 2 - (EtaDimens.touchTarget - EtaSpacing.xxs * 14) / 2)
                        .size(EtaDimens.touchTarget)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = moreLabel,
                        ) {
                            showActionMenu = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.size(EtaSpacing.xxs * 14), contentAlignment = Alignment.Center) {
                        EtaIcon(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = moreLabel,
                            modifier = Modifier
                                .size(EtaSpacing.xxs * 10),
                            tint = summaryColor,
                        )
                    }
                }
            }
            }
        }

        // 将选中指示条放在左内边距留白区，普通与角色会话共用同一套选中反馈语言与左对齐节奏。
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = EtaSpacing.xxs * 2 + EtaDimens.border / 2f)
                    .width(EtaSpacing.xxs + EtaDimens.border / 2f)
                    .height(EtaSpacing.xxs * 8)
                    .clip(CircleShape)
                    .background(accentColor),
            )
        }

        val pinText = stringResource(
            if (conversation.isPinned) {
                R.string.action_unpin_conversation
            } else {
                R.string.action_pin_conversation
            },
        )
        val renameText = stringResource(R.string.action_rename)
        val exportText = stringResource(R.string.action_export)
        val deleteText = stringResource(R.string.action_delete)
        EtaActionMenu(
            show = showActionMenu,
            title = conversation.title.ifBlank { null },
            items = listOf(
                EtaActionMenuItem(text = pinText),
                EtaActionMenuItem(text = renameText),
                EtaActionMenuItem(text = exportText),
                EtaActionMenuItem(text = deleteText, destructive = true),
            ),
            onSelect = { index ->
                showActionMenu = false
                when (index) {
                    0 -> onTogglePin()
                    1 -> onRename()
                    2 -> onExport()
                    3 -> onDelete()
                }
            },
            onDismiss = { showActionMenu = false },
        )
    }
}

@Composable
private fun EmptyConversations(isSearching: Boolean) {
    val primaryTextColor = Eta.colors.mutedForeground
    val badgeBg = conversationPaneCardColor()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = ConversationPanelMetrics.PaneHorizontalPadding + EtaSpacing.xxs * 6,
                vertical = ConversationPanelMetrics.EmptyVerticalPadding,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(EtaSpacing.xxs * 22)
                .clip(EtaShapes.large).background(color = badgeBg),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = if (isSearching) Icons.Rounded.Search else ConversationPaneIcons.BrandEta,
                contentDescription = null,
                modifier = Modifier.size(if (isSearching) EtaSpacing.xxs * 12 else EtaSpacing.xxs * 10),
                tint = primaryTextColor.copy(alpha = 0.72f),
            )
        }
        Spacer(Modifier.height(EtaSpacing.xxs * 6))
        EtaText(
            text = stringResource(
                if (isSearching) R.string.conversation_no_results else R.string.conversation_empty,
            ),
            color = primaryTextColor,
            style = Eta.typography.body2,
        )
        if (!isSearching) {
            Spacer(Modifier.height(EtaSpacing.xxs * 2))
            EtaText(
                text = stringResource(R.string.conversation_empty_hint),
                color = primaryTextColor.copy(alpha = 0.75f),
                style = Eta.typography.caption1,
            )
        }
    }
}

private data class ConversationDrawerGroup(
    val section: ConversationDrawerSection,
    val items: List<ConversationSummaryUi>,
)

private sealed interface ConversationDrawerSection {
    data object Pinned : ConversationDrawerSection
    data object Today : ConversationDrawerSection
    data class Dated(val label: String) : ConversationDrawerSection
}

@Composable
private fun ConversationDrawerGroup.localizedLabel(): String = when (val value = section) {
    ConversationDrawerSection.Pinned -> stringResource(R.string.conversation_section_pinned)
    ConversationDrawerSection.Today -> stringResource(R.string.conversation_section_today)
    is ConversationDrawerSection.Dated -> value.label
}

private fun List<ConversationSummaryUi>.groupForDrawer(): List<ConversationDrawerGroup> {
    if (isEmpty()) return emptyList()
    val groups = mutableListOf<ConversationDrawerGroup>()
    for (conversation in this) {
        val section = conversation.drawerSection()
        val last = groups.lastOrNull()
        if (last?.section == section) {
            groups[groups.lastIndex] = last.copy(items = last.items + conversation)
        } else {
            groups += ConversationDrawerGroup(section = section, items = listOf(conversation))
        }
    }
    return groups
}

private fun ConversationSummaryUi.drawerSection(): ConversationDrawerSection = when {
    isPinned -> ConversationDrawerSection.Pinned
    isActiveRun || isUpdatedToday(updatedAtMillis) -> ConversationDrawerSection.Today
    else -> ConversationDrawerSection.Dated(timeLabel)
}

private fun isUpdatedToday(timestampMillis: Long): Boolean {
    if (timestampMillis <= 0L) return true
    val now = java.util.Calendar.getInstance()
    val target = java.util.Calendar.getInstance().apply { timeInMillis = timestampMillis }
    return now.get(java.util.Calendar.ERA) == target.get(java.util.Calendar.ERA) &&
        now.get(java.util.Calendar.YEAR) == target.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == target.get(java.util.Calendar.DAY_OF_YEAR)
}
