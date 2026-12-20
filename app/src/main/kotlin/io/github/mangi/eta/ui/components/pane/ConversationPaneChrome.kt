package io.github.mangi.eta.ui.components.pane

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextField

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.layout.rememberFloatingBottomBarInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal object ConversationPanelMetrics {
    val PaneHorizontalPadding = EtaSpacing.xxs * 8
    val TopBarHeight = EtaSpacing.xxs * 28
    val BottomDockHeight = EtaSpacing.xxs * 22
    val BottomDockVerticalPadding = EtaSpacing.xxs * 5
    val BottomDockGap = EtaSpacing.xxs * 4
    val DockButtonSize = EtaSpacing.xxs * 22
    val DockIconSize = EtaSpacing.xxs * 10
    val BrandBadgeSize = EtaSpacing.xxs * 13
    val BrandIconSize = EtaSpacing.xxs * 8
    val NewChatIconSize = EtaSpacing.xxs * 19 / 2

    val WorkbenchCornerRadius = EtaSpacing.xxs * 11
    val WorkbenchRowMinHeight = EtaSpacing.xxs * 23
    // 图标按 20dp 视觉尺寸渲染，与侧栏标题基线对齐。
    val WorkbenchIconSize = EtaSpacing.xxs * 12
    val WorkbenchRowHorizontalPadding = EtaSpacing.xxs * 8
    val WorkbenchIconGap = EtaSpacing.xxs * 6

    val FirstSectionTopPadding = EtaSpacing.xxs * 11
    val SectionTopPadding = EtaSpacing.xxs * 10
    val SectionBottomPadding = EtaSpacing.xxs * 3
    val RowMinHeight = EtaSpacing.xxs * 22
    val RowGap = EtaSpacing.xxs * 3 / 2
    val RowCornerRadius = EtaSpacing.xxs * 7
    val RowHorizontalPadding = EtaSpacing.xxs * 7
    val RowVerticalPadding = EtaSpacing.xxs * 5
    val CharacterAvatarSize = EtaSpacing.xxs * 12
    val CharacterAvatarGap = EtaSpacing.xxs * 5
    val ActiveDotSize = EtaSpacing.xxs * 3
    val ActiveDotGap = EtaSpacing.xxs * 4
    val ActionIconSize = EtaSpacing.xxs * 10
    val EmptyVerticalPadding = EtaSpacing.xxs * 18
}

/**
 * 侧栏与外层推移容器共用的背景色。
 *
 * 浅色下保持与设置页一致的温和浅底（surface），使卡片层次分明；
 * 深色下使用抬升表面色（surface 与 surfaceContainer 插值），
 * 确保侧栏与右侧聊天黑底之间边界清晰。
 */
@Composable
internal fun conversationPaneContainerColor(): Color {
    val colors = Eta.colors
    return if (colors.card.luminance() > 0.5f) {
        colors.card
    } else {
        lerp(colors.card, colors.muted, 0.45f)
    }
}

@Composable
internal fun conversationPaneCardColor(): Color = Eta.colors.muted

@Composable
internal fun conversationPaneEdgeBorderColor(): Color =
    Eta.colors.borderSubtle.copy(alpha = 0.42f)

@Composable
internal fun ConversationPaneTopBar(
    containerColor: Color,
    onNewConversation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
                .padding(horizontal = ConversationPanelMetrics.PaneHorizontalPadding)
                .height(ConversationPanelMetrics.TopBarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PaneBrandHeader(modifier = Modifier.weight(1f))
            PaneNewChatButton(onClick = onNewConversation)
        }
    }
}

@Composable
private fun PaneBrandHeader(modifier: Modifier = Modifier) {
    val dark = Eta.colors.card.luminance() < 0.5f
    val accent = Eta.colors.brandForeground
    val badgeBrush = remember(accent, dark) {
        Brush.linearGradient(
            colors = listOf(
                accent,
                lerp(accent, if (dark) Color.White else Color.Black, 0.12f),
            ),
        )
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(ConversationPanelMetrics.BrandBadgeSize)
                .clip(CircleShape)
                .background(badgeBrush, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = ConversationPaneIcons.BrandEta,
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.BrandIconSize),
                tint = Color.White,
            )
        }
        Spacer(Modifier.width(EtaSpacing.xxs * 5))
        EtaText(
            text = stringResource(R.string.app_name),
            style = Eta.typography.title3,
            color = Eta.colors.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PaneNewChatButton(
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.action_new_conversation)
    EtaIconButton(
        icon = Icons.Rounded.Add,
        contentDescription = description,
        onClick = onClick,
    )
}

