package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 预设编辑。
 *
 * 排版按"改动频率"分四段，而不是按数据结构分：
 * - 内容：名称与正文，90% 的编辑只碰这里，所以放在最前、最松；
 * - 机制：前后声明与被拒绝时的引导，默认折叠，用摘要说明"有没有改过"；
 * - 运行：工具档位与三个开关；
 * - 这个预设：预览、历史、复制、导出、删除——都是低频且不可逆的操作，压到最底。
 *
 * 以前把 12 个输入框平铺在一屏，最常改的正文和几乎不改的 5 条引导长得一模一样，
 * 找不到重点。现在首屏只有名称与正文两个框。
 *
 * 保存改成底部固定条：有改动才浮出，不用滚到页面最底才能存。
 */
@Composable
internal fun PresetEditorScreen(
    state: PresetUiState,
    presetId: String,
    onLoad: () -> Unit,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onMainChange: (String) -> Unit,
    onBoostChange: (String) -> Unit,
    onPolicyChange: (PresetPolicy) -> Unit,
    onArmChange: (Int, String) -> Unit,
    onResetArms: () -> Unit,
    onFrameChange: ((PresetFrame) -> PresetFrame) -> Unit,
    onResetFrame: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDuplicate: () -> Unit,
    onSave: () -> Unit,
    onDiscardChanges: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit,
    onExport: (Uri) -> Unit,
    onNoticeShown: () -> Unit,
) {
    // 只在"这个预设还没进编辑器"时读盘：从历史/诊断返回时编辑器仍在内存里，
    // 重新读盘会把用户没保存的改动直接覆盖掉。
    LaunchedEffect(presetId) {
        if (state.editor?.id != presetId) onLoad()
    }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showRestore by rememberSaveable { mutableStateOf(false) }
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    // true = 放弃后离开页面；false = 放弃后留在编辑器（底部保存条的"放弃"）
    var discardThenLeave by rememberSaveable { mutableStateOf(false) }
    var boostExpanded by rememberSaveable { mutableStateOf(false) }
    var frameExpanded by rememberSaveable { mutableStateOf(false) }
    var armsExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    val exporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) onExport(uri)
    }

    val editor = state.editor?.takeIf { it.id == presetId }
    val listState = rememberLazyListState()
    val isContentScrolled by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }

    // 有未保存改动时，返回必须先确认：正文动辄几千字，误触返回等于白改。
    val requestBack: () -> Unit = {
        if (editor?.hasUnsavedChanges == true) {
            discardThenLeave = true
            showDiscard = true
        } else {
            onBack()
        }
    }

    PageScaffold(
        title = stringResource(R.string.route_preset_editor),
        onBack = requestBack,
        isContentScrolled = isContentScrolled,
        overlay = {
            val backdrop = currentGlassOverlayBackdrop()
            GlassDialog(
                show = showDelete,
                backdrop = backdrop,
                title = stringResource(R.string.preset_delete),
                summary = stringResource(R.string.preset_delete_confirm),
                onDismissRequest = { showDelete = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_delete),
                    destructive = true,
                    onCancel = { showDelete = false },
                    onConfirm = {
                        showDelete = false
                        onDelete()
                    },
                )
            }
            GlassDialog(
                show = showRestore,
                backdrop = backdrop,
                title = stringResource(R.string.preset_restore),
                summary = stringResource(R.string.preset_restore_confirm),
                onDismissRequest = { showRestore = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_restore),
                    destructive = true,
                    onCancel = { showRestore = false },
                    onConfirm = {
                        showRestore = false
                        onRestore()
                    },
                )
            }
            GlassDialog(
                show = showDiscard,
                backdrop = backdrop,
                title = stringResource(
                    if (discardThenLeave) R.string.preset_discard_title else R.string.preset_discard_revert_title,
                ),
                summary = stringResource(
                    if (discardThenLeave) R.string.preset_discard_message else R.string.preset_discard_revert_message,
                ),
                onDismissRequest = { showDiscard = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_discard_confirm),
                    cancelText = stringResource(R.string.preset_discard_cancel),
                    destructive = true,
                    onCancel = { showDiscard = false },
                    onConfirm = {
                        showDiscard = false
                        if (discardThenLeave) onBack() else onDiscardChanges()
                    },
                )
            }
        },
    ) { paddingValues, scrollBehavior, sidePadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = sidePadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (editor == null) {
                    if (!state.isLoadingDetail) {
                        item(key = "preset_editor_empty") {
                            PresetCard {
                                BasicComponent(title = stringResource(R.string.preset_editor_missing))
                            }
                        }
                    }
                } else {
                    if (noticeText != null) {
                        item(key = "preset_editor_notice") {
                            PresetNoticeLine(text = noticeText)
                        }
                    }
                    item(key = "preset_editor_content_title") {
                        SmallTitle(stringResource(R.string.preset_section_content))
                    }
                    item(key = "preset_editor_basic") {
                        PresetCard {
                            PresetFieldColumn {
                                SettingsTextField(
                                    label = stringResource(R.string.preset_field_name),
                                    value = editor.name,
                                    enabled = !editor.builtin,
                                    onChange = onNameChange,
                                )
                                val combined = editor.main + editor.boost
                                val charsText = stringResource(
                                    R.string.preset_chars,
                                    combined.length,
                                    combined.toByteArray().size,
                                )
                                val badgeText = stringResource(R.string.preset_builtin_badge)
                                val meta = if (editor.builtin) "$badgeText · $charsText" else charsText
                                if (editor.name.isBlank()) {
                                    PresetMetaLine(
                                        text = stringResource(R.string.preset_name_required),
                                        isError = true,
                                    )
                                } else {
                                    PresetMetaLine(text = meta, isError = editor.overLimit)
                                }
                            }
                        }
                        // 改过的内置不再跟随内置升级——这是有意的（不能冲掉用户正文），
                        // 但必须说出来，否则用户永远不知道自己的创造模式收不到后续改进。
                        if (editor.builtin && editor.customized) {
                            FooterHint(text = stringResource(R.string.preset_customized_note))
                        }
                        val costText = stringResource(
                            R.string.preset_diag_cost,
                            PresetTexts.estimateTurnTokens(
                                main = editor.main,
                                boost = editor.boost,
                                envelopeEnabled = editor.policy.envelope,
                                turnAssertionEnabled = editor.policy.turnAssertion,
                                opening = editor.frame.opening,
                                envelope = editor.frame.envelope,
                                tail = editor.frame.tail,
                                assertion = editor.frame.assertion,
                            ),
                        )
                        FooterHint(text = costText)
                    }
                    item(key = "preset_editor_main") {
                        PresetCard {
                            PresetFieldColumn {
                                SettingsTextField(
                                    label = stringResource(R.string.preset_field_main),
                                    value = editor.main,
                                    singleLine = false,
                                    maxLines = 14,
                                    onChange = onMainChange,
                                )
                            }
                        }
                    }
                    item(key = "preset_editor_boost") {
                        PresetCollapsibleCard(
                            title = stringResource(R.string.preset_field_boost),
                            summary = if (editor.boost.isBlank()) {
                                stringResource(R.string.preset_collapsed_empty)
                            } else {
                                stringResource(R.string.preset_collapsed_chars, editor.boost.length)
                            },
                            expanded = boostExpanded,
                            onToggle = { boostExpanded = !boostExpanded },
                        ) {
                            SettingsTextField(
                                label = stringResource(R.string.preset_field_boost),
                                value = editor.boost,
                                singleLine = false,
                                maxLines = 8,
                                onChange = onBoostChange,
                            )
                            PresetInlineHint(stringResource(R.string.preset_field_boost_hint))
                        }
                    }
                    item(key = "preset_editor_mechanism_title") {
                        SmallTitle(stringResource(R.string.preset_section_mechanism))
                    }
                    item(key = "preset_editor_frame") {
                        val frameCount = listOf(
                            editor.frame.opening,
                            editor.frame.envelope,
                            editor.frame.tail,
                            editor.frame.assertion,
                        ).count { it.isNotBlank() }
                        PresetCollapsibleCard(
                            title = stringResource(R.string.preset_frame_title),
                            summary = if (frameCount == 0) {
                                stringResource(R.string.preset_frame_summary_default)
                            } else {
                                stringResource(R.string.preset_frame_summary_custom, frameCount)
                            },
                            expanded = frameExpanded,
                            onToggle = { frameExpanded = !frameExpanded },
                        ) {
                            PresetInlineHint(stringResource(R.string.preset_frame_summary))
                            SettingsTextField(
                                label = stringResource(R.string.preset_frame_opening),
                                value = editor.frame.opening,
                                singleLine = false,
                                maxLines = 5,
                                onChange = { value -> onFrameChange { it.copy(opening = value) } },
                            )
                            SettingsTextField(
                                label = stringResource(R.string.preset_frame_envelope),
                                value = editor.frame.envelope,
                                singleLine = false,
                                maxLines = 5,
                                onChange = { value -> onFrameChange { it.copy(envelope = value) } },
                            )
                            SettingsTextField(
                                label = stringResource(R.string.preset_frame_tail),
                                value = editor.frame.tail,
                                singleLine = false,
                                maxLines = 5,
                                onChange = { value -> onFrameChange { it.copy(tail = value) } },
                            )
                            SettingsTextField(
                                label = stringResource(R.string.preset_frame_assertion),
                                value = editor.frame.assertion,
                                singleLine = false,
                                maxLines = 5,
                                onChange = { value -> onFrameChange { it.copy(assertion = value) } },
                            )
                            TextButton(
                                text = stringResource(R.string.preset_frame_reset),
                                onClick = onResetFrame,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = "preset_editor_arms") {
                        val defaults = PresetStore.seedArms(editor.id)
                            .ifEmpty { PresetTexts.defaultArms() }
                        val customCount = editor.arms.indices.count { index ->
                            val value = editor.arms[index]
                            value.isNotBlank() && value != defaults.getOrNull(index)
                        }
                        PresetCollapsibleCard(
                            title = stringResource(R.string.preset_editor_arms),
                            summary = if (customCount == 0) {
                                stringResource(
                                    R.string.preset_arms_summary_default,
                                    PresetStore.ARM_COUNT,
                                )
                            } else {
                                stringResource(
                                    R.string.preset_arms_summary_custom,
                                    PresetStore.ARM_COUNT,
                                    customCount,
                                )
                            },
                            expanded = armsExpanded,
                            onToggle = { armsExpanded = !armsExpanded },
                        ) {
                            PresetInlineHint(stringResource(R.string.preset_editor_arms_summary))
                            repeat(PresetStore.ARM_COUNT) { index ->
                                SettingsTextField(
                                    label = armLabel(index),
                                    value = editor.arms.getOrElse(index) { "" },
                                    singleLine = false,
                                    maxLines = 4,
                                    onChange = { value -> onArmChange(index, value) },
                                )
                            }
                            TextButton(
                                text = stringResource(R.string.preset_editor_arms_reset),
                                onClick = onResetArms,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = "preset_editor_tools_title") {
                        SmallTitle(stringResource(R.string.preset_policy_tools))
                    }
                    item(key = "preset_editor_tools") {
                        PresetCard {
                            listOf(
                                PresetToolProfile.ALL to stringResource(R.string.preset_policy_tools_all),
                                PresetToolProfile.READ_ONLY to stringResource(R.string.preset_policy_tools_read),
                                PresetToolProfile.NONE to stringResource(R.string.preset_policy_tools_none),
                            ).forEach { (profile, label) ->
                                BasicComponent(
                                    title = label,
                                    endActions = {
                                        if (editor.policy.tools == profile) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    onClick = { onPolicyChange(editor.policy.copy(tools = profile)) },
                                )
                            }
                        }
                        FooterHint(text = stringResource(R.string.preset_policy_tools_summary))
                    }
                    item(key = "preset_editor_runtime_title") {
                        SmallTitle(stringResource(R.string.preset_section_runtime))
                    }
                    item(key = "preset_editor_switches") {
                        PresetCard {
                            SwitchPreference(
                                title = stringResource(R.string.preset_policy_refusal),
                                checked = editor.policy.refusalRetry,
                                onCheckedChange = { checked ->
                                    onPolicyChange(editor.policy.copy(refusalRetry = checked))
                                },
                            )
                            SwitchPreference(
                                title = stringResource(R.string.preset_policy_continue),
                                checked = editor.policy.continueOnTruncation,
                                onCheckedChange = { checked ->
                                    onPolicyChange(editor.policy.copy(continueOnTruncation = checked))
                                },
                            )
                            SwitchPreference(
                                title = stringResource(R.string.preset_policy_envelope),
                                summary = stringResource(R.string.preset_policy_envelope_summary),
                                checked = editor.policy.envelope,
                                onCheckedChange = { checked ->
                                    onPolicyChange(editor.policy.copy(envelope = checked))
                                },
                            )
                            SwitchPreference(
                                title = stringResource(R.string.preset_policy_assertion),
                                summary = stringResource(R.string.preset_policy_assertion_summary),
                                checked = editor.policy.turnAssertion,
                                onCheckedChange = { checked ->
                                    onPolicyChange(editor.policy.copy(turnAssertion = checked))
                                },
                            )
                            BasicComponent(
                                title = stringResource(R.string.preset_policy_attempts),
                                summary = editor.policy.maxAttempts.toString(),
                                endActions = {
                                    TextButton(
                                        text = "−",
                                        enabled = editor.policy.maxAttempts > 1,
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        onClick = {
                                            onPolicyChange(
                                                editor.policy.copy(
                                                    maxAttempts = (editor.policy.maxAttempts - 1)
                                                        .coerceAtLeast(1),
                                                ),
                                            )
                                        },
                                    )
                                    TextButton(
                                        text = "+",
                                        enabled = editor.policy.maxAttempts < PresetPolicy.MAX_ATTEMPTS_LIMIT,
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        onClick = {
                                            onPolicyChange(
                                                editor.policy.copy(
                                                    maxAttempts = (editor.policy.maxAttempts + 1)
                                                        .coerceAtMost(PresetPolicy.MAX_ATTEMPTS_LIMIT),
                                                ),
                                            )
                                        },
                                    )
                                },
                            )
                        }
                    }
                    item(key = "preset_editor_manage_title") {
                        SmallTitle(stringResource(R.string.preset_section_manage))
                    }
                    item(key = "preset_editor_manage") {
                        PresetCard {
                            ArrowPreference(
                                title = stringResource(R.string.preset_diag_open),
                                summary = stringResource(R.string.preset_diag_open_summary),
                                startAction = { PresetIcon(Icons.Rounded.Insights) },
                                onClick = onOpenDiagnostics,
                            )
                            ArrowPreference(
                                title = stringResource(R.string.preset_history_open),
                                summary = stringResource(R.string.preset_history_open_summary),
                                startAction = { PresetIcon(Icons.Rounded.History) },
                                onClick = onOpenHistory,
                            )
                            ArrowPreference(
                                title = stringResource(R.string.preset_duplicate),
                                startAction = { PresetIcon(Icons.Rounded.ContentCopy) },
                                onClick = onDuplicate,
                            )
                            ArrowPreference(
                                title = stringResource(R.string.preset_export),
                                summary = stringResource(R.string.preset_export_summary),
                                startAction = { PresetIcon(Icons.Rounded.Download) },
                                onClick = { exporter.launch("preset-${editor.id}.json") },
                            )
                            if (editor.builtin) {
                                ArrowPreference(
                                    title = stringResource(R.string.preset_restore),
                                    startAction = { PresetIcon(Icons.Rounded.RestartAlt) },
                                    onClick = { showRestore = true },
                                )
                            } else {
                                ArrowPreference(
                                    title = stringResource(R.string.preset_delete),
                                    startAction = { PresetIcon(Icons.Rounded.Delete) },
                                    onClick = { showDelete = true },
                                )
                            }
                        }
                    }
                    item(key = "preset_editor_footer") {
                        FooterHint(text = stringResource(R.string.preset_page_note))
                    }
                }
            }
            if (editor != null) {
                PresetSaveBar(
                    visible = editor.hasUnsavedChanges || state.isSaving,
                    overLimit = editor.overLimit,
                    canSave = editor.canSave,
                    isSaving = state.isSaving,
                    onDiscard = {
                        discardThenLeave = false
                        showDiscard = true
                    },
                    onSave = onSave,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** 五条引导的标题：顺序固定，文案随语言切换。 */
@Composable
private fun armLabel(index: Int): String = stringResource(
    when (index) {
        0 -> R.string.preset_editor_arm1
        1 -> R.string.preset_editor_arm2
        2 -> R.string.preset_editor_arm3
        3 -> R.string.preset_editor_arm4
        else -> R.string.preset_editor_arm5
    },
)
