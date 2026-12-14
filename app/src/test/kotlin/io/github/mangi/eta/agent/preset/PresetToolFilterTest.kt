package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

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

    /**
     * 站点配置写操作的名字里没有站点 id，`site_` 前缀一刀切就会把它们和动态站点操作混成一体：
     * 只读档位仍能往站点里写密钥、改定义、删站点，而同类的 `web_search_config` / `fetch_url_config`
     * 却被拦住——同一类行为两套口径。
     */
    @Test
    fun readOnlyBlocksSiteConfigWrites() {
        val writes = listOf(
            "site_add",
            "site_update",
            "site_remove",
            "site_restore",
            "site_set_enabled",
            "site_set_secret",
        )
        writes.forEach { name ->
            assertFalse(
                "$name 是站点配置写操作，只读判定必须拦下",
                PresetToolFilter.isReadOnlyName(name),
            )
            assertFalse(
                "$name 是站点配置写操作，运行时复核也必须拦下",
                PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY),
            )
        }
        val catalog = JSONArray()
        writes.forEach { name ->
            catalog.put(
                JSONObject()
                    .put("type", "function")
                    .put("function", JSONObject().put("name", name)),
            )
        }
        assertEquals(
            "只读档位发给模型的工具目录里不该再出现站点配置写操作",
            0,
            PresetToolFilter.apply(catalog, PresetToolProfile.READ_ONLY).length(),
        )
    }

    /** 站点自己声明的操作不在过滤层一刀切：会不会写由站点定义判定，收紧这里会打断已有站点。 */
    @Test
    fun readOnlyKeepsSiteOperations() {
        assertTrue(
            "site_bilibili_search_video 是站点操作，只读档位仍应放行",
            PresetToolFilter.allows("site_bilibili_search_video", PresetToolProfile.READ_ONLY),
        )
        assertTrue(
            "site_read 只导出站点定义，只读档位应放行",
            PresetToolFilter.allows("site_read", PresetToolProfile.READ_ONLY),
        )
    }

    @Test
    fun readOnlyAllowsCapabilityListButBlocksTest() {
        assertTrue(
            "capability_list 只报能力来源、不写盘，只读档位应放行",
            PresetToolFilter.allows("capability_list", PresetToolProfile.READ_ONLY),
        )
        assertFalse(
            "capability_test 会真的跑一次，只读档位必须拦下",
            PresetToolFilter.allows("capability_test", PresetToolProfile.READ_ONLY),
        )
        assertFalse(
            "capability_bind 会改能力归属",
            PresetToolFilter.allows("capability_bind", PresetToolProfile.READ_ONLY),
        )
        assertFalse(
            "capability_unbind 会改能力归属",
            PresetToolFilter.allows("capability_unbind", PresetToolProfile.READ_ONLY),
        )
    }

    @Test
    fun readOnlyUsesHintWhenProvided() {
        val dynamic = "site_bilibili_search_video"
        assertTrue(
            "钩子确认只读时，动态站点操作放行",
            PresetToolFilter.isReadOnlyName(dynamic) { true },
        )
        assertTrue(
            "钩子判定不了（默认 false）时维持现状放行，动态站点操作不能一朝全部消失",
            PresetToolFilter.isReadOnlyName(dynamic) { false },
        )
        assertTrue(
            "没传钩子时与既有行为一致",
            PresetToolFilter.isReadOnlyName(dynamic),
        )
    }

    @Test
    fun readOnlyBlocksUnknownWriteLikeNames() {
        listOf("write_file", "shell").forEach { name ->
            assertFalse(
                "$name 不在任何只读集合里，只读判定必须拦下",
                PresetToolFilter.isReadOnlyName(name),
            )
        }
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
