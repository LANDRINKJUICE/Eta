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
 * 审计行的摘要排版。
 *
 * 这一层是纯文本拼装，`arm`/`chars` 以前落盘但没人显示（H5），`reason` 里的
 * `state=refused evidence=fence chars=412` 整串 append 又与前面的 `·` 分隔项连成一长条。
 * 排版坏了不报错、也不影响功能，所以只能靠断言锁住形状。
 *
 * 走 Robolectric 是因为被测函数与 Compose 页面在同一个文件里（同包同文件才拿得到
 * `internal`），运行时要能解析 androidx 的类。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetAuditSummaryTest {

    @Test
    fun armAndCharsAreAppendedWhenPresent() {
        val summary = auditSummary(
            time = "12-15 13:44",
            presetName = "创造模式",
            attempt = 2,
            arm = "臂 structured",
            chars = "412 字",
            reason = "",
        )

        assertEquals("12-15 13:44 · 创造模式 · #2 · 臂 structured · 412 字", summary)
    }

    @Test
    fun emptyArmAndCharsAddNothing() {
        val summary = auditSummary(
            time = "12-15 13:44",
            presetName = "创造模式",
            attempt = 0,
            arm = "",
            chars = "",
            reason = "",
        )

        assertEquals("12-15 13:44 · 创造模式", summary)
        assertFalse("没有臂时不该出现多余分隔符", summary.contains("·  ·"))
        assertFalse("attempt 为 0 时不显示轮次", summary.contains("#"))
    }

    /**
     * `reason` 里的键值串按空白拆开、用同一个 `·` 串起来。
     *
     * 不拆的话整串会跟前面的分隔项连成
     * `· #2 · state=refused evidence=fence chars=412`，
     * 读的人分不清哪是键哪是值，也看不出有几项。
     */
    @Test
    fun reasonIsSplitIntoOneSegmentPerKeyValue() {
        val summary = auditSummary(
            time = "12-15 13:44",
            presetName = "创造模式",
            attempt = 2,
            arm = "",
            chars = "",
            reason = "state=refused evidence=fence chars=412",
        )

        assertEquals(
            "12-15 13:44 · 创造模式 · #2 · state=refused · evidence=fence · chars=412",
            summary,
        )
        assertTrue("拆开后仍要能读到每一项", summary.contains("evidence=fence"))
    }

    /** 单段 reason（`filtered` / `empty_body` 这种）原样作为一段，不加多余分隔。 */
    @Test
    fun singleTokenReasonStaysOneSegment() {
        val summary = auditSummary(
            time = "12-15 13:44",
            presetName = "闲聊",
            attempt = 1,
            arm = "臂 direct",
            chars = "",
            reason = "filtered",
        )

        assertEquals("12-15 13:44 · 闲聊 · #1 · 臂 direct · filtered", summary)
    }

    /** 预设名读不出来（已删 / 索引缺条目）时不能留一个空段。 */
    @Test
    fun blankPresetNameIsSkipped() {
        val summary = auditSummary(
            time = "--",
            presetName = "",
            attempt = 0,
            arm = "",
            chars = "",
            reason = "",
        )

        assertEquals("--", summary)
        assertFalse("空名字不能产生连续分隔符", summary.contains("·"))
    }

    /** 分隔符只有一处定义：页面与测试用的是同一个常量，改样式不用改两遍。 */
    @Test
    fun separatorIsTheSharedConstant() {
        val summary = auditSummary(
            time = "t",
            presetName = "p",
            attempt = 0,
            arm = "",
            chars = "",
            reason = "",
        )

        assertEquals("t" + AUDIT_SEPARATOR + "p", summary)
    }
}
