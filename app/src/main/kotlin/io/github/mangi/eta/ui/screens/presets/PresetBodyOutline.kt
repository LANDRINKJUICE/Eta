package io.github.mangi.eta.ui.screens.presets

import io.github.mangi.eta.agent.preset.PresetTexts

/** 六段里的一段：这一段在不在、占多少字。 */
internal data class PresetBodySection(
    val chars: Int,
    val present: Boolean,
)

/** 正文的结构视图：段数 + 前六段的落位。 */
internal data class PresetBodyOutline(
    val paragraphCount: Int,
    val sections: List<PresetBodySection>,
)

/**
 * 把正文按**段落是否存在**过一遍，用来看六段齐不齐。
 *
 * 以前是拿 `PresetTexts.SECTION_LEADS` 的六句中文段首做精确子串匹配（还要求出现顺序递增），
 * 结果是"从模板建的预设 100% 显示 6 行缺失"——因为六份出厂模板的正文根本不含那六句：
 * 那六句是校验用的**期望值**，不是正文的一部分。用户改写过段首句、或正文写成英文，也都误报。
 *
 * 现在只判段落：按空行分段，第 i 段在就是"这一段在"，与段首句长什么样无关。
 * 段名（身份/出处/…）只是给用户对齐写法用的标签，不参与判定，也不参与落盘——
 * 落盘始终只有 `main` 一段，这里绝不把正文拆成六个框再拼回去。
 */
internal fun outlineOf(body: String): PresetBodyOutline {
    val paragraphs = paragraphsOf(body)
    return PresetBodyOutline(
        paragraphCount = paragraphs.size,
        sections = PresetTexts.SECTION_LEADS.indices.map { index ->
            val text = paragraphs.getOrNull(index)
            PresetBodySection(chars = text?.length ?: 0, present = text != null)
        },
    )
}

/** 按空行分段并去掉空段：六个 `.md` 拼出来的正文正是这个形状。 */
internal fun paragraphsOf(body: String): List<String> =
    body.split(PARAGRAPH_BREAK).map { it.trim() }.filter { it.isNotEmpty() }

private val PARAGRAPH_BREAK = Regex("\\n\\s*\\n")
