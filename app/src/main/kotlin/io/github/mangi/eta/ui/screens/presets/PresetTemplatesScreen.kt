package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetTemplates
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetUiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * 模板库：只读列表，点一下克隆成自定义预设。
 *
 * 模板不进索引、不占存储——它是代码常量。这样模板永远是最新文案，
 * 用户克隆出来的副本才是他自己负责的那一份。
 */
@Composable
internal fun PresetTemplatesScreen(
    state: PresetUiState,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    onNoticeShown: () -> Unit,
) {
    val pageTitle = stringResource(R.string.route_preset_templates)
    val sectionTitle = stringResource(R.string.preset_templates_section)
    val noteText = stringResource(R.string.preset_templates_note)
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
    ) {
        if (noticeText != null) {
            item(key = "preset_templates_notice") {
                PresetNoticeLine(text = noticeText)
            }
        }
        item(key = "preset_templates") {
            SmallTitle(sectionTitle)
            PresetCard {
                PresetTemplates.ALL.forEach { template ->
                    BasicComponent(
                        title = stringResource(template.nameRes),
                        summary = stringResource(template.summaryRes),
                        startAction = { PresetIcon(PresetVisuals.iconOf(template)) },
                        endActions = {
                            TextButton(
                                text = stringResource(R.string.preset_template_clone),
                                onClick = { onPick(template.id) },
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            )
                        },
                        onClick = { onPick(template.id) },
                    )
                }
            }
            FooterHint(text = noteText)
        }
    }
}
