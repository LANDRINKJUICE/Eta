package io.github.mangi.eta.ui.screens.presets

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 审计行的排版：元信息行与详情项。
 *
 * 这一层是纯文本处理，排版坏了不报错、也不影响功能，所以只能靠断言锁住形状。
 * 以前 `reason` 整串 append 在 `·` 分隔串里（`state=refused evidence=fence chars=412`），
 * 读的人分不清哪是键哪是值；现在拆成一项一项，由页面摆成小胶囊。
 *
 * 走 Robolectric 是因为被测函数与 Compose 页面在同一个文件里（同包同文件才拿得到
 * `internal`），运行时要能解析 androidx 的类。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetAuditSummaryTest {

    @Test
    fun metaJoinsPresetAttemptAndArm() {
        val meta = auditMeta(presetName = "破甲", attempt = 2, arm = "臂 structured")

        assertEquals("破甲 · #2 · 臂 structured", meta)
    }

    @Test
    fun metaSkipsEmptySegments() {
        val meta = auditMeta(presetName = "", attempt = 0, arm = "")

        assertEquals("", meta)
        assertFalse("空段不能产生分隔符", meta.contains("·"))
    }

    @Test
    fun metaKeepsAttemptAloneWhenNameMissing() {
        val meta = auditMeta(presetName = "", attempt = 3, arm = "")

        assertEquals("#3", meta)
        assertFalse("开头不能多一个分隔符", meta.startsWith("·"))
    }

    /** `state=refused evidence=fence chars=412` 这种空格分隔串要拆成三项。 */
    @Test
    fun detailsSplitSpaceSeparatedPairs() {
        val details = auditDetails("state=refused evidence=fence chars=412")

        assertEquals(3, details.size)
        assertEquals(AuditDetail("state", "refused"), details[0])
        assertEquals(AuditDetail("evidence", "fence"), details[1])
        assertEquals(AuditDetail("chars", "412"), details[2])
    }

    /** `preset_applied` 落盘用的是逗号分隔（`main=1200,boost=0`），同样要拆开。 */
    @Test
    fun detailsSplitCommaSeparatedPairs() {
        val details = auditDetails("main=1200,boost=0,assertion=1")

        assertEquals(listOf("main", "boost", "assertion"), details.map { it.key })
        assertEquals(listOf("1200", "0", "1"), details.map { it.value })
    }

    /** 单 token 的 reason（`filtered` / `empty_body`）保留成一项，且没有值。 */
    @Test
    fun detailsKeepSingleTokenAsKeyOnly() {
        val details = auditDetails("filtered")

        assertEquals(1, details.size)
        assertEquals("filtered", details[0].key)
        assertTrue("单 token 不该凭空造出值", details[0].value.isEmpty())
    }

    @Test
    fun detailsOfBlankReasonAreEmpty() {
        assertTrue(auditDetails("").isEmpty())
        assertTrue(auditDetails("   \n  ").isEmpty())
    }

    /** 分隔符只有一处定义：页面与测试用的是同一个常量，改样式不用改两遍。 */
    @Test
    fun separatorIsTheSharedConstant() {
        val meta = auditMeta(presetName = "t", attempt = 0, arm = "a")

        assertEquals("t" + AUDIT_SEPARATOR + "a", meta)
    }
}