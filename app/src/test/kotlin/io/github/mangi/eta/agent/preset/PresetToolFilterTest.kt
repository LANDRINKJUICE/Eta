package io.github.mangi.eta.agent.preset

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
}
