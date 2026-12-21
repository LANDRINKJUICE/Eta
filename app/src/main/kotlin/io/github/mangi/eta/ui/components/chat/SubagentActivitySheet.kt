package io.github.mangi.eta.ui.components.chat
import androidx.compose.material.icons.rounded.ChevronRight
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaBottomSheet
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.agent.subagent.SubagentStepSnapshot
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.components.iconForTool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 聊天时间线中的 Subagent 节点行：保持内联极简与留白，点击呼出实时检视面板。
 */
@Composable
internal fun SubagentActivityRow(
    message: ToolActivityMessageUi,
    snapshot: SubagentActivitySnapshot,
    elapsedSeconds: Int?,
    modifier: Modifier = Modifier,
) {
    var showInspector by rememberSaveable(message.id) { mutableStateOf(false) }
    val running = message.status == ToolActivityStatusUi.Running
    val cancelled = !running && (
        snapshot.status == SubagentActivitySnapshot.STATUS_CANCELLED ||
            (
                message.status == ToolActivityStatusUi.Unknown &&
                    snapshot.status != SubagentActivitySnapshot.STATUS_COMPLETED &&
                    snapshot.status != SubagentActivitySnapshot.STATUS_FAILED
                )
        )
    val failed = !running && !cancelled && (
        message.status == ToolActivityStatusUi.Failed ||
            snapshot.status == SubagentActivitySnapshot.STATUS_FAILED
        )
    val typeLabel = snapshot.subagentType.ifBlank { "subagent" }
    val taskTitle = snapshot.description.ifBlank { message.argumentsSummary.ifBlank { "Subagent" } }
    val subtitle = when {
        running -> snapshot.currentAction.takeIf { it.isNotBlank() }
            ?: if (snapshot.toolStepCount > 0) {
                stringResource(R.string.subagent_steps_executed, snapshot.toolStepCount)
            } else {
                stringResource(R.string.subagent_status_running)
            }
        cancelled -> if (snapshot.toolStepCount > 0) {
            stringResource(R.string.subagent_stopped_with_tools, snapshot.toolStepCount)
        } else {
            stringResource(R.string.subagent_status_stopped)
        }
        failed -> snapshot.error?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: message.outcomeLine()
            ?: stringResource(R.string.subagent_status_incomplete)
        else -> when {
            snapshot.toolStepCount > 0 -> stringResource(R.string.subagent_completed_with_tools, snapshot.toolStepCount)
            else -> message.outcomeLine() ?: stringResource(R.string.subagent_status_completed)
        }
    }
    val rowShape = RoundedCornerShape(EtaSpacing.xxs * 5)
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    val rowScale = rememberEtaPressScale(rowPressed)
    val rowBackground = rememberEtaPressedColor(
        pressed = rowPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WorkRowHeight)
                .clip(rowShape)
                .clickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    role = Role.Button,
                ) { showInspector = true }
                .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
                .background(rowBackground, rowShape)
                .then(Modifier.etaFocusRing(rowFocused, rowShape))
                .padding(vertical = EtaSpacing.xxs * 3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SubagentTypeBadge(type = typeLabel, active = running)
                    Spacer(modifier = Modifier.width(EtaSpacing.xxs * 3))
                    ShimmerText(
                        text = taskTitle,
                        active = running,
                        style = Eta.typography.body2,
                        color = if (running) {
                            Eta.colors.foreground
                        } else {
                            Eta.colors.mutedForeground
                        },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (subtitle.isNotBlank()) {
                    EtaText(
                        text = subtitle,
                        style = Eta.typography.caption2,
                        color = if (failed && !running) {
                            Eta.colors.destructive
                        } else {
                            Eta.colors.mutedForeground.copy(alpha = 0.75f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = EtaSpacing.xxs * 1),
                    )
                }
            }
            if (elapsedSeconds != null && elapsedSeconds >= 3) {
                EtaText(
                    text = stringResource(R.string.tool_elapsed_seconds, elapsedSeconds),
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground.copy(alpha = 0.75f),
                    modifier = Modifier.padding(start = EtaSpacing.xxs * 4),
                )
            }
            EtaIcon(
                icon = Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.subagent_view_details),
                modifier = Modifier
                    .padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 4)
                    .size(EtaSpacing.xxs * 7),
                tint = Eta.colors.mutedForeground.copy(alpha = 0.6f),
            )
        }
    }

    EtaBottomSheet(
        show = showInspector,
        title = taskTitle,
        onDismissRequest = { showInspector = false },
    ) {
        SubagentInspectorContent(
            messageId = message.id,
            snapshot = snapshot,
            running = running,
            cancelled = cancelled,
            failed = failed,
            contentPadding = PaddingValues(),
        )
    }
}

