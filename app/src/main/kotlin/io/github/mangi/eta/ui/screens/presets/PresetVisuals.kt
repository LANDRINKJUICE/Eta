package io.github.mangi.eta.ui.screens.presets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetMeta
import io.github.mangi.eta.agent.preset.PresetTemplate

/**
 * 预设的视觉身份：图标按**名字**取，描述按**文件**读。
 *
 * 以前 `iconOf(id)` 是一条 `when`：只有内置那几套能拿到语义图标，用户新建的永远落到
 * 同一个通用图标，列表里几条预设除了名字之外没有第二处能区分。现在两件事都交给
 * `meta.json`：`icon` 是图标名（[ICONS] 登记表的键），`tagline` 是一句话描述。
 * 界面这里只做"查表"和"回落"，不再持有第二份 id→外观的真相。
 */
internal object PresetVisuals {

    /**
     * 图标登记表。
     *
     * 键与 `meta.json` 的 `icon` 字段、以及模板的 `icon` 字段同名
     * （`shield` / `code` / `generic` / `translate` / `writing` / ……）。
     * 新增图标只在这里加一行，写作的人不必碰任何页面。
     */
    private val ICONS: Map<String, ImageVector> = mapOf(
        "shield" to Icons.Rounded.Security,
        "code" to Icons.Rounded.Code,
        "generic" to Icons.Rounded.Description,
        "translate" to Icons.Rounded.Translate,
        "writing" to Icons.Rounded.Edit,
        "code-review" to Icons.Rounded.Code,
        "data-analysis" to Icons.Rounded.Insights,
        "tutor" to Icons.Rounded.School,
        "meeting-notes" to Icons.Rounded.EventNote,
    )

    /** 名字缺失或认不出来时的落点：自定义预设、旧版 `meta.json` 都走这里。 */
    private const val FALLBACK_KEY = "generic"

    fun iconOf(meta: PresetMeta): ImageVector = icon(meta.icon)

    /** 模板库的图标也走同一张登记表，模板页不再维护第二份 `when (id)`。 */
    fun iconOf(template: PresetTemplate): ImageVector = icon(template.icon)

    private fun icon(key: String?): ImageVector =
        key?.trim()?.lowercase()?.let(ICONS::get) ?: ICONS.getValue(FALLBACK_KEY)

    /**
     * 一句话描述：`meta.json` 里写了就用它，没写（自定义预设）才回落到固定文案。
     *
     * 回落文案走字符串资源而不是写死中文，是因为它是界面文案；`tagline` 本身是用户/资产
     * 里的数据，原样显示。
     */
    @Composable
    fun taglineOf(meta: PresetMeta): String {
        // 资产里的 tagline 是中文原文；英文界面需要另一份同义文案，否则一行中文夹在英文列表里。
        val simplifiedChinese = LocalConfiguration.current.locales[0].language == "zh"
        val preferred = if (simplifiedChinese) meta.tagline else meta.taglineEn
        val fallback = if (simplifiedChinese) meta.taglineEn else meta.tagline
        val candidate = preferred.ifBlank { fallback }
        return if (candidate.isBlank()) {
            stringResource(R.string.preset_tagline_custom)
        } else {
            candidate
        }
    }
}
