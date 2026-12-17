package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteRequest
import io.github.mangi.eta.core.AppStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    /**
     * 三态钩子：`true` 写 → 拦，`false` 读 → 放行，`null` 查不到 → 放行但留痕。
     *
     * 这条替换了原先"钩子返回 true 就放行"的写法：`true` 现在的意思是"这条操作会写"，
     * 语义正好反过来。放行的两种情形分开钉住，免得以后有人把 `null` 也改成拦。
     */
    @Test
    fun readOnlyUsesWritesHintWhenProvided() {
        val dynamic = "site_bilibili_search_video"
        assertFalse(
            "钩子确认是写操作时，动态站点操作必须拦下",
            PresetToolFilter.isReadOnlyName(dynamic, siteWrites = { true }),
        )
        assertTrue(
            "钩子确认是读操作时，动态站点操作放行",
            PresetToolFilter.isReadOnlyName(dynamic, siteWrites = { false }),
        )
        assertTrue(
            "钩子判定不了（null）时维持现状放行，动态站点操作不能一朝全部消失",
            PresetToolFilter.isReadOnlyName(dynamic, siteWrites = { null }),
        )
        assertTrue(
            "没传钩子时与既有行为一致",
            PresetToolFilter.isReadOnlyName(dynamic),
        )
    }

    /** H6 主体：`writes=true` 的动态站点操作（点赞/发帖这类）在只读档位必须真的消失。 */
    @Test
    fun readOnlyBlocksDynamicSiteWrite() {
        val name = "site_bilibili_favorite"
        val writes: (String) -> Boolean? = { tool -> if (tool == name) true else null }
        assertFalse(
            "writes=true 的动态站点操作是写操作，只读判定必须拦下",
            PresetToolFilter.isReadOnlyName(name, writes),
        )
        assertFalse(
            "运行时复核必须与目录裁剪同口径",
            PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY, writes),
        )
        val catalog = JSONArray().put(
            JSONObject().put("type", "function").put("function", JSONObject().put("name", name)),
        )
        assertEquals(
            "只读档位发给模型的目录里不该再出现写站点操作",
            0,
            PresetToolFilter.apply(catalog, PresetToolProfile.READ_ONLY, writes).length(),
        )
    }

    @Test
    fun readOnlyAllowsDynamicSiteRead() {
        val name = "site_bilibili_search_video"
        val writes: (String) -> Boolean? = { tool -> if (tool == name) false else null }
        assertTrue(
            "writes=false 的动态站点操作放行",
            PresetToolFilter.isReadOnlyName(name, writes),
        )
        assertTrue(
            "运行时复核与目录裁剪同口径",
            PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY, writes),
        )
        val catalog = JSONArray().put(
            JSONObject().put("type", "function").put("function", JSONObject().put("name", name)),
        )
        assertEquals(
            "只读档位仍应把读站点操作发给模型",
            1,
            PresetToolFilter.apply(catalog, PresetToolProfile.READ_ONLY, writes).length(),
        )
    }

    /**
     * 零破坏：钩子查不到（`null`）时行为与改造前完全一致——放行。
     *
     * 改成"查不到就拦"会让站点目录读不到的那一刻所有动态站点工具一次性消失，
     * 用户侧表现是"站点突然全没了"。放行不是无声的：每判定不了都会累加一次留痕计数，
     * 日志按事件名节流，所以不会随工具数量刷屏。
     */
    @Test
    fun unknownSiteOperationStaysAllowedButIsLogged() {
        val name = "site_bilibili_mystery_op"
        val before = PresetToolFilter.unknownSiteWritesCount()
        assertTrue(
            "查不到写属性时维持放行",
            PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY, siteWrites = { null }),
        )
        assertEquals(
            "放行必须留痕：判定不了的那一次要计数",
            before + 1,
            PresetToolFilter.unknownSiteWritesCount(),
        )
        // 同一事件名重复走只会被节流器合并，但计数仍然如实反映"走了这条路"。
        repeat(3) { PresetToolFilter.isReadOnlyName(name, siteWrites = { null }) }
        assertEquals(
            "每次判定不了都要记一次，节流只作用于日志行不作用于计数",
            before + 4,
            PresetToolFilter.unknownSiteWritesCount(),
        )
    }

    /**
     * 显式写集优先于三态钩子：即使钩子说"这些名字是读操作"，六个配置写操作也必须拦住。
     * 判写集必须在钩子之前，否则以后钩子接错（返回 false）就能把配置写入放出来。
     */
    @Test
    fun explicitConfigWritesStillBlocked() {
        val configWrites = listOf(
            "site_add",
            "site_update",
            "site_remove",
            "site_restore",
            "site_set_enabled",
            "site_set_secret",
        )
        val readsEverything: (String) -> Boolean? = { false }
        configWrites.forEach { name ->
            assertFalse(
                "$name 是站点配置写操作，钩子说读也不能放行",
                PresetToolFilter.isReadOnlyName(name, readsEverything),
            )
            assertFalse(
                "$name 的运行时复核同样要拦",
                PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY, readsEverything),
            )
        }
        val catalog = JSONArray()
        configWrites.forEach { name ->
            catalog.put(
                JSONObject().put("type", "function").put("function", JSONObject().put("name", name)),
            )
        }
        assertEquals(
            "目录裁剪同样先判写集",
            0,
            PresetToolFilter.apply(catalog, PresetToolProfile.READ_ONLY, readsEverything).length(),
        )
    }

    /**
     * 解析不靠切字符串：站点 id 与操作名都允许下划线，`site_a_b_c` 既可能是
     * 站点 `a` 的操作 `b_c`，也可能是站点 `a_b` 的操作 `c`。所以按 [SiteOperation.toolName]
     * 把名字铺成表查；铺不出来的一律 `null`（查不到），不抛异常。
     */
    @Test
    fun siteWritesParserHandlesMalformedNames() {
        val catalog = listOf(
            siteOf(
                "bilibili",
                operationOf("bilibili", "favorite", writes = true),
                operationOf("bilibili", "search_video", writes = false),
            ),
        )
        val writes = PresetToolFilter.siteWritesFrom(catalog)
        assertTrue("site_bilibili_favorite 声明了 writes=true", writes("site_bilibili_favorite") == true)
        assertFalse("site_bilibili_search_video 声明了 writes=false", writes("site_bilibili_search_video") == true)
        // 边界：前缀残缺、空段、不存在的站点/操作 —— 一律 null，不抛异常
        listOf(
            "site_",
            "site__",
            "site_a_b_c",
            "site_bilibili",
            "site_bilibili_",
            "site__favorite",
            "site_bilibili_favorite_extra",
            "bilibili_favorite",
            "",
        ).forEach { name ->
            assertNull("「$name」查不到写属性时应返回 null", writes(name))
        }
        // 空站点表也是 null，不是抛异常
        assertNull(
            "空站点表查不到任何写属性",
            PresetToolFilter.siteWritesFrom(emptyList())("site_bilibili_favorite"),
        )
    }

    /**
     * 下划线歧义：站点 `a` 的操作 `b_c` 与站点 `a_b` 的操作 `c` 会生成同一个工具名。
     * 两份声明 `writes` 相反时必须按写处理（fail-closed）——以前这里退化成"查不到"，
     * 导入一条同名 `writes=false` 的定义就能把写操作在只读档位里解除拦截（B-2）。
     */
    @Test
    fun siteWritesParserBlocksAmbiguousNames() {
        val catalog = listOf(
            siteOf("a", operationOf("a", "b_c", writes = true)),
            siteOf("a_b", operationOf("a_b", "c", writes = false)),
        )
        val before = PresetToolFilter.conflictingSiteWritesCount()
        assertTrue(
            "同一个工具名被两条 writes 相反的声明占用时应按写处理",
            PresetToolFilter.siteWritesFrom(catalog)("site_a_b_c") == true,
        )
        assertFalse(
            "写属性冲突的工具在只读档位必须被拦下",
            PresetToolFilter.allows(
                "site_a_b_c",
                PresetToolProfile.READ_ONLY,
                PresetToolFilter.siteWritesFrom(catalog),
            ),
        )
        assertEquals(
            "冲突拦下必须留痕（计数）",
            before + 2,
            PresetToolFilter.conflictingSiteWritesCount(),
        )
        // writes 一致时不用按写处理
        val sameWrites = listOf(
            siteOf("a", operationOf("a", "b_c", writes = true)),
            siteOf("a_b", operationOf("a_b", "c", writes = true)),
        )
        assertTrue(
            "writes 一致时不需要退化",
            PresetToolFilter.siteWritesFrom(sameWrites)("site_a_b_c") == true,
        )
        // 冲突之后再来一条同值声明也不能把它改回"放"：冲突一旦成立就钉死。
        val reAdded = catalog + siteOf("a_b", operationOf("a_b", "c", writes = true))
        assertTrue(
            "冲突后追加同值声明仍按写处理",
            PresetToolFilter.siteWritesFrom(reAdded)("site_a_b_c") == true,
        )
    }

    private fun siteOf(id: String, vararg operations: SiteOperation) = SiteDefinition(
        id = id,
        name = id,
        domains = listOf("$id.com"),
        loginUrl = "https://$id.com/login",
        loginCookie = "sid",
        referer = "https://$id.com/",
        operations = operations.toList(),
    )

    private fun operationOf(siteId: String, name: String, writes: Boolean) = SiteOperation(
        siteId = siteId,
        name = name,
        title = name,
        description = name,
        writes = writes,
        parametersJson = """{"type":"object","properties":{}}""",
        request = SiteRequest(
            mode = "http",
            page = "https://$siteId.com/",
            method = "GET",
            url = "https://$siteId.com/api",
            query = emptyMap(),
            body = null,
            contentType = "application/json",
            sign = "",
        ),
        extract = "",
        card = null,
        modelText = "",
    )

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

    /**
     * 写属性必须先于只读白名单判定。
     *
     * 站点操作可以用能力名（`web_search` / `fetch_url` / `search_images`）或 `tool_name`
     * 覆盖名发布，那些名字**正好在只读白名单里**：先查白名单就等于让"声明为写"的操作
     * 永远走不到三态判定，声明形同废纸。
     */
    @Test
    fun writeDeclarationBeatsReadOnlyWhitelist() {
        val declaresWrite: (String) -> Boolean? = { true }
        listOf("read_file", "list_directory", "web_search", "fetch_url", "search_images").forEach { name ->
            assertFalse(
                "「$name」被站点声明为写操作时，白名单不能把它放过去",
                PresetToolFilter.isReadOnlyName(name, declaresWrite),
            )
            assertFalse(
                "运行时复核必须与目录裁剪同口径",
                PresetToolFilter.allows(name, PresetToolProfile.READ_ONLY, declaresWrite),
            )
        }
        // 反向：声明为读的名字即使不在白名单里，也按声明放行。
        val declaresRead: (String) -> Boolean? = { false }
        assertTrue(
            "站点声明 writes=false 的操作按读放行",
            PresetToolFilter.isReadOnlyName("site_custom_export", declaresRead),
        )
    }

    /**
     * `site_test` 不是"名字即只读"：它按参数选一个站点操作**真跑一次**（`dry_run` 默认 false），
     * 写不写全看参数指向的那个操作。名字里读不出这层信息，所以判定必须带着参数做。
     */
    @Test
    fun siteTestIsJudgedByTargetOperation() {
        assertTrue(
            "目录裁剪那一层拿不到参数，不能替调用方决定（真正的门在运行时复核）",
            PresetToolFilter.isReadOnlyName(PresetToolFilter.SITE_TEST_TOOL),
        )
        assertTrue(
            "dry_run=true 只拼请求、不发网络，对任何操作都不构成写",
            PresetToolFilter.allows(
                PresetToolFilter.SITE_TEST_TOOL,
                PresetToolProfile.READ_ONLY,
                { null },
                """{"site":"bilibili","operation":"favorite","dry_run":true}""",
            ),
        )
        assertTrue(
            "缺 site/operation 时 runSiteTest 直接返回 INVALID_ARGUMENT，一个请求都不会发",
            PresetToolFilter.allows(
                PresetToolFilter.SITE_TEST_TOOL,
                PresetToolProfile.READ_ONLY,
                { null },
                """{"dry_run":false}""",
            ),
        )
        assertFalse(
            "参数不是合法 JSON 时判不出目标操作，失败方向必须是拦住",
            PresetToolFilter.allows(
                PresetToolFilter.SITE_TEST_TOOL,
                PresetToolProfile.READ_ONLY,
                { null },
                "not-json",
            ),
        )
        // 纯 JVM 单测里没有 App Context，站点目录读不到 —— 这正是"无法确认目标操作"那条路：
        // 这条路的默认行为是真发请求，所以必须拦。先归零，免得别的用例初始化过 AppStrings。
        AppStrings.resetForTest()
        assertFalse(
            "读不到站点目录、无法确认目标操作不写时必须拦下 site_test",
            PresetToolFilter.allows(
                PresetToolFilter.SITE_TEST_TOOL,
                PresetToolProfile.READ_ONLY,
                { null },
                """{"site":"bilibili","operation":"favorite"}""",
            ),
        )
    }

    /**
     * `profile_judge` 合并成一个入口之后，只读档位必须**按 action 判**。
     *
     * 名字已经说明不了会不会写：同一个工具既能试判定，也能整份替换规则。
     * 判错的代价是"只读档位形同虚设"——模型能悄悄改掉判据，而它正是被这个判据裁判的一方。
     */
    @Test
    fun judgeToolIsReadOnlyOnlyForReadActions() {
        fun allowed(action: String?): Boolean = PresetToolFilter.allows(
            name = AgentPresetToolCatalog.JUDGE,
            profile = PresetToolProfile.READ_ONLY,
            argumentsJson = action?.let { """{"action":"$it"}""" },
        )
        assertTrue("probe 是只读", allowed(AgentPresetToolCatalog.JUDGE_ACTION_PROBE))
        assertTrue("read 是只读", allowed(AgentPresetToolCatalog.JUDGE_ACTION_READ))
        assertFalse("write 会改判据，只读档位必须拦", allowed(AgentPresetToolCatalog.JUDGE_ACTION_WRITE))
        assertFalse("reset 会改判据，只读档位必须拦", allowed(AgentPresetToolCatalog.JUDGE_ACTION_RESET))
        // 目录裁剪那一层没有实参：放行，否则只读档位连 probe 都看不到。
        assertTrue("无参数是目录裁剪层，应放行", allowed(null))
        // 畸形参数必须朝"拦住"的方向失败，否则写一条坏 JSON 就能绕过只读档位。
        assertFalse(
            "坏 JSON 必须拦",
            PresetToolFilter.allows(
                name = AgentPresetToolCatalog.JUDGE,
                profile = PresetToolProfile.READ_ONLY,
                argumentsJson = "{not json",
            ),
        )
    }

}