@Composable
private fun SubagentTypeBadge(
    type: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (active) {
        Eta.colors.brandForeground.copy(alpha = 0.12f)
    } else {
        Eta.colors.muted
    }
    val contentColor = if (active) {
        Eta.colors.brandForeground
    } else {
        Eta.colors.mutedForeground
    }
    Box(
        modifier = modifier
            .clip(EtaShapes.large).background(color = containerColor)
            .padding(horizontal = EtaSpacing.xxs * 3, vertical = EtaSpacing.xxs * 1),
        contentAlignment = Alignment.Center,
    ) {
        EtaText(
            text = type,
            style = Eta.typography.caption2.copy(
                fontFamily = FontFamily.Monospace,
            ),
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun SubagentInspectorContent(
    messageId: String,
    snapshot: SubagentActivitySnapshot,
    running: Boolean,
    cancelled: Boolean,
    failed: Boolean,
    contentPadding: PaddingValues,
) {
    val density = LocalDensity.current
    val maxSheetHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.76f
    // 使用稳定 messageId 作 key，避免启动瞬间 subagentId 从空变为 sub_1 时重置展开状态。
    var promptExpanded by rememberSaveable(messageId) { mutableStateOf(false) }
    val pulse = rememberDrawPhasePulse(active = running)
    val promptInteraction = remember { MutableInteractionSource() }
    val promptPressed by promptInteraction.collectIsPressedAsState()
    val promptFocused by promptInteraction.collectIsFocusedAsState()
    val promptScale = rememberEtaPressScale(promptPressed)
    val promptBackground = rememberEtaPressedColor(
        pressed = promptPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxSheetHeight)
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .navigationBarsPadding()
            .padding(bottom = EtaSpacing.xxs * 12),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 8),
    ) {
        // 顶部状态与元信息横条：留白克制，只展示关键身份与实时状态
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
        ) {
            Box(
                modifier = Modifier
                    .size(EtaSpacing.xxs * 7 / 2)
                    .graphicsLayer { alpha = pulse?.value ?: 1f }
                    .clip(CircleShape)
                    .background(
                        when {
                            running -> Eta.colors.brandForeground
                            failed -> Eta.colors.destructive
                            cancelled -> Eta.colors.mutedForeground.copy(alpha = 0.55f)
                            else -> Eta.colors.success
                        },
                    ),
            )
            SubagentTypeBadge(type = snapshot.subagentType.ifBlank { "subagent" }, active = running)
            if (snapshot.subagentId.isNotBlank()) {
                EtaText(
                    text = snapshot.subagentId,
                    style = Eta.typography.caption2.copy(fontFamily = FontFamily.Monospace),
                    color = Eta.colors.mutedForeground.copy(alpha = 0.75f),
                )
            }
            if (snapshot.model.isNotBlank()) {
                EtaText(
                    text = "· ${snapshot.model}",
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        // 任务指令（Prompt）：浅色容器，长文本默认收起，点按展开
        if (snapshot.prompt.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.large).background(color = Eta.colors.muted)
                    .clickable(
                        interactionSource = promptInteraction,
                        indication = null,
                        role = Role.Button,
                    ) { promptExpanded = !promptExpanded }
                    .graphicsLayer { scaleX = promptScale; scaleY = promptScale }
                    .background(promptBackground, EtaShapes.large)
                    .then(Modifier.etaFocusRing(promptFocused, EtaShapes.large))
                    .padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 6),
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EtaText(
                        text = stringResource(
                            if (snapshot.resumed) R.string.subagent_prompt_resumed_label else R.string.subagent_prompt_label,
                        ),
                        style = Eta.typography.caption2,
                        color = Eta.colors.mutedForeground.copy(alpha = 0.7f),
                        modifier = Modifier.weight(1f),
                    )
                    ExpandChevron(
                        expanded = promptExpanded,
                        contentDescription = null,
                    )
                }
                EtaText(
                    text = snapshot.prompt,
                    style = Eta.typography.body2,
                    color = Eta.colors.mutedForeground,
                    maxLines = if (promptExpanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 内部执行时间线：沿用主聊天界面的 1dp 细线与圆点徽章
        if (snapshot.steps.isNotEmpty() || snapshot.omittedSteps > 0 || running) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (snapshot.omittedSteps > 0) {
                    EtaText(
                        text = stringResource(R.string.subagent_omitted_steps, snapshot.omittedSteps),
                        style = Eta.typography.caption2,
                        color = Eta.colors.mutedForeground.copy(alpha = 0.65f),
                        modifier = Modifier.padding(bottom = EtaSpacing.xxs * 4),
                    )
                }
                snapshot.steps.forEachIndexed { index, step ->
                    key(step.id) {
                        val isLastStep = index == snapshot.steps.lastIndex && !running
                        WorkTimelineNode(
                            icon = if (step.kind == SubagentStepSnapshot.KIND_THINKING) {
                                Icons.Rounded.Lightbulb
                            } else {
                                iconForTool(step.toolName)
                            },
                            tone = when (step.status) {
                                SubagentStepSnapshot.STATUS_RUNNING -> WorkNodeTone.Running
                                SubagentStepSnapshot.STATUS_FAILED -> WorkNodeTone.Failed
                                else -> WorkNodeTone.Done
                            },
                            isLast = isLastStep,
                            connectTop = index > 0,
                        ) {
                            SubagentStepRow(step = step)
                        }
                    }
                }
                if (running && snapshot.steps.none { it.status == SubagentStepSnapshot.STATUS_RUNNING }) {
                    WorkTimelineNode(
                        icon = Icons.Rounded.Lightbulb,
                        tone = WorkNodeTone.Running,
                        isLast = true,
                        connectTop = snapshot.steps.isNotEmpty(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = WorkRowHeight)
                                .padding(vertical = EtaSpacing.xxs * 3),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            ShimmerText(
                                text = snapshot.currentAction.ifBlank { stringResource(R.string.subagent_status_running) },
                                active = true,
                                style = Eta.typography.body2,
                                color = Eta.colors.foreground,
                            )
                        }
                    }
                }
            }
        }

        // 失败或停止提示
        if (failed) {
            val error = snapshot.error?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.subagent_status_incomplete)
            EtaText(
                text = error,
                style = Eta.typography.caption1,
                color = Eta.colors.destructive,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.large).background(color = Eta.colors.destructive.copy(alpha = 0.08f))
                    .padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 5),
            )
        } else if (cancelled) {
            EtaText(
                text = snapshot.error?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.subagent_status_stopped),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.large).background(color = Eta.colors.muted)
                    .padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 5),
            )
        }

        // 实时或最终汇报（Output）
        if (snapshot.output.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3)) {
                EtaText(
                    text = stringResource(
                        if (running) R.string.subagent_output_streaming_label else R.string.subagent_output_summary_label,
                    ),
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground.copy(alpha = 0.7f),
                )
                SelectionContainer {
                    EtaText(
                        text = snapshot.output,
                        style = Eta.typography.body2,
                        color = Eta.colors.foreground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(EtaShapes.large).background(color = Eta.colors.muted)
                            .padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 6),
                    )
                }
            }
        }

        // 轻量用量摘要：单行克制展示，不打断主时间线阅读
        snapshot.usage?.let { usage ->
            val usageParts = buildList {
                if (usage.inputTokens > 0) {
                    add(stringResource(R.string.subagent_usage_input, formatExactTokenCount(usage.inputTokens)))
                }
                if (usage.cachedTokens > 0) {
                    add(stringResource(R.string.subagent_usage_cached, formatExactTokenCount(usage.cachedTokens)))
                }
                if (usage.outputTokens > 0) {
                    add(stringResource(R.string.subagent_usage_output, formatExactTokenCount(usage.outputTokens)))
                }
                if (usage.llmMs > 0L) {
                    add(formatStatDuration(usage.llmMs))
                }
            }
            if (usageParts.isNotEmpty()) {
                EtaText(
                    text = usageParts.joinToString(" · "),
                    style = Eta.typography.caption2.copy(fontFamily = FontFamily.Monospace),
                    color = Eta.colors.mutedForeground.copy(alpha = 0.65f),
                )
            }
        }
    }
}

