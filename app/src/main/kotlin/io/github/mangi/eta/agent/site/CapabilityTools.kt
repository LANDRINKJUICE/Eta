package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.web.WebToolsProbe
import io.github.mangi.eta.agent.web.WebToolsRuntimeConfig
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 能力管理：把搜索 / 读取 / 搜图开放给模型，像站点一样能读、接管、解除、试跑。
 *
 * 能力本身不是另一套配置：它就是一份站点定义。所以这里只负责"谁提供这个能力"，
 * 内容的读写仍然用 site_read / site_update / site_add / site_remove。
 */
internal object CapabilityTools {
    const val LIST = "capability_list"
    const val BIND = "capability_bind"
    const val UNBIND = "capability_unbind"
    const val TEST = "capability_test"

    private const val ARGUMENT_ERROR = "CAPABILITY_ARGUMENT_INVALID"
    /** 复用配置工具已登记在 SiteSpec 的那个码：同一种失败不该有第二个名字，模型也查得到修复建议。 */
    private const val CONFIG_READ_FAILED = "WEB_CONFIG_READ_FAILED"

    fun execute(context: Context, name: String, args: JSONObject): JSONObject = when (name) {
        LIST -> list(context)
        BIND -> bind(context, args)
        UNBIND -> unbind(context, args)
        TEST -> test(context, args)
        else -> failure(name, "UNKNOWN_TOOL", "未知能力工具：$name")
    }

