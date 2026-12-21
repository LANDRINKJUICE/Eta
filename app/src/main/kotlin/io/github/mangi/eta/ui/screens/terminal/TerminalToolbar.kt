package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.ui.state.displayName
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

/** 终端两种视图互相切换的目标；工具栏只显示目标模式的图标，避免文字按钮挤占空间。 */
internal enum class TerminalModeTarget { CONSOLE, BLOCKS }

/**
 * 块式终端与控制台共用的工具栏：左侧环境分段切换，右侧会话、守护任务与视图切换图标。
 * 页面标题与返回由应用壳层持有，这里不重复标题。
 */
@Composable
internal fun TerminalToolbar(
    environment: TerminalEnvironment,
    linuxEnvironment: TerminalEnvironment,
    onSwitchEnvironment: (TerminalEnvironment) -> Unit,
    sessionCount: Int,
    daemonRunning: Boolean,
    onOpenSessions: () -> Unit,
    onOpenTasks: () -> Unit,
    modeTarget: TerminalModeTarget?,
    onSwitchMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(EtaDimens.topBarHeight)
            // 与上方顶栏标题同一条 16dp 页网格；原来 12dp 比标题多缩进 4dp。
            .padding(horizontal = EtaDimens.pageHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnvironmentSegments(
            options = listOf(linuxEnvironment, TerminalEnvironment.ANDROID),
            selected = environment,
            onSelect = onSwitchEnvironment,
        )
        Spacer(modifier = Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarIcon(
                icon = Icons.Rounded.Layers,
                contentDescription = stringResource(R.string.terminal_sessions),
                badge = sessionCount.takeIf { it > 1 }?.toString(),
                onClick = onOpenSessions,
            )
            ToolbarIcon(
                icon = Icons.Rounded.Insights,
                contentDescription = stringResource(R.string.terminal_daemon_tasks),
                dot = daemonRunning,
                onClick = onOpenTasks,
            )
            if (modeTarget != null) {
                ToolbarIcon(
                    icon = if (modeTarget == TerminalModeTarget.CONSOLE) Icons.Rounded.Terminal else Icons.Rounded.ViewAgenda,
                    contentDescription = stringResource(
                        if (modeTarget == TerminalModeTarget.CONSOLE) R.string.terminal_console_mode else R.string.terminal_block_mode,
                    ),
                    onClick = onSwitchMode,
                )
            }
        }
    }
}

@Composable
private fun EnvironmentSegments(
    options: List<TerminalEnvironment>,
    selected: TerminalEnvironment,
    onSelect: (TerminalEnvironment) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(EtaShapes.large)
            .background(Eta.colors.secondary)
            // 只留左右 3dp 轨道内边：上下再留会把 48dp 热区撑成 54dp 的大块，顶满整条工具栏。
            .padding(horizontal = EtaDimens.border * 3),
        horizontalArrangement = Arrangement.spacedBy(EtaDimens.border),
    ) {
        // 抽成独立 composable：在 forEach lambda 里调 remember 会按迭代位置分配槽位。
        options.forEach { option ->
            EnvironmentSegment(
                option = option,
                selected = option == selected,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun EnvironmentSegment(
    option: TerminalEnvironment,
    selected: Boolean,
    onSelect: (TerminalEnvironment) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = if (selected) Eta.colors.card else Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    val scale = rememberEtaPressScale(pressed)
    // 外层保留 48dp 整块热区，内层视觉只有 40dp：之前整个分段块 54dp 高，
    // 在 52dp 的工具栏里顶到上下边，和旁边的图标也不在一个视觉高度上。
    Box(
        modifier = Modifier
            .heightIn(min = EtaDimens.touchTarget)
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = { onSelect(option) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(EnvironmentSegmentHeight)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.medium)
                .background(background)
                // 左右留白 12 → 10：这组分段控件比右侧三个图标宽出一倍还多，缩一档才不抢戏。
                .padding(horizontal = EtaSpacing.s + EtaSpacing.xxs),
            contentAlignment = Alignment.Center,
        ) {
            EtaText(
                text = option.displayName,
                style = if (selected) Eta.typography.body1Strong else Eta.typography.body1,
                color = if (selected) Eta.colors.foreground else Eta.colors.mutedForeground,
            )
        }
    }
}

/** 分段块的内层视觉高度：比 48dp 热区矮一档，紧凑且不破触控下限。 */
private val EnvironmentSegmentHeight = EtaDimens.controlHeight + EtaSpacing.s

@Composable
private fun ToolbarIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    badge: String? = null,
    dot: Boolean = false,
) {
    Box {
        EtaIconButton(
            icon = icon,
            contentDescription = contentDescription,
            onClick = onClick,
        )
        when {
            badge != null -> EtaBadge(
                text = badge,
                variant = EtaBadgeVariant.Default,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = EtaSpacing.xxs, y = EtaDimens.zero - EtaDimens.border),
            )
            dot -> Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = EtaSpacing.xxs, y = EtaDimens.zero - EtaDimens.border)
                    .size(EtaDimens.border + EtaSpacing.sm)
                    .background(StatusSuccess, CircleShape),
            )
        }
    }
}

/** 行内状态圆点：运行中为成功色，空闲为次要色，已退出为错误色。 */
@Composable
internal fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(EtaDimens.border + EtaSpacing.sm)
            .background(color, CircleShape),
    )
}

/** 列表行尾的紧凑图标操作。 */
@Composable
internal fun RowIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = Eta.colors.mutedForeground,
) {
    Box(
        modifier = Modifier
            .size(EtaDimens.touchTarget)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        EtaIcon(
            icon = icon,
            contentDescription = contentDescription,
            tint = tint,
            size = EtaDimens.iconSmallButton,
        )
    }
}
