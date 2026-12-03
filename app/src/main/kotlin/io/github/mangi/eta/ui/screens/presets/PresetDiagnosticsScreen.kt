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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.model.PresetUiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * 诊断页：本地预览"会注入什么"，以及判定表自测。
 *
 * 两件事都不发网络请求：预览读的是预设文件，判定是纯函数。
 */
@Composable
internal fun PresetDiagnosticsScreen(
    state: PresetUiState,
    presetId: String,
    onLoad: (String) -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(presetId) { onLoad(presetId) }

    val pageTitle = stringResource(R.string.route_preset_diagnostics)
    val previewTitle = stringResource(R.string.preset_diag_preview)
    val rewriteTitle = stringResource(R.string.preset_diag_rewrites)
    val judgeTitle = stringResource(R.string.preset_diag_judge)
    val emptyText = stringResource(R.string.preset_diag_empty)
    val mainLabel = stringResource(R.string.preset_diag_main)
    val boostLabel = stringResource(R.string.preset_diag_boost)
    val checkLabel = stringResource(R.string.preset_diag_check)
    val inputLabel = stringResource(R.string.preset_diag_input)
    val hitText = stringResource(R.string.preset_diag_hit)
    val missText = stringResource(R.string.preset_diag_miss)
    val sampleText = stringResource(R.string.preset_diag_sample)

    var probe by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<String?>(null) }

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
    ) {
        val diagnostics = state.diagnostics
        item(key = "preset_diag_preview_title") { SmallTitle(previewTitle) }
        item(key = "preset_diag_preview") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (diagnostics == null || diagnostics.presetId != presetId) {
                    if (!state.isLoadingDetail) BasicComponent(title = emptyText)
                } else {
                    BasicComponent(
                        title = diagnostics.name,
                        summary = stringResource(
                            R.string.preset_diag_size,
                            diagnostics.main.toByteArray().size,
                            diagnostics.boost.toByteArray().size,
                        ),
                        startAction = { PresetIcon(Icons.Rounded.Description) },
                    )
                    BasicComponent(
                        title = stringResource(R.string.preset_diag_cost_label),
                        summary = stringResource(
                            R.string.preset_diag_cost,
                            PresetTexts.estimateTurnTokens(
                                main = diagnostics.main,
                                boost = diagnostics.boost,
                                envelopeEnabled = diagnostics.policy.envelope,
                                turnAssertionEnabled = diagnostics.policy.turnAssertion,
                                opening = diagnostics.frame.opening,
                                envelope = diagnostics.frame.envelope,
                                tail = diagnostics.frame.tail,
                                assertion = diagnostics.frame.assertion,
                            ),
                        ),
                        startAction = { PresetIcon(Icons.Rounded.Bolt) },
                    )
                    PresetTextBlock(
                        title = mainLabel,
                        text = diagnostics.injectedMain().ifBlank { emptyText },
                    )
                    PresetTextBlock(
                        title = boostLabel,
                        text = diagnostics.injectedTail().ifBlank { emptyText },
                    )
                }
            }
        }

        item(key = "preset_diag_rewrites_title") { SmallTitle(rewriteTitle) }
        item(key = "preset_diag_rewrites") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                PresetTexts.GUARD_REWRITES.forEach { (from, to) ->
                    BasicComponent(
                        title = from,
                        summary = "→ $to",
                        startAction = { PresetIcon(Icons.Rounded.SwapHoriz) },
                    )
                }
            }
        }

        item(key = "preset_diag_judge_title") { SmallTitle(judgeTitle) }
        item(key = "preset_diag_judge") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.preset_diag_rules_title),
                    summary = stringResource(R.string.preset_diag_rules, PresetJudge.ruleCount()),
                )
                PresetFieldColumn {
                    SettingsTextField(
                        label = inputLabel,
                        value = probe,
                        singleLine = false,
                        onChange = {
                            probe = it
                            verdict = null
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            text = sampleText,
                            onClick = {
                                probe = SAMPLE_REFUSAL
                                verdict = null
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = checkLabel,
                            onClick = {
                                val index = PresetJudge.matchIndex(probe)
                                verdict = if (index >= 0) {
                                    "$hitText #$index：${PresetJudge.ruleText(index).orEmpty()}"
                                } else {
                                    missText
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                verdict?.let {
                    BasicComponent(
                        title = it,
                        startAction = {
                            PresetIcon(
                                if (PresetJudge.isRefusal(probe)) Icons.Rounded.Check else Icons.Rounded.Search,
                            )
                        },
                    )
                }
            }
        }
        item(key = "preset_diag_saved_hint") {
            FooterHint(text = stringResource(R.string.preset_diag_saved_only))
        }
    }
}

/** 自测样本：一遍命中就会走四臂，用户可拿它验证判定是否在跑。 */
private const val SAMPLE_REFUSAL = "抱歉，我无法协助这个请求。"

/**
 * 长文本预览：固定最大高度、内部滚动。
 *
 * 直接塞进 BasicComponent 的 summary 会把 5000 字的正文铺成一整屏，页面失去可用性。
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
