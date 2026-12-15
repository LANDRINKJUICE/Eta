package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetMeta
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 会话预设首页。
 *
 * 一屏按"用户此刻的问题"从上到下排：
 * 1. 顶部大卡回答"现在用的是哪个"——生效中那份不再是列表里的一项，而是一个独立的大卡；
 * 2. 开关放在这张卡右上角："不用预设"是语义动作，不该占掉列表的一行；
 * 3. 列表回答"还有哪些可选"，点行切换、点铅笔进编辑；
 * 4. 新建是一行主操作 + 三枚小按钮（模板 / 导入 / 导出），低频的整包进出与模型自改收进"更多"。
 *
 * 以前列表里每行显示"内置 · 3297 字节"，字节数对用户没有任何决策价值；
 * 现在每行第二行是这份预设**做什么**的一句话（见 [PresetVisuals]）。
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
    val activePreset = state.presets.firstOrNull { !presetOff && it.id == boundId }
    val jsonTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }
    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary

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

        // ── 当前生效 ────────────────────────────────────────────
        item(key = "preset_active") {
            PresetHeroCard(
                meta = activePreset,
                enabled = !presetOff,
                onToggle = { onSelect(if (presetOff) enableTargetId(state) else null) },
                onEdit = { activePreset?.let { onEdit(it.id) } },
            )
            if (conversationId == null) {
                FooterHint(text = stringResource(R.string.preset_no_conversation))
            }
        }

        // ── 预设列表 ────────────────────────────────────────────
        item(key = "preset_list") {
            SmallTitle(stringResource(R.string.preset_section_list))
            PresetCard {
                if (state.presets.isEmpty()) {
                    BasicComponent(title = stringResource(R.string.preset_list_empty))
                } else {
                    state.presets.forEach { preset ->
                        val inUse = !presetOff && boundId == preset.id
                        val tagline = PresetVisuals.taglineOf(preset)
                        BasicComponent(
                            title = preset.name,
                            summary = if (inUse) {
                                stringResource(R.string.preset_in_use, tagline)
                            } else {
                                tagline
                            },
                            startAction = { PresetIcon(PresetVisuals.iconOf(preset)) },
                            endActions = { PresetEditAction(onClick = { onEdit(preset.id) }) },
                            onClick = { onSelect(preset.id) },
                        )
                    }
                }
            }
        }

        // ── 新建：主操作 + 三枚小按钮 ────────────────────────────
        item(key = "preset_create") {
            SmallTitle(stringResource(R.string.preset_section_create))
            PresetCard {
                BasicComponent(
                    title = stringResource(R.string.preset_new),
                    summary = stringResource(R.string.preset_new_summary),
                    startAction = { PresetIcon(Icons.Rounded.Add) },
                    endActions = {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = secondary,
                        )
                    },
                    onClick = onCreate,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PresetSmallButton(
                        text = stringResource(R.string.preset_templates_open),
                        onClick = onOpenTemplates,
                        modifier = Modifier.weight(1f),
                    )
                    PresetSmallButton(
                        text = stringResource(R.string.preset_import),
                        onClick = { importer.launch(jsonTypes) },
                        modifier = Modifier.weight(1f),
                    )
                    PresetSmallButton(
                        text = stringResource(R.string.preset_export_all),
                        onClick = { bulkExporter.launch("eta-presets.json") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // ── 更多：低频操作收进来，默认折叠 ──────────────────────
        item(key = "preset_more") {
            PresetCard {
                BasicComponent(
                    title = stringResource(R.string.preset_more),
                    summary = stringResource(R.string.preset_more_summary),
                    endActions = {
                        Icon(
                            imageVector = if (moreExpanded) {
                                Icons.Rounded.ExpandLess
                            } else {
                                Icons.Rounded.ExpandMore
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = secondary,
                        )
                    },
                    onClick = { moreExpanded = !moreExpanded },
                )
                AnimatedVisibility(
                    visible = moreExpanded,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
                ) {
                    Column {
                        ArrowPreference(
                            title = stringResource(R.string.preset_import_all),
                            summary = stringResource(R.string.preset_import_all_summary),
                            startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                            onClick = { bulkImporter.launch(jsonTypes) },
                        )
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
            FooterHint(text = stringResource(R.string.preset_page_note))
        }
    }
}

/**
 * 顶部大卡：当前生效的那一份。
 *
 * 生效项从列表里搬出来单独占一张卡，是因为"现在用的是哪个"是进页面第一眼要答的问题，
 * 而它在列表里时和候选长得一样，还得靠一个小勾去认。
 */
@Composable
private fun PresetHeroCard(
    meta: PresetMeta?,
    enabled: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
) {
    val active = meta?.takeIf { enabled }
    val title = active?.name ?: stringResource(R.string.preset_none)
    val tagline = if (active != null) {
        PresetVisuals.taglineOf(active)
    } else {
        stringResource(R.string.preset_none_summary)
    }
    PresetCard {
        BasicComponent(
            title = title,
            summary = tagline,
            startAction = {
                PresetIcon(
                    icon = active?.let(PresetVisuals::iconOf) ?: Icons.Rounded.Tune,
                    size = 28.dp,
                )
            },
            endActions = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.preset_enable_switch),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = enabled, onCheckedChange = { onToggle() })
                }
            },
            onClick = if (active != null) onEdit else null,
        )
    }
}

/** 行尾编辑按钮：图标而非文字，避免每行都挂一个"编辑"造成噪音。 */
@Composable
private fun PresetEditAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = stringResource(R.string.preset_edit_action),
            modifier = Modifier.size(20.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** 三枚小按钮的统一形态：同高同宽、文字不换行。 */
@Composable
private fun PresetSmallButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 36.dp,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    )
}

/**
 * 从"不使用预设"切回"启用"时落到哪一份：优先新会话默认，没有就取列表第一份。
 *
 * 不做"记住上次那份"：绑定是被显式写进文件的，恢复一个用户看不见的上次状态，
 * 会让"我明明关了它怎么又回来了"变成没法解释的行为。
 */
private fun enableTargetId(state: PresetUiState): String? {
    val defaultId = state.defaultId?.takeIf { id -> state.presets.any { it.id == id } }
    return defaultId ?: state.presets.firstOrNull()?.id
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
