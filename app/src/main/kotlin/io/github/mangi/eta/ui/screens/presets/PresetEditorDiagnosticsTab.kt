package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaExpandableText
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.model.PresetEditorUi

/** 自测样本：一遍命中就会走重试臂，用户可拿它验证判定是否在跑。 */
internal const val PRESET_JUDGE_SAMPLE = "抱歉，我无法协助这个请求。"

/**
 * 判定结果文案。
 *
 * 抽成纯函数是因为这里的分支（空输入 / 命中某条规则 / 没命中）只能靠喂文本复现，
 * Compose 侧没法断言排版。`hitLabel`/`missLabel` 由调用方用 `stringResource` 准备好：
 * 拼串这一步不该被绑进组合期。
 *
 * 判据实例由调用方注入（`PresetJudge.default(context)` 读 assets），**不**用
 * 静态兼容入口（已于 2026-12-17 删除，代码里不再镜像词表）。历史上那组入口跑的是
 * 代码里的 fallback 镜像，与运行时真正用的词表不是同一份；只要 `judge.json` 与代码有一字之差，
 * 面板就会显示一个运行时根本不会命中的规则编号——那比没有面板更糟。
 */
internal fun judgeVerdictText(
    judge: PresetJudge,
    probe: String,
    hitLabel: String,
    missLabel: String,
): String {
    val index = judge.matchIndex(probe)
    return if (index >= 0) {
        "$hitLabel #$index：${judge.ruleText(index).orEmpty()}"
    } else {
        missLabel
    }
}

/**
 * 编辑页 · Tab 3「诊断」。
 *
 * 读的是**当前草稿**而不是已保存的文件：改一句、看一眼前面注入的样子，不用保存、
 * 也不用退出页面再进诊断页。三块都是本地计算，不发请求。
 */
@Composable
internal fun PresetDiagnosticsTab(
    editor: PresetEditorUi,
    probe: String,
    verdict: String,
    onProbeChange: (String) -> Unit,
    onLoadSample: () -> Unit,
    onCheck: () -> Unit,
) {
    val emptyText = stringResource(R.string.preset_diag_empty)
    // 面板与运行时必须用同一份词表：静态入口跑的是代码里的
    // fallback 镜像，而线上走 `PresetJudge.default(context)` 读 assets；两份只要差一条，
    // 判定结论就是另一回事。按 context 记忆一次，别每次重组都读盘。
    val context = LocalContext.current
    val judge = remember(context) { PresetJudge.default(context) }
    // 自测输入框每敲一个字都会重组这一屏；把三份派生文本按草稿字段记忆，
    // 避免每次按键都重扫最长 40000 字的正文。
    val derived = remember(editor.main, editor.boost, editor.frame, editor.policy) {
        Triple(
            PresetTexts.injectedMain(
                editor.main,
                editor.frame.opening,
                editor.policy.envelope,
                editor.frame.envelope,
            ),
            PresetTexts.injectedTail(editor.boost, editor.policy.envelope, editor.frame.tail),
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
    val injectedMain = derived.first
    val injectedTail = derived.second
    val estimatedTokens = derived.third
    val expandText = stringResource(R.string.preset_diag_expand)
    val collapseText = stringResource(R.string.preset_diag_collapse)

    EtaSectionHeader(text = stringResource(R.string.preset_diag_preview))
    PresetCard {
        EtaInfoItem(
            title = editor.name.ifBlank { stringResource(R.string.preset_field_name) },
            summary = stringResource(R.string.preset_diag_size, injectedMain.length, injectedTail.length),
            startAction = { PresetIcon(Icons.Rounded.Description) },
        )
        EtaInfoItem(
            title = stringResource(R.string.preset_diag_cost_label),
            summary = stringResource(R.string.preset_diag_cost, estimatedTokens),
            startAction = { PresetIcon(Icons.Rounded.Bolt) },
        )
        EtaExpandableText(
            title = stringResource(R.string.preset_diag_main),
            text = injectedMain.ifBlank { emptyText },
            expandText = expandText,
            collapseText = collapseText,
        )
        EtaExpandableText(
            title = stringResource(R.string.preset_diag_boost),
            text = injectedTail.ifBlank { emptyText },
            expandText = expandText,
            collapseText = collapseText,
        )
    }
    PresetFooterHint(text = stringResource(R.string.preset_diag_live_note))

    // 两节之间留出分组间距：`PresetFooterHint` 只有一行下边距，紧接下一节标题会挤在一起。
    Spacer(modifier = Modifier.height(EtaSpacing.xs))
    EtaSectionHeader(text = stringResource(R.string.preset_diag_judge))
    PresetCard {
        // 不再单独放一行"粘贴一段回复…"：输入框自己的 label 就在说这件事，
        // 同一句话说两遍是这页看起来最乱的地方。
        PresetFieldColumn {
            EtaTextArea(
                state = rememberDraftTextFieldState(probe, onProbeChange),
                label = stringResource(R.string.preset_diag_input),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            ) {
                // 两枚都是同款容器按钮：左边载入样本只是个辅助动作，之前用无框 text 按钮
                // 与右边描边的「检测」同排，看起来像一行字加一个框。
                EtaButton(
                    text = stringResource(R.string.preset_diag_sample),
                    onClick = onLoadSample,
                    variant = EtaButtonVariant.Outline,
                    fillWidth = true,
                    modifier = Modifier.weight(1f),
                )
                EtaButton(
                    text = stringResource(R.string.preset_diag_check),
                    onClick = onCheck,
                    variant = EtaButtonVariant.Primary,
                    fillWidth = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (verdict.isNotBlank()) {
            EtaInfoItem(
                title = verdict,
                startAction = {
                    PresetIcon(
                        if (judge.isRefusal(probe)) Icons.Rounded.Check else Icons.Rounded.Search,
                    )
                },
            )
        }
    }

    PresetFooterHint(text = stringResource(R.string.preset_page_note))
}
