package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.web.WebToolsProbe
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
            ?: return runCatching {
                WebToolsProbe.probe(context, capability)
            }.fold(
                onSuccess = { result ->
                    JSONObject(result.toString())
                        .put("tool", TEST)
                        .put("capability", capability)
                        .put("source", "backend")
                },
                onFailure = { error -> failure(TEST, error.codeOf(), error.message ?: "试跑失败") },
            )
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

    private fun Throwable.codeOf(): String = when (this) {
        is SiteCapabilityBinding.BindingException -> code
        is SiteImportException -> code
        else -> "SITE_CAPABILITY_FAILED"
    }

    private fun failure(tool: String, code: String, message: String): JSONObject = JSONObject()
        .put("ok", false)
        .put("tool", tool)
        .put("code", code)
        .put("message", message)
}
