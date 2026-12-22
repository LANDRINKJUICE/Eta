package io.github.mangi.eta.ui.components.chat
import androidx.compose.material.icons.rounded.ChevronRight
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.components.iconForTool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 把连续的思考与工具调用收束为一条可展开的工作过程：折叠时只是一行摘要，展开后是
 * 左侧带连线的时间线。工作过程与正文同样不加卡片外壳，让最终回答保持视觉主角。
 */
@Composable
internal fun AgentWorkProcess(
    id: String,
    messages: List<AgentChatMessageUi>,
    assistantOverlay: Boolean = false,
    onOpenBrowser: () -> Unit,
    currentBrowserMessageId: String?,
    retainedStreamingStates: Map<String, StreamingMarkdownState>,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    val running = messages.any { message ->
        (message is ThinkingMessageUi && message.isStreaming) ||
            (message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Running)
    }
    val steps = remember(messages) { messages.toWorkSteps() }
    // null 表示自动模式；用户点过之后只认手动选择。
    var manualExpanded by rememberSaveable(id) { mutableStateOf<Boolean?>(null) }
    val onExpandItem = LocalOnChatItemExpand.current

    // 以“是否仍是本轮末尾的工作过程”判定收起，而不是 running：思考结束到工具开始之间
    // running 会短暂为 false，按它收起会造成反复开合。展开态在组合期同步推导，与正文
    // 条目插入落在同一帧，不经 LaunchedEffect 晚一帧收起。语音浮层空间有限，自动模式不展开。
    val bodyVisible = manualExpanded ?: (active && !assistantOverlay)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (assistantOverlay) EtaSpacing.xxs * 8 else EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 1),
    ) {
        AgentWorkHeader(
            messages = messages,
            working = active || running,
            expanded = bodyVisible,
            onClick = {
                val nextExpanded = !bodyVisible
                if (nextExpanded) onExpandItem()
                manualExpanded = nextExpanded
            },
        )
        AnimatedVisibility(
            visible = bodyVisible,
            enter = ExpandDownEnter(),
            exit = CollapseUpExit(),
        ) {
            Column(modifier = Modifier.padding(bottom = EtaSpacing.xxs * 3)) {
                steps.forEachIndexed { index, step ->
                    key(step.key) {
                        AgentWorkStepNode(
                            step = step,
                            isLast = index == steps.lastIndex,
                            onOpenBrowser = onOpenBrowser,
                            currentBrowserMessageId = currentBrowserMessageId,
                            retainedStreamingStates = retainedStreamingStates,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentWorkHeader(
    messages: List<AgentChatMessageUi>,
    working: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val runningTool = messages.lastOrNull { message ->
        message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Running
    } as? ToolActivityMessageUi
    val summary = remember(messages) { messages.workSummary() }
    val text = when {
        runningTool != null -> pluralStringResource(
            R.plurals.work_processing_step,
            summary.toolCount,
            summary.toolCount,
        ) + " · " + runningTool.argumentsSummary.ifBlank { toolDisplayName(runningTool.toolName) }
        working -> stringResource(R.string.work_analyzing)
        else -> workSummaryText(summary)
    }
    val colors = Eta.colors
    val isDark = colors.card.luminance() < 0.5f
    val mutedInk = colors.foreground.copy(alpha = if (isDark) 0.56f else 0.52f)
    val iconInk = colors.foreground.copy(alpha = if (isDark) 0.50f else 0.45f)
    val headerShape = RoundedCornerShape(EtaSpacing.xxs * 4)
    val headerInteraction = remember { MutableInteractionSource() }
    val headerPressed by headerInteraction.collectIsPressedAsState()
    val headerFocused by headerInteraction.collectIsFocusedAsState()
    val headerScale = rememberEtaPressScale(headerPressed)
    val headerBackground = rememberEtaPressedColor(
        pressed = headerPressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = WorkRowHeight)
            .clickable(
                interactionSource = headerInteraction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 缩放/底色/焦点环放到内层节点：外层 clickable 的命中区不缩。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WorkRowHeight)
                .graphicsLayer { scaleX = headerScale; scaleY = headerScale }
                .clip(headerShape)
                .background(headerBackground, headerShape)
                .then(Modifier.etaFocusRing(headerFocused, headerShape)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(WorkGutterWidth), contentAlignment = Alignment.Center) {
                EtaIcon(
                    icon = when {
                        runningTool != null -> iconForTool(runningTool.toolName)
                        working -> Icons.Rounded.Lightbulb
                        else -> Icons.Rounded.Checklist
                    },
                    contentDescription = null,
                    modifier = Modifier.size(EtaSpacing.m + EtaDimens.border * 1.5f),
                    tint = if (working) colors.primary else iconInk,
                )
            }
            Spacer(modifier = Modifier.width(WorkGutterGap))
            ShimmerText(
                text = text,
                active = working,
                style = Eta.typography.body2.copy(fontSize = Eta.typography.body1.fontSize),
                color = mutedInk,
                modifier = Modifier.weight(1f, fill = false),
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.work_collapse else R.string.work_expand,
                ),
                modifier = Modifier.padding(start = EtaSpacing.xxs * 2, end = EtaSpacing.xxs * 2),
            )
        }
    }
}

@Composable
private fun workSummaryText(summary: AgentWorkSummary): String {
    val parts = buildList {
        if (summary.thinkingCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_thinking, summary.thinkingCount, summary.thinkingCount))
        }
        if (summary.toolCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_tools, summary.toolCount, summary.toolCount))
        }
        if (summary.failedCount > 0) {
            add(pluralStringResource(R.plurals.work_summary_failed, summary.failedCount, summary.failedCount))
        }
    }
    return parts.joinToString(" · ").ifEmpty { stringResource(R.string.work_completed) }
}