@Composable
internal fun ConversationPaneBottomDock(
    query: String,
    isRevealed: Boolean,
    hasPermissionAttention: Boolean,
    containerColor: Color,
    onSearchChange: (String) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 仅在侧边栏实际展开且当前窗口持有焦点时避让 IME，防止弹窗或主聊天页键盘触发侧栏重排。
    val applyIme = isRevealed && LocalWindowInfo.current.isWindowFocused
    val safeDockInsets = rememberFloatingBottomBarInsets(
        baseInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
        fixedBottomPadding = ConversationPanelMetrics.BottomDockVerticalPadding,
    )
    val dockInsets = if (applyIme) safeDockInsets.union(WindowInsets.ime) else safeDockInsets

    val bottomScrimBrush = remember(containerColor) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.25f to containerColor.copy(alpha = 0.72f),
            0.55f to containerColor.copy(alpha = 0.94f),
            1.0f to containerColor,
        )
    }

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val setSearchExpanded: (Boolean) -> Unit = { expanded ->
        if (searchExpanded != expanded) {
            searchExpanded = expanded
            if (expanded) {
                keyboard?.show()
            } else {
                if (query.isNotEmpty()) onSearchChange("")
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
    }
    // 侧栏收起时同步退出搜索态，确保不会在后台残留焦点或抢占返回键。
    LaunchedEffect(isRevealed) {
        if (!isRevealed && searchExpanded) {
            searchExpanded = false
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    val permissionsDesc = if (hasPermissionAttention) {
        stringResource(R.string.conversation_permission_attention)
    } else {
        stringResource(R.string.route_permissions)
    }
    val settingsDesc = stringResource(R.string.route_settings)
    val placeholder = stringResource(R.string.conversation_search_hint)
    val clearDescription = stringResource(R.string.page_clear_84fcd7)

    val buttonsProgress by animateFloatAsState(
        targetValue = if (searchExpanded) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f),
        label = "PaneDockButtonsProgress",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(bottomScrimBrush),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(dockInsets)
                .padding(
                    top = ConversationPanelMetrics.BottomDockVerticalPadding + EtaSpacing.xxs * 5,
                    bottom = ConversationPanelMetrics.BottomDockVerticalPadding,
                ),
        ) {
            val colors = Eta.colors
            val searchState = rememberTextFieldState(query)
            LaunchedEffect(query) {
                if (searchState.text.toString() != query) {
                    searchState.setTextAndPlaceCursorAtEnd(query)
                }
            }
            LaunchedEffect(searchState.text) {
                val next = searchState.text.toString()
                if (next != query) onSearchChange(next)
            }
            CoordinatedDockSearchLayout(
                searchExpanded = searchExpanded,
                buttonsProgress = { buttonsProgress },
                horizontalMargin = ConversationPanelMetrics.PaneHorizontalPadding,
                buttonGap = ConversationPanelMetrics.BottomDockGap,
                searchBar = {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        EtaTextField(
                            state = searchState,
                            label = placeholder,
                            placeholder = placeholder,
                            singleLine = true,
                            minHeight = ConversationPanelMetrics.BottomDockHeight,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(colors.card)
                                .onFocusChanged { if (it.isFocused) setSearchExpanded(true) },
                        )
                        EtaIcon(
                            icon = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = EtaSpacing.xxs * 7)
                                .size(EtaSpacing.xxs * 10),
                            tint = if (searchExpanded) colors.primary else colors.mutedForeground,
                        )
                        if (query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = EtaSpacing.xxs * 4)
                                    .size(EtaSpacing.xxs * 14)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = clearDescription }
                                    .clickable(role = Role.Button) { onSearchChange("") },
                                contentAlignment = Alignment.Center,
                            ) {
                                EtaIcon(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(EtaSpacing.xxs * 9),
                                    tint = colors.mutedForeground,
                                )
                            }
                        }
                    }
                },
                trailingButtons = {
                    PaneDockActionButtons(
                        enabled = !searchExpanded,
                        hasPermissionAttention = hasPermissionAttention,
                        permissionsDesc = permissionsDesc,
                        settingsDesc = settingsDesc,
                        onOpenPermissions = onOpenPermissions,
                        onOpenSettings = onOpenSettings,
                    )
                },
            )
        }
    }
}

