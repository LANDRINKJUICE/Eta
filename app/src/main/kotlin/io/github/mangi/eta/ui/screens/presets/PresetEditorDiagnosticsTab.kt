package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
 *
 * 判据实例由调用方注入（`PresetJudge.default(context)` 读 assets），**不**用
 * `PresetJudge.ruleCount()/matchIndex()` 那组静态兼容入口：它们跑的是代码里的 fallback 镜像，
 * 与运行时真正用的词表不是同一份。只要 `judge.json` 与代码有一字之差，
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
    // 面板与运行时必须用同一份词表：静态 `PresetJudge.ruleCount()/isRefusal()` 跑的是代码里的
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

    SmallTitle(stringResource(R.string.preset_diag_preview))
    PresetCard {
        BasicComponent(
            title = editor.name.ifBlank { stringResource(R.string.preset_field_name) },
            summary = stringResource(R.string.preset_diag_size, injectedMain.length, injectedTail.length),
            startAction = { PresetIcon(Icons.Rounded.Description) },
        )
        BasicComponent(
            title = stringResource(R.string.preset_diag_cost_label),
            summary = stringResource(R.string.preset_diag_cost, estimatedTokens),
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

    // 两节之间留出分组间距：`FooterHint` 只有 12dp 下边距，紧接下一节标题会挤在一起。
    Spacer(modifier = Modifier.height(4.dp))
    SmallTitle(stringResource(R.string.preset_diag_judge))
    PresetCard {
        // 不再单独放一行"粘贴一段回复…"：输入框自己的 label 就在说这件事，
        // 同一句话说两遍是这页看起来最乱的地方。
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
                        if (judge.isRefusal(probe)) Icons.Rounded.Check else Icons.Rounded.Search,
                    )
                },
            )
        }
    }

    FooterHint(text = stringResource(R.string.preset_page_note))
}

/**
 * 长文本预览：默认显示前 12 行，展开看全文。
 *
 * 不在这里套 `verticalScroll`：它和外面的 `LazyColumn` 是两套滚动系统，手指落在预览上
 * 页面就滚不动。展开后整段交给外层列表滚，不再有嵌套滚动。
 */
@Composable
private fun PresetTextBlock(title: String, text: String) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var hasVisualOverflow by remember(text) { mutableStateOf(false) }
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
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = if (expanded) Int.MAX_VALUE else PRESET_PREVIEW_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && result.hasVisualOverflow != hasVisualOverflow) {
                    hasVisualOverflow = result.hasVisualOverflow
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        )
        if (hasVisualOverflow || expanded) {
            TextButton(
                text = stringResource(
                    if (expanded) R.string.preset_diag_collapse else R.string.preset_diag_expand,
                ),
                onClick = { expanded = !expanded },
            )
        }
    }
}

/** 折叠预览的行数；超过它才出现展开按钮。 */
private const val PRESET_PREVIEW_LINES = 12
