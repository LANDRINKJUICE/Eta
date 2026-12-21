package io.github.mangi.eta.ui.components.chat
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Image
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.browser.BrowserSessionSnapshot
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.LocalAgentBrowserSession
import io.github.mangi.eta.ui.components.iconForTool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 工作过程之外单独出现的工具条目（例如旧会话或语音浮层），沿用时间线节点外观。
 */
@Composable
internal fun ToolActivityInline(
    message: ToolActivityMessageUi,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact) {
        ToolActivityRow(message, onOpenBrowser, showBrowserShortcut, modifier)
        return
    }
    Box(modifier = modifier.padding(horizontal = EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 1)) {
        WorkTimelineNode(
            icon = iconForTool(message.toolName),
            tone = message.status.nodeTone(),
            isLast = true,
            connectTop = false,
        ) {
            ToolActivityRow(message, onOpenBrowser, showBrowserShortcut)
        }
    }
}

/**
 * 工具的折叠形态是两行：做了什么，以及一行结论。命令、完整结果和浏览器预览只在展开后
 * 组合，长会话中成百上千个工具行保持轻量。
 */
@Composable
internal fun ToolActivityRow(
    message: ToolActivityMessageUi,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    val running = message.status == ToolActivityStatusUi.Running
    val elapsedSeconds = rememberRunningSeconds(message.id, running)
    if (message.toolName == AgentSubagentToolCatalog.TOOL_NAME) {
        val snapshot = remember(message.command, message.argumentsSummary, message.resultSummary, message.status) {
            SubagentActivitySnapshot.decode(message.command) ?: SubagentActivitySnapshot(
                subagentType = message.argumentsSummary.substringBefore(" · ").ifBlank { "subagent" },
                description = message.argumentsSummary.substringAfter(" · ", message.argumentsSummary),
                status = when (message.status) {
                    ToolActivityStatusUi.Running -> SubagentActivitySnapshot.STATUS_RUNNING
                    ToolActivityStatusUi.Failed -> SubagentActivitySnapshot.STATUS_FAILED
                    ToolActivityStatusUi.Unknown -> SubagentActivitySnapshot.STATUS_CANCELLED
                    ToolActivityStatusUi.Success -> SubagentActivitySnapshot.STATUS_COMPLETED
                },
                output = message.resultSummary.orEmpty(),
            )
        }
        SubagentActivityRow(
            message = message,
            snapshot = snapshot,
            elapsedSeconds = elapsedSeconds,
            modifier = modifier,
        )
        return
    }
    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    val onExpandItem = LocalOnChatItemExpand.current
    // 只有「当前浏览器」条目订阅实时会话快照，避免每个工具行都跟随快照重组。
    val browser = LocalAgentBrowserSession.current
    val browserSnapshot = if (showBrowserShortcut && browser != null) {
        browser.snapshots.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val failed = message.status == ToolActivityStatusUi.Failed
    val title = message.argumentsSummary.ifBlank { toolDisplayName(message.toolName) }
    val outcome = remember(message.status, message.resultSummary) { message.outcomeLine() }
    val browserLine = browserSnapshot?.let { snapshot ->
        when {
            snapshot.isLoading -> stringResource(R.string.tool_browser_loading, snapshot.progress)
            snapshot.host.isNotBlank() && snapshot.title.isNotBlank() -> "${snapshot.host} · ${snapshot.title}"
            snapshot.host.isNotBlank() -> snapshot.host
            else -> null
        }
    }
    val subtitle = browserLine ?: outcome
    // 结果只有一行且已作为结论显示时，展开不会带来新信息，不提供展开入口。
    val resultDetail = message.resultSummary?.trim()?.takeIf { it.isNotEmpty() && it != outcome }
    val hasDetail = !message.command.isNullOrBlank() ||
        resultDetail != null ||
        showBrowserShortcut
    val rowShape = RoundedCornerShape(EtaSpacing.xxs * 5)
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    // 没有展开详情时不给按压反馈：行不可点，缩一下会像是点了没反应。
    val rowScale = rememberEtaPressScale(rowPressed, enabled = hasDetail)
    val rowBackground = rememberEtaPressedColor(
        pressed = rowPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = hasDetail,
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WorkRowHeight)
                .clip(rowShape)
                .then(
                    if (hasDetail) {
                        Modifier.clickable(
                            interactionSource = rowInteraction,
                            indication = null,
                            role = Role.Button,
                        ) {
                            val nextExpanded = !expanded
                            if (nextExpanded) onExpandItem()
                            expanded = nextExpanded
                        }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
                .background(rowBackground, rowShape)
                .then(Modifier.etaFocusRing(rowFocused, rowShape))
                .padding(vertical = EtaSpacing.xxs * 3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (showTitle) {
                    val dark = Eta.colors.card.luminance() < 0.5f
                    ShimmerText(
                        text = title,
                        active = running,
                        style = Eta.typography.body2.copy(fontSize = Eta.typography.body1.fontSize),
                        color = if (running) {
                            Eta.colors.foreground
                        } else {
                            Eta.colors.foreground.copy(alpha = if (dark) 0.56f else 0.52f)
                        },
                    )
                }
                if (subtitle != null) {
                    EtaText(
                        text = subtitle,
                        style = if (message.isTerminalTool() && browserLine == null) {
                            Eta.typography.caption2.copy(fontFamily = EtaMonospace)
                        } else {
                            Eta.typography.caption2
                        },
                        color = if (failed) {
                            Eta.colors.destructive
                        } else {
                            Eta.colors.mutedForeground.copy(alpha = 0.72f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = if (showTitle) EtaDimens.border else EtaDimens.zero),
                    )
                }
            }
            if (elapsedSeconds != null && elapsedSeconds >= RUNNING_TIMER_THRESHOLD_SECONDS) {
                EtaText(
                    text = stringResource(R.string.tool_elapsed_seconds, elapsedSeconds),
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground.copy(alpha = 0.72f),
                    modifier = Modifier.padding(start = EtaSpacing.xxs * 4),
                )
            }
            if (hasDetail) {
                ExpandChevron(
                    expanded = expanded,
                    contentDescription = stringResource(
                        if (expanded) R.string.tool_details_collapse else R.string.tool_details_expand,
                    ),
                    modifier = Modifier.padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 2),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = ExpandDownEnter(),
            exit = CollapseUpExit(),
        ) {
            ToolActivityDetail(
                message = message,
                browserSnapshot = browserSnapshot,
                showBrowserShortcut = showBrowserShortcut,
                onOpenBrowser = onOpenBrowser,
            )
        }
    }
}

/**
 * 连续调用同一工具的分组：标题汇总次数，展开后每次调用只占一行，失败的调用仍可单独展开。
 */
@Composable
internal fun ToolGroupRow(
    group: AgentWorkStep.ToolGroup,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(group.key) { mutableStateOf(false) }
    val onExpandItem = LocalOnChatItemExpand.current
    val running = group.running
    val latest = group.calls.last()
    val title = toolDisplayName(group.toolName) + " · " +
        pluralStringResource(R.plurals.tool_group_calls, group.calls.size, group.calls.size)
    val subtitle = when {
        running -> latest.argumentsSummary.takeIf(String::isNotBlank)
        group.failedCount > 0 -> pluralStringResource(
            R.plurals.work_summary_failed,
            group.failedCount,
            group.failedCount,
        )
        else -> null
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
                ) {
                    val nextExpanded = !expanded
                    if (nextExpanded) onExpandItem()
                    expanded = nextExpanded
                }
                .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
                .background(rowBackground, rowShape)
                .then(Modifier.etaFocusRing(rowFocused, rowShape))
                .padding(vertical = EtaSpacing.xxs * 3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val dark = Eta.colors.card.luminance() < 0.5f
                ShimmerText(
                    text = title,
                    active = running,
                    style = Eta.typography.body2.copy(fontSize = Eta.typography.body1.fontSize),
                    color = if (running) {
                        Eta.colors.foreground
                    } else {
                        Eta.colors.foreground.copy(alpha = if (dark) 0.56f else 0.52f)
                    },
                )
                if (subtitle != null) {
                    EtaText(
                        text = subtitle,
                        style = Eta.typography.caption2,
                        color = if (!running && group.failedCount > 0) {
                            Eta.colors.destructive
                        } else {
                            Eta.colors.mutedForeground.copy(alpha = 0.72f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = EtaDimens.border),
                    )
                }
            }
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.tool_details_collapse else R.string.tool_details_expand,
                ),
                modifier = Modifier.padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 2),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = ExpandDownEnter(),
            exit = CollapseUpExit(),
        ) {
            Column(modifier = Modifier.padding(bottom = EtaSpacing.xxs * 2)) {
                group.calls.forEach { call ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .padding(top = EtaSpacing.xxs * 13 / 2, end = EtaSpacing.xxs * 4)
                                .size(EtaSpacing.xxs * 5 / 2)
                                .clip(CircleShape)
                                .background(call.status.dotColor()),
                        )
                        ToolActivityRow(
                            message = call,
                            onOpenBrowser = onOpenBrowser,
                            showBrowserShortcut = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolActivityDetail(
    message: ToolActivityMessageUi,
    browserSnapshot: BrowserSessionSnapshot?,
    showBrowserShortcut: Boolean,
    onOpenBrowser: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = EtaSpacing.xxs * 1, bottom = EtaSpacing.xxs * 4, end = EtaSpacing.xxs * 2),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
    ) {
        if (!message.command.isNullOrBlank()) {
            ToolCommandBlock(command = message.command, context = message.argumentsSummary)
        }
        val result = message.resultSummary?.takeIf(String::isNotBlank)
        if (result != null) {
            SelectionContainer {
                EtaText(
                    text = result,
                    style = if (message.isTerminalTool()) {
                        Eta.typography.caption2.copy(fontFamily = EtaMonospace)
                    } else {
                        Eta.typography.caption2
                    },
                    color = Eta.colors.mutedForeground,
                    maxLines = MAX_RESULT_LINES,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(EtaShapes.large).background(color = Eta.colors.muted)
                        .padding(horizontal = EtaSpacing.xxs * 6, vertical = EtaSpacing.xxs * 5),
                )
            }
        }
        if (showBrowserShortcut) {
            browserSnapshot?.takeIf { it.available }?.let { snapshot ->
                BrowserPagePreview(snapshot = snapshot)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                EtaTextButton(
                    text = stringResource(R.string.ui_open_current_browser_58358e),
                    onClick = onOpenBrowser,
                    textStyle = Eta.typography.body2,
                )
            }
        }
    }
}

/**
 * 运行计时只在工具执行中组合，每秒仅使这一小段文字重组。起点按条目身份保存，
 * 滚出视口再回来时继续计时；它是界面侧的近似值，不写入归档。
 */
@Composable
private fun rememberRunningSeconds(id: String, running: Boolean): Int? {
    val startedAt = rememberSaveable(id) { SystemClock.elapsedRealtime() }
    var seconds by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, startedAt, running) {
        if (!running) return@LaunchedEffect
        while (true) {
            seconds = ((SystemClock.elapsedRealtime() - startedAt) / 1_000).toInt()
            delay(1_000)
        }
    }
    return if (running) seconds else null
}

private fun ToolActivityMessageUi.isTerminalTool(): Boolean =
    toolName in setOf("terminal", "terminal_job", "terminal_daemon", "run_command")

@Composable
private fun ToolActivityStatusUi.dotColor() = when (this) {
    ToolActivityStatusUi.Running -> Eta.colors.brandForeground
    ToolActivityStatusUi.Success -> Eta.colors.mutedForeground.copy(alpha = 0.45f)
    ToolActivityStatusUi.Failed -> Eta.colors.destructive
    ToolActivityStatusUi.Unknown -> Eta.colors.mutedForeground.copy(alpha = 0.45f)
}

private const val RUNNING_TIMER_THRESHOLD_SECONDS = 3
private const val MAX_RESULT_LINES = 12

/**
 * 浏览器工具的实时页面预览：迷你地址条 + 当前视口截图。
 *
 * 截图只在页面加载中或内容稳定后的低频节拍刷新；组合销毁即停止，
 * 不做后台轮询。截图不可用时退化为图标占位。
 */
@Composable
private fun BrowserPagePreview(
    snapshot: BrowserSessionSnapshot,
    modifier: Modifier = Modifier,
) {
    val browser = LocalAgentBrowserSession.current
    var preview by remember(snapshot.url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(browser, snapshot.url, snapshot.isLoading) {
        if (browser == null) return@LaunchedEffect
        while (true) {
            val image = withContext(Dispatchers.IO) {
                browser.capturePreview()?.let { decodeDataUrlBitmap(it.dataUrl) }
            }
            if (image != null) preview = image
            delay(if (snapshot.isLoading) 1_200L else 4_000L)
        }
    }
    if (browser == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EtaShapes.large).background(color = Eta.colors.muted),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = EtaSpacing.xxs * 5, vertical = EtaSpacing.xxs * 3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(EtaSpacing.xxs * 3)
                    .clip(CircleShape)
                    .background(if (snapshot.isLoading) Eta.colors.brandForeground else Eta.colors.success),
            )
            Spacer(modifier = Modifier.width(EtaSpacing.xxs * 3))
            EtaText(
                text = snapshot.host.ifBlank { snapshot.displayUrl },
                style = Eta.typography.caption2,
                color = Eta.colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val image = preview
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = stringResource(R.string.tool_browser_preview),
                modifier = Modifier.fillMaxWidth(),
                contentScale = ContentScale.FillWidth,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EtaSpacing.xxs * 32),
                contentAlignment = Alignment.Center,
            ) {
                EtaIcon(
                    icon = Icons.Rounded.Language,
                    contentDescription = null,
                    modifier = Modifier.size(EtaSpacing.xxs * 10),
                    tint = Eta.colors.border,
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = EtaSpacing.xxs * 5, vertical = EtaSpacing.xxs * 4)) {
            if (snapshot.title.isNotBlank()) {
                EtaText(
                    text = snapshot.title,
                    style = Eta.typography.body2,
                    color = Eta.colors.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (snapshot.displayUrl.isNotBlank()) {
                EtaText(
                    text = snapshot.displayUrl,
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToolCommandBlock(
    command: String,
    context: String,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(command) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EtaShapes.large).background(color = Eta.colors.card)
            .border(width = EtaDimens.border / 2f, color = Eta.colors.border.copy(alpha = 0.5f), EtaShapes.large),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = EtaSpacing.xxs * 6, end = EtaSpacing.xxs * 1, top = EtaSpacing.xxs * 1, bottom = EtaSpacing.xxs * 1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaText(
                text = context.ifBlank { stringResource(R.string.shell_command) },
                style = Eta.typography.caption2,
                color = Eta.colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            EtaIconButton(
                icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = stringResource(
                    if (copied) R.string.copy_copied else R.string.copy_command,
                ),
                onClick = {
                    @Suppress("DEPRECATION")
                    clipboardManager.setText(AnnotatedString(command))
                    copied = true
                },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.xxs * 6)
                .height(EtaDimens.border / 2f)
                .background(Eta.colors.border.copy(alpha = 0.45f)),
        )
        SelectionContainer {
            EtaText(
                text = command,
                style = Eta.typography.caption2.copy(fontFamily = EtaMonospace),
                color = Eta.colors.foreground,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EtaSpacing.xxs * 6, vertical = EtaSpacing.xxs * 5),
            )
        }
    }
}
