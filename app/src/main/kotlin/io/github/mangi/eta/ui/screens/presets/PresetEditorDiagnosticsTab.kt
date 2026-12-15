package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.model.PresetEditorUi
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 自测样本：一遍命中就会走重试臂，用户可拿它验证判定是否在跑。 */
internal const val PRESET_JUDGE_SAMPLE = "抱歉，我无法协助这个请求。"

/**
 * 判定结果文案。
 *
 * 抽成纯函数是因为这里的分支（空输入 / 命中某条规则 / 没命中）只能靠喂文本复现，
 * Compose 侧没法断言排版。`hitLabel`/`missLabel` 由调用方用 `stringResource` 准备好：
 * 拼串这一步不该被绑进组合期。
 */
internal fun judgeVerdictText(probe: String, hitLabel: String, missLabel: String): String {
    val index = PresetJudge.matchIndex(probe)
    return if (index >= 0) {
        "$hitLabel #$index：${PresetJudge.ruleText(index).orEmpty()}"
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
    val injectedMain = PresetTexts.injectedMain(
        editor.main,
        editor.frame.opening,
        editor.policy.envelope,
        editor.frame.envelope,
    )
    val injectedTail = PresetTexts.injectedTail(editor.boost, editor.policy.envelope, editor.frame.tail)

    SmallTitle(stringResource(R.string.preset_diag_preview))
    PresetCard {
        BasicComponent(
            title = editor.name.ifBlank { stringResource(R.string.preset_field_name) },
            summary = stringResource(R.string.preset_diag_size, injectedMain.length, injectedTail.length),
            startAction = { PresetIcon(Icons.Rounded.Description) },
        )
        BasicComponent(
            title = stringResource(R.string.preset_diag_cost_label),
            summary = stringResource(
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
            ),
            startAction = { PresetIcon(Icons.Rounded.Bolt) },
        )
        PresetTextBlock(
            title = stringResource(R.string.preset_diag_main),
            text = injectedMain.ifBlank { emptyText },
        )
        PresetTextBlock(
            title = stringResource(R.string.preset_diag_boost),
            text = injectedTail.ifBlank { emptyText },
        )
    }
    FooterHint(text = stringResource(R.string.preset_diag_live_note))

    SmallTitle(stringResource(R.string.preset_diag_judge))
    PresetCard {
        BasicComponent(
            title = stringResource(R.string.preset_diag_rules_title),
            summary = stringResource(R.string.preset_diag_rules, PresetJudge.ruleCount()),
        )
        PresetFieldColumn {
            SettingsTextField(
                label = stringResource(R.string.preset_diag_input),
                value = probe,
                singleLine = false,
                onChange = onProbeChange,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = stringResource(R.string.preset_diag_sample),
                    onClick = onLoadSample,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.preset_diag_check),
                    onClick = onCheck,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (verdict.isNotBlank()) {
            BasicComponent(
                title = verdict,
                startAction = {
                    PresetIcon(
                        if (PresetJudge.isRefusal(probe)) Icons.Rounded.Check else Icons.Rounded.Search,
                    )
                },
            )
        }
    }

    SmallTitle(stringResource(R.string.preset_diag_rewrites))
    PresetCard {
        PresetTexts.GUARD_REWRITES.forEach { (from, to) ->
            BasicComponent(
                title = from,
                summary = "→ $to",
                startAction = { PresetIcon(Icons.Rounded.SwapHoriz) },
            )
        }
    }
    FooterHint(text = stringResource(R.string.preset_page_note))
}

/**
 * 长文本预览：固定最大高度、内部滚动。
 *
 * 直接塞进 BasicComponent 的 summary 会把几千字的正文铺成一整屏，页面失去可用性。
 */
@Composable
private fun PresetTextBlock(title: String, text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onBackground,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}