package io.github.mangi.eta.ui.screens.terminal

import android.content.ClipData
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.isLinux
import io.github.mangi.eta.ui.state.TerminalBlockUi
import io.github.mangi.eta.ui.state.UserTerminalStore
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.ansiPlainText
import io.github.mangi.eta.ui.components.ansiToAnnotatedString
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.EtaActionTextField
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaRichText
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import kotlinx.coroutines.launch

/**
 * 用户手动终端：块式输出（命令、输出、退出码），给人用；与 AI 工具调用的任务模型分开。
 * 会话由 [UserTerminalStore] 持有，离开页面后正在运行的命令仍在常驻会话里继续。
 */
@Composable
internal fun UserTerminalScreen(
    store: UserTerminalStore,
    onOpenEnvironment: () -> Unit,
    onOpenConsole: (() -> Unit)? = null,
) {
    val state by store.uiState.collectAsStateWithLifecycle()
    val input = remember { TextFieldState() }
    var showTasks by remember { mutableStateOf(false) }
    var showSessions by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // 从安装页返回后刷新 Linux 就绪态，引导页才会自动让位给终端；守护任务状态一并刷新。
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                store.refreshLinuxReady()
                store.refreshDaemonTasks()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val showLinuxGuide = state.environment.isLinux && !state.linuxReady

    fun submit() {
        val command = input.text.toString().trim()
        if (command.isEmpty()) return
        // 运行中输入发给前台进程 stdin，否则作为新命令执行。
        if (state.running) {
            store.sendInput(command)
        } else {
            store.send(command)
        }
        input.clearText()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Eta.colors.background)
            .imePadding()
            .navigationBarsPadding(),
    ) {
        TerminalToolbar(
            environment = state.environment,
            linuxEnvironment = state.linuxEnvironment,
            onSwitchEnvironment = store::switchEnvironment,
            sessionCount = state.sessions.size,
            daemonRunning = state.daemonTasks.any { it.running },
            onOpenSessions = { showSessions = true },
            onOpenTasks = {
                store.refreshDaemonTasks()
                showTasks = true
            },
            modeTarget = if (onOpenConsole != null) TerminalModeTarget.CONSOLE else null,
            onSwitchMode = { onOpenConsole?.invoke() },
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                showLinuxGuide -> LinuxGuide(onOpenEnvironment = onOpenEnvironment)
                state.blocks.isEmpty() -> EmptyHint(state.failMessage)
                else -> BlockList(
                    blocks = state.blocks,
                    onReinput = { input.setTextAndPlaceCursorAtEnd(it) },
                )
            }
        }
        if (!showLinuxGuide) {
            InputPanel(
                input = input,
                cwd = state.cwd,
                running = state.running,
                onSubmit = ::submit,
                onStop = store::stop,
            )
        }
    }

    DaemonTasksDialog(
        show = showTasks,
        tasks = state.daemonTasks,
        onDismiss = { showTasks = false },
        onStop = store::stopDaemonTask,
        onLoadLogs = store::daemonLogs,
    )

    SessionListDialog(
        show = showSessions,
        rows = state.sessions.map { session ->
            SessionDialogRow(
                id = session.id,
                environment = session.environment,
                subtitle = session.cwd,
                active = session.id == state.activeSessionId,
                running = session.running,
                alive = session.alive,
            )
        },
        onDismiss = { showSessions = false },
        onSelect = store::switchSession,
        onRestart = store::restartSession,
        onClose = store::closeSession,
        onNew = store::newSession,
    )
}

