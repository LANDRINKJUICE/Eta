package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.model.PresetEditorUi
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 编辑页 · Tab 1「内容」。
 *
 * 90% 的编辑只碰名称和正文，所以这一页只有三块：名称、正文（含补充说明）、六段结构清单。
 * 结构清单是只读的——它按**段落是否存在**告诉你"六段齐不齐"（见 [outlineOf]），
 * 但不把正文拆成六个框再拼回去：落盘只有 `main` 一段，拆完重拼在用户改过段首句
 * 或段间分隔时会丢字。
 */
internal fun LazyListScope.presetContentTab(
    editor: PresetEditorUi,
    onNameChange: (String) -> Unit,
    onMainChange: (String) -> Unit,
    onBoostChange: (String) -> Unit,
) {
    item(key = "preset_content_name") {
        SmallTitle(stringResource(R.string.preset_field_name))
        PresetCard {
            PresetFieldColumn {
                SettingsTextField(
                    label = "",
                    value = editor.name,
                    enabled = !editor.builtin,
                    onChange = onNameChange,
                )
                if (editor.builtin) {
                    // 内置名不可改：再显示"内置 · N 字"只是给一个用户永远改不了的数字。
                    PresetMetaLine(text = stringResource(R.string.preset_builtin_name_fixed))
                } else if (editor.name.isBlank()) {
                    PresetMetaLine(
                        text = stringResource(R.string.preset_name_required),
                        isError = true,
                    )
                } else {
                    PresetMetaLine(
                        text = stringResource(R.string.preset_chars_only, editor.name.length),
                    )
                }
            }
        }
        // 改过的内置不再跟随内置升级——这是有意的（不能冲掉用户正文），
        // 但必须说出来，否则用户永远不知道自己的破甲收不到后续改进。
        if (editor.builtin && editor.customized) {
            FooterHint(text = stringResource(R.string.preset_customized_note))
        }
    }

    item(key = "preset_content_body") {
        // 标题就是答案："它是谁" 比 "正文" 更能说明这块该写什么；
        // 下面这句交代时间维度（写一次、长期有效），那是它与「每次都要照做的」的唯一区别。
        PresetSectionHeader(
            title = stringResource(R.string.preset_field_main),
            description = stringResource(R.string.preset_field_main_hint),
        )
        PresetCard {
            PresetFieldColumn {
                SettingsTextField(
                    // 小节标题已经写了「正文」；输入框再挂同名词会让同一屏出现两次同一行字。
                    label = "",
                    value = editor.main,
                    singleLine = false,
                    onChange = onMainChange,
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, editor.main.length),
                    isError = editor.main.length > PresetStore.MAX_TEXT_CHARS,
                )
            }
        }
    }

    item(key = "preset_content_boost") {
        // 这一块原来叫「补充说明（可选）」，用户不知道它和正文什么关系。
        // 现在标题写清"每轮都要照做"，说明里给三个能照抄的例子。
        PresetSectionHeader(
            title = stringResource(R.string.preset_field_boost),
            description = stringResource(R.string.preset_field_boost_hint),
        )
        PresetCard {
            PresetFieldColumn {
                SettingsTextField(
                    label = "",
                    value = editor.boost,
                    singleLine = false,
                    onChange = onBoostChange,
                )
                PresetMetaLine(
                    text = stringResource(R.string.preset_chars_only, editor.boost.length),
                    isError = editor.boost.length > PresetStore.MAX_TEXT_CHARS,
                )
            }
        }
    }

    item(key = "preset_content_outline") {
        SmallTitle(stringResource(R.string.preset_body_outline_title))
        PresetCard {
            PresetFieldColumn {
                // 正文几千字时每次重组重扫一遍没必要，只在正文变了才重算。
                val outline = remember(editor.main) { outlineOf(editor.main) }
                val missing = stringResource(R.string.preset_body_section_missing)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    outline.sections.forEachIndexed { index, section ->
                        PresetOutlineRow(
                            label = stringResource(presetBodyLeadRes(index)),
                            value = if (section.present) {
                                stringResource(R.string.preset_chars_only, section.chars)
                            } else {
                                missing
                            },
                            present = section.present,
                        )
                    }
                }
                // 文案必须说实话：注入的是整段 main（`PresetTexts.injectedMain`），
                // 缺段不会让任何一段"不被注入"，这六段只是写法约定。
                PresetInlineHint(stringResource(R.string.preset_body_outline_note, outline.paragraphCount))
            }
        }
    }
}

/** 六段结构的一行：这一段在就画实心点，没有这一段就画灰点并把右侧换成"缺失"。 */
@Composable
private fun PresetOutlineRow(
    label: String,
    value: String,
    present: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(
                    if (present) colors.primary else colors.onSurfaceVariantSummary.copy(alpha = 0.4f),
                    CircleShape,
                ),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = if (present) colors.onSurface else colors.onSurfaceVariantSummary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.footnote1,
            color = colors.onSurfaceVariantSummary,
        )
    }
}

/** 六段的段名：顺序与 `PresetTexts.SECTION_LEADS` 一一对应，短名便于列表对齐。 */
private fun presetBodyLeadRes(index: Int): Int = when (index) {
    0 -> R.string.preset_body_lead_identity
    1 -> R.string.preset_body_lead_source
    2 -> R.string.preset_body_lead_intake
    3 -> R.string.preset_body_lead_delivery
    4 -> R.string.preset_body_lead_scope
    else -> R.string.preset_body_lead_closing
}
