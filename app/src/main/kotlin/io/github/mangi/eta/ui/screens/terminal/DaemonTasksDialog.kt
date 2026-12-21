package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.state.DaemonTaskUi
import io.github.mangi.eta.ui.state.displayName
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import kotlinx.coroutines.launch

@Composable
internal fun DaemonTasksDialog(
    show: Boolean,
    tasks: List<DaemonTaskUi>,
    onDismiss: () -> Unit,
    onStop: (String) -> Unit,
    onLoadLogs: suspend (String) -> String,
) {
    EtaDialog(onDismissRequest = onDismiss, show = show) {
        EtaDialogTitle(text = stringResource(R.string.terminal_daemon_tasks))
        EtaDialogContent(scrollable = false) {
            if (tasks.isEmpty()) {
                EtaText(
                    text = stringResource(R.string.terminal_daemon_empty),
                    style = Eta.typography.caption1.copy(textAlign = TextAlign.Center),
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxl),
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = EtaDimens.selectMaxHeight)) {
                    items(items = tasks, key = { it.id }) { task ->
                        DaemonTaskRow(task = task, onStop = onStop, onLoadLogs = onLoadLogs)
                    }
                }
            }
        }
    }
}

@Composable
private fun DaemonTaskRow(
    task: DaemonTaskUi,
    onStop: (String) -> Unit,
    onLoadLogs: suspend (String) -> String,
) {
    var logsExpanded by remember(task.id) { mutableStateOf(false) }
    var logs by remember(task.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    EtaCard(
        modifier = Modifier.padding(vertical = EtaSpacing.xxs + EtaDimens.border),
    ) {
        Column(
            modifier = Modifier.padding(
                start = EtaSpacing.m + EtaSpacing.xxs,
                end = EtaSpacing.xs,
                top = EtaSpacing.s + EtaSpacing.xxs,
                bottom = EtaSpacing.s + EtaSpacing.xxs,
            ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color = daemonStatusColor(task))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = EtaSpacing.m),
                ) {
                    EtaText(
                        text = task.description.ifBlank { task.command },
                        style = Eta.typography.body1.copy(fontFamily = EtaMonospace),
                        color = Eta.colors.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    EtaText(
                        text = daemonMeta(task),
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        modifier = Modifier.padding(top = EtaSpacing.xxs),
                    )
                }
                RowIconAction(
                    icon = Icons.AutoMirrored.Rounded.Article,
                    contentDescription = stringResource(
                        if (logsExpanded) R.string.terminal_daemon_hide_logs else R.string.terminal_daemon_view_logs,
                    ),
                    tint = if (logsExpanded) Eta.colors.brandForeground else Eta.colors.mutedForeground,
                    onClick = {
                        logsExpanded = !logsExpanded
                        if (logsExpanded && logs == null) {
                            scope.launch { logs = onLoadLogs(task.id) }
                        }
                    },
                )
                if (task.running) {
                    RowIconAction(
                        icon = Icons.Rounded.Stop,
                        contentDescription = stringResource(R.string.terminal_stop),
                        tint = Eta.colors.destructive,
                        onClick = { onStop(task.id) },
                    )
                }
            }
            if (logsExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = EtaSpacing.s + EtaSpacing.xxs, end = EtaSpacing.s + EtaSpacing.xxs)
                        .heightIn(max = EtaDimens.textAreaMaxHeight)
                        .clip(EtaShapes.medium)
                        .background(Eta.colors.muted)
                        .verticalScroll(rememberScrollState())
                        .padding(EtaSpacing.s + EtaSpacing.xxs),
                ) {
                    if (logs == null) {
                        EtaProgressIndicator(size = EtaDimens.iconSmallButton - EtaSpacing.xs)
                    } else {
                        EtaText(
                            text = logs.orEmpty(),
                            style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
                            color = Eta.colors.foreground.copy(alpha = 0.86f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun daemonStatusColor(task: DaemonTaskUi) = when {
    task.running -> StatusSuccess
    task.status == "failed" || task.status == "timed_out" -> Eta.colors.destructive
    else -> Eta.colors.mutedForeground.copy(alpha = 0.5f)
}

@Composable
private fun daemonMeta(task: DaemonTaskUi): String {
    val environmentLabel = task.environment.displayName
    val stateLabel = stringResource(
        when (task.status) {
            "completed" -> R.string.ui_misc_daemon_completed
            "failed" -> R.string.ui_misc_daemon_failed
            "timed_out" -> R.string.ui_misc_daemon_timed_out
            "stopped" -> R.string.ui_misc_daemon_stopped
            "interrupted" -> R.string.ui_misc_daemon_interrupted
            else -> if (task.running) R.string.terminal_daemon_running else R.string.terminal_daemon_exited
        },
    )
    return "$environmentLabel · ${task.identity} · $stateLabel"
}