@Composable
private fun AgentWorkStepNode(
    step: AgentWorkStep,
    isLast: Boolean,
    onOpenBrowser: () -> Unit,
    currentBrowserMessageId: String?,
    retainedStreamingStates: Map<String, StreamingMarkdownState>,
) {
    when (step) {
        is AgentWorkStep.ToolGroup -> WorkTimelineNode(
            icon = iconForTool(step.toolName),
            tone = when {
                step.running -> WorkNodeTone.Running
                step.failedCount > 0 -> WorkNodeTone.Failed
                else -> WorkNodeTone.Done
            },
            isLast = isLast,
        ) {
            ToolGroupRow(group = step, onOpenBrowser = onOpenBrowser)
        }

        is AgentWorkStep.Single -> when (val message = step.message) {
            is ToolActivityMessageUi -> WorkTimelineNode(
                icon = iconForTool(message.toolName),
                tone = message.status.nodeTone(),
                isLast = isLast,
            ) {
                ToolActivityRow(
                    message = message,
                    onOpenBrowser = onOpenBrowser,
                    showBrowserShortcut = message.id == currentBrowserMessageId,
                )
            }

            is ThinkingMessageUi -> WorkTimelineNode(
                icon = Icons.Rounded.Lightbulb,
                tone = if (message.isStreaming) WorkNodeTone.Running else WorkNodeTone.Done,
                isLast = isLast,
            ) {
                ThinkingRow(
                    message = message,
                    retainedStreamingState = retainedStreamingStates[message.id],
                    compact = true,
                )
            }

            is ToolSummaryMessageUi -> WorkTimelineNode(
                icon = Icons.Rounded.Build,
                tone = WorkNodeTone.Done,
                isLast = isLast,
            ) {
                ChatMessageItem(
                    message = message,
                    onSuggestionClick = {},
                    onRunTraceClick = {},
                    onOpenBrowser = onOpenBrowser,
                    showBrowserShortcut = false,
                    compact = true,
                )
            }

            else -> Unit
        }
    }
}

internal enum class WorkNodeTone { Running, Done, Failed }

internal fun ToolActivityStatusUi.nodeTone(): WorkNodeTone = when (this) {
    ToolActivityStatusUi.Running -> WorkNodeTone.Running
    ToolActivityStatusUi.Failed -> WorkNodeTone.Failed
    ToolActivityStatusUi.Success, ToolActivityStatusUi.Unknown -> WorkNodeTone.Done
}

/**
 * 时间线节点：左侧固定宽度的槽位放轻量状态图标，细导引线在绘制阶段画出，不参与测量。
 * 已完成节点去掉灰底圆球外壳以降低视觉噪音；仅运行或失败态保留柔和光晕。
 */
