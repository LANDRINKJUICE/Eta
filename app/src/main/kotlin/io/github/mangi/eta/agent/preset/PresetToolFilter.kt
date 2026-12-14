package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.site.CapabilityTools
import io.github.mangi.eta.agent.subagent.SubagentProfile
import org.json.JSONArray
import org.json.JSONObject

/**
 * 按预设的工具档位裁剪工具目录。
 *
 * `NONE` 直接给空数组：模型连工具定义都看不到，就不会"顺手帮你查一下"。
 * `READ_ONLY` 与子智能体的只读集合保持一致，避免两套口径。
 *
 * 站点工具是唯一需要单独谈的一类：`site_<站点>_<操作>` 会不会写，由站点自己的 `writes` 声明
 * 决定，过滤层看不到那份定义（见 [UNCONFIRMED_SITE_OPERATION_ALLOWED]）；但**配置类**站点工具
 * 没有站点 id 可查，只能显式列出来拦（见 [SITE_CONFIG_WRITE_TOOLS]）。
 */
internal object PresetToolFilter {

    /**
     * 站点**配置**类写操作：导入、改定义、删、还原、开关、写密钥。
     *
     * 这些名字里不带站点 id，靠 `site_` 前缀一刀切就会和动态站点操作混成一体，
     * 于是只读档位仍然能写密钥、改定义、删站点；而性质相同的 `web_search_config`
     * / `fetch_url_config` 却被拦下——同一类行为不能有两套口径。
     */
    private val SITE_CONFIG_WRITE_TOOLS: Set<String> = setOf(
        "site_add",
        "site_update",
        "site_remove",
        "site_restore",
        "site_set_enabled",
        "site_set_secret",
    )

    /**
     * 只读、但既不在子智能体的只读集、也不在各自助工具集里的名字。
     *
     * `capability_list` 只报"某个能力现在由谁提供"，不写盘；它没有 `site_` 前缀，
     * 以前从这里漏掉，只读档位连"搜索现在走的是内置还是站点"都查不到。
     * `capability_bind` / `capability_unbind` 改归属、`capability_test` 会真跑一次，
     * 三个都不在这里——保持拦下。
     */
    private val EXTRA_READ_TOOLS: Set<String> = setOf(CapabilityTools.LIST)

    /**
     * 动态站点操作判定不了时，是否照旧放行。
     *
     * 站点操作会不会写，只有站点自己的 `writes` 声明知道；[siteReadOnlyHint] 在接上那份声明
     * 之前只能确认"这条是只读"，无法确认"这条是写"，所以拿不到确认时只能维持现状。
     * 改成 false 等于改成"确认不了就拒绝"：那一刻必须保证所有调用点都传了真实的钩子，
     * 否则所有动态站点操作会一次性从目录里消失，用户侧表现是"站点突然全没了"。
     * 同时要把 `site_schema` / `site_list` / `site_read` 这类只读管理工具显式列进只读集合，
     * 它们也靠 `site_` 前缀才留在这里，翻这个开关会一起带走。
     */
    private const val UNCONFIRMED_SITE_OPERATION_ALLOWED = true

    fun apply(
        tools: JSONArray,
        profile: PresetToolProfile,
        siteReadOnlyHint: (String) -> Boolean = { false },
    ): JSONArray = when (profile) {
        PresetToolProfile.ALL -> tools
        PresetToolProfile.NONE -> JSONArray()
        PresetToolProfile.READ_ONLY -> JSONArray().also { filtered ->
            for (index in 0 until tools.length()) {
                val tool = tools.optJSONObject(index) ?: continue
                val name = tool.optJSONObject("function")?.optString("name").orEmpty()
                if (isReadOnlyName(name, siteReadOnlyHint)) filtered.put(JSONObject(tool.toString()))
            }
        }
    }

    /**
     * 运行时的兜底：`apply` 只裁请求里的工具目录，模型仍可能凭历史里的工具名发出调用。
     * 这里给出同一个口径的判定，供 loop 在执行前复核。
     */
    fun allows(
        name: String,
        profile: PresetToolProfile,
        siteReadOnlyHint: (String) -> Boolean = { false },
    ): Boolean = when (profile) {
        PresetToolProfile.ALL -> true
        PresetToolProfile.NONE -> false
        PresetToolProfile.READ_ONLY -> isReadOnlyName(name, siteReadOnlyHint)
    }

    /**
     * 只读档位的唯一判据：`apply` 与 `allows` 都必须走这里，否则"目录里看不到、但调用能过"
     * 这种两套口径的漏洞会再长出来。单列一个函数也是为了让人和单测都能直接钉住判定本身。
     */
    fun isReadOnlyName(
        name: String,
        siteReadOnlyHint: (String) -> Boolean = { false },
    ): Boolean {
        if (name.isBlank()) return false
        // 先判写：万一将来某个名字同时进了两个集合，失败方向必须是"拦住"。
        if (name in SITE_CONFIG_WRITE_TOOLS) return false
        if (name in SubagentProfile.READ_ONLY_TOOLS ||
            name in PersonalSearchTools.names ||
            name in AgentPhoneToolCatalog.reads ||
            name in AgentPresetToolCatalog.reads ||
            name in EXTRA_READ_TOOLS
        ) {
            return true
        }
        if (name.startsWith("site_")) return siteReadOnlyHint(name) || UNCONFIRMED_SITE_OPERATION_ALLOWED
        return false
    }

    /**
     * 按模型发出的顺序合并执行结果。
     *
     * Anthropic 要求 `tool_result` 与 `tool_use` 严格同序，错序直接 400；
     * 而被预设拦下的调用是"没执行"的，很容易被追加到末尾。这里把顺序固定下来：
     * 输入什么顺序，输出就是什么顺序，缺的那条用 [rejected] 补位。
     */
    fun <T> mergeInCallOrder(
        callIds: List<String>,
        executed: Map<String, T>,
        rejected: (String) -> T,
    ): List<T> = callIds.map { id -> executed[id] ?: rejected(id) }
}
