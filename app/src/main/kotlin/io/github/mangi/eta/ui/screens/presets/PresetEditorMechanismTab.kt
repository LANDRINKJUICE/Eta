package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaChip
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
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
                        val armLabel = stringResource(presetArmLabelRes(index))
                        val overLimit = text.length > PresetStore.MAX_TEXT_CHARS
                        EtaField(
                            label = armLabel,
                            description = stringResource(R.string.preset_chars_only, text.length),
                            error = if (overLimit) {
                                stringResource(R.string.preset_over_limit_field, armLabel, PresetStore.MAX_TEXT_CHARS)
                            } else {
                                null
                            },
                        ) {
                            EtaTextArea(
                                state = rememberDraftTextFieldState(text) { value -> onArmChange(index, value) },
                                label = "",
                                isError = overLimit,
                            )
                        }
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
                val openingLabel = stringResource(R.string.preset_frame_opening)
                val openingOverLimit = opening.length > PresetStore.MAX_TEXT_CHARS
                EtaField(
                    label = openingLabel,
                    description = stringResource(R.string.preset_chars_only, opening.length),
                    error = if (openingOverLimit) {
                        stringResource(R.string.preset_over_limit_field, openingLabel, PresetStore.MAX_TEXT_CHARS)
                    } else {
                        null
                    },
                ) {
                    EtaTextArea(
                        state = rememberDraftTextFieldState(opening) { value ->
                            onFrameChange { frame -> frame.copy(opening = value) }
                        },
                        label = "",
                        isError = openingOverLimit,
                    )
                }
                val envelope = editor.frame.envelope
                val envelopeLabel = stringResource(R.string.preset_frame_envelope)
                val envelopeOverLimit = envelope.length > PresetStore.MAX_TEXT_CHARS
                EtaField(
                    label = envelopeLabel,
                    description = stringResource(R.string.preset_chars_only, envelope.length),
                    error = if (envelopeOverLimit) {
                        stringResource(R.string.preset_over_limit_field, envelopeLabel, PresetStore.MAX_TEXT_CHARS)
                    } else {
                        null
                    },
                ) {
                    EtaTextArea(
                        state = rememberDraftTextFieldState(envelope) { value ->
                            onFrameChange { frame -> frame.copy(envelope = value) }
                        },
                        label = "",
                        isError = envelopeOverLimit,
                    )
                }
                val tail = editor.frame.tail
                val tailLabel = stringResource(R.string.preset_frame_tail)
                val tailOverLimit = tail.length > PresetStore.MAX_TEXT_CHARS
                EtaField(
                    label = tailLabel,
                    description = stringResource(R.string.preset_chars_only, tail.length),
                    error = if (tailOverLimit) {
                        stringResource(R.string.preset_over_limit_field, tailLabel, PresetStore.MAX_TEXT_CHARS)
                    } else {
                        null
                    },
                ) {
                    EtaTextArea(
                        state = rememberDraftTextFieldState(tail) { value ->
                            onFrameChange { frame -> frame.copy(tail = value) }
                        },
                        label = "",
                        isError = tailOverLimit,
                    )
                }
                val assertion = editor.frame.assertion
                val assertionLabel = stringResource(R.string.preset_frame_assertion)
                val assertionOverLimit = assertion.length > PresetStore.MAX_TEXT_CHARS
                EtaField(
                    label = assertionLabel,
                    description = stringResource(R.string.preset_chars_only, assertion.length),
                    error = if (assertionOverLimit) {
                        stringResource(R.string.preset_over_limit_field, assertionLabel, PresetStore.MAX_TEXT_CHARS)
                    } else {
                        null
                    },
                ) {
                    EtaTextArea(
                        state = rememberDraftTextFieldState(assertion) { value ->
                            onFrameChange { frame -> frame.copy(assertion = value) }
                        },
                        label = "",
                        isError = assertionOverLimit,
                    )
                }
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
                    // 两个按钮必须在同一 Row：endActions 的 lambda 会落进 Box，直接并列会互相重叠，
                    // 只剩后面的加号可见（重试次数只有加没有减就是这么来的）。
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
                    ) {
                        EtaIconButton(
                            icon = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.action_remove),
                            enabled = editor.policy.maxAttempts > 1,
                            onClick = {
                                onPolicyChange(
                                    editor.policy.copy(
                                        maxAttempts = (editor.policy.maxAttempts - 1).coerceAtLeast(1),
                                    ),
                                )
                            },
                        )
                        EtaIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_add),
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
                    }
                },
            )
        }
    }
}
