package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetMeta
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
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
    onOpenJudge: () -> Unit,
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

        // ── 使用预设：一行开关，不解释 ────────────────────────────
        //
        // 原来这里是一张"当前生效"大卡，写着预设名 + tagline + 开关。
        // 三处都在说同一件事：开关开着 = 在用，行尾单选 = 用哪份，名字在列表里就有。
        // 现在只留开关本身；预设名不再重复（列表里选中的那个就是它）。
        item(key = "preset_enable") {
            PresetCard {
                BasicComponent(
                    title = stringResource(R.string.preset_enable_switch),
                    endActions = {
                        if (bindingMissing) {
                            TextButton(
                                text = stringResource(R.string.preset_binding_reset_default),
                                onClick = {
                                    val fallback = if (conversationId == null) {
                                        null
                                    } else {
                                        state.defaultId?.takeIf { id -> state.presets.any { it.id == id } }
                                    }
                                    onSelect(fallback)
                                },
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            )
                        } else {
                            Switch(checked = !presetOff, onCheckedChange = {
                                onSelect(if (presetOff) enableTargetId(state) else null)
                            })
                        }
                    },
                    // 绑定指向的预设没了 / 内容空了：这两种"开了却没生效"必须说出来，
                // 否则用户只看到开关是开的、行为却回到默认。
                    summary = when {
                        bindingMissing -> stringResource(R.string.preset_binding_missing)
                        bindingEmpty -> stringResource(R.string.preset_empty_body)
                        conversationId == null -> stringResource(R.string.preset_no_conversation)
                        else -> null
                    },
                )
            }
        }

        // ── 预设列表 ────────────────────────────────────────────
        item(key = "preset_list") {
            PresetSectionHeader(title = stringResource(R.string.preset_section_list))
            PresetCard {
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
                    else -> {
                        // 生效项不再从列表里剔掉：开关一开，行尾单选就指着它，
                        // "列表里没有当前用的那份"反而更让人困惑。
                        state.presets.forEach { preset ->
                            PresetListRow(
                                preset = preset,
                                chars = presetCharsLabel(preset.chars),
                                selected = preset.id == boundId && !presetOff,
                                // 点一行 = 进入这一行的详情，和系统里所有列表一致；
                                // 切换是"从一组里选一个"，必须由明确的行尾单选按钮发起。
                                onClick = { onEdit(preset.id) },
                                onSelect = { onSelect(preset.id) },
                            )
                        }
                    }
                }
            }
        }

        // ── 新建 / 模板：两个等宽动作 ────────────────────────────
        item(key = "preset_create") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetSmallButton(
                    text = stringResource(R.string.preset_new),
                    onClick = onCreate,
                    modifier = Modifier.weight(1f),
                )
                PresetSmallButton(
                    text = stringResource(R.string.preset_templates_open),
                    onClick = onOpenTemplates,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // ── 管理：四项摊平，不折叠 ──────────────────────────────
        //
        // 原来它们藏在一个"更多"折叠项里，收起时还用一行字交代里面有什么。
        // 四项低频操作摊平只占四行，比"点开才知道有什么"更省事，也不用写那句摘要。
        item(key = "preset_manage") {
            PresetSectionHeader(title = stringResource(R.string.preset_section_manage))
            PresetCard {
                ArrowPreference(
                    title = stringResource(R.string.preset_import_export),
                    startAction = { PresetIcon(Icons.Rounded.SwapVert) },
                    onClick = { moreExpanded = !moreExpanded },
                )
                AnimatedVisibility(
                    visible = moreExpanded,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
                ) {
                    Column {
                        ArrowPreference(
                            title = stringResource(R.string.preset_import_one),
                            startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                            onClick = { importer.launch(jsonTypes) },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.preset_import_all),
                            startAction = { PresetIcon(Icons.Rounded.FileDownload) },
                            onClick = { bulkImporter.launch(jsonTypes) },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.preset_export_all),
                            startAction = { PresetIcon(Icons.Rounded.FileUpload) },
                            onClick = { bulkExporter.launch("eta-presets.json") },
                        )
                    }
                }
                ArrowPreference(
                    title = stringResource(R.string.preset_section_judge),
                    startAction = { PresetIcon(Icons.Rounded.Rule) },
                    onClick = onOpenJudge,
                )
                ArrowPreference(
                    title = stringResource(R.string.preset_audit_open),
                    startAction = { PresetIcon(Icons.Rounded.History) },
                    onClick = onOpenAudit,
                )
                SwitchPreference(
                    title = stringResource(R.string.preset_allow_model_edit),
                    checked = state.allowModelEdit,
                    onCheckedChange = onAllowModelEditChange,
                )
            }
        }
    }
}

/**
 * 预设列表的一行：图标 · 名称 · 字数 · 单选，**一行**。
 *
 * 原来用 `BasicComponent(title, summary)`，名称与字数上下两行——
 * 一屏三份预设就占掉六行文字，看着松散也乱。字数是一个数字，塞进右侧一行就够；
 * 名称为主、字数与单选靠右对齐，视线扫过去是一条直线。
 */
@Composable
private fun PresetListRow(
    preset: PresetMeta,
    chars: String,
    selected: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PresetIcon(PresetVisuals.iconOf(preset))
        Text(
            text = preset.name,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = chars,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        PresetSelectAction(selected = selected, onClick = onSelect)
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

/**
 * 列表行右侧的字数。
 *
 * 列表里只放"这份有多大"这一个数字：名字已经说明它是谁，用途点进去就看见。
 * 超过一千按 `1.2k` 写，避免行尾出现一长串数字把单选按钮挤偏。
 * 数字来自 `PresetStore.sizeOf`——正文 + 补充的**字符**数，不是字节数。
 */
@Composable
private fun presetCharsLabel(chars: Int): String {
    if (chars < 1_000) return stringResource(R.string.preset_bytes_short, chars)
    // 千位不用 `%1$.1f`：AAPT 会把 `$` 后面那个 `.` 当成 unicode 转义序列的起始，
    // 整个 values 资源直接编译失败（2026-12-17 踩过）。自己算一位小数。
    val tenths = (chars + 50) / 100
    return stringResource(R.string.preset_bytes_k, tenths / 10, tenths % 10)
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
