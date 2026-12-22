package io.github.mangi.eta.ui.components.pane

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaSearchField
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.layout.rememberFloatingBottomBarInsets

internal object ConversationPanelMetrics {
    val PaneHorizontalPadding = EtaDimens.pageHorizontalPadding
    val TopBarHeight = EtaDimens.topBarHeight
    val BottomDockHeight = EtaDimens.touchTarget
    val BottomDockVerticalPadding = EtaSpacing.xxs * 5
    val BottomDockGap = EtaSpacing.xxs * 4
    val DockButtonSize = EtaDimens.touchTarget
    // 搜索框与双图标之间的横向间隔：8dp 与页网格一致，收起态搜索框撑到图标组左侧 8dp。
    val DockSearchIconGap = EtaSpacing.s
    val BrandBadgeSize = EtaDimens.badgeHeight
    val BrandIconSize = EtaDimens.iconSmall
    val NewChatIconSize = EtaDimens.iconSmallButton

    val WorkbenchCornerRadius = EtaSpacing.xxs * 11
    val WorkbenchRowMinHeight = EtaDimens.touchTarget
    // 图标按 20dp 视觉尺寸渲染，与侧栏标题基线对齐。
    val WorkbenchIconSize = EtaDimens.icon
    val WorkbenchRowHorizontalPadding = EtaSpacing.xxs * 8
    val WorkbenchIconGap = EtaSpacing.xxs * 6

    val FirstSectionTopPadding = EtaSpacing.xxs * 11
    val SectionTopPadding = EtaSpacing.xxs * 10
    val SectionBottomPadding = EtaSpacing.xxs * 3
    val RowMinHeight = EtaDimens.touchTarget
    val RowGap = EtaSpacing.xs
    val RowCornerRadius = EtaSpacing.xxs * 7
    val RowHorizontalPadding = EtaSpacing.xxs * 7
    // 选中行「更多」用 48dp 热区，与 48dp 行高同格，取消上下内边距以免把行顶高。
    val RowVerticalPadding = EtaDimens.zero
    val CharacterAvatarSize = EtaSpacing.xxs * 12
    val CharacterAvatarGap = EtaSpacing.xxs * 5
    val ActiveDotSize = EtaSpacing.xxs * 3
    val ActiveDotGap = EtaSpacing.xxs * 4
    val ActionIconSize = EtaSpacing.xxs * 10
    val EmptyVerticalPadding = EtaSpacing.xxs * 18
}

/**
 * 侧栏表面色：86% 半透明 card，配 [ConversationPanePanel] 的 Haze 层，跟首页的玻璃质感对齐。
 * 不能做实底——用户反馈侧栏是死板实底、和首页的模糊玻璃不搭。
 */
@Composable
internal fun conversationPaneContainerColor(): Color = Eta.colors.card.copy(alpha = 0.86f)

@Composable
internal fun conversationPaneCardColor(): Color = Eta.colors.muted

@Composable
internal fun conversationPaneEdgeBorderColor(): Color = Eta.colors.borderSubtle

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
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(ConversationPanelMetrics.BrandBadgeSize)
                .clip(CircleShape)
                .background(Eta.colors.primarySubtle, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = ConversationPaneIcons.BrandEta,
                contentDescription = null,
                modifier = Modifier.size(ConversationPanelMetrics.BrandIconSize),
                tint = Eta.colors.brandForeground,
            )
        }
        Spacer(Modifier.width(EtaSpacing.xxs * 5))
        EtaText(
            text = stringResource(R.string.app_name),
            style = Eta.typography.subtitle2,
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
                horizontalMargin = ConversationPanelMetrics.PaneHorizontalPadding,
                buttonGap = ConversationPanelMetrics.BottomDockGap,
                searchIconGap = ConversationPanelMetrics.DockSearchIconGap,
                searchBar = {
                    EtaSearchField(
                        state = searchState,
                        placeholder = placeholder,
                        modifier = Modifier.fillMaxWidth(),
                        onFocusChanged = { focused -> if (focused) setSearchExpanded(true) },
                    )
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
 * 搜索框与右侧权限/设置双图标共用一条 48dp 中线：
 * 收起态搜索框撑到图标组左侧 8dp（不再留空档），展开态图标组横向收拢+淡出、搜索框铺满整行。
 * 不能再用「固定宽度搜索框 + 图标浮在右侧」的旧布局：搜索框只有 158dp 宽、右边一大段空档。
 */
@Composable
private fun CoordinatedDockSearchLayout(
    searchExpanded: Boolean,
    horizontalMargin: Dp,
    buttonGap: Dp,
    searchIconGap: Dp,
    searchBar: @Composable () -> Unit,
    trailingButtons: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalMargin)
            .animateContentSize(animationSpec = EtaMotion.layout()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) { searchBar() }
        AnimatedVisibility(
            visible = !searchExpanded,
            enter = fadeIn(tween(EtaMotion.fast, easing = EtaMotion.easeOut)) +
                scaleIn(tween(EtaMotion.fast, easing = EtaMotion.easeOut), initialScale = 0.85f) +
                expandHorizontally(tween(EtaMotion.fast, easing = EtaMotion.easeOut)),
            exit = fadeOut(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn)) +
                scaleOut(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn), targetScale = 0.85f) +
                shrinkHorizontally(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn)),
        ) {
            Box(
                modifier = Modifier
                    .padding(start = searchIconGap)
                    .focusProperties { canFocus = !searchExpanded },
            ) {
                trailingButtons()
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
