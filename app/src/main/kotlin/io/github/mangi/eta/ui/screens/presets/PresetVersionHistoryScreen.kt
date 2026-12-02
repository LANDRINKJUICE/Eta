package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetVersion
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.PresetUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History

/**
 * 编辑历史：每次保存前的旧版本，最多 20 条。
 *
 * 回滚会把「当前版本」再记一条，所以误点回滚也能再退回来。
 */
@Composable
internal fun PresetVersionHistoryScreen(
    presetId: String,
    state: PresetUiState,
    onLoad: (String) -> Unit,
    onRestore: (PresetVersion) -> Unit,
    onBack: () -> Unit,
    onNoticeShown: () -> Unit,
) {
    LaunchedEffect(presetId) { onLoad(presetId) }

    val pageTitle = stringResource(R.string.route_preset_history)
    val sectionTitle = stringResource(R.string.preset_history_section)
    val emptyText = stringResource(R.string.preset_history_empty)
    val confirmTitle = stringResource(R.string.preset_history_restore)
    val confirmBody = stringResource(R.string.preset_history_restore_confirm)
    val versions = if (state.historyPresetId == presetId) state.history else emptyList()
    var pending by remember { mutableStateOf<PresetVersion?>(null) }
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            GlassDialog(
                show = pending != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = confirmTitle,
                summary = confirmBody,
                onDismissRequest = { pending = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_history_restore),
                    onCancel = { pending = null },
                    onConfirm = {
                        pending?.let(onRestore)
                        pending = null
                    },
                )
            }
        },
    ) {
        if (noticeText != null) {
            item(key = "preset_history_notice") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = noticeText)
                }
            }
        }
        item(key = "preset_history_title") { SmallTitle(sectionTitle) }
        if (versions.isEmpty()) {
            if (!state.isLoadingDetail) item(key = "preset_history_empty") {
                ListEmptyState(title = emptyText, icon = Icons.Rounded.History)
            }
        } else {
            item(key = "preset_history_list") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    versions.forEach { version ->
                        BasicComponent(
                            title = formatTime(version.ts),
                            summary = stringResource(
                                R.string.preset_history_summary,
                                version.name,
                                version.chars,
                            ),
                            startAction = { PresetIcon(Icons.Rounded.History) },
                            endActions = {
                                TextButton(
                                    text = stringResource(R.string.preset_history_restore),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    onClick = { pending = version },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private val HISTORY_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

private fun formatTime(ts: Long): String =
    if (ts <= 0L) "" else HISTORY_TIME_FORMAT.format(Instant.ofEpochMilli(ts))