@Composable
private fun BlockList(
    blocks: List<TerminalBlockUi>,
    onReinput: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val atBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: Int.MAX_VALUE
            lastVisible >= layoutInfo.totalItemsCount - 1
        }
    }
    // 输出增长只在用户本来就停留在底部时跟随，向上翻历史不被打断。
    LaunchedEffect(blocks.size, blocks.lastOrNull()?.output?.length) {
        if (atBottom && blocks.isNotEmpty()) {
            listState.scrollToItem(blocks.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = EtaSpacing.l,
            end = EtaSpacing.l,
            // 工具栏底下的分隔线之后留 8dp：之前 4dp 让首行输出贴在这条线上。
            top = EtaSpacing.s,
            bottom = EtaSpacing.m,
        ),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.m + EtaSpacing.xxs),
    ) {
        items(items = blocks, key = { it.id }) { block ->
            if (block.isSystem) {
                SystemBlock(block)
            } else {
                CommandBlock(block = block, onReinput = onReinput)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommandBlock(
    block: TerminalBlockUi,
    onReinput: (String) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val colors = Eta.colors
    val exitCode = block.exitCode
    val failed = exitCode != null && exitCode != 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = { showMenu = true },
            ),
    ) {
        if (block.cwdAtStart.isNotEmpty()) {
            EtaText(
                text = block.cwdAtStart,
                style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
                color = colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        EtaRichText(
            text = blockHeader(block.command, promptColor = if (failed) colors.destructive else colors.brandForeground),
            style = Eta.typography.body1.copy(fontFamily = EtaMonospace),
            color = colors.foreground,
            modifier = Modifier.padding(top = EtaSpacing.xxs),
        )
        if (block.output.isNotEmpty()) {
            val parsedOutput = remember(block.output) { ansiToAnnotatedString(block.output) }
            EtaRichText(
                text = parsedOutput,
                style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
                color = colors.foreground.copy(alpha = 0.86f),
                modifier = Modifier.padding(top = EtaSpacing.sm),
            )
        }
        BlockFooter(block = block, failed = failed)
    }
    BlockMenu(
        show = showMenu,
        hasOutput = block.output.isNotEmpty(),
        onDismiss = { showMenu = false },
        onCopyCommand = { scope.launch { clipboard.setPlainText(block.command) } },
        onCopyOutput = { scope.launch { clipboard.setPlainText(ansiPlainText(block.output)) } },
        onReinput = { onReinput(block.command) },
    )
}

@Composable
private fun BlockFooter(block: TerminalBlockUi, failed: Boolean) {
    val colors = Eta.colors
    val labels = buildList {
        if (failed) add(stringResource(R.string.terminal_exit_code, block.exitCode ?: 0) to colors.destructive)
        if (block.truncated) add(stringResource(R.string.terminal_output_truncated) to colors.mutedForeground)
    }
    if (!block.running && labels.isEmpty()) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m + EtaSpacing.xxs),
        modifier = Modifier.padding(top = EtaSpacing.sm),
    ) {
        if (block.running) {
            EtaProgressIndicator(size = EtaSpacing.m)
            EtaText(
                text = stringResource(R.string.terminal_running),
                style = Eta.typography.caption1,
                color = colors.mutedForeground,
            )
        }
        labels.forEach { (text, color) ->
            EtaText(text = text, style = Eta.typography.caption1, color = color)
        }
    }
}

@Composable
private fun blockHeader(command: String, promptColor: Color): AnnotatedString =
    remember(command, promptColor) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = promptColor, fontWeight = FontWeight.Bold)) { append("❯ ") }
            append(command)
        }
    }

private suspend fun Clipboard.setPlainText(text: String) {
    setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
}

