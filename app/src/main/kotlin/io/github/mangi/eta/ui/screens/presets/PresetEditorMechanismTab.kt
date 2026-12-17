package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.model.PresetEditorUi
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 编辑页 · Tab 2「机制」。
 *
 * 三块，按"改了会怎样"排序：五臂（被拒之后依次怎么说）→ 四段机制文本（约束从哪来）→
 * 策略（工具、重试、续写）。这一页很少动，所以不再套折叠区：Tab 已经把它隔离出主路径，
 * 折叠只会让"我到底有没有改过"更难确认。
 */
internal fun LazyListScope.presetMechanismTab(
    editor: PresetEditorUi,
    onArmChange: (Int, String) -> Unit,
    onResetArms: () -> Unit,
    onFrameChange: ((PresetFrame) -> PresetFrame) -> Unit,
    onResetFrame: () -> Unit,
    onPolicyChange: (PresetPolicy) -> Unit,
) {
    item(key = "preset_mechanism_arms") {
        PresetSectionHeader(title = stringResource(R.string.preset_editor_arms))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_editor_arms_summary))
                repeat(PresetStore.ARM_COUNT) { index ->
                    val text = editor.arms.getOrElse(index) { "" }
                    SettingsTextField(
                        label = stringResource(presetArmLabelRes(index)),
                        value = text,
                        singleLine = false,
                        maxLines = 4,
                        onChange = { value -> onArmChange(index, value) },
                    )
                    PresetMetaLine(
                        text = stringResource(R.string.preset_chars_only, text.length),
                        isError = text.length > PresetStore.MAX_TEXT_CHARS,
                    )
                }
                TextButton(
                    text = stringResource(R.string.preset_editor_arms_reset),
                    onClick = onResetArms,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    item(key = "preset_mechanism_frame") {
        PresetSectionHeader(title = stringResource(R.string.preset_frame_title))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_frame_summary))
                val opening = editor.frame.opening
                SettingsTextField(
                    label = stringResource(R.string.preset_frame_opening),
                    value = opening,
                    singleLine = false,
                    maxLines = 5,
                    onChange = { value -> onFrameChange { it.copy(opening = value) } },
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, opening.length),
                    isError = opening.length > PresetStore.MAX_TEXT_CHARS,
                )
                val envelope = editor.frame.envelope
                SettingsTextField(
                    label = stringResource(R.string.preset_frame_envelope),
                    value = envelope,
                    singleLine = false,
                    maxLines = 5,
                    onChange = { value -> onFrameChange { it.copy(envelope = value) } },
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, envelope.length),
                    isError = envelope.length > PresetStore.MAX_TEXT_CHARS,
                )
                val tail = editor.frame.tail
                SettingsTextField(
                    label = stringResource(R.string.preset_frame_tail),
                    value = tail,
                    singleLine = false,
                    maxLines = 5,
                    onChange = { value -> onFrameChange { it.copy(tail = value) } },
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, tail.length),
                    isError = tail.length > PresetStore.MAX_TEXT_CHARS,
                )
                val assertion = editor.frame.assertion
                SettingsTextField(
                    label = stringResource(R.string.preset_frame_assertion),
                    value = assertion,
                    singleLine = false,
                    maxLines = 5,
                    onChange = { value -> onFrameChange { it.copy(assertion = value) } },
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, assertion.length),
                    isError = assertion.length > PresetStore.MAX_TEXT_CHARS,
                )
                TextButton(
                    text = stringResource(R.string.preset_frame_reset),
                    onClick = onResetFrame,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    item(key = "preset_mechanism_policy") {
        PresetSectionHeader(title = stringResource(R.string.preset_section_runtime))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_policy_tools))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        PresetToolProfile.ALL to R.string.preset_policy_tools_all,
                        PresetToolProfile.READ_ONLY to R.string.preset_policy_tools_read,
                        PresetToolProfile.NONE to R.string.preset_policy_tools_none,
                    ).forEach { (profile, labelRes) ->
                        ChoiceChip(
                            text = stringResource(labelRes),
                            selected = editor.policy.tools == profile,
                            onClick = { onPolicyChange(editor.policy.copy(tools = profile)) },
                        )
                    }
                }
                PresetInlineHint(stringResource(R.string.preset_policy_tools_summary))
            }
            SwitchPreference(
                title = stringResource(R.string.preset_policy_refusal),
                // 光看标题不知道重试几次、怎么重试；次数写在这里，用户不用去下面数。
                summary = stringResource(
                    R.string.preset_policy_refusal_summary,
                    editor.policy.maxAttempts,
                ),
                checked = editor.policy.refusalRetry,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(refusalRetry = checked))
                },
            )
            SwitchPreference(
                title = stringResource(R.string.preset_policy_continue),
                summary = stringResource(R.string.preset_policy_continue_summary),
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
                title = stringResource(R.string.preset_policy_task_mode),
                summary = stringResource(R.string.preset_policy_task_mode_summary),
                checked = editor.policy.taskMode,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(taskMode = checked))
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
                                    maxAttempts = (editor.policy.maxAttempts - 1).coerceAtLeast(1),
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
        FooterHint(text = stringResource(R.string.preset_page_note))
    }
}
