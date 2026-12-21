package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaChip
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.model.PresetEditorUi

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
        EtaSectionHeader(text = stringResource(R.string.preset_editor_arms))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_editor_arms_summary))
                repeat(PresetStore.ARM_COUNT) { index ->
                    key(index) {
                        val text = editor.arms.getOrElse(index) { "" }
                        EtaTextArea(
                            state = rememberDraftTextFieldState(text) { value -> onArmChange(index, value) },
                            label = stringResource(presetArmLabelRes(index)),
                        )
                        PresetMetaLine(
                            text = stringResource(R.string.preset_chars_only, text.length),
                            isError = text.length > PresetStore.MAX_TEXT_CHARS,
                        )
                    }
                }
                EtaButton(
                    text = stringResource(R.string.preset_editor_arms_reset),
                    onClick = onResetArms,
                    variant = EtaButtonVariant.Outline,
                    fillWidth = true,
                )
            }
        }
    }

    item(key = "preset_mechanism_frame") {
        EtaSectionHeader(text = stringResource(R.string.preset_frame_title))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_frame_summary))
                val opening = editor.frame.opening
                EtaTextArea(
                    state = rememberDraftTextFieldState(opening) { value ->
                        onFrameChange { frame -> frame.copy(opening = value) }
                    },
                    label = stringResource(R.string.preset_frame_opening),
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, opening.length),
                    isError = opening.length > PresetStore.MAX_TEXT_CHARS,
                )
                val envelope = editor.frame.envelope
                EtaTextArea(
                    state = rememberDraftTextFieldState(envelope) { value ->
                        onFrameChange { frame -> frame.copy(envelope = value) }
                    },
                    label = stringResource(R.string.preset_frame_envelope),
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, envelope.length),
                    isError = envelope.length > PresetStore.MAX_TEXT_CHARS,
                )
                val tail = editor.frame.tail
                EtaTextArea(
                    state = rememberDraftTextFieldState(tail) { value ->
                        onFrameChange { frame -> frame.copy(tail = value) }
                    },
                    label = stringResource(R.string.preset_frame_tail),
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, tail.length),
                    isError = tail.length > PresetStore.MAX_TEXT_CHARS,
                )
                val assertion = editor.frame.assertion
                EtaTextArea(
                    state = rememberDraftTextFieldState(assertion) { value ->
                        onFrameChange { frame -> frame.copy(assertion = value) }
                    },
                    label = stringResource(R.string.preset_frame_assertion),
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, assertion.length),
                    isError = assertion.length > PresetStore.MAX_TEXT_CHARS,
                )
                EtaButton(
                    text = stringResource(R.string.preset_frame_reset),
                    onClick = onResetFrame,
                    variant = EtaButtonVariant.Outline,
                    fillWidth = true,
                )
            }
        }
    }

    item(key = "preset_mechanism_policy") {
        EtaSectionHeader(text = stringResource(R.string.preset_section_runtime))
        PresetCard {
            PresetFieldColumn {
                PresetInlineHint(stringResource(R.string.preset_policy_tools))
                Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s)) {
                    listOf(
                        PresetToolProfile.ALL to R.string.preset_policy_tools_all,
                        PresetToolProfile.READ_ONLY to R.string.preset_policy_tools_read,
                        PresetToolProfile.NONE to R.string.preset_policy_tools_none,
                    ).forEach { (profile, labelRes) ->
                        EtaChip(
                            text = stringResource(labelRes),
                            selected = editor.policy.tools == profile,
                            onClick = { onPolicyChange(editor.policy.copy(tools = profile)) },
                        )
                    }
                }
                PresetInlineHint(stringResource(R.string.preset_policy_tools_summary))
            }
            EtaSwitchItem(
                title = stringResource(R.string.preset_policy_refusal),
                checked = editor.policy.refusalRetry,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(refusalRetry = checked))
                },
            )
            EtaSwitchItem(
                title = stringResource(R.string.preset_policy_continue),
                checked = editor.policy.continueOnTruncation,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(continueOnTruncation = checked))
                },
            )
            EtaSwitchItem(
                title = stringResource(R.string.preset_policy_envelope),
                summary = stringResource(R.string.preset_policy_envelope_summary),
                checked = editor.policy.envelope,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(envelope = checked))
                },
            )
            EtaSwitchItem(
                title = stringResource(R.string.preset_policy_task_mode),
                summary = stringResource(R.string.preset_policy_task_mode_summary),
                checked = editor.policy.taskMode,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(taskMode = checked))
                },
            )
            EtaSwitchItem(
                title = stringResource(R.string.preset_policy_assertion),
                summary = stringResource(R.string.preset_policy_assertion_summary),
                checked = editor.policy.turnAssertion,
                onCheckedChange = { checked ->
                    onPolicyChange(editor.policy.copy(turnAssertion = checked))
                },
            )
            EtaInfoItem(
                title = stringResource(R.string.preset_policy_attempts),
                summary = editor.policy.maxAttempts.toString(),
                endActions = {
                    EtaTextButton(
                        text = "−",
                        enabled = editor.policy.maxAttempts > 1,
                        onClick = {
                            onPolicyChange(
                                editor.policy.copy(
                                    maxAttempts = (editor.policy.maxAttempts - 1).coerceAtLeast(1),
                                ),
                            )
                        },
                    )
                    EtaTextButton(
                        text = "+",
                        enabled = editor.policy.maxAttempts < PresetPolicy.MAX_ATTEMPTS_LIMIT,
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
        PresetFooterHint(text = stringResource(R.string.preset_page_note))
    }
}
