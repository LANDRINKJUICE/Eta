package io.github.mangi.eta.ui.screens.scheduled

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.scheduler.ScheduledTaskRunner
import io.github.mangi.eta.agent.scheduler.ScheduledTaskScheduleCalculator
import io.github.mangi.eta.data.model.ScheduledTask
import io.github.mangi.eta.data.model.ScheduledTaskRun
import io.github.mangi.eta.data.model.ScheduledTaskRunStatus
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.ScheduledTaskRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun ScheduledTaskDetailScreen(
    taskId: String,
    onNavigate: (AppRoute) -> Unit,
    onOpenRun: (ScheduledTaskRun, ScheduledTask, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val taskState by remember(context, taskId) {
        ScheduledTaskRepository.observeTask(taskId, context)
            .map { it to true }
            .onStart { emit(null to false) }
    }.collectAsStateWithLifecycle(initialValue = null to false)
    val runs by remember(context, taskId) { ScheduledTaskRepository.observeRuns(taskId, limit = 50, context = context) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val activeTaskIds by ScheduledTaskRunner.activeTaskIds.collectAsStateWithLifecycle()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showClearMemoConfirm by remember { mutableStateOf(false) }
    var manualRunBusy by remember { mutableStateOf(false) }
    // 手动运行/停止的结果留在页面上，Toast 一闪而过看不到「已在运行 / 任务不存在」。
    var runFeedback by remember { mutableStateOf<Pair<String, EtaInfoTone>?>(null) }

    val isRunning = taskId in activeTaskIds
    val currentTask = taskState.first
    val taskLoaded = taskState.second
    val nowMs = System.currentTimeMillis()

    val customModelId = currentTask?.modelId?.takeIf { it.isNotBlank() }
    val resolvedModel = remember(providers, customModelId) {
        customModelId?.let { providers.enabledModel(it) }
    }
    val modelDisplay = when {
        customModelId == null -> stringResource(R.string.scheduled_model_follow_default)
        resolvedModel != null -> "${resolvedModel.provider.name} / ${resolvedModel.model.displayName}"
        else -> stringResource(R.string.scheduled_model_unavailable_fallback)
    }

    val onRunOrStop: () -> Unit = {
        if (isRunning) {
            ScheduledTaskRunner.cancelRunningTask(context, taskId)
            runFeedback = resources.getString(R.string.scheduled_toast_stopping) to EtaInfoTone.Info
        } else {
            manualRunBusy = true
            scope.launch {
                try {
                    val res = withContext(Dispatchers.IO) {
                        ScheduledTaskRunner.triggerManualRun(context, taskId)
                    }
                    runFeedback = when (res) {
                        ScheduledTaskRunner.ManualTriggerResult.Started ->
                            resources.getString(R.string.scheduled_toast_manual_started) to EtaInfoTone.Success
                        ScheduledTaskRunner.ManualTriggerResult.AlreadyRunning ->
                            resources.getString(R.string.scheduled_toast_already_running) to EtaInfoTone.Warning
                        ScheduledTaskRunner.ManualTriggerResult.NotFound ->
                            resources.getString(R.string.scheduled_toast_task_not_found) to EtaInfoTone.Danger
                    }
                } finally {
                    manualRunBusy = false
                }
            }
        }
    }

    val onToggleEnabled: (Boolean) -> Unit = { enabled ->
        scope.launch {
            withContext(Dispatchers.IO) {
                ScheduledTaskRepository.setEnabled(taskId, enabled, context = context)
            }
        }
    }

    val onConfirmDelete: () -> Unit = {
        showDeleteConfirm = false
        scope.launch {
            ScheduledTaskRunner.cancelRunningTask(context, taskId)
            withContext(Dispatchers.IO) {
                ScheduledTaskRepository.deleteTask(taskId, rescheduleAlarm = true, context = context)
            }
            onBack()
        }
    }

    val onConfirmClearMemo: () -> Unit = {
        showClearMemoConfirm = false
        scope.launch {
            withContext(Dispatchers.IO) {
                ScheduledTaskRepository.updateMemo(taskId, "", context = context)
            }
            Toast.makeText(
                context,
                resources.getString(R.string.scheduled_toast_memo_cleared),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val title = currentTask?.name?.ifBlank { stringResource(R.string.route_scheduled_task_detail) }
        ?: stringResource(R.string.route_scheduled_task_detail)

    EtaScaffoldPage(
        title = title,
        onBack = onBack,
        actions = {
            if (currentTask != null) {
                EtaIconButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.route_scheduled_task_edit),
                    onClick = { onNavigate(AppRoute.ScheduledTaskEditor(taskId = taskId)) },
                )
            }
        },
    ) {
        if (!taskLoaded) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxxl),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
            }
            return@EtaScaffoldPage
        }
        if (currentTask == null) {
            item(key = "missing") {
                EtaEmptyState(
                    icon = Icons.Rounded.ErrorOutline,
                    title = stringResource(R.string.scheduled_detail_missing),
                    action = {
                        EtaButton(
                            text = stringResource(R.string.action_back),
                            onClick = onBack,
                        )
                    },
                )
            }
        } else {
            item(key = "hero") {
                TaskControlCard(
                    task = currentTask,
                    isRunning = isRunning,
                    runBusy = manualRunBusy,
                    nowMs = nowMs,
                    onRunOrStop = onRunOrStop,
                    onToggleEnabled = onToggleEnabled,
                )
            }
            runFeedback?.let { (message, tone) ->
                item(key = "run_feedback") {
                    EtaInfoBar(
                        text = message,
                        tone = tone,
                        modifier = Modifier
                            .padding(horizontal = EtaDimens.pageHorizontalPadding)
                            .padding(bottom = EtaSpacing.m),
                    )
                }
            }
            item(key = "prompt_section") {
                EtaSectionHeader(text = stringResource(R.string.scheduled_detail_section_config))
            }
            item(key = "prompt_card") {
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    ) {
                        EtaText(
                            text = currentTask.prompt,
                            style = Eta.typography.body1,
                        )
                        EtaText(
                            text = stringResource(
                                R.string.scheduled_detail_model_meta,
                                modelDisplay,
                                ScheduledTaskUiFormatting.deliveryBadge(currentTask.deliveryMode),
                                stringResource(
                                    if (currentTask.showRunningNotification) {
                                        R.string.scheduled_progress_badge_show_full
                                    } else {
                                        R.string.scheduled_progress_badge_silent
                                    },
                                ),
                            ),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                        EtaText(
                            text = stringResource(
                                R.string.scheduled_detail_capabilities_meta,
                                buildCapabilitiesSummary(currentTask),
                            ),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                    }
                }
            }
            if (currentTask.memo.isNotBlank()) {
                item(key = "memo_section") {
                    EtaSectionHeader(text = stringResource(R.string.scheduled_detail_memo_title))
                }
                item(key = "memo_card") {
                    EtaCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaDimens.pageHorizontalPadding)
                            .padding(bottom = EtaSpacing.m),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                            verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                        ) {
                            EtaText(
                                text = currentTask.memo,
                                style = Eta.typography.caption1,
                                color = Eta.colors.mutedForeground,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                            EtaTextButton(
                                text = stringResource(R.string.scheduled_action_clear_memo),
                                onClick = { showClearMemoConfirm = true },
                            )
                        }
                    }
                }
            }
            item(key = "history_section") {
                EtaSectionHeader(text = stringResource(R.string.scheduled_detail_section_timeline))
            }
            if (runs.isEmpty()) {
                item(key = "history_empty") {
                    EtaEmptyState(
                        icon = Icons.Rounded.History,
                        title = stringResource(R.string.scheduled_detail_timeline_empty),
                    )
                }
            } else {
                itemsIndexed(items = runs, key = { _, run -> run.id }) { _, run ->
                    val runIsLive = isRunning && run.status == ScheduledTaskRunStatus.RUNNING
                    RunTimelineItem(
                        run = run,
                        isLive = runIsLive,
                        nowMs = nowMs,
                        onOpenConversation = {
                            onOpenRun(run, currentTask, runIsLive)
                        },
                    )
                }
            }
            item(key = "danger_zone") {
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.l),
                ) {
                    EtaInfoItem(
                        title = stringResource(R.string.scheduled_action_delete_task),
                        onClick = null,
                        endActions = {
                            EtaButton(
                                text = stringResource(R.string.scheduled_action_delete_task),
                                variant = EtaButtonVariant.Destructive,
                                onClick = { showDeleteConfirm = true },
                            )
                        },
                    )
                }
            }
        }
    }

    EtaConfirmDialog(
        show = showDeleteConfirm,
        title = stringResource(R.string.scheduled_action_delete_task),
        description = stringResource(
            R.string.scheduled_delete_dialog_message,
            currentTask?.name.orEmpty(),
        ),
        confirmText = stringResource(R.string.action_delete),
        destructive = true,
        onConfirm = onConfirmDelete,
        onDismiss = { showDeleteConfirm = false },
    )
    EtaConfirmDialog(
        show = showClearMemoConfirm,
        title = stringResource(R.string.scheduled_clear_memo_dialog_title),
        description = stringResource(R.string.scheduled_clear_memo_dialog_message),
        confirmText = stringResource(R.string.scheduled_action_clear),
        destructive = true,
        onConfirm = onConfirmClearMemo,
        onDismiss = { showClearMemoConfirm = false },
    )
}