    private fun list(context: Context): JSONObject {
        val providers = SiteCapabilities.providers(context)
        val items = JSONArray().also { array ->
            SiteCapabilities.ALL.forEach { capability ->
                val provider = providers.firstOrNull { it.capability == capability }
                array.put(
                    JSONObject()
                        .put("capability", capability)
                        .put("source", provider?.siteId ?: "builtin")
                        .put("site", provider?.siteId ?: JSONObject.NULL)
                        .put("operation", provider?.operation ?: JSONObject.NULL)
                        .put("title", provider?.title ?: "内置实现")
                        .put(
                            "enabled",
                            provider == null ||
                                io.github.mangi.eta.data.repository.SiteSettingsRepository
                                    .isEnabled(context, provider.siteId),
                        ),
                )
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", LIST)
            .put("capabilities", items)
            .put(
                "next",
                "改某个能力：capability_bind(capability, site, operation)；" +
                    "改站点定义本身用 site_read / site_update / site_test；解除用 capability_unbind。",
            )
    }

    private fun bind(context: Context, args: JSONObject): JSONObject {
        val capability = args.optString("capability").lowercase()
        val site = args.optString("site").trim()
        val operation = args.optString("operation").trim()
        if (capability !in SiteCapabilities.ALL) {
            return failure(BIND, ARGUMENT_ERROR, "capability 只能是 web_search / fetch_url / search_images")
        }
        if (site.isEmpty() || operation.isEmpty()) {
            return failure(BIND, ARGUMENT_ERROR, "接管需要同时给 site（站点 id）与 operation（操作名）")
        }
        return runCatching {
            SiteCapabilityBinding.bind(context, capability, site, operation)
        }.fold(
            onSuccess = {
                JSONObject()
                    .put("ok", true)
                    .put("tool", BIND)
                    .put("capability", capability)
                    .put("site", site)
                    .put("operation", operation)
                    .put("next", "用 capability_list 确认来源；用 site_test 验证这份定义能跑。")
            },
            onFailure = { error -> failure(BIND, error.codeOf(), error.message ?: "接管失败") },
        )
    }

    private fun unbind(context: Context, args: JSONObject): JSONObject {
        val capability = args.optString("capability").lowercase()
        if (capability !in SiteCapabilities.ALL) {
            return failure(UNBIND, ARGUMENT_ERROR, "capability 只能是 web_search / fetch_url / search_images")
        }
        return runCatching {
            SiteCapabilityBinding.bind(context, capability, null, null)
        }.fold(
            onSuccess = {
                JSONObject()
                    .put("ok", true)
                    .put("tool", UNBIND)
                    .put("capability", capability)
                    .put("source", "builtin")
                    .put("next", "已解除接管，回到内置实现。")
            },
            onFailure = { error -> failure(UNBIND, error.codeOf(), error.message ?: "解除失败") },
        )
    }

    private fun test(context: Context, args: JSONObject): JSONObject {
        val capability = args.optString("capability").lowercase()
        if (capability !in SiteCapabilities.ALL) {
            return failure(TEST, ARGUMENT_ERROR, "capability 只能是 web_search / fetch_url / search_images")
        }
        // 没有站点接管时试跑当前生效的后端（内置/DeepSeek/自定义接口都走同一条探针），
        // 以前这里直接回 SITE_CAPABILITY_BUILTIN，配了自定义接口也没法验证。
        val provider = SiteCapabilities.providerOf(context, capability)
            ?: return testBackend(context, capability)
        val operationArgs = args.optJSONObject("arguments") ?: JSONObject()
        return runCatching {
            SiteTester.test(context, provider.siteId, provider.operation, operationArgs, trace = false)
        }.fold(
            onSuccess = { result ->
                JSONObject(result.toString())
                    .put("ok", result.optBoolean("ok", false))
                    .put("tool", TEST)
                    .put("capability", capability)
                    .put("site", provider.siteId)
                    .put("operation", provider.operation)
            },
            onFailure = { error -> failure(TEST, error.codeOf(), error.message ?: "试跑失败") },
        )
    }

    /**
     * 试跑当前生效的后端。
     *
     * 探针的配置在这里显式给：本次调用只解析一次，探针跑的就是上面判过 problem、选过后端的那一份。
     * 让探针自己去读磁盘（它有这个兜底）会多读一遍存储，第二次读失败时结论与判断依据就不是同一份配置了。
     */
    private fun testBackend(context: Context, capability: String): JSONObject {
        val resolved = runCatching {
            runBlocking { WebToolsSettingsRepository.resolveRuntimeConfigWithProblem(context) }
        }.getOrElse { error ->
            return failure(
                TEST,
                error.codeOf(),
                "读取网页工具运行时配置失败：${error.message ?: "无详细信息"}",
                stage = "read",
                diagnostics = attemptDiagnostics(capability).put(
                    "exception",
                    JSONObject().put("class", error.javaClass.name).put("message", error.message.orEmpty()),
                ),
            )
        }
        val backend = backendOf(resolved.config, capability)
        // 配置没读出来时探针跑的是空配置：自定义/DeepSeek 会表现成"没配密钥"，
        // 用户会去重填一把没坏的 key。宁可先报读取失败，也不给一次假结论。
        // 设置没读出来时连后端都是默认值（BUILTIN），照它跑只会把"内置可用"报成结论，所以一并拦。
        // 凭据没读出来时内置后端照样能跑，只有需要密钥的后端才拦。
        val problem = resolved.configProblem
        if (problem != null && (resolved.settingsUnreadable || backend != WebToolBackend.BUILTIN)) {
            return failure(
                TEST,
                CONFIG_READ_FAILED,
                "网页工具配置读取失败，未执行试跑（后端 " +
                    (if (resolved.settingsUnreadable) "未知" else backend.name) + "）：$problem",
                stage = "config",
                diagnostics = attemptDiagnostics(capability)
                    .put("backend", backend.name)
                    .put("settings_unreadable", resolved.settingsUnreadable)
                    .put("config_problem", problem)
                    .put("hint", "读不出配置时不跑探针：空配置的「没配密钥」会把真正的原因盖掉"),
            )
        }
        // 指针回落要说出来：用户选的那份已经没了，试跑的是另一份，结论不能算到原来那份头上。
        val selection = runCatching {
            runBlocking { WebToolsSettingsRepository.endpointSelection(capability) }
        }.getOrNull()
        return runCatching {
            WebToolsProbe.probe(context, capability, runtimeConfig = { resolved.config })
        }.fold(
            onSuccess = { result ->
                JSONObject(result.toString())
                    .put("tool", TEST)
                    .put("capability", capability)
                    .put("source", "backend")
                    .put("backend", backend.name)
                    .putSelection(selection)
                    .apply { resolved.configProblem?.let { put("config_problem", it) } }
            },
            onFailure = { error -> failure(TEST, error.codeOf(), error.message ?: "试跑失败") },
        )
    }

    private fun backendOf(config: WebToolsRuntimeConfig, capability: String): WebToolBackend = when (capability) {
        SiteCapabilities.WEB_SEARCH -> config.searchBackend
        SiteCapabilities.FETCH_URL -> config.fetchBackend
        else -> config.imageBackend
    }

    /** 生效指针回落时把两份 id 都带上：只有 resolved 的话，模型看不出"用户选的那份已经没了"。 */
    private fun JSONObject.putSelection(selection: WebToolsSettingsRepository.EndpointSelection?): JSONObject {
        if (selection == null || selection.resolvedId.isEmpty()) return this
        put("requested_endpoint_id", selection.requestedId.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
        put("resolved_endpoint_id", selection.resolvedId)
        if (selection.fellBack) {
            put(
                "endpoint_note",
                "requested_endpoint_id 已不在本能力的接口清单里（被删或改过能力），试跑用的是 resolved_endpoint_id。",
            )
        }
        return this
    }

    /** 每次失败都要能回答"试的是什么"：能力 + 工具名，配上 stage 就能定位到分支。 */
    private fun attemptDiagnostics(capability: String): JSONObject = JSONObject()
        .put("attempt", JSONObject().put("tool", TEST).put("capability", capability))

    private fun Throwable.codeOf(): String = when (this) {
        is SiteCapabilityBinding.BindingException -> code
        is SiteImportException -> code
        else -> "SITE_CAPABILITY_FAILED"
    }

    /** [stage] 与 [diagnostics] 是给模型的排查入口：只有 code + message 时，没人说得清失败发生在哪一步。 */
    private fun failure(
        tool: String,
        code: String,
        message: String,
        stage: String? = null,
        diagnostics: JSONObject? = null,
    ): JSONObject = JSONObject()
        .put("ok", false)
        .put("tool", tool)
        .put("code", code)
        .put("message", message)
        .apply {
            stage?.let { put("stage", it) }
            diagnostics?.let { put("diagnostics", it) }
        }
}
