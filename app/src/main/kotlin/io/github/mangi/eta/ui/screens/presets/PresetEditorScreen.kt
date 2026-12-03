package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 预设编辑：名称、提示词、收尾段、运行策略。保存后下一次 run 生效。 */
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
    onSave: () -> Unit,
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
    val pageTitle = stringResource(R.string.route_preset_editor)
    val nameLabel = stringResource(R.string.preset_field_name)
    val mainLabel = stringResource(R.string.preset_field_main)
    val boostLabel = stringResource(R.string.preset_field_boost)
    val textTitle = stringResource(R.string.preset_section_text)
    val armsTitle = stringResource(R.string.preset_editor_arms)
    val armsSummary = stringResource(R.string.preset_editor_arms_summary)
    val armsReset = stringResource(R.string.preset_editor_arms_reset)
    val armLabels = listOf(
        stringResource(R.string.preset_editor_arm1),
        stringResource(R.string.preset_editor_arm2),
        stringResource(R.string.preset_editor_arm3),
        stringResource(R.string.preset_editor_arm4),
        stringResource(R.string.preset_editor_arm5),
    )
    val frameTitle = stringResource(R.string.preset_frame_title)
    val frameSummary = stringResource(R.string.preset_frame_summary)
    val frameOpeningLabel = stringResource(R.string.preset_frame_opening)
    val frameEnvelopeLabel = stringResource(R.string.preset_frame_envelope)
    val frameTailLabel = stringResource(R.string.preset_frame_tail)
    val frameAssertionLabel = stringResource(R.string.preset_frame_assertion)
    val frameResetLabel = stringResource(R.string.preset_frame_reset)
    val policyTitle = stringResource(R.string.preset_section_policy)
    val envelopeSwitchTitle = stringResource(R.string.preset_policy_envelope)
    val envelopeSwitchSummary = stringResource(R.string.preset_policy_envelope_summary)
    val assertionSwitchTitle = stringResource(R.string.preset_policy_assertion)
    val assertionSwitchSummary = stringResource(R.string.preset_policy_assertion_summary)
    val toolsTitle = stringResource(R.string.preset_policy_tools)
    val toolsSummary = stringResource(R.string.preset_policy_tools_summary)
    val toolsAll = stringResource(R.string.preset_policy_tools_all)
    val toolsRead = stringResource(R.string.preset_policy_tools_read)
    val toolsNone = stringResource(R.string.preset_policy_tools_none)
    val refusalTitle = stringResource(R.string.preset_policy_refusal)
    val continueTitle = stringResource(R.string.preset_policy_continue)
    val attemptsTitle = stringResource(R.string.preset_policy_attempts)
    val saveTitle = stringResource(R.string.preset_save)
    val historyTitle = stringResource(R.string.preset_history_open)
    val historySummary = stringResource(R.string.preset_history_open_summary)
    val diagnosticsTitle = stringResource(R.string.preset_diag_open)
    val diagnosticsSummary = stringResource(R.string.preset_diag_open_summary)
    val deleteTitle = stringResource(R.string.preset_delete)
    val deleteConfirmText = stringResource(R.string.preset_delete_confirm)
    val restoreConfirmText = stringResource(R.string.preset_restore_confirm)
    val discardTitle = stringResource(R.string.preset_discard_title)
    val discardMessage = stringResource(R.string.preset_discard_message)
    val discardConfirm = stringResource(R.string.preset_discard_confirm)
    val discardCancel = stringResource(R.string.preset_discard_cancel)
    val restoreTitle = stringResource(R.string.preset_restore)
    val exportTitle = stringResource(R.string.preset_export)
    val exportSummary = stringResource(R.string.preset_export_summary)
    val unsavedTitle = stringResource(R.string.preset_unsaved)
    val savedTitle = stringResource(R.string.preset_notice_saved)
    val builtinBadge = stringResource(R.string.preset_builtin_badge)
    val missingTitle = stringResource(R.string.preset_editor_missing)
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }
    val overLimitText = stringResource(R.string.preset_over_limit, PresetStore.MAX_TEXT_CHARS)
    val nameRequiredText = stringResource(R.string.preset_name_required)
    val costText = if (editor == null) {
        null
    } else {
        stringResource(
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
    }
    val editorFooterText = buildString {
        when {
            editor?.name?.isBlank() == true -> append(nameRequiredText)
            editor?.overLimit == true -> append(overLimitText)
            editor?.hasUnsavedChanges == true -> append(unsavedTitle)
            else -> append(savedTitle)
        }
        costText?.let { append("\n").append(it) }
    }

    // 有未保存改动时，返回必须先确认：正文动辄几千字，误触返回等于白改。
    val requestBack: () -> Unit = {
        if (editor?.hasUnsavedChanges == true) showDiscard = true else onBack()
    }

    ScaffoldPage(
        title = pageTitle,
        onBack = requestBack,
        overlay = {
            // 删除与恢复都不可撤销，必须二次确认。
            GlassDialog(
                show = showDelete,
                backdrop = currentGlassOverlayBackdrop(),
                title = deleteTitle,
                summary = deleteConfirmText,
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
                show = showDiscard,
                backdrop = currentGlassOverlayBackdrop(),
                title = discardTitle,
                summary = discardMessage,
                onDismissRequest = { showDiscard = false },
            ) {
                DialogActions(
                    confirmText = discardConfirm,
                    destructive = true,
                    cancelText = discardCancel,
                    onCancel = { showDiscard = false },
                    onConfirm = {
                        showDiscard = false
                        onBack()
                    },
                )
            }
            GlassDialog(
                show = showRestore,
                backdrop = currentGlassOverlayBackdrop(),
                title = restoreTitle,
                summary = restoreConfirmText,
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
        },
    ) {
        if (editor == null) {
            if (!state.isLoadingDetail) item(key = "preset_editor_empty") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = missingTitle)
                }
            }
        } else {
            item(key = "preset_editor_name") {
                val combined = editor.main + editor.boost
                val charsText = stringResource(
                    R.string.preset_chars,
                    combined.length,
                    combined.toByteArray().size,
                )
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    PresetFieldColumn {
                        SettingsTextField(
                            label = nameLabel,
                            value = editor.name,
                            enabled = !editor.builtin,
                            onChange = onNameChange,
                        )
                    }
                    BasicComponent(
                        title = buildString {
                            if (editor.builtin) append(builtinBadge).append(" · ")
                            append(charsText)
                        },
                    )
                }
            }
            item(key = "preset_editor_text") {
                SmallTitle(textTitle)
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    PresetFieldColumn {
                        SettingsTextField(
                            label = mainLabel,
                            value = editor.main,
                            singleLine = false,
                            maxLines = 12,
                            onChange = onMainChange,
                        )
                        SettingsTextField(
                            label = boostLabel,
                            value = editor.boost,
                            singleLine = false,
                            maxLines = 8,
                            onChange = onBoostChange,
                        )
                    }
                }
            }
            item(key = "preset_editor_frame") {
                SmallTitle(frameTitle)
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = frameSummary)
                    PresetFieldColumn {
                        SettingsTextField(
                            label = frameOpeningLabel,
                            value = editor.frame.opening,
                            singleLine = false,
                            maxLines = 6,
                            onChange = { value -> onFrameChange { it.copy(opening = value) } },
                        )
                        SettingsTextField(
                            label = frameEnvelopeLabel,
                            value = editor.frame.envelope,
                            singleLine = false,
                            maxLines = 6,
                            onChange = { value -> onFrameChange { it.copy(envelope = value) } },
                        )
                        SettingsTextField(
                            label = frameTailLabel,
                            value = editor.frame.tail,
                            singleLine = false,
                            maxLines = 6,
                            onChange = { value -> onFrameChange { it.copy(tail = value) } },
                        )
                        SettingsTextField(
                            label = frameAssertionLabel,
                            value = editor.frame.assertion,
                            singleLine = false,
                            maxLines = 6,
                            onChange = { value -> onFrameChange { it.copy(assertion = value) } },
                        )
                        TextButton(
                            text = frameResetLabel,
                            onClick = onResetFrame,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item(key = "preset_editor_arms") {
                SmallTitle(armsTitle)
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = armsSummary)
                    PresetFieldColumn {
                        armLabels.forEachIndexed { index, label ->
                            SettingsTextField(
                                label = label,
                                value = editor.arms.getOrElse(index) { "" },
                                singleLine = false,
                                maxLines = 5,
                                onChange = { value -> onArmChange(index, value) },
                            )
                        }
                        TextButton(
                            text = armsReset,
                            onClick = onResetArms,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item(key = "preset_editor_policy") {
                SmallTitle(policyTitle)
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    SwitchPreference(
                        title = envelopeSwitchTitle,
                        summary = envelopeSwitchSummary,
                        checked = editor.policy.envelope,
                        onCheckedChange = { checked ->
                            onPolicyChange(editor.policy.copy(envelope = checked))
                        },
                    )
                    SwitchPreference(
                        title = assertionSwitchTitle,
                        summary = assertionSwitchSummary,
                        checked = editor.policy.turnAssertion,
                        onCheckedChange = { checked ->
                            onPolicyChange(editor.policy.copy(turnAssertion = checked))
                        },
                    )
                    BasicComponent(title = toolsTitle, summary = toolsSummary)
                    listOf(
                        PresetToolProfile.ALL to toolsAll,
                        PresetToolProfile.READ_ONLY to toolsRead,
                        PresetToolProfile.NONE to toolsNone,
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
                    SwitchPreference(
                        title = refusalTitle,
                        checked = editor.policy.refusalRetry,
                        onCheckedChange = { checked ->
                            onPolicyChange(editor.policy.copy(refusalRetry = checked))
                        },
                    )
                    SwitchPreference(
                        title = continueTitle,
                        checked = editor.policy.continueOnTruncation,
                        onCheckedChange = { checked ->
                            onPolicyChange(editor.policy.copy(continueOnTruncation = checked))
                        },
                    )
                    BasicComponent(
                        title = attemptsTitle,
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
            if (noticeText != null) {
                item(key = "preset_editor_notice") {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        BasicComponent(title = noticeText)
                    }
                }
            }
            item(key = "preset_editor_footer") {
                FooterHint(text = editorFooterText)
            }
            item(key = "preset_editor_actions") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = saveTitle,
                        startAction = { PresetIcon(Icons.Rounded.Check) },
                        summary = when {
                            editor.overLimit -> overLimitText
                            editor.hasUnsavedChanges -> unsavedTitle
                            state.isSaving -> null
                            else -> savedTitle
                        },
                        enabled = editor.canSave,
                        onClick = onSave,
                    )
                    ArrowPreference(
                        title = historyTitle,
                        summary = historySummary,
                        startAction = { PresetIcon(Icons.Rounded.History) },
                        onClick = onOpenHistory,
                    )
                    ArrowPreference(
                        title = diagnosticsTitle,
                        summary = diagnosticsSummary,
                        startAction = { PresetIcon(Icons.Rounded.Insights) },
                        onClick = onOpenDiagnostics,
                    )
                    ArrowPreference(
                        title = exportTitle,
                        startAction = { PresetIcon(Icons.Rounded.Download) },
                        summary = exportSummary,
                        onClick = { exporter.launch("preset-${editor.id}.json") },
                    )
                    if (editor.builtin) {
                        ArrowPreference(
                            title = restoreTitle,
                            startAction = { PresetIcon(Icons.Rounded.RestartAlt) },
                            onClick = { showRestore = true },
                        )
                    } else {
                        ArrowPreference(
                            title = deleteTitle,
                            startAction = { PresetIcon(Icons.Rounded.Delete) },
                            onClick = { showDelete = true },
                        )
                    }
                }
            }
        }
    }
}
