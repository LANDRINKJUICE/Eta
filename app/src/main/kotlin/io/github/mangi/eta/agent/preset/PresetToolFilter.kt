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
 *
 * 只读判定只有 [isReadOnlyName] 一条判据：`apply`（目录裁剪）与 `allows`（执行前复核）都走它，
 * 两套口径长不回来。判定顺序是**写属性优先**——"这个名字会不会改动东西"由站点自己声明的
 * `writes` 回答（[siteWritesFrom]），白名单只回答"名字看起来是读"。
 *
 * 站点工具是唯一需要单独谈的一类：`site_<站点>_<操作>` 会不会写由站点声明决定；**配置类**
 * 站点工具没有站点 id 可查，只能显式列出来拦（见 [SITE_CONFIG_WRITE_TOOLS]）；
 * `site_test` 的写属性藏在**参数**里（它按参数选一个操作真跑一次），见 [siteTestReadOnly]。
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
     * 试跑站点的工具名。
     *
     * 它**不属于任何只读名单**：同一个工具既能只拼请求（`dry_run=true`），也能按默认参数真打
     * 一次（`AgentLocalTools.runSiteTest` 的 `dry_run` 默认 false），会不会改动站点完全由参数
     * 指向的那个操作的 `writes` 决定。名字里读不出这层信息，所以它的判定必须带着调用参数做。
     */
    const val SITE_TEST_TOOL = "site_test"

    /** `site_test` 的参数名；与 `SiteToolCatalog` 的 schema 必须一致。 */
    private const val ARG_SITE = "site"
    private const val ARG_OPERATION = "operation"
    private const val ARG_DRY_RUN = "dry_run"

    /** 只读档位拦下 profile_judge 时的留痕键。 */
    private const val EVENT_JUDGE_BLOCKED = "preset_readonly_judge_blocked"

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

    /** 同名站点操作声明了相反 `writes` 时的事件名：这一条按写拦下，不能静默放行。 */
    private const val EVENT_SITE_WRITES_CONFLICT = "preset_site_writes_conflict"

    /** `site_test` 被只读档位拦下时的事件名（声明为写，或读不到目录而无法确认）。 */
    private const val EVENT_SITE_TEST_BLOCKED = "preset_site_test_blocked"

    /** 站点目录读不到时的事件名；列表与 `site_test` 两条路共用，排查时只需搜一个名字。 */
    private const val EVENT_SITE_CATALOG_UNAVAILABLE = "preset_site_catalog_unavailable"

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

    /** 写属性冲突而按写拦下的累计次数（进程内）；节流只作用于日志行，计数如实反映走了几次。 */
    private val conflictSiteWritesSeen = AtomicInteger()

    /** 写属性冲突而按写拦下的累计次数（进程内）。 */
    fun conflictingSiteWritesCount(): Int = conflictSiteWritesSeen.get()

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
     *
     * @param argumentsJson 这一次调用的参数。只有 [SITE_TEST_TOOL] 会用到它——那个工具的写属性
     *   由参数指向的站点操作决定。目录裁剪（[apply]）拿不到参数，那里只能先放进来，
     *   真正的门在这里。
     */
    fun allows(
        name: String,
        profile: PresetToolProfile,
        siteWrites: (String) -> Boolean? = { null },
        argumentsJson: String? = null,
    ): Boolean = when (profile) {
        PresetToolProfile.ALL -> true
        PresetToolProfile.NONE -> false
        PresetToolProfile.READ_ONLY -> isReadOnlyName(name, siteWrites, argumentsJson)
    }

    /**
     * 只读档位的唯一判据：`apply` 与 `allows` 都必须走这里，否则"目录里看不到、但调用能过"
     * 这种两套口径的漏洞会再长出来。单列一个函数也是为了让人和单测都能直接钉住判定本身。
     *
     * 顺序是**写属性优先**，不是"先查白名单"：
     * 1. 站点配置写操作（名字里没有站点 id，只能显式列）；
     * 2. 站点自己声明的 `writes`——站点操作可以用能力名（`web_search` / `fetch_url` /
     *    `search_images`）或 `tool_name` 覆盖名发布，那些名字**正好落在只读白名单里**。
     *    先查白名单就等于让"声明为写"的操作永远走不到三态判定，声明形同废纸；
     * 3. `site_test`：写属性在参数里（见 [siteTestReadOnly]）；
     * 4. 只读白名单；
     * 5. `site_` 前缀的动态站点操作。
     */
    fun isReadOnlyName(
        name: String,
        siteWrites: (String) -> Boolean? = { null },
        argumentsJson: String? = null,
    ): Boolean {
        if (name.isBlank()) return false
        // 显式写集排在最前：万一某个名字同时进了两个集合，失败方向必须是"拦住"，
        // 也不能被下面任何一支（包括钩子）放过去。
        if (name in SITE_CONFIG_WRITE_TOOLS) return false
        when (siteWrites(name)) {
            // 站点声明为写：无论名字长什么样、在不在白名单里，一律拦。
            true -> return false
            // 站点声明为读：这份声明是唯一知道"这次调用动没动东西"的一方，放行。
            false -> return true
            // 查不到：交给白名单与前缀，与改造前一致（"查不到"不等于"是写"）。
            null -> Unit
        }
        if (name == SITE_TEST_TOOL) return siteTestReadOnly(argumentsJson)
        if (name == AgentPresetToolCatalog.JUDGE) return judgeActionReadOnly(argumentsJson)
        if (name in SubagentProfile.READ_ONLY_TOOLS ||
            name in PersonalSearchTools.names ||
            name in AgentPhoneToolCatalog.reads ||
            name in AgentPresetToolCatalog.reads ||
            name in EXTRA_READ_TOOLS
        ) {
            return true
        }
        if (name.startsWith("site_")) return allowUnknownSiteWrites(name)
        return false
    }

    /**
     * `site_test` 的只读判定：**看它这一次要跑的那个操作**，不看它自己的名字。
     *
     * - `dry_run=true` 只拼请求、不发网络，对任何操作都不构成写；
     * - 其余情况按目标操作的 `writes` 判定：它默认真打一次，所以"没确认是读"就等于"会写"；
     * - 参数缺站点或操作名时放行：那种调用在 `runSiteTest` 里直接返回 INVALID_ARGUMENT，
     *   一个请求都不会发；
     * - 操作不存在时放行：这次调用只会返回 SITE_OPERATION_NOT_FOUND，同样没有写入风险；
     * - 读不到站点目录时**拦**：这条路的默认行为是真发请求，没有证据说它不写。
     *   与 [allowUnknownSiteWrites] 的"放行"并不矛盾——那条放行的是别的工具，
     *   代价是"站点工具整批消失"；这里只损失一个诊断工具。
     *
     * [argumentsJson] 为空是目录裁剪那一层（工具定义里只有 schema，没有参数）：那里不能替
     * 调用方做这个决定，也不该把工具从目录里删掉——只读档位仍然需要 `dry_run` 与只读操作。
     * 真正的门是 [allows]，它一定带着参数。
     */
    /**
     * `profile_judge` 的只读判定：**看它这一次要做的 action**，不看名字。
     *
     * 合并成一个工具之后，名字不再说明会不会写：同一个入口既能试判定，也能整份替换规则。
     * - `probe` / `read`：只读，放行；
     * - `write` / `reset`：会改动判据，拦下；
     * - 参数为空是目录裁剪那一层（只有 schema、没有实参），此时放行——
     *   那里不能替调用方决定，也不该把工具整个删掉，只读档位仍然需要 probe 与 read；
     *   真正的门是 `allows`，它一定带着参数；
     * - 参数不是合法 JSON 或 action 认不出：**拦**。失败方向要朝"拦住"，
     *   否则写一条畸形参数就能绕过只读档位。
     */
    private fun judgeActionReadOnly(argumentsJson: String?): Boolean {
        if (argumentsJson.isNullOrBlank()) return true
        val args = runCatching { JSONObject(argumentsJson) }.getOrElse {
            AndroidAgentLogger.warnThrottled(EVENT_JUDGE_BLOCKED) {
                "预设只读档位拦下了 profile_judge：参数不是合法 JSON（长度 ${argumentsJson.length}）"
            }
            return false
        }
        val action = args.optString("action").trim()
        if (action.isEmpty()) return true
        return action in AgentPresetToolCatalog.JUDGE_READ_ACTIONS
    }

    private fun siteTestReadOnly(argumentsJson: String?): Boolean {
        if (argumentsJson.isNullOrBlank()) return true
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
        if (args == null) {
            AndroidAgentLogger.warnThrottled(EVENT_SITE_TEST_BLOCKED) {
                "预设只读档位拦下了 site_test：参数不是合法 JSON（长度 ${argumentsJson.length}），" +
                    "无法判断目标操作是读还是写"
            }
            return false
        }
        if (args.optBoolean(ARG_DRY_RUN, false)) return true
        val siteId = args.optString(ARG_SITE).trim()
        val operationName = args.optString(ARG_OPERATION).trim()
        if (siteId.isEmpty() || operationName.isEmpty()) return true
        val sites = readSiteCatalog() ?: run {
            AndroidAgentLogger.warnThrottled(EVENT_SITE_TEST_BLOCKED) {
                "预设只读档位拦下了 site_test（$siteId/$operationName）：读不到站点目录，" +
                    "无法确认这个操作不写；这条路的默认行为是真发请求"
            }
            return false
        }
        val operation = sites.firstOrNull { it.id == siteId }
            ?.operations?.firstOrNull { it.name == operationName }
            ?: return true
        if (operation.writes) {
            AndroidAgentLogger.warnThrottled(EVENT_SITE_TEST_BLOCKED) {
                "预设只读档位拦下了 site_test（$siteId/$operationName）：这个操作声明了 writes=true；" +
                    "只拼请求可以用 dry_run=true"
            }
            return false
        }
        return true
    }

    /**
     * 名字带 `site_` 前缀、但站点表里查不到写属性：放行但留痕，一次都不静默。
     *
     * 必须继续放行，不能改成"查不到就拒绝"：站点目录读不到（Context 未就绪、刚导入还没
     * 落盘、缓存窗口内旧表）时所有动态站点操作会一次性从目录里消失，用户看到的是"站点突然全没了"；
     * 而这条路上本来也没有"确认写"的证据。放行不是无声的——每次判定不了都走一次
     * [EVENT_SITE_WRITES_UNKNOWN] 节流日志，事件名固定，所以只会按窗口落一行，不随工具数量刷屏。
     */
    private fun allowUnknownSiteWrites(name: String): Boolean {
        val seen = unknownSiteWritesSeen.incrementAndGet()
        AndroidAgentLogger.warnThrottled(EVENT_SITE_WRITES_UNKNOWN) {
            "预设只读档位放行了写属性未知的站点工具「$name」：" +
                "站点目录里查不到它的 writes 声明，按暂时放行处理（本轮累计 $seen 次）"
        }
        return true
    }

    /**
     * 从站点表派生"工具名 → 是否写"的查表函数。
     *
     * 不做字符串切分：工具名由 [toolName] 生成，而站点 id 与操作名都允许下划线，
     * `site_a_b_c` 既可能是站点 `a` 的操作 `b_c`，也可能是站点 `a_b` 的操作 `c`，
     * 切分本身就是猜。这里用同一个生成函数把名字铺成表——命中就是确定答案，
     * 没命中就是 `null`（查不到），交给 [allowUnknownSiteWrites] 的放行+留痕分支。
     * `tool_name` 覆盖与接管能力（工具名等于能力名）也一并覆盖，不用另开分支。
     *
     * 两个站点/操作生成了同一个工具名、且 `writes` 相反时**按写拦下**（fail-closed）。
     *
     * 以前这里把名字从表里摘掉，判定退化成"查不到"，再被 `site_` 分支放行——于是导入一条
     * 同名、`writes=false` 的 `tool_name` 就能把某个写操作在只读档位里解除拦截（B-2）。
     * 只读模式下两个相反声明里必有一个是写，拿不准就朝"拦"的方向错；同时落一条节流日志，
     * 让"为什么这个工具没了"有据可查。
     */
    fun siteWritesFrom(sites: List<SiteDefinition>): (String) -> Boolean? {
        val table = HashMap<String, Boolean>()
        val conflicting = HashSet<String>()
        sites.forEach { site ->
            site.operations.forEach { operation ->
                val name = operation.toolName()
                // 已经判成冲突的名字不再回填：后面再来一条同值声明也不能把它从"拦"改回"放"。
                if (name in conflicting) return@forEach
                val previous = table[name]
                when {
                    previous == null -> table[name] = operation.writes
                    previous != operation.writes -> {
                        conflicting += name
                        table.remove(name)
                    }
                }
            }
        }
        return { name ->
            if (name in conflicting) {
                val seen = conflictSiteWritesSeen.incrementAndGet()
                AndroidAgentLogger.warnThrottled(EVENT_SITE_WRITES_CONFLICT) {
                    "预设只读档位拦下了写属性冲突的站点工具「$name」：" +
                        "同名操作里既有 writes=true 又有 writes=false，按写处理（fail-closed）" +
                        "（本轮累计 $seen 次）"
                }
                true
            } else {
                table[name]
            }
        }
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
        val sites = readSiteCatalog() ?: return { null }
        return siteWritesFrom(sites)
    }

    /**
     * 读一次站点目录；读不到返回 `null` 并留痕，绝不外抛。
     *
     * 抽出来是因为两条路都要读：动态站点操作的写属性表（[resolveSiteWrites]）与
     * `site_test` 的目标操作（[siteTestReadOnly]）。两处各写一份，
     * 迟早有一处忘掉"Context 未就绪"这一支而抛出空指针。
     */
    private fun readSiteCatalog(): List<SiteDefinition>? {
        val context = AppStrings.contextOrNull
        if (context == null) {
            AndroidAgentLogger.warnThrottled(EVENT_SITE_CATALOG_UNAVAILABLE) {
                "预设只读档位读不到站点目录（Context 未初始化）；写属性按未知处理"
            }
            return null
        }
        val sites = runCatching { SiteCatalog.all(context) }
        val failure = sites.exceptionOrNull()
        if (failure != null) {
            AndroidAgentLogger.warnThrottled(EVENT_SITE_CATALOG_UNAVAILABLE) {
                "预设只读档位读站点目录失败；写属性按未知处理：${failure.message}"
            }
            return null
        }
        return sites.getOrDefault(emptyList())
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
