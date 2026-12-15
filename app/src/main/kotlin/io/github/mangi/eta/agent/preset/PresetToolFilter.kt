package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.site.CapabilityTools
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.toolName
import io.github.mangi.eta.agent.subagent.SubagentProfile
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * 按预设的工具档位裁剪工具目录。
 *
 * `NONE` 直接给空数组：模型连工具定义都看不到，就不会"顺手帮你查一下"。
 * `READ_ONLY` 与子智能体的只读集合保持一致，避免两套口径。
 *
 * 站点工具是唯一需要单独谈的一类：`site_<站点>_<操作>` 会不会写，由站点自己的 `writes` 声明
 * 决定，过滤层通过 [siteWritesFrom] 拿到那份声明；但**配置类**站点工具没有站点 id 可查，
 * 只能显式列出来拦（见 [SITE_CONFIG_WRITE_TOOLS]）。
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
     *
     * `site_schema` 只返回字段手册与模板，不读也不写任何站点。它没有站点 id 可查，
     * 不显式列出来就会落到动态站点操作的判定里被当成"查不到写属性"，
     * 于是每次进只读档位都多一条无意义的留痕日志。
     */
    private val EXTRA_READ_TOOLS: Set<String> = setOf(CapabilityTools.LIST, "site_schema")

    /** 动态站点操作判定不了写属性时的事件名；同一个事件名在节流窗口内只落一行。 */
    private const val EVENT_SITE_WRITES_UNKNOWN = "preset_site_writes_unknown"

    /**
     * 判定不了而放行的累计次数（进程内）。
     *
     * 日志被节流成窗口内一行，光看日志分不清"偶发一次"和"整轮都在放行"；这个数写进日志行，
     * 也顺带给单测一个可读的观察点——`android.util.Log` 在 JVM 单测里是抛异常的 stub，
     * 除了计数没有别的方式证明"这条路真的被走过"。
     */
    private val unknownSiteWritesSeen = AtomicInteger()

    /** 判定不了而放行的累计次数（进程内）。 */
    fun unknownSiteWritesCount(): Int = unknownSiteWritesSeen.get()

    fun apply(
        tools: JSONArray,
        profile: PresetToolProfile,
        siteWrites: (String) -> Boolean? = { null },
    ): JSONArray = when (profile) {
        PresetToolProfile.ALL -> tools
        PresetToolProfile.NONE -> JSONArray()
        PresetToolProfile.READ_ONLY -> JSONArray().also { filtered ->
            for (index in 0 until tools.length()) {
                val tool = tools.optJSONObject(index) ?: continue
                val name = tool.optJSONObject("function")?.optString("name").orEmpty()
                if (isReadOnlyName(name, siteWrites)) filtered.put(JSONObject(tool.toString()))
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
        siteWrites: (String) -> Boolean? = { null },
    ): Boolean = when (profile) {
        PresetToolProfile.ALL -> true
        PresetToolProfile.NONE -> false
        PresetToolProfile.READ_ONLY -> isReadOnlyName(name, siteWrites)
    }

    /**
     * 只读档位的唯一判据：`apply` 与 `allows` 都必须走这里，否则"目录里看不到、但调用能过"
     * 这种两套口径的漏洞会再长出来。单列一个函数也是为了让人和单测都能直接钉住判定本身。
     */
    fun isReadOnlyName(
        name: String,
        siteWrites: (String) -> Boolean? = { null },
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
        if (name.startsWith("site_")) return siteOperationReadOnly(name, siteWrites)
        return false
    }

    /**
     * 动态站点操作的三态判定：`true` 写 → 拦，`false` 读 → 放行，`null` 查不到 → 放行但留痕。
     *
     * `null` 必须继续放行，不能改成"查不到就拒绝"：站点目录读不到（Context 未就绪、刚导入还没
     * 落盘、缓存窗口内旧表）时所有动态站点操作会一次性从目录里消失，用户看到的是"站点突然全没了"；
     * 而这条路上本来也没有"确认写"的证据。放行不是无声的——每次判定不了都走一次
     * [EVENT_SITE_WRITES_UNKNOWN] 节流日志，事件名固定，所以只会按窗口落一行，不随工具数量刷屏。
     */
    private fun siteOperationReadOnly(name: String, siteWrites: (String) -> Boolean?): Boolean =
        when (siteWrites(name)) {
            true -> false
            false -> true
            null -> {
                val seen = unknownSiteWritesSeen.incrementAndGet()
                AndroidAgentLogger.warnThrottled(EVENT_SITE_WRITES_UNKNOWN) {
                    "预设只读档位放行了写属性未知的站点工具「$name」：" +
                        "站点目录里查不到它的 writes 声明，按暂时放行处理（本轮累计 $seen 次）"
                }
                true
            }
        }

    /**
     * 从站点表派生"工具名 → 是否写"的查表函数。
     *
     * 不做字符串切分：工具名由 [toolName] 生成，而站点 id 与操作名都允许下划线，
     * `site_a_b_c` 既可能是站点 `a` 的操作 `b_c`，也可能是站点 `a_b` 的操作 `c`，
     * 切分本身就是猜。这里用同一个生成函数把名字铺成表——命中就是确定答案，
     * 没命中就是 `null`（查不到），交给 [siteOperationReadOnly] 的放行+留痕分支。
     * `tool_name` 覆盖与接管能力（工具名等于能力名）也一并覆盖，不用另开分支。
     *
     * 两个站点/操作生成了同一个工具名、且 `writes` 相反时，这条名字从表里摘掉：
     * 无法判定是哪一条，按"查不到"处理，宁可放行+留痕，也不拿一条操作的声明去拦另一条。
     */
    fun siteWritesFrom(sites: List<SiteDefinition>): (String) -> Boolean? {
        val table = HashMap<String, Boolean>()
        val conflicting = HashSet<String>()
        sites.forEach { site ->
            site.operations.forEach { operation ->
                val name = operation.toolName()
                val previous = table.put(name, operation.writes)
                if (previous != null && previous != operation.writes) conflicting += name
            }
        }
        conflicting.forEach { table.remove(it) }
        return { name -> table[name] }
    }

    /**
     * 便捷构造：直接读站点目录（内置 + 导入）。
     *
     * 站点表**惰性**读：`ALL` / `NONE` 档位根本不会调用钩子，没必要为了它们去读一遍所有
     * 站点 JSON 与密钥文件。没有 Context、或读目录抛错时退化成"查不到"而不是空表——
     * 此时动态站点工具本来就不在目录里（`SiteToolCatalog` 会整批跳过并留痕），两处口径一致。
     */
    fun siteWritesFromCatalog(): (String) -> Boolean? {
        // 站点表只读，重复解析无副作用（SiteCatalog 自己有 3 秒缓存），所以这里不做同步。
        var table: ((String) -> Boolean?)? = null
        return { name ->
            val lookup = table ?: resolveSiteWrites().also { table = it }
            lookup(name)
        }
    }

    /** 读一次站点目录并铺成查表函数；读不到时退化成 `null` 并留痕，绝不外抛。 */
    private fun resolveSiteWrites(): (String) -> Boolean? {
        val context = AppStrings.contextOrNull
        if (context == null) {
            AndroidAgentLogger.warnThrottled("preset_site_catalog_unavailable") {
                "预设只读档位读不到站点目录（Context 未初始化）；动态站点工具的写属性按未知处理"
            }
            return { null }
        }
        val sites = runCatching { SiteCatalog.all(context) }
        val failure = sites.exceptionOrNull()
        if (failure != null) {
            AndroidAgentLogger.warnThrottled("preset_site_catalog_unavailable") {
                "预设只读档位读站点目录失败；动态站点工具的写属性按未知处理：${failure.message}"
            }
            return { null }
        }
        return siteWritesFrom(sites.getOrDefault(emptyList()))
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
