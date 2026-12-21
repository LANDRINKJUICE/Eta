package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.ui.state.displayName
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaText

@Immutable
internal data class SessionDialogRow(
    val id: String,
    val environment: TerminalEnvironment,
    val subtitle: String,
    val active: Boolean,
    val running: Boolean,
    val alive: Boolean,
)

@Composable
internal fun SessionListDialog(
    show: Boolean,
    rows: List<SessionDialogRow>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onRestart: (String) -> Unit,
    onClose: (String) -> Unit,
    onNew: () -> Unit,
) {
    EtaDialog(onDismissRequest = onDismiss, show = show) {
        EtaDialogTitle(text = stringResource(R.string.terminal_sessions))
        EtaDialogContent(scrollable = false) {
            if (rows.isEmpty()) {
                EtaText(
                    text = stringResource(R.string.terminal_session_empty),
                    style = Eta.typography.caption1.copy(textAlign = TextAlign.Center),
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxl),
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = EtaDimens.selectMaxHeight)) {
                    items(items = rows, key = { it.id }) { row ->
                        SessionRow(
                            row = row,
                            onSelect = { onSelect(row.id); onDismiss() },
                            onRestart = { onRestart(row.id) },
                            onClose = { onClose(row.id) },
                        )
                    }
                }
            }
            EtaButton(
                text = stringResource(R.string.terminal_new_session),
                onClick = { onNew(); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SessionRow(
    row: SessionDialogRow,
    onSelect: () -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit,
) {
    EtaCard(
        modifier = Modifier.padding(vertical = EtaSpacing.xxs + EtaDimens.border),
    ) {
        Row(
            modifier = Modifier
                .background(if (row.active) Eta.colors.primarySubtle else Eta.colors.card)
                .clickable(onClick = onSelect)
                .padding(
                    start = EtaSpacing.m + EtaSpacing.xxs,
                    end = EtaSpacing.xs,
                    top = EtaSpacing.s + EtaSpacing.xxs,
                    bottom = EtaSpacing.s + EtaSpacing.xxs,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(
                color = when {
                    !row.alive -> Eta.colors.destructive
                    row.running -> StatusSuccess
                    else -> Eta.colors.mutedForeground.copy(alpha = 0.5f)
                },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = EtaSpacing.m),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EtaText(
                        text = row.environment.displayName,
                        style = Eta.typography.body1Strong,
                        color = if (row.active) Eta.colors.primarySubtleForeground else Eta.colors.foreground,
                    )
                    EtaText(
                        text = if (row.active) {
                            stringResource(R.string.terminal_session_current) + " · " + sessionStateLabel(row)
                        } else {
                            sessionStateLabel(row)
                        },
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        modifier = Modifier.padding(start = EtaSpacing.s),
                    )
                }
                if (row.subtitle.isNotEmpty()) {
                    EtaText(
                        text = row.subtitle,
                        style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
                        color = Eta.colors.mutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.padding(top = EtaSpacing.xxs),
                    )
                }
            }
            RowIconAction(
                icon = Icons.Rounded.RestartAlt,
                contentDescription = stringResource(R.string.terminal_restart_session),
                onClick = onRestart,
            )
            RowIconAction(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.terminal_close_session),
                onClick = onClose,
            )
        }
    }
}

@Composable
private fun sessionStateLabel(row: SessionDialogRow): String = stringResource(
    when {
        !row.alive -> R.string.terminal_session_exited
        row.running -> R.string.terminal_daemon_running
        else -> R.string.terminal_session_idle
    },
)
