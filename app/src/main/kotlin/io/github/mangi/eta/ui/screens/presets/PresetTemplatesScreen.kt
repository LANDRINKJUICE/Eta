package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetTemplates
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetUiState
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle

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
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(title = noticeText)
                }
            }
        }
        item(key = "preset_templates") {
            SmallTitle(sectionTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                PresetTemplates.ALL.forEach { template ->
                    ArrowPreference(
                        title = template.name,
                        summary = template.summary,
                        startAction = { PresetIcon(iconOfTemplate(template.id)) },
                        onClick = { onPick(template.id) },
                    )
                }
            }
            FooterHint(text = noteText)
        }
    }
}

/** 模板左侧图标：每类给一个语义图标，扫一眼能分清。 */
private fun iconOfTemplate(templateId: String) = when (templateId) {
    "translate" -> Icons.Rounded.Translate
    "writing" -> Icons.Rounded.Edit
    "code-review" -> Icons.Rounded.Code
    "data-analysis" -> Icons.Rounded.Insights
    "tutor" -> Icons.Rounded.School
    else -> Icons.Rounded.EventNote
}
