package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.ArrowPreference

/**
 * 会话预设：本会话用哪个（唯一开关），以及正文与策略的入口。
 *
 * 选择用"单选列表 + 末尾勾选"而不是一排开关：预设是互斥的，开关会让人以为能多选。
 */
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
    onDuplicate: (String) -> Unit,
    onOpenTemplates: () -> Unit,
    onExportAll: (Uri) -> Unit,
    onImportAll: (Uri) -> Unit,
    onAllowModelEditChange: (Boolean) -> Unit,
    onNoticeShown: () -> Unit,
) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImport(uri)
    }
    val bulkImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportAll(uri)
    }
    val bulkExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) onExportAll(uri)
    }
    val boundId = state.effectiveId(conversationId)
    val presetOff = state.isOff(conversationId)
    val pageTitle = stringResource(R.string.route_presets)
    // 没有打开的会话时，这里选的是"默认预设"，标题要跟着变，不能还写"本会话"。
    val currentTitle = stringResource(
        if (conversationId == null) R.string.preset_section_default else R.string.preset_section_current,
    )
    val editTitle = stringResource(R.string.preset_section_edit)
    val noneTitle = stringResource(R.string.preset_none)
    val noneSummary = stringResource(R.string.preset_none_summary)
    val editSummary = stringResource(R.string.preset_edit_summary)
    val unconfiguredText = stringResource(R.string.preset_unconfigured)
    val newTitle = stringResource(R.string.preset_new)
    val newSummary = stringResource(R.string.preset_new_summary)
    val noteText = stringResource(R.string.preset_page_note)
    val importTitle = stringResource(R.string.preset_import)
    val importSummary = stringResource(R.string.preset_import_summary)
    val auditTitle = stringResource(R.string.preset_audit_open)
    val duplicateTitle = stringResource(R.string.preset_duplicate)
    val templatesTitle = stringResource(R.string.preset_templates_open)
    val templatesSummary = stringResource(R.string.preset_templates_open_summary)
    val exportAllTitle = stringResource(R.string.preset_export_all)
    val exportAllSummary = stringResource(R.string.preset_export_all_summary)
    val importAllTitle = stringResource(R.string.preset_import_all)
    val importAllSummary = stringResource(R.string.preset_import_all_summary)
    val diagnosticsTitle = stringResource(R.string.preset_diag_open)
    val diagnosticsSummary = stringResource(R.string.preset_diag_open_summary)
    val diagnosticsTarget = boundId?.takeIf { it != PresetStore.OFF_ID }
        ?: state.presets.firstOrNull()?.id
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
                    .padding(bottom = 6.dp),
            ) {
                if (conversationId == null) {
                    BasicComponent(title = noConversationText)
                }
                BasicComponent(
                    title = noneTitle,
                    summary = noneSummary,
                    startAction = { PresetIcon(Icons.Rounded.Tune) },
                    endActions = { SelectedMark(visible = presetOff) },
                    onClick = { onSelect(null) },
                )
                state.presets.forEach { preset ->
                    BasicComponent(
                        title = preset.name,
                        summary = buildString {
                            if (preset.builtin) append(builtinBadge).append(" · ")
                            if (preset.bytes == 0) append(unconfiguredText) else append(editSummary)
                        },
                        startAction = { PresetIcon(iconOf(preset.id)) },
                        endActions = { SelectedMark(visible = !presetOff && boundId == preset.id) },
                        onClick = { onSelect(preset.id) },
                    )
                }
            }
            FooterHint(text = noteText)
        }
        item(key = "preset_model_edit") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.preset_allow_model_edit),
                    summary = stringResource(R.string.preset_allow_model_edit_summary),
                    checked = state.allowModelEdit,
                    onCheckedChange = onAllowModelEditChange,
                )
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
                            if (preset.bytes == 0) {
                                append(unconfiguredText)
                            } else {
                                append(editSummary).append(" · ").append(sizeText)
                            }
                        },
                        startAction = { PresetIcon(iconOf(preset.id)) },
                        endActions = {
                            // 任何预设都能复制：内置的用来"留原版再改"，自定义的用来做分支版本。
                            TextButton(
                                text = duplicateTitle,
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { onDuplicate(preset.id) },
                            )
                        },
                        onClick = { onEdit(preset.id) },
                    )
                }
                ArrowPreference(
                    title = newTitle,
                    summary = newSummary,
                    startAction = { PresetIcon(Icons.Rounded.Add) },
                    onClick = onCreate,
                )
                ArrowPreference(
                    title = importTitle,
                    summary = importSummary,
                    startAction = { PresetIcon(Icons.Rounded.Download) },
                    onClick = {
                        importer.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                )
                ArrowPreference(
                    title = templatesTitle,
                    summary = templatesSummary,
                    startAction = { PresetIcon(Icons.Rounded.Dashboard) },
                    onClick = onOpenTemplates,
                )
                ArrowPreference(
                    title = exportAllTitle,
                    summary = exportAllSummary,
                    startAction = { PresetIcon(Icons.Rounded.Upload) },
                    onClick = { bulkExporter.launch("eta-presets.json") },
                )
                ArrowPreference(
                    title = importAllTitle,
                    summary = importAllSummary,
                    startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                    onClick = {
                        bulkImporter.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                )
                ArrowPreference(
                    title = auditTitle,
                    startAction = { PresetIcon(Icons.Rounded.History) },
                    onClick = onOpenAudit,
                )
                ArrowPreference(
                    title = diagnosticsTitle,
                    summary = diagnosticsSummary,
                    startAction = { PresetIcon(Icons.Rounded.Insights) },
                    onClick = { diagnosticsTarget?.let(onOpenDiagnostics) },
                )
            }
        }
    }
}

/** 预设条目左侧图标：内置三套各有语义，自定义用通用图标。 */
private fun iconOf(presetId: String): ImageVector = when (presetId) {
    PresetTexts.ID_ARMOR -> Icons.Rounded.Security
    PresetTexts.ID_CODE -> Icons.Rounded.Code
    PresetTexts.ID_CHAT -> Icons.Rounded.ChatBubble
    else -> Icons.Rounded.Description
}

/** 单选列表末尾的勾选：未选中时占位但不绘制，避免文字左右跳动。 */
@Composable
private fun SelectedMark(visible: Boolean) {
    Icon(
        imageVector = Icons.Rounded.Check,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        // 未选中画透明勾：占住同样的宽度，切换时文字不会左右跳。
        tint = if (visible) MiuixTheme.colorScheme.primary else Color.Transparent,
    )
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
