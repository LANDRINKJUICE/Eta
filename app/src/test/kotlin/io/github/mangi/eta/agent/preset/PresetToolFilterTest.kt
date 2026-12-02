package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具档位的运行时口径：请求裁剪与 loop 执行前复核必须一致，否则模型能绕过裁剪。
 */
class PresetToolFilterTest {

    @Test
    fun allProfileAllowsEveryTool() {
        assertTrue(PresetToolFilter.allows("shell", PresetToolProfile.ALL))
        assertTrue(PresetToolFilter.allows("write_file", PresetToolProfile.ALL))
    }

    @Test
    fun noneProfileBlocksEveryTool() {
        assertFalse(PresetToolFilter.allows("shell", PresetToolProfile.NONE))
        assertFalse(PresetToolFilter.allows("read_file", PresetToolProfile.NONE))
    }

    @Test
    fun readOnlyProfileBlocksWritesButKeepsReads() {
        val reads = listOf("read_file", "list_directory", "web_search")
        val writes = listOf("write_file", "shell", "delete_file")
        reads.forEach { assertTrue("$it 应当只读放行", PresetToolFilter.allows(it, PresetToolProfile.READ_ONLY)) }
        writes.forEach { assertFalse("$it 应当被拦下", PresetToolFilter.allows(it, PresetToolProfile.READ_ONLY)) }
    }

    @Test
    fun blankToolNameIsNeverAllowed() {
        assertFalse(PresetToolFilter.allows("", PresetToolProfile.READ_ONLY))
    }

    /** Anthropic 要求 tool_result 与 tool_use 同序；被拦下的调用不能用"追加到末尾"的方式补位。 */
    @Test
    fun mergeKeepsCallOrderWhenSomeCallsAreBlocked() {
        val callIds = listOf("a", "b", "c", "d")
        // 只有 b、d 真的执行了；a、c 被预设拦下
        val executed = mapOf("b" to "done-b", "d" to "done-d")
        val merged = PresetToolFilter.mergeInCallOrder(callIds, executed) { id -> "blocked-$id" }
        assertEquals(listOf("blocked-a", "done-b", "blocked-c", "done-d"), merged)
    }

    @Test
    fun mergeWithNothingExecutedStillReturnsEveryCall() {
        val callIds = listOf("x", "y")
        val merged = PresetToolFilter.mergeInCallOrder(callIds, emptyMap<String, String>()) { "blocked-$it" }
        assertEquals(listOf("blocked-x", "blocked-y"), merged)
    }

    @Test
    fun mergeWithNothingBlockedPreservesOrder() {
        val callIds = listOf("p", "q", "r")
        val executed = mapOf("p" to 1, "q" to 2, "r" to 3)
        assertEquals(listOf(1, 2, 3), PresetToolFilter.mergeInCallOrder(callIds, executed) { 0 })
    }
}
