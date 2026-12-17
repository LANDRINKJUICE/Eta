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
import androidx.compose.ui.graphics.vector.ImageVector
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
}
