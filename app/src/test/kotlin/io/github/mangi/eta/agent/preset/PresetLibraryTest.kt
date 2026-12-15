package io.github.mangi.eta.agent.preset

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 模板库、编辑历史、全量导入导出的契约。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetLibraryTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun everyTemplateIsUsableAsPreset() {
        val ids = PresetTemplates.ALL.map { it.id }
        assertEquals("模板 id 必须唯一", ids.size, ids.toSet().size)
        PresetTemplates.ALL.forEach { template ->
            assertTrue("模板 ${template.id} 名称为空", template.name.isNotBlank())
            assertTrue("模板 ${template.id} 正文为空", template.main.isNotBlank())
            assertTrue("模板 ${template.id} 摘要为空", template.summary.isNotBlank())
            // 模板正文必须能被信封包住并正常注入
            val run = PresetRun(
                id = template.id,
                name = template.name,
                main = template.main,
                boost = template.boost,
                policy = template.policy,
            )
            assertTrue(run.injectedMain().startsWith(run.main.trim().take(20)))
        }
    }

    @Test
    fun saveKeepsPreviousVersionInHistory() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "历史测试"))
        PresetStore.save(context, id, "历史测试", "第一版", "", PresetPolicy())
        PresetStore.save(context, id, "历史测试", "第二版", "", PresetPolicy())

        val history = PresetHistory.list(context, id)
        assertEquals(1, history.size)
        assertEquals("第一版", history.first().main)
    }

    @Test
    fun historyIsCapped() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "历史上限"))
        PresetStore.save(context, id, "历史上限", "v0", "", PresetPolicy())
        repeat(30) { index ->
            PresetStore.save(context, id, "历史上限", "v${index + 1}", "", PresetPolicy())
        }
        val history = PresetHistory.list(context, id)
        assertTrue("历史必须有内容", history.isNotEmpty())
        assertTrue("历史必须封顶", history.size <= 20)
    }

    @Test
    fun deleteRemovesHistory() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "历史删除"))
        PresetStore.save(context, id, "历史删除", "v1", "", PresetPolicy())
        PresetStore.save(context, id, "历史删除", "v2", "", PresetPolicy())
        assertTrue(PresetHistory.list(context, id).isNotEmpty())
        assertTrue(PresetStore.delete(context, id))
        assertTrue(PresetHistory.list(context, id).isEmpty())
    }

    /**
     * 历史文件坏了要先备份再写，不能一次保存就把旧快照冲掉。
     *
     * 旧实现里 `list()` 读坏就返回空表，`record()` 于是当成"没有历史"、直接整份重写：
     * 最多 20 版旧快照没有任何备份就永久消失——而"改坏了想回滚"正是这个功能的唯一用途。
     */
    @Test
    fun corruptHistoryIsBackedUpBeforeRewriting() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "坏历史"))
        PresetStore.save(context, id, "坏历史", "v1", "", PresetPolicy())
        PresetStore.save(context, id, "坏历史", "v2", "", PresetPolicy())
        val historyFile = java.io.File(PresetStore.root(context), id + ".history.json")
        historyFile.writeText("{ 这不是 JSON")

        PresetStore.save(context, id, "坏历史", "v3", "", PresetPolicy())

        val backup = java.io.File(PresetStore.root(context), id + ".history.json.bad")
        assertTrue("坏历史文件必须留证", backup.isFile)
        assertEquals("{ 这不是 JSON", backup.readText())
        val versions = PresetHistory.list(context, id)
        assertTrue("坏文件之后仍要写下这一版", versions.isNotEmpty())
        assertEquals("v2", versions.first().main)
    }

    @Test
    fun bulkExportImportRoundTripKeepsEveryPreset() {
        PresetStore.ensureSeeded(context)
        val custom = requireNotNull(PresetStore.create(context, "批量自定义"))
        PresetStore.save(
            context = context,
            id = custom,
            name = "批量自定义",
            main = "批量正文",
            boost = "批量强化",
            policy = PresetPolicy(tools = PresetToolProfile.READ_ONLY, maxAttempts = 2),
        )
        val before = PresetStore.index(context).map { it.id }.toSet()

        val exported = requireNotNull(PresetStore.exportAll(context))
        // 清空自定义后再导入
        PresetStore.delete(context, custom)
        assertFalse(PresetStore.index(context).any { it.id == custom })

        val count = requireNotNull(PresetStore.importAll(context, exported))
        // 内置与当前一致 → 跳过；自定义预设新建一份副本
        assertEquals(1, count)
        val after = PresetStore.index(context).map { it.id }.toSet()
        assertTrue(after.containsAll(before - setOf(custom)))
        val restored = requireNotNull(
            PresetStore.index(context).firstOrNull { it.name == "批量自定义" },
        ) { "导入必须保留名称" }
        assertEquals("批量正文", PresetStore.readMain(context, restored.id))
        assertEquals("批量强化", PresetStore.readBoost(context, restored.id))
        assertEquals(PresetToolProfile.READ_ONLY, PresetStore.readPolicy(context, restored.id).tools)
        assertEquals(2, PresetStore.readPolicy(context, restored.id).maxAttempts)
        // 内置没有被改名成副本
        assertTrue(PresetStore.index(context).none { it.id != restored.id && it.name == "批量自定义" })
    }

    /** 导出时改过的内置，导入要作为副本救回来，而不是静默跳过。 */
    @Test
    fun bulkImportKeepsEditedBuiltinAsCopy() {
        PresetStore.ensureSeeded(context)
        assertTrue(
            PresetStore.save(
                context = context,
                id = PresetTexts.ID_ARMOR,
                name = "破甲",
                main = "我改过的正文",
                boost = "",
                policy = PresetPolicy(),
            ),
        )
        val exported = requireNotNull(PresetStore.exportAll(context))
        assertTrue(PresetStore.restoreBuiltin(context, PresetTexts.ID_ARMOR))

        val count = requireNotNull(PresetStore.importAll(context, exported))
        assertEquals("只有被改过的那份内置需要作为副本导入", 1, count)
        // 内置本身仍是出厂值，副本里才是改过的内容
        assertEquals(PresetTestAssets.main(PresetTexts.ID_ARMOR), PresetStore.readMain(context, PresetTexts.ID_ARMOR))
        assertTrue(
            PresetStore.index(context)
                .filter { it.id.startsWith("custom-") }
                .any { PresetStore.readMain(context, it.id) == "我改过的正文" },
        )
    }

    @Test
    fun importAllRejectsForeignFormatAndKeepsData() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.index(context).size
        assertNull(PresetStore.importAll(context, "{\"format\":\"other\",\"presets\":[]}"))
        assertNull(PresetStore.importAll(context, "not json"))
        assertEquals(before, PresetStore.index(context).size)
    }

    @Test
    fun estimateGrowsWithContentAndRespectsSwitches() {
        val small = PresetTexts.estimateTurnTokens("短", "", true, true)
        val large = PresetTexts.estimateTurnTokens("长".repeat(2000), "", true, true)
        assertTrue(large > small)
        val withoutAssertion = PresetTexts.estimateTurnTokens("短", "", true, false)
        assertTrue(withoutAssertion < small)
        val withoutEnvelope = PresetTexts.estimateTurnTokens("短", "", false, false)
        assertTrue("关信封后固定开销应显著下降", withoutEnvelope < withoutAssertion)
    }

    @Test
    fun templateCloneProducesEditableIndependentPreset() {
        PresetStore.ensureSeeded(context)
        val template = PresetTemplates.ALL.first()
        val id = PresetStore.newId(context)
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = template.name,
                main = template.main,
                boost = template.boost,
                policy = template.policy,
            ),
        )
        // 改副本不影响模板常量
        PresetStore.save(context, id, template.name, "改过的正文", "", template.policy)
        assertEquals("改过的正文", PresetStore.readMain(context, id))
        assertNotEquals(template.main, PresetStore.readMain(context, id))
    }
}
