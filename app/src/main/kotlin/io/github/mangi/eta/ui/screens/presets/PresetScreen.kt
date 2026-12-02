package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/** 会话预设：本会话用哪个（唯一开关），以及正文与策略的入口。 */
@Composable
internal fun PresetScreen(
    state: PresetUiState,
    conversationId: String?,
    onBack: () -> Unit,
    onSelect: (String?) -> Unit,
    onEdit: (String) -> Unit,
    onCreate: () -> Unit,
    onImport: (Uri) -> Unit,
    onOpenAudit: () -> Unit,
    onOpenDiagnostics: (String) -> Unit,
    onNoticeShown: () -> Unit,
) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImport(uri)
    }
    val boundId = state.effectiveId(conversationId)
    val presetOff = state.isOff(conversationId)
    val pageTitle = stringResource(R.string.route_presets)
    val currentTitle = stringResource(R.string.preset_section_current)
    val editTitle = stringResource(R.string.preset_section_edit)
    val noneTitle = stringResource(R.string.preset_none)
    val noneSummary = stringResource(R.string.preset_none_summary)
    val selectedSummary = stringResource(R.string.preset_summary_selected)
    val idleSummary = stringResource(R.string.preset_summary_idle)
    val editSummary = stringResource(R.string.preset_edit_summary)
    val newTitle = stringResource(R.string.preset_new)
    val newSummary = stringResource(R.string.preset_new_summary)
    val noteText = stringResource(R.string.preset_page_note)
    val importTitle = stringResource(R.string.preset_import)
    val importSummary = stringResource(R.string.preset_import_summary)
    val auditTitle = stringResource(R.string.preset_audit_open)
    val diagnosticsTitle = stringResource(R.string.preset_diag_open)
    val diagnosticsSummary = stringResource(R.string.preset_diag_open_summary)
    val diagnosticsTarget = boundId ?: state.presets.firstOrNull()?.id
    val noConversationText = stringResource(R.string.preset_no_conversation)
    val builtinBadge = stringResource(R.string.preset_builtin_badge)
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
    ) {
        if (noticeText != null) {
            item(key = "preset_notice") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = noticeText)
                }
            }
        }
        item(key = "preset_current") {
            SmallTitle(currentTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(title = noConversationText)
                SwitchPreference(
                    title = noneTitle,
                    summary = noneSummary,
                    checked = presetOff,
                    onCheckedChange = { checked -> if (checked) onSelect(null) },
                )
                state.presets.forEach { preset ->
                    SwitchPreference(
                        title = preset.name,
                        summary = if (boundId == preset.id) selectedSummary else idleSummary,
                        checked = boundId == preset.id,
                            onCheckedChange = { checked ->
                            if (checked) onSelect(preset.id) else onSelect(null)
                        },
                    )
                }
            }
        }
        item(key = "preset_edit") {
            SmallTitle(editTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                state.presets.forEach { preset ->
                    val sizeText = stringResource(R.string.preset_size, preset.bytes)
                    ArrowPreference(
                        title = preset.name,
                        summary = buildString {
                            if (preset.builtin) append(builtinBadge).append(" · ")
                            append(editSummary)
                            if (preset.bytes > 0) append(" · ").append(sizeText)
                        },
                        onClick = { onEdit(preset.id) },
                    )
                }
                ArrowPreference(
                    title = newTitle,
                    summary = newSummary,
                    onClick = onCreate,
                )
                ArrowPreference(
                    title = importTitle,
                    summary = importSummary,
                    onClick = {
                        importer.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                )
                ArrowPreference(
                    title = auditTitle,
                    onClick = onOpenAudit,
                )
                ArrowPreference(
                    title = diagnosticsTitle,
                    summary = diagnosticsSummary,
                    onClick = { diagnosticsTarget?.let(onOpenDiagnostics) },
                )
            }
        }
        item(key = "preset_note") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(
                    title = noteText,
                )
            }
        }
    }
}

/** 预设页与编辑页共用的提示文案映射。 */
internal fun presetNoticeRes(notice: PresetNotice): Int = when (notice) {
    PresetNotice.Saved -> R.string.preset_notice_saved
    PresetNotice.SaveFailed -> R.string.preset_notice_save_failed
    PresetNotice.Created -> R.string.preset_notice_created
    PresetNotice.CreateFailed -> R.string.preset_notice_create_failed
    PresetNotice.Deleted -> R.string.preset_notice_deleted
    PresetNotice.DeleteFailed -> R.string.preset_notice_delete_failed
    PresetNotice.Restored -> R.string.preset_notice_restored
    PresetNotice.RestoreFailed -> R.string.preset_notice_restore_failed
    PresetNotice.Imported -> R.string.preset_notice_imported
    PresetNotice.ImportFailed -> R.string.preset_notice_import_failed
    PresetNotice.Exported -> R.string.preset_notice_exported
    PresetNotice.ExportFailed -> R.string.preset_notice_export_failed
}
