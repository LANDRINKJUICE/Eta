package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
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
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 会话预设首页。
 *
 * 一屏只回答三个问题，顺序就是用户的心智顺序：
 * 1. 现在用的是哪个（唯一一份列表，点行切换、点铅笔编辑）；
 * 2. 想再加一个怎么办（新建 / 模板）；
 * 3. 想搬走或搬回来怎么办（导入导出、记录、模型自助开关）。
 *
 * 以前把同一批预设列了两遍（一遍选、一遍进编辑），5 个预设就变成 10 行重复内容，
 * 这是页面"看起来乱"的主因。现在同一份数据只出现一次。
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
    val jsonTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    ScaffoldPage(
        title = stringResource(R.string.route_presets),
        onBack = onBack,
    ) {
        if (noticeText != null) {
            item(key = "preset_notice") { PresetNoticeLine(text = noticeText) }
        }

        // ── 生效中 ──────────────────────────────────────────────
        item(key = "preset_active") {
            SmallTitle(
                stringResource(
                    if (conversationId == null) R.string.preset_section_default else R.string.preset_section_current,
                ),
            )
            PresetCard {
                if (conversationId == null) {
                    BasicComponent(title = stringResource(R.string.preset_no_conversation))
                }
                BasicComponent(
                    title = stringResource(R.string.preset_none),
                    summary = stringResource(R.string.preset_none_summary),
                    startAction = { PresetIcon(Icons.Rounded.Tune) },
                    endActions = { ActiveMark(visible = presetOff) },
                    onClick = { onSelect(null) },
                )
                state.presets.forEach { preset ->
                    val active = !presetOff && boundId == preset.id
                    BasicComponent(
                        title = preset.name,
                        summary = presetSummary(preset.builtin, preset.bytes, active),
                        startAction = { PresetIcon(iconOf(preset.id)) },
                        endActions = {
                            // 勾表示"当前用这个"，铅笔表示"进去改"：两个动作分开，避免点行时猜意图。
                            ActiveMark(visible = active)
                            EditAction(onClick = { onEdit(preset.id) })
                        },
                        onClick = { onSelect(preset.id) },
                    )
                }
            }
            FooterHint(text = stringResource(R.string.preset_page_note))
        }

        // ── 新建 ────────────────────────────────────────────────
        item(key = "preset_create") {
            SmallTitle(stringResource(R.string.preset_section_create))
            PresetCard {
                ArrowPreference(
                    title = stringResource(R.string.preset_new),
                    summary = stringResource(R.string.preset_new_summary),
                    startAction = { PresetIcon(Icons.Rounded.Add) },
                    onClick = onCreate,
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_templates_open),
                    summary = stringResource(R.string.preset_templates_open_summary),
                    startAction = { PresetIcon(Icons.Rounded.Dashboard) },
                    onClick = onOpenTemplates,
                )
            }
        }

        // ── 导入与导出 ──────────────────────────────────────────
        item(key = "preset_transfer") {
            SmallTitle(stringResource(R.string.preset_section_transfer))
            PresetCard {
                ArrowPreference(
                    title = stringResource(R.string.preset_import),
                    summary = stringResource(R.string.preset_import_summary),
                    startAction = { PresetIcon(Icons.Rounded.Download) },
                    onClick = { importer.launch(jsonTypes) },
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_export_all),
                    summary = stringResource(R.string.preset_export_all_summary),
                    startAction = { PresetIcon(Icons.Rounded.Upload) },
                    onClick = { bulkExporter.launch("eta-presets.json") },
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_import_all),
                    summary = stringResource(R.string.preset_import_all_summary),
                    startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                    onClick = { bulkImporter.launch(jsonTypes) },
                )
            }
        }

        // ── 高级 ────────────────────────────────────────────────
        item(key = "preset_advanced") {
            SmallTitle(stringResource(R.string.preset_section_advanced))
            PresetCard {
                SwitchPreference(
                    title = stringResource(R.string.preset_allow_model_edit),
                    summary = stringResource(R.string.preset_allow_model_edit_summary),
                    checked = state.allowModelEdit,
                    onCheckedChange = onAllowModelEditChange,
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_audit_open),
                    startAction = { PresetIcon(Icons.Rounded.History) },
                    onClick = onOpenAudit,
                )
            }
        }
    }
}

/** 一行的摘要：当前生效 → 内置 → 内容状态，用 · 连接，读完一行就知道要不要点。 */
@Composable
private fun presetSummary(builtin: Boolean, bytes: Int, active: Boolean): String {
    val badge = stringResource(R.string.preset_builtin_badge)
    val unconfigured = stringResource(R.string.preset_unconfigured)
    val content = if (bytes == 0) unconfigured else stringResource(R.string.preset_size, bytes)
    val body = if (builtin) "$badge · $content" else content
    return if (active) stringResource(R.string.preset_active_summary, body) else body
}

/** 预设条目左侧图标：内置三套各有语义，自定义用通用图标。 */
private fun iconOf(presetId: String): ImageVector = when (presetId) {
    PresetTexts.ID_ARMOR -> Icons.Rounded.Security
    PresetTexts.ID_CODE -> Icons.Rounded.Code
    PresetTexts.ID_CHAT -> Icons.Rounded.ChatBubble
    else -> Icons.Rounded.Description
}

/**
 * 当前项标记：未选中时画透明勾占位，切换时右侧的铅笔不会左右跳。
 */
@Composable
private fun ActiveMark(visible: Boolean) {
    Icon(
        imageVector = Icons.Rounded.Check,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = if (visible) MiuixTheme.colorScheme.primary else Color.Transparent,
    )
}

/** 行尾编辑按钮：图标而非文字，避免每行都挂一个"编辑"造成噪音。 */
@Composable
private fun EditAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = stringResource(R.string.preset_edit_action),
            modifier = Modifier.size(20.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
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
    PresetNotice.ImportedExisting -> R.string.preset_notice_imported_existing
    PresetNotice.ImportFailed -> R.string.preset_notice_import_failed
    PresetNotice.Exported -> R.string.preset_notice_exported
    PresetNotice.ExportFailed -> R.string.preset_notice_export_failed
}
