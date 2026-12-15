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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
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
import androidx.compose.ui.semantics.Role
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
 * 1. 顶部大卡回答"现在用的是哪个"——生效中那份**不再是列表里的一项**，
 *    列表用 `filterNot` 把它摘掉，否则同一份预设会出现两次、同一句 tagline 念两遍；
 * 2. 开关放在这张卡右上角："不用预设"是语义动作，不该占掉列表的一行；
 * 3. 列表回答"还有哪些可选"，点行进编辑、行尾单选按钮才是切换；
 * 4. 新建是一行主操作 + 三枚同轴小按钮（模板 / 导入整包 / 导出整包），
 *    低频的单份导入、模型自改与活动记录收进"更多"；
 * 5. 列表三态：正在读（转圈）/ 读失败（说出来）/ 真的没有（空态），首帧不判空。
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
    // 绑定还开着但找不到对应预设：这不是"没开"，必须让大卡说出真相。
    val bindingMissing = boundId != null && !presetOff && activePreset == null
    // 同一件事的另一半：预设还在、名字也对，但正文与强化段都是空的 → 这一轮零注入。
    // 只判"名字在不在"发现不了它，而用户侧表现与"已失效"一模一样。
    val bindingEmpty = !bindingMissing && activePreset != null &&
        boundId != null && boundId in state.emptyBodyIds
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
                conversationId = conversationId,
                bindingMissing = bindingMissing,
                bindingEmpty = bindingEmpty,
                onToggle = { onSelect(if (presetOff) enableTargetId(state) else null) },
                onResetBinding = {
                    // 有会话时回到"新会话默认"那一份；没有会话时默认就是当前这个槽位，直接清空。
                    val fallback = if (conversationId == null) {
                        null
                    } else {
                        state.defaultId?.takeIf { id -> state.presets.any { it.id == id } }
                    }
                    onSelect(fallback)
                },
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
                // 生效项已经在大卡上，列表里不能再来一份：同一份预设两处出现、
                // 同一句 tagline 念两遍，正是"重复、杂乱"本身。
                val others = state.presets.filterNot { !presetOff && it.id == boundId }
                when {
                    // 还没试过 / 正在读：既不是空也不是有内容，画转圈。
                    // 只有"列表是空的时候"才让位给转圈：已经有内容时读盘不该把列表换掉。
                    state.presets.isEmpty() && (state.isLoadingList || !state.listLoadAttempted) -> {
                        PresetLoadingLine(text = stringResource(R.string.preset_loading))
                    }
                    // 读失败 ≠ 没有预设，两者不能共用一句文案
                    state.presetsLoadFailed -> {
                        BasicComponent(title = stringResource(R.string.preset_list_load_failed))
                    }
                    state.presets.isEmpty() -> {
                        BasicComponent(title = stringResource(R.string.preset_list_empty))
                    }
                    // 只剩生效那一份：给一行静态说明，而不是让整块列表凭空消失
                    others.isEmpty() -> {
                        BasicComponent(title = stringResource(R.string.preset_list_others_empty))
                    }
                    else -> {
                        others.forEach { preset ->
                            BasicComponent(
                                title = preset.name,
                                summary = PresetVisuals.taglineOf(preset),
                                startAction = { PresetIcon(PresetVisuals.iconOf(preset)) },
                                endActions = {
                                    PresetSelectAction(
                                        selected = preset.id == boundId && !presetOff,
                                        onClick = { onSelect(preset.id) },
                                    )
                                },
                                // 点一行 = 进入这一行的详情，和系统里所有列表一致；
                                // 切换是"从一组里选一个"，必须由明确的行尾单选按钮发起。
                                onClick = { onEdit(preset.id) },
                            )
                        }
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
                    // 三枚按钮必须同轴：模板（导航）/ 导入整包 / 导出整包。
                    // 以前中间那枚是"单份导入"、右边是"整包导出"，用户会把它们当成一对逆操作。
                    PresetSmallButton(
                        text = stringResource(R.string.preset_import_all),
                        onClick = { bulkImporter.launch(jsonTypes) },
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
                        // 单份导入挪到这里：它和"导出整包"不是一对，和零散的低频操作放一起才对
                        ArrowPreference(
                            title = stringResource(R.string.preset_import_one),
                            summary = stringResource(R.string.preset_import_one_summary),
                            startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                            onClick = { importer.launch(jsonTypes) },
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
    conversationId: String?,
    bindingMissing: Boolean,
    bindingEmpty: Boolean,
    onToggle: () -> Unit,
    onResetBinding: () -> Unit,
    onEdit: () -> Unit,
) {
    val active = meta?.takeIf { enabled }
    val title = when {
        bindingMissing -> stringResource(R.string.preset_binding_missing)
        bindingEmpty -> stringResource(R.string.preset_empty_body)
        conversationId == null -> stringResource(
            R.string.preset_default_title,
            active?.name ?: stringResource(R.string.preset_none),
        )
        else -> active?.name ?: stringResource(R.string.preset_none)
    }
    val tagline = when {
        bindingMissing -> stringResource(R.string.preset_binding_missing_summary)
        bindingEmpty -> stringResource(R.string.preset_empty_body_summary)
        active != null -> PresetVisuals.taglineOf(active)
        else -> stringResource(R.string.preset_none_summary)
    }
    val switchLabel = stringResource(
        if (conversationId == null) R.string.preset_default_switch else R.string.preset_enable_switch,
    )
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
                if (bindingMissing) {
                    TextButton(
                        text = stringResource(R.string.preset_binding_reset_default),
                        onClick = onResetBinding,
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = switchLabel,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = enabled, onCheckedChange = { onToggle() })
                    }
                }
            },
            onClick = if (active != null && !bindingMissing) onEdit else null,
        )
    }
}

/**
 * 行尾单选按钮：Material 单选语义，点它才是切换绑定。
 *
 * 图标只是视觉，`selectable` 的 `role = Role.RadioButton` 让读屏也念成单选，
 * 而不是一个含义不明的图标按钮。
 */
@Composable
private fun PresetSelectAction(
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (selected) {
                Icons.Rounded.RadioButtonChecked
            } else {
                Icons.Rounded.RadioButtonUnchecked
            },
            contentDescription = stringResource(R.string.preset_use_this),
            modifier = Modifier.size(22.dp),
            tint = if (selected) {
                MiuixTheme.colorScheme.primary
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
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
    PresetNotice.Switched -> R.string.preset_notice_switched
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