@Composable
private fun TaskControlCard(
    task: ScheduledTask,
    isRunning: Boolean,
    runBusy: Boolean,
    nowMs: Long,
    onRunOrStop: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val scheduleText = ScheduledTaskScheduleCalculator.describeSchedule(task.schedule)
    val nextText = if (task.enabled && task.nextRunAt != null) {
        stringResource(
            R.string.scheduled_next_run_prefix,
            ScheduledTaskScheduleCalculator.formatNextRunLabel(task.nextRunAt, nowMs),
        )
    } else if (!task.autoDisabledReason.isNullOrBlank()) {
        task.autoDisabledReason
    } else {
        stringResource(R.string.scheduled_status_currently_paused)
    }

    EtaCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.l),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        ) {
            EtaText(text = scheduleText, style = Eta.typography.subtitle2)
            EtaText(
                text = nextText,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
            )
            EtaButton(
                text = if (isRunning) stringResource(R.string.scheduled_action_stop)
                else stringResource(R.string.scheduled_action_run_now),
                variant = if (isRunning) EtaButtonVariant.Destructive else EtaButtonVariant.Primary,
                enabled = !runBusy,
                fillWidth = true,
                loading = runBusy,
                loadingText = stringResource(R.string.page_testing_f43705),
                onClick = onRunOrStop,
            )
        }
        EtaSwitchItem(
            title = stringResource(R.string.scheduled_detail_enable_schedule_title),
            summary = stringResource(
                if (task.enabled) {
                    R.string.scheduled_detail_enable_schedule_on_summary
                } else {
                    R.string.scheduled_detail_enable_schedule_off_summary
                },
            ),
            checked = task.enabled,
            onCheckedChange = onToggleEnabled,
        )
    }
}