@Composable
private fun SubagentStepRow(
    step: SubagentStepSnapshot,
) {
    val hasDetail = step.detail.isNotBlank()
    var expanded by rememberSaveable(step.id) {
        mutableStateOf(step.kind == SubagentStepSnapshot.KIND_THINKING && step.status == SubagentStepSnapshot.STATUS_RUNNING)
    }
    val running = step.status == SubagentStepSnapshot.STATUS_RUNNING
    val failed = step.status == SubagentStepSnapshot.STATUS_FAILED
    val stepShape = RoundedCornerShape(EtaSpacing.xxs * 4)
    val stepInteraction = remember { MutableInteractionSource() }
    val stepPressed by stepInteraction.collectIsPressedAsState()
    val stepFocused by stepInteraction.collectIsFocusedAsState()
    // 没有 detail 的步骤不可展开，也就不要按压缩放。
    val stepScale = rememberEtaPressScale(stepPressed, enabled = hasDetail)
    val stepBackground = rememberEtaPressedColor(
        pressed = stepPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = hasDetail,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WorkRowHeight)
                .clip(stepShape)
                .then(
                    if (hasDetail) {
                        Modifier.clickable(
                            interactionSource = stepInteraction,
                            indication = null,
                            role = Role.Button,
                        ) { expanded = !expanded }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { scaleX = stepScale; scaleY = stepScale }
                .background(stepBackground, stepShape)
                .then(Modifier.etaFocusRing(stepFocused, stepShape))
                .padding(vertical = EtaSpacing.xxs * 5 / 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShimmerText(
                text = step.title.ifBlank { step.toolName.ifBlank { stringResource(R.string.subagent_step_fallback) } },
                active = running,
                style = Eta.typography.body2,
                color = when {
                    running -> Eta.colors.foreground
                    failed -> Eta.colors.destructive
                    else -> Eta.colors.mutedForeground
                },
                modifier = Modifier.weight(1f),
            )
            if (hasDetail) {
                ExpandChevron(
                    expanded = expanded,
                    contentDescription = null,
                    modifier = Modifier.padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 2),
                )
            }
        }
        AnimatedVisibility(
            visible = expanded && hasDetail,
            enter = ExpandDownEnter(),
            exit = CollapseUpExit(),
        ) {
            SelectionContainer {
                EtaText(
                    text = step.detail,
                    style = if (step.kind == SubagentStepSnapshot.KIND_TOOL) {
                        Eta.typography.caption2.copy(fontFamily = FontFamily.Monospace)
                    } else {
                        Eta.typography.caption2
                    },
                    color = Eta.colors.mutedForeground.copy(alpha = 0.85f),
                    maxLines = 16,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = EtaSpacing.xxs * 3)
                        .clip(EtaShapes.large).background(color = Eta.colors.muted)
                        .padding(horizontal = EtaSpacing.xxs * 6, vertical = EtaSpacing.xxs * 4),
                )
            }
        }
    }
}
