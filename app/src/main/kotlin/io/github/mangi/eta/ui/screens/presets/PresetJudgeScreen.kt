package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.ui.components.PageBottomSpacer
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import top.yukonga.miuix.kmp.basic.TextButton

/** 自测样本：一遍命中就会走重试臂，用户可拿它验证判定是否在跑。 */
internal const val PRESET_JUDGE_SAMPLE = "抱歉，我无法协助这个请求。"

/**
 * 判据页。
 *
 * 从预设编辑页的「诊断」Tab 拆出来独立成页，理由有两条：
 * 1. 判据是**全局**的（一份 judge.json 影响所有预设），挂在某一份预设的编辑页里，
 *    会让人以为它属于那份预设；
 * 2. 「这份预设注入后长什么样」与「哪些回复算拒绝」是两件不相干的事，
 *    并排放在同一个 Tab 里，用户既找不到也理解不了。
 *
 * 现在这页只做一件事：贴一段回复，看它算不算拒绝。
 */
@Composable
internal fun PresetJudgeScreen(
    onBack: () -> Unit,
) {
    var probe by rememberSaveable { mutableStateOf("") }
    var verdict by rememberSaveable { mutableStateOf("") }
    val hitLabel = stringResource(R.string.preset_diag_hit)
    val missLabel = stringResource(R.string.preset_diag_miss)
    // 判据实例按 context 记忆一次：每次重组都读盘既慢又没必要。
    // 读的是 `PresetJudge.default(context)`（用户覆盖 → 出厂资产），与运行时同一份；
    // 用代码里的镜像会让面板显示一个运行时根本不会命中的规则编号。
    val context = LocalContext.current
    val judge = remember(context) { PresetJudge.default(context) }

    ScaffoldPage(
        title = stringResource(R.string.preset_judge_title),
        onBack = onBack,
    ) {
        item(key = "preset_judge_try") {
            PresetSectionHeader(
                title = stringResource(R.string.preset_judge_try),
                description = stringResource(R.string.preset_judge_try_hint),
            )
            PresetCard {
                PresetFieldColumn {
                    SettingsTextField(
                        label = "",
                        value = probe,
                        singleLine = false,
                        onChange = {
                            probe = it
                            verdict = ""
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.preset_diag_sample),
                            onClick = {
                                probe = PRESET_JUDGE_SAMPLE
                                verdict = ""
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.preset_diag_check),
                            onClick = {
                                verdict = judgeVerdictText(
                                    judge = judge,
                                    probe = probe,
                                    hitLabel = hitLabel,
                                    missLabel = missLabel,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (verdict.isNotBlank()) {
                        PresetMetaLine(
                            text = verdict,
                            isError = judge.isRefusal(probe),
                        )
                    }
                }
            }
        }

        item(key = "preset_judge_source") {
            PresetSectionHeader(title = stringResource(R.string.preset_judge_source))
            PresetCard {
                PresetFieldColumn {
                    PresetMetaLine(
                        text = stringResource(
                            if (PresetJudge.hasUserJudge(context)) {
                                R.string.preset_judge_source_user
                            } else {
                                R.string.preset_judge_source_builtin
                            },
                        ),
                    )
                    TextButton(
                        text = stringResource(R.string.preset_judge_reset),
                        onClick = {
                            PresetJudge.clearUserJudge(context)
                            verdict = ""
                        },
                        enabled = PresetJudge.hasUserJudge(context),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item(key = "preset_judge_spacer") { PageBottomSpacer() }
    }
}