/**
 * 协调原生 SearchBar 与右侧权限/设置双按钮的同步过渡：
 * 展开时双按钮立即禁用点击、焦点和语义，并随弹簧同步缩放滑出，搜索栏平滑扩展至全宽；
 * 收起时按反向弹簧回归，避免与取消按钮争抢位置或点击范围。
 */
@Composable
private fun CoordinatedDockSearchLayout(
    searchExpanded: Boolean,
    buttonsProgress: () -> Float,
    horizontalMargin: Dp,
    buttonGap: Dp,
    searchBar: @Composable () -> Unit,
    trailingButtons: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box { searchBar() }
            Box(
                modifier = Modifier
                    .focusProperties { canFocus = !searchExpanded }
                    .then(if (searchExpanded) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                Box(modifier = Modifier.padding(EtaSpacing.xxs * 8)) {
                    trailingButtons()
                }
            }
        },
    ) { measurables, constraints ->
        val marginPx = horizontalMargin.roundToPx()
        val gapPx = buttonGap.roundToPx()
        val progress = buttonsProgress().fastCoerceIn(0f, 1f)
        val shadowPadPx = (EtaSpacing.xxs * 8).roundToPx()
        val buttonsPlaceable = measurables[1].measure(
            constraints.copy(minWidth = 0, minHeight = 0),
        )
        val buttonsWidth = (buttonsPlaceable.width - 2 * shadowPadPx).coerceAtLeast(0)
        val buttonsHeight = (buttonsPlaceable.height - 2 * shadowPadPx).coerceAtLeast(0)
        val reservedEndPx = ((buttonsWidth + gapPx) * progress).fastRoundToInt().coerceAtLeast(0)
        val searchWidth = (constraints.maxWidth - 2 * marginPx - reservedEndPx).coerceAtLeast(1)
        val searchPlaceable = measurables[0].measure(
            Constraints.fixedWidth(searchWidth).copy(
                minHeight = 0,
                maxHeight = Constraints.Infinity,
            ),
        )
        val layoutHeight = buttonsHeight.coerceAtLeast(ConversationPanelMetrics.BottomDockHeight.roundToPx())
        layout(constraints.maxWidth, layoutHeight) {
            searchPlaceable.placeRelative(
                x = marginPx,
                y = (layoutHeight - searchPlaceable.height) / 2,
            )
            if (progress > 0.01f) {
                val slideOutPx = ((1f - progress) * (buttonsWidth + marginPx) * 0.35f).fastRoundToInt()
                val x = constraints.maxWidth - marginPx - buttonsWidth - shadowPadPx + slideOutPx
                val y = (layoutHeight - buttonsPlaceable.height) / 2
                if (progress >= 0.999f) {
                    buttonsPlaceable.placeRelative(x = x, y = y)
                } else {
                    buttonsPlaceable.placeRelativeWithLayer(x = x, y = y) {
                        alpha = progress
                        val scale = 0.8f + 0.2f * progress
                        scaleX = scale
                        scaleY = scale
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneDockActionButtons(
    enabled: Boolean,
    hasPermissionAttention: Boolean,
    permissionsDesc: String,
    settingsDesc: String,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PaneDockCircleButton(
            icon = Icons.Rounded.Security,
            contentDescription = permissionsDesc,
            showBadge = hasPermissionAttention,
            enabled = enabled,
            onClick = onOpenPermissions,
        )
        Spacer(Modifier.width(ConversationPanelMetrics.BottomDockGap))
        PaneDockCircleButton(
            icon = Icons.Rounded.Settings,
            contentDescription = settingsDesc,
            showBadge = false,
            enabled = enabled,
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun PaneDockCircleButton(
    icon: ImageVector,
    contentDescription: String,
    showBadge: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = Eta.colors

    Box(modifier = Modifier.size(ConversationPanelMetrics.DockButtonSize)) {
        EtaIconButton(
            icon = icon,
            contentDescription = contentDescription,
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxSize(),
        )

        if (showBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = EtaSpacing.xxs * 7 / 2, end = EtaSpacing.xxs * 7 / 2)
                    .size(EtaSpacing.xxs * 9 / 2)
                    .clip(CircleShape)
                    .background(colors.card)
                    .padding(EtaDimens.border + EtaDimens.border / 2f)
                    .clip(CircleShape)
                    .background(Eta.colors.warning),
            )
        }
    }
}