@Composable
private fun BlockMenu(
    show: Boolean,
    hasOutput: Boolean,
    onDismiss: () -> Unit,
    onCopyCommand: () -> Unit,
    onCopyOutput: () -> Unit,
    onReinput: () -> Unit,
) {
    val copyCommandText = stringResource(R.string.terminal_copy_command)
    val copyOutputText = stringResource(R.string.terminal_copy_output)
    val reinputText = stringResource(R.string.terminal_reinput)
    EtaActionMenu(
        show = show,
        title = null,
        items = listOf(
            EtaActionMenuItem(text = copyCommandText),
            EtaActionMenuItem(text = copyOutputText, enabled = hasOutput),
            EtaActionMenuItem(text = reinputText),
        ),
        onSelect = { index ->
            onDismiss()
            when (index) {
                0 -> onCopyCommand()
                1 -> onCopyOutput()
                2 -> onReinput()
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun SystemBlock(block: TerminalBlockUi) {
    EtaText(
        text = block.output,
        style = Eta.typography.caption1.copy(textAlign = TextAlign.Center),
        color = Eta.colors.mutedForeground,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 底部输入区：当前目录在上、命令输入在下。回车直接执行；
 * 运行中输入框为空时尾部按钮变为停止，有内容时发送到前台进程的 stdin。
 */
@Composable
private fun InputPanel(
    input: TextFieldState,
    cwd: String,
    running: Boolean,
    onSubmit: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = Eta.colors
    val canSend = input.text.isNotBlank()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = EtaSpacing.m,
                end = EtaSpacing.m,
                top = EtaSpacing.sm,
                bottom = EtaSpacing.s + EtaSpacing.xxs,
            ),
    ) {
        if (cwd.isNotEmpty()) {
            EtaText(
                text = cwd,
                style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
                color = colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
                modifier = Modifier.padding(
                    start = EtaSpacing.sm,
                    end = EtaSpacing.sm,
                    bottom = EtaSpacing.sm,
                ),
            )
        }
        val hint = stringResource(
            if (running) R.string.terminal_input_running_hint else R.string.terminal_input_hint,
        )
        EtaActionTextField(
            state = input,
            label = hint,
            placeholder = hint,
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Send,
                autoCorrectEnabled = false,
            ),
            onKeyboardAction = { onSubmit() },
            textStyle = Eta.typography.body1.copy(fontFamily = EtaMonospace),
            trailingIcon = {
                val stopMode = running && !canSend
                val enabled = stopMode || canSend
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val focused by interaction.collectIsFocusedAsState()
                val background = rememberEtaPressedColor(
                    pressed = pressed,
                    resting = when {
                        stopMode -> colors.destructiveSubtle
                        canSend -> colors.primary
                        else -> colors.disabledBackground
                    },
                    pressedColor = when {
                        stopMode -> colors.destructive.copy(alpha = EtaAlpha.pressed)
                        canSend -> colors.primaryPressed
                        else -> colors.disabledBackground
                    },
                    enabled = enabled,
                )
                val scale = rememberEtaPressScale(pressed, enabled)
                Box(
                    modifier = Modifier
                        .size(EtaDimens.touchTarget)
                        .clip(EtaShapes.medium)
                        .background(background)
                        .etaFocusRing(focused, EtaShapes.medium)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = enabled,
                            role = Role.Button,
                            onClick = if (stopMode) onStop else onSubmit,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaIcon(
                            icon = if (stopMode) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                            contentDescription = stringResource(
                                if (stopMode) R.string.terminal_stop else R.string.terminal_send,
                            ),
                            tint = when {
                                stopMode -> colors.destructive
                                canSend -> colors.primaryForeground
                                else -> colors.disabled
                            },
                            size = EtaDimens.iconSmallButton,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun LinuxGuide(onOpenEnvironment: () -> Unit) {
    TerminalPlaceholder(
        icon = Icons.Rounded.Terminal,
        message = stringResource(R.string.terminal_linux_not_ready),
        actionText = stringResource(R.string.terminal_open_environment),
        onAction = onOpenEnvironment,
    )
}

@Composable
private fun EmptyHint(message: String? = null) {
    TerminalPlaceholder(
        icon = Icons.Rounded.Terminal,
        message = message ?: stringResource(R.string.terminal_empty_hint),
    )
}

/** 终端区域的居中占位：空态、环境未就绪与会话断开共用同一种层级与留白。 */
@Composable
internal fun TerminalPlaceholder(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionText: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val hasAction = actionText != null && onAction != null
    val hasSecondary = secondaryActionText != null && onSecondaryAction != null
    EtaEmptyState(
        icon = icon,
        title = message,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = EtaSpacing.xxxl + EtaSpacing.s),
        action = if (hasAction || hasSecondary) {
            {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (hasAction) {
                        EtaTextButton(
                            text = actionText ?: "",
                            onClick = onAction ?: {},
                        )
                    }
                    if (hasSecondary) {
                        EtaTextButton(
                            text = secondaryActionText ?: "",
                            onClick = onSecondaryAction ?: {},
                            modifier = Modifier.padding(top = EtaSpacing.m),
                        )
                    }
                }
            }
        } else {
            null
        },
    )
}