@Composable
private fun RunTimelineItem(
    run: ScheduledTaskRun,
    isLive: Boolean,
    nowMs: Long,
    onOpenConversation: () -> Unit,
) {
    val canOpen = !run.archiveConversationKey.isNullOrBlank() &&
        (isLive || (run.status != ScheduledTaskRunStatus.RUNNING && run.status != ScheduledTaskRunStatus.SKIPPED))
    val dotColor = ScheduledTaskUiFormatting.statusDotColor(
        status = run.status,
        runningNow = isLive,
        autoDisabled = false,
    )
    val headline = buildString {
        append(ScheduledTaskUiFormatting.statusLabel(run.status, runningNow = isLive))
        append(" · ")
        append(ScheduledTaskUiFormatting.triggerSourceLabel(run.triggerSource))
        val dur = ScheduledTaskUiFormatting.formatDuration(run.durationMs)
        if (dur.isNotEmpty()) append(" · ").append(dur)
    }
    val timeText = ScheduledTaskUiFormatting.formatTimestamp(run.startedAt, nowMs)

    EtaCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
    ) {
        EtaNavItem(
            onClick = if (canOpen) onOpenConversation else ({ }),
            title = headline,
            summary = run.summary.ifBlank {
                when {
                    isLive -> stringResource(R.string.scheduled_timeline_tap_live)
                    canOpen -> stringResource(R.string.scheduled_timeline_tap_conversation)
                    else -> ""
                }
            }.takeIf { it.isNotBlank() },
            enabled = canOpen,
            startAction = {
                Box(
                    modifier = Modifier
                        .padding(end = EtaSpacing.s)
                        .size(EtaSpacing.s)
                        .clip(EtaShapes.full)
                        .background(dotColor),
                )
            },
            endActions = {
                EtaText(
                    text = timeText,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                )
            },
        )
    }
}

@Composable
private fun buildCapabilitiesSummary(task: ScheduledTask): String {
    val caps = task.capabilities
    val list = buildList {
        if (caps.browserTools) add(stringResource(R.string.scheduled_cap_short_browser))
        if (caps.deviceReadTools) add(stringResource(R.string.scheduled_cap_device_read_title))
        if (caps.deviceActionTools) add(stringResource(R.string.scheduled_cap_device_action_title))
        if (caps.terminalTools) add(stringResource(R.string.scheduled_cap_short_terminal))
        if (caps.mcpTools) add("MCP")
        if (caps.guiTools) add(stringResource(R.string.scheduled_cap_short_gui))
    }
    return if (list.isEmpty()) stringResource(R.string.scheduled_cap_none) else list.joinToString(" · ")
}
