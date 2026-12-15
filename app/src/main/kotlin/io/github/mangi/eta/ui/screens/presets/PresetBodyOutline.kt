package io.github.mangi.eta.ui.screens.presets

import io.github.mangi.eta.agent.preset.PresetTexts

/** 正文里一段的落位：段首句命中没有、这一段占多少字。 */
internal data class PresetBodySection(
    val lead: String,
    val chars: Int,
    val present: Boolean,
)

/**
 * 按六段的段首句把正文过一遍，用来看"六段齐不齐"。
 *
 * 只读，不参与落盘，也**不把正文拆成六个输入框再拼回去**：落盘只有 `main` 一段，
 * 拆完重拼在两种情况下会丢字——用户删掉/改写了某句段首，或段间分隔被手动调过。
 * 几千字的正文不能拿来做这种往返，所以这里只算"哪几段在、各占多少字"。
 */
internal fun outlineOf(body: String): List<PresetBodySection> {
    val leads = PresetTexts.SECTION_LEADS
    val starts = IntArray(leads.size) { -1 }
    var cursor = 0
    leads.forEachIndexed { index, lead ->
        val at = body.indexOf(lead, cursor)
        if (at >= 0) {
            starts[index] = at
            cursor = at + lead.length
        }
    }
    return leads.mapIndexed { index, lead ->
        val start = starts[index]
        if (start < 0) {
            PresetBodySection(lead = lead, chars = 0, present = false)
        } else {
            val next = starts.drop(index + 1).firstOrNull { it > start } ?: body.length
            PresetBodySection(lead = lead, chars = (next - start).coerceAtLeast(0), present = true)
        }
    }
}