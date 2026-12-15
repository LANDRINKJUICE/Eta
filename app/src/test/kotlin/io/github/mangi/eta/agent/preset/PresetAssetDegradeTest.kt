package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 出厂资产"缺一段"时的降级规则（B-01）。
 *
 * 以前 `readPreset` 只要有一个文件读不到就把整份丢掉。于是"少一个 `scope.md`"在界面上
 * 表现为"破甲变成了一份我自己写的普通预设"：图标、副标题、`.custom` 保护、出厂身份
 * 一起消失（`isBuiltinId` 依赖资产），用户看不出只是少了一个文件。
 *
 * 现在硬失败只剩两处：`meta.json` 读不到（没有名称/域/档位，降级出来的是假出厂预设）、
 * 六段正文全空（这份确实没有可注入的内容）。
 */
class PresetAssetDegradeTest {

    /**
     * 六段正文的文件名。
     *
     * `PresetTemplateBuilder.SECTION_FILES` 是 private，这里按落盘契约抄一份：
     * 有人改资产文件名时这条用例会红，而不是让降级规则悄悄失效。
     */
    private val sections = listOf("identity.md", "source.md", "intake.md", "delivery.md", "scope.md", "closing.md")

    @Test
    fun missingSectionKeepsWholePresetAndOnlyLosesThatSection() {
        val full = PresetTestAssets.template(PresetTexts.ID_ARMOR)
        val armor = requireNotNull(
            load(removed = setOf("presets/${PresetTexts.ID_ARMOR}/scope.md"))
                .firstOrNull { it.id == PresetTexts.ID_ARMOR },
        ) { "少一段不能让整份出厂预设消失" }

        assertTrue("其余五段必须照常拼进正文", armor.main.isNotBlank())
        assertTrue("丢的那一段不能再出现在正文里", armor.main.length < full.main.length)
        assertEquals("缺失的段不能连累强化段", full.boost, armor.boost)
        assertEquals("缺失的段不能连累五臂", full.arms, armor.arms)
        assertEquals("缺失的段不能连累机制文本", full.frame, armor.frame)
    }

    @Test
    fun missingFrameFallsBackToDefaultMechanismText() {
        val armor = requireNotNull(
            load(removed = setOf("presets/${PresetTexts.ID_ARMOR}/frame.json"))
                .firstOrNull { it.id == PresetTexts.ID_ARMOR },
        ) { "frame.json 缺失同样不该让整份消失" }
        assertEquals("机制文本缺了就回落到出厂默认（四段全空）", PresetFrame.DEFAULT, armor.frame)
    }

    @Test
    fun allBodySectionsMissingDropsTheWholePreset() {
        val loaded = load(sections.map { "presets/${PresetTexts.ID_ARMOR}/$it" }.toSet())
        assertNull(
            "六段全空等于这份没有正文，按读坏整份丢掉",
            loaded.firstOrNull { it.id == PresetTexts.ID_ARMOR },
        )
        assertNotNull("另一份不能被牵连", loaded.firstOrNull { it.id == PresetTexts.ID_CODE })
    }

    /** 用真实资产做基底，只把指定路径换成"读不到"，其余逐字照旧。 */
    private fun load(removed: Set<String>): List<GeneratedPreset> {
        val base = PresetTestAssets.source()
        val degraded = PresetAssetSource { path -> if (path in removed) null else base.read(path) }
        return PresetTemplateBuilder.loadFrom(degraded, source = "test-degrade", useCache = false)
    }
}