@Composable
internal fun WorkTimelineNode(
    icon: ImageVector,
    tone: WorkNodeTone,
    isLast: Boolean,
    connectTop: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = Eta.colors
    val isDark = colors.card.luminance() < 0.5f
    val lineColor = colors.foreground.copy(alpha = if (isDark) 0.12f else 0.085f)
    val hasHalo = tone != WorkNodeTone.Done
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = WorkGutterWidth.toPx() / 2f
                val stroke = EtaDimens.border.toPx()
                val visualSize = (if (hasHalo) WorkNodeHaloSize else WorkDoneIconSize).toPx()
                val gap = (if (hasHalo) EtaSpacing.xxs + EtaDimens.border / 2f else EtaSpacing.xs - EtaDimens.border / 2f).toPx()
                val nodeTop = (WorkRowHeight.toPx() - visualSize) / 2f
                val nodeBottom = nodeTop + visualSize
                if (connectTop && nodeTop - gap > 0f) {
                    drawLine(
                        color = lineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, nodeTop - gap),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
                if (!isLast && size.height > nodeBottom + gap) {
                    drawLine(
                        color = lineColor,
                        start = Offset(x, nodeBottom + gap),
                        end = Offset(x, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            },
    ) {
        Box(
            modifier = Modifier
                .width(WorkGutterWidth)
                .height(WorkRowHeight),
            contentAlignment = Alignment.Center,
        ) {
            WorkNodeBadge(icon = icon, tone = tone, isDark = isDark)
        }
        Spacer(modifier = Modifier.width(WorkGutterGap))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun WorkNodeBadge(icon: ImageVector, tone: WorkNodeTone, isDark: Boolean) {
    val colors = Eta.colors
    val pulse = rememberDrawPhasePulse(active = tone == WorkNodeTone.Running)
    when (tone) {
        WorkNodeTone.Running -> Box(
            modifier = Modifier
                .size(WorkNodeHaloSize)
                .graphicsLayer { alpha = pulse?.value ?: 1f }
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(EtaSpacing.xxs * 6),
                tint = colors.primary,
            )
        }
        WorkNodeTone.Failed -> Box(
            modifier = Modifier
                .size(WorkNodeHaloSize)
                .clip(CircleShape)
                .background(Eta.colors.destructive.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(EtaSpacing.xxs * 6),
                tint = Eta.colors.destructive,
            )
        }
        WorkNodeTone.Done -> EtaIcon(
            icon = icon,
            contentDescription = null,
            modifier = Modifier.size(WorkDoneIconSize),
            tint = colors.foreground.copy(alpha = if (isDark) 0.46f else 0.40f),
        )
    }
}

/** 呼吸动画只返回 State，由调用方在 graphicsLayer 中读取，帧间不触发重组。 */
@Composable
internal fun rememberDrawPhasePulse(active: Boolean): State<Float>? {
    if (!active) return null
    if (!rememberEtaMotionEnabled()) return null
    val transition = rememberInfiniteTransition(label = "work_node_pulse")
    return transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "work_node_pulse_alpha",
    )
}

/**
 * 进行中的标题用一道扫过的高光提示“正在发生”。高光在绘制阶段以 SrcAtop 叠在字形上，
 * 动画只使绘制失效；离屏层限定在这一行文字范围内。
 */
@Composable
internal fun ShimmerText(
    text: String,
    active: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberEtaMotionEnabled()
    val shimmerModifier = if (active && motionEnabled) {
        val highlight = Eta.colors.foreground
        val transition = rememberInfiniteTransition(label = "work_shimmer")
        val progress = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1_600, easing = LinearEasing),
            ),
            label = "work_shimmer_progress",
        )
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val band = maxOf(size.width * 0.35f, (EtaSpacing.xxs * 36).toPx())
                val shimmerBrush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, highlight, Color.Transparent),
                    startX = 0f,
                    endX = band * 2f,
                )
                onDrawWithContent {
                    drawContent()
                    val center = -band + (size.width + band * 2f) * progress.value
                    drawRect(
                        brush = shimmerBrush,
                        topLeft = Offset(center - band, 0f),
                        size = Size(band * 2f, size.height),
                        blendMode = BlendMode.SrcAtop,
                    )
                }
            }
    } else {
        Modifier
    }
    EtaText(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.then(shimmerModifier),
    )
}

@Composable
internal fun ExpandChevron(
    expanded: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = EtaMotion.snappy(),
        label = "expand_chevron",
    )
    EtaIcon(
        icon = Icons.Rounded.ChevronRight,
        contentDescription = contentDescription,
        modifier = modifier
            .size(EtaSpacing.xxs * 13 / 2)
            .graphicsLayer { rotationZ = rotation },
        tint = Eta.colors.mutedForeground.copy(alpha = 0.5f),
    )
}

/** 时间线标题行与节点槽位共用的几何尺寸，保证图标中心与首行文字中线对齐。 */
internal val WorkRowHeight: Dp = EtaSpacing.xxs * 15
internal val WorkGutterWidth: Dp = EtaSpacing.xxs * 9
internal val WorkGutterGap: Dp = EtaSpacing.xxs * 4
private val WorkNodeHaloSize: Dp = EtaSpacing.xxs * 9
private val WorkDoneIconSize: Dp = EtaSpacing.m + EtaDimens.border + EtaDimens.border / 2f

/**
 * 用户点击展开列表中的折叠项（工作过程、思考或工具详情）时触发，
 * 让聊天列表立即释放底部自动跟底，避免展开块被拉到底部而向上顶飞。
 */
internal val LocalOnChatItemExpand = staticCompositionLocalOf<() -> Unit> { {} }

// 顶层 val 里调不到 @Composable 的 etaMotionMs，改成组合期函数，跟随系统动画缩放。
@Composable
internal fun ExpandDownEnter(): EnterTransition = fadeIn(
    tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut),
) + expandVertically(
    animationSpec = EtaMotion.settle(),
    expandFrom = Alignment.Top,
)

@Composable
internal fun CollapseUpExit(): ExitTransition = fadeOut(
    tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeIn),
) + shrinkVertically(
    animationSpec = EtaMotion.settle(),
    shrinkTowards = Alignment.Top,
)
