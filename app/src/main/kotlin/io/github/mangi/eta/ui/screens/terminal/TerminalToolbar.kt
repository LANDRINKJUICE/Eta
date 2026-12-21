package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import io.github.mangi.eta.ui.design.components.EtaDivider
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
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 工具栏是顶栏下的次级条：不再沿用 topBarHeight 52dp 的盒子，只留 48dp 触控高
                // 加 8dp 上下气息，和下面的块输出之间不再顶在一起。
                .heightIn(min = EtaDimens.touchTarget)
                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                .padding(vertical = EtaSpacing.xs),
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
        // 一条极细的分隔把工具栏和输出分开：之前两条内容同色无缝，第一行输出看着像工具栏的一部分。
        EtaDivider()
    }
}

@Composable
private fun EnvironmentSegments(
    options: List<TerminalEnvironment>,
    selected: TerminalEnvironment,
    onSelect: (TerminalEnvironment) -> Unit,
) {
    val trackColor = Eta.colors.muted
    // 轨道只画 34dp、48dp 由每项的触控盒子撑住：之前轨道铺满 48dp，和顶栏标题一样高，
    // 看着像第二条顶栏。上下各 7dp 是 (48 - 34) / 2，轨道居中不偏。
    Box(modifier = Modifier.height(EtaDimens.touchTarget)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val trackHeight = EnvironmentTrackHeight.toPx()
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(0f, (size.height - trackHeight) / 2f),
                        size = Size(size.width, trackHeight),
                        cornerRadius = CornerRadius(EtaShapes.medium.topStart.toPx(size, this)),
                    )
                },
        )
        Row(
            modifier = Modifier.padding(horizontal = EtaSpacing.xxs),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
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
    // 外层 48dp 是热区，内层 30dp 才是看得见的块：块的高宽都收到和右侧图标一个量级。
    Box(
        modifier = Modifier
            .height(EtaDimens.touchTarget)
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
                .padding(horizontal = EtaSpacing.m),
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

/** 分段块的内层视觉高度：32dp 一档的控件高度减 2，和 34dp 的轨道一起读作一枚轻控件。 */
private val EnvironmentSegmentHeight = EtaDimens.controlHeight - EtaSpacing.xxs

/** 轨道 = 分段块 + 上下各 2dp 的内衬（EtaTabs 同款轨道内边）。 */
private val EnvironmentTrackHeight = EnvironmentSegmentHeight + EtaSpacing.xxs * 2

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
        // 角标落在 18dp 图标框的右上角（原先贴在 48dp 热区外角，离图标 15dp，像一颗掉出来的点）：
        // x 用负值把 48dp 框的右缘收回到图标右缘附近。
        when {
            badge != null -> EtaBadge(
                text = badge,
                variant = EtaBadgeVariant.Default,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = EtaDimens.zero - EtaSpacing.m, y = EtaSpacing.xs),
            )
            dot -> Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = EtaDimens.zero - EtaSpacing.l, y = EtaSpacing.m)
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
