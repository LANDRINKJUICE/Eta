package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.ui.state.displayName
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBottomSheet
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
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
    EtaBottomSheet(
        show = show,
        title = stringResource(R.string.terminal_sessions),
        onDismissRequest = onDismiss,
    ) {
        if (rows.isEmpty()) {
            // 空态就用一行列表式说明，不再撑成整块空面板。
            EtaInfoItem(
                title = stringResource(R.string.terminal_session_empty),
                summary = stringResource(R.string.terminal_empty_hint),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = EtaDimens.selectMaxHeight),
            ) {
                items(items = rows, key = { it.id }) { row ->
                    SessionRow(
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(EtaMotion.fast, easing = EtaMotion.easeOut),
                            placementSpec = EtaMotion.layout(),
                            fadeOutSpec = tween(EtaMotion.closeMs, easing = EtaMotion.easeIn),
                        ),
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
            fillWidth = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l)
                .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
        )
    }
}

@Composable
private fun SessionRow(
    modifier: Modifier = Modifier,
    row: SessionDialogRow,
    onSelect: () -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit,
) {
    EtaInfoItem(
        title = row.environment.displayName,
        summary = sessionSummary(row),
        onClick = onSelect,
        // 行宽统一：active 行不再单独缩进 4dp（之前普通行与 active 行的左右边不齐）。
        modifier = modifier
            .padding(horizontal = EtaSpacing.xs)
            .then(
                if (row.active) {
                    Modifier
                        .clip(EtaShapes.large)
                        .background(Eta.colors.primarySubtle)
                } else {
                    Modifier
                },
            ),
        startAction = {
            StatusDot(
                color = when {
                    !row.alive -> Eta.colors.destructive
                    row.running -> StatusSuccess
                    else -> Eta.colors.disabled
                },
                modifier = Modifier.padding(end = EtaSpacing.m),
            )
        },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.active) {
                    // 当前会话只做状态标识，点它没有意义，所以不挂点击。
                    EtaText(
                        text = stringResource(R.string.terminal_session_current),
                        style = Eta.typography.caption1,
                        color = Eta.colors.primarySubtleForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = EtaSpacing.xxs),
                    )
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
        },
    )
}

@Composable
private fun sessionSummary(row: SessionDialogRow): String = buildList {
    add(sessionStateLabel(row))
    if (row.subtitle.isNotEmpty()) add(row.subtitle)
}.joinToString(" · ")

@Composable
private fun sessionStateLabel(row: SessionDialogRow): String = stringResource(
    when {
        !row.alive -> R.string.terminal_session_exited
        row.running -> R.string.terminal_daemon_running
        else -> R.string.terminal_session_idle
    },
)
