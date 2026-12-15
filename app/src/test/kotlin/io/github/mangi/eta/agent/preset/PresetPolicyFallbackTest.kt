package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 策略读取兜底与审计合并的边界回归。
 *
 * 这里不碰任何 Android 依赖：两条路径都被抽成了纯函数，读盘那一层由既有的
 * `PresetStoreTest`（带 Robolectric）覆盖。分成两半是为了让边界能在这里穷举。
 */
class PresetPolicyFallbackTest {

    @Test
    fun policyFallbackIsStrict() {
        val fallback = PresetStore.policyFallback()
        assertEquals("回退档位必须禁用工具", PresetToolProfile.NONE, fallback.tools)
        assertFalse("回退档位必须关掉重试", fallback.refusalRetry)
        assertFalse("回退档位不许续写", fallback.continueOnTruncation)
        assertEquals("回退档位只给一次机会", 1, fallback.maxAttempts)
        assertTrue("回退档位保留信封", fallback.envelope)
        assertFalse("回退档位不追加临场重申", fallback.turnAssertion)
    }

    @Test
    fun policyFallbackDiffersFromDefault() {
        // 这条断言就是"缺陷存在过"的凭证：两者相等时，读坏的文件会被当成新建预设，
        // 闲聊那种出厂禁用工具的预设会悄悄拿到全部工具。
        assertNotEquals(
            "兜底档位不能等于新建预设的默认值",
            PresetPolicy.DEFAULT.tools,
            PresetStore.policyFallback().tools,
        )
        assertNotEquals(
            "兜底档位与默认值的尝试次数也必须分开",
            PresetPolicy.DEFAULT.maxAttempts,
            PresetStore.policyFallback().maxAttempts,
        )
    }

    @Test
    fun mergeRecentKeepsNewestFirstAcrossRotation() {
        val older = listOf(
            line(ts = 100, event = "preset_applied"),
            line(ts = 200, event = "refusal_retry"),
        )
        val current = listOf(line(ts = 300, event = "continue_truncated"))

        val merged = PresetAudit.mergeRecent(older, current, limit = 10)

        assertEquals("轮转前后两段必须连起来读", 3, merged.size)
        assertEquals("最新的排在最前（与页面顺序一致）", 300L, merged.first().ts)
        assertEquals("最旧的排在最后", 100L, merged.last().ts)
    }

    @Test
    fun mergeRecentSkipsBadLinesWithoutDroppingTheRest() {
        val older = listOf(
            line(ts = 100, event = "preset_applied"),
            "",
            "{不是 JSON",
            """{"ts":150}""",
        )
        val current = listOf(line(ts = 200, event = "refusal_retry"), "null")

        val merged = PresetAudit.mergeRecent(older, current, limit = 10)

        assertEquals("坏行只丢自己，不许整份放弃", 2, merged.size)
        assertEquals("坏行之后的记录仍要读出来", 200L, merged.first().ts)
        assertEquals("坏行之间的记录仍要读出来", 100L, merged.last().ts)
    }

    @Test
    fun mergeRecentTruncatesToLimitKeepingTheNewest() {
        val current = (1..10).map { line(ts = it.toLong(), event = "preset_applied") }

        val merged = PresetAudit.mergeRecent(emptyList(), current, limit = 3)

        assertEquals("超限只留最近三条", 3, merged.size)
        assertEquals("截断要保最新", 10L, merged.first().ts)
        assertEquals("截断后仍按时间倒序", 8L, merged.last().ts)
    }

    @Test
    fun mergeRecentIsEmptyWhenNothingWasEverWritten() {
        val merged = PresetAudit.mergeRecent(emptyList(), emptyList(), limit = 10)
        assertTrue("没写过日志时应返回空表而不是抛出", merged.isEmpty())
    }

    /**
     * 落盘的 `arm` 与 `chars` 必须读得回来。
     *
     * 这两个字段以前是"写了没人读"：`record()` 落 `chars`，`parse()` 根本没解析它。
     * 写进去读不回来等于没写，而"到底注入了多少字"是排查注入效果时唯一的结构化数字。
     */
    @Test
    fun mergeRecentKeepsArmAndChars() {
        val current = listOf(
            """{"ts":300,"event":"preset_applied","preset":"probe","attempt":0,""" +
                """"reason":"main=412,boost=38,assertion=0","chars":450,"arm":""}""",
            """{"ts":200,"event":"refusal_retry","preset":"probe","attempt":2,""" +
                """"reason":"state=refused evidence=fence chars=412","chars":412,"arm":"structured"}""",
        )

        val merged = PresetAudit.mergeRecent(emptyList(), current, limit = 10)

        // 最新的排在最前：merged[0] 是 ts=300 的 preset_applied，merged[1] 是 ts=200 的重试
        assertEquals("注入字节数必须解析出来", 450, merged[0].chars)
        assertEquals("重试事件的交付字数必须解析出来", 412, merged[1].chars)
        assertEquals("臂名必须解析出来", "structured", merged[1].arm)
        assertEquals("不换臂的事件 arm 是空串", "", merged[0].arm)
    }

    /** 老日志没有 `chars` 字段：必须退化成 0，不能让整行读不出来。 */
    @Test
    fun mergeRecentToleratesEntriesWithoutCharsOrArm() {
        val merged = PresetAudit.mergeRecent(
            emptyList(),
            listOf("""{"ts":100,"event":"preset_missing","preset":"probe","attempt":0,"reason":""}"""),
            limit = 10,
        )

        assertEquals("老格式仍要读出来", 1, merged.size)
        assertEquals("缺字段时 chars 回落 0", 0, merged[0].chars)
        assertEquals("缺字段时 arm 回落空串", "", merged[0].arm)
    }

    private fun line(ts: Long, event: String): String =
        """{"ts":$ts,"event":"$event","preset":"probe","attempt":1,"reason":"fixture"}"""
}
