package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.toolName
import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点管理工具：模型可以自己查看、导入、开关、删除站点，不用人去设置页点。
 *
 * 只暴露管理动作；站点内部的取数能力由站点自己声明的 operations 提供（另一套目录）。
 */
internal object SiteToolCatalog {
    fun appendTo(tools: JSONArray) {
        appendManagement(tools)
        val context = io.github.mangi.eta.core.AppStrings.contextOrNull
        if (context == null) {
            // 没有 Context 就读不到站点文件；站点操作工具会整体缺席，必须留痕，不能悄悄少一批工具。
            io.github.mangi.eta.core.AndroidAgentLogger.warn(
                "site operation tools skipped: AppStrings context not initialized",
            )
            return
        }
        appendOperations(tools, context)
    }

    /** 每个站点声明的能力各变成一个工具：`site_<站点>_<操作>`。 */
    private fun appendOperations(tools: JSONArray, context: android.content.Context) {
        val generatedNames = mutableListOf<String>()
        SiteCatalog.all(context)
            .filter { it.operations.isNotEmpty() }
            .forEach { site ->
                site.operations.forEach { operation ->
                    generatedNames += operation.toolName()
                    tools.put(
                        AgentToolSchema.function(
                            name = operation.toolName(),
                            description = buildString {
                                append(site.name).append(" · ").append(operation.title).append("。")
                                append(operation.description)
                                if (operation.writes) append(" 这是写操作，会改动站点上的内容。")
                            },
                            parameters = JSONObject(operation.parametersJson),
                        ),
                    )
                }
            }
        io.github.mangi.eta.agent.tool.AgentToolRequirements.registerDynamicSiteTools(generatedNames)

    }

    private fun appendManagement(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = "site_schema",
                description = "写站点定义前先调这个：返回完整字段手册、可直接改的模板、以及常见错误怎么改。" +
                    "不需要参数。第一次给某个站点写 JSON、或 site_add 报格式错误时，先看它。",
                parameters = objectSchema(JSONObject()),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_set_secret",
                description = "设置某个站点需要的一个密钥（例如哔咔的 api_key / api_secret / email / password）。" +
                    "站点返回“缺少密钥 secret.xxx”时，先向用户索取该值，再调本工具设置，然后重试对应操作。" +
                    "密钥单独存文件，不写进站点定义、不出现在导出或模型上下文里。",
                parameters = objectSchema(
                    JSONObject()
                        .put("site", JSONObject().put("type", "string").put("description", "站点 id，例如 github。"))
                        .put("key", JSONObject().put("type", "string").put("description", "密钥名，不带 secret. 前缀，例如 api_key。"))
                        .put("value", JSONObject().put("type", "string").put("description", "密钥值。")),
                ).put("required", JSONArray().put("site").put("key").put("value")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_list",
                description = "列出所有站点：id、名称、域名、是否启用、是否已登录、来源（内置/导入）、登录页地址。想确认某个站点能不能用时先调它。",
                parameters = objectSchema(JSONObject()),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_add",
                description = "导入一个自定义站点。json 是站点定义（eta_site/id/name/domains/login/http/operations 等字段）。" +
                    "不知道格式先调 site_schema 拿手册和模板；格式不对会返回具体哪一项不合格。" +
                    "导入后默认启用，登录态从浏览器里读。",
                parameters = objectSchema(
                    JSONObject().put(
                        "json",
                        JSONObject()
                            .put("type", "string")
                            .put("description", "站点定义的 JSON 文本。"),
                    ),
                ).put("required", JSONArray().put("json")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_set_enabled",
                description = "打开或关闭一个站点。关掉后网页工具不再使用它的登录态。内置与导入的站点都可以开关。",
                parameters = objectSchema(
                    JSONObject()
                        .put("id", JSONObject().put("type", "string").put("description", "站点 id，例如 github。"))
                        .put("enabled", JSONObject().put("type", "boolean").put("description", "true 打开，false 关闭。")),
                ).put("required", JSONArray().put("id").put("enabled")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_test",
                description = "试跑一个站点操作。默认真打一次，返回状态/条数/预览。" +
                    "dry_run=true 只拼请求不发（看最终 URL/头/签名对不对）；" +
                    "trace=true 真跑并逐步记录每一步的请求与捕获变量。调定义时先用 dry_run 再真跑。",
                parameters = objectSchema(
                    JSONObject()
                        .put("site", JSONObject().put("type", "string").put("description", "站点 id。"))
                        .put("operation", JSONObject().put("type", "string").put("description", "操作名，例如 my_repos。"))
                        .put(
                            "arguments",
                            JSONObject().put("type", "object")
                                .put("description", "传给这个操作的参数，和工具参数一致。")
                                .put("additionalProperties", true),
                        )
                        .put(
                            "dry_run",
                            JSONObject().put("type", "boolean")
                                .put("description", "只拼请求不发网络，返回每一步最终会发出去的 URL/头/body。调签名时用。"),
                        )
                        .put(
                            "trace",
                            JSONObject().put("type", "boolean")
                                .put("description", "真跑并逐步记录：每步的请求摘要、状态码、捕获到的变量（密钥脱敏）。"),
                        ),
                ).put("required", JSONArray().put("site").put("operation")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_read",
                description = "把一个站点导出成可编辑的 JSON（内置站点也能读）。" +
                    "内置接口失效时：先 site_read 拿到当前定义，改掉 request.url / extract 等字段，" +
                    "再 site_update 写回覆盖，不用等 App 发版。",
                parameters = objectSchema(
                    JSONObject().put("id", JSONObject().put("type", "string").put("description", "站点 id。")),
                ).put("required", JSONArray().put("id")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_update",
                description = "写回一份站点定义。id 与内置站点相同时**覆盖内置定义**（改内置接口就走这里）；" +
                    "否则更新对应的自定义站点。不熟格式先调 site_schema；校验规则与导入完全一致，" +
                    "格式不对会指出具体哪一项。",
                parameters = objectSchema(
                    JSONObject().put(
                        "json",
                        JSONObject().put("type", "string")
                            .put("description", "完整站点定义 JSON（一般由 site_read 取出后修改）。"),
                    ),
                ).put("required", JSONArray().put("json")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_restore",
                description = "把一个内置站点还原成代码里的默认定义：清掉覆盖文件与删除标记。" +
                    "改坏了、或想撤销删除时用它。",
                parameters = objectSchema(
                    JSONObject().put("id", JSONObject().put("type", "string").put("description", "站点 id。")),
                ).put("required", JSONArray().put("id")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "site_remove",
                description = "删除一个站点。内置站点也能删（写一条删除标记，重启不会再出现），" +
                    "想恢复用 site_restore。删掉只是不再出现在列表里，浏览器登录态不受影响。",
                parameters = objectSchema(
                    JSONObject().put("id", JSONObject().put("type", "string").put("description", "站点 id。")),
                ).put("required", JSONArray().put("id")),
            ),
        )
        // 能力也像站点一样开放给模型：读、接管、解除、试跑，全是写死工具，必须进目录。
        tools.put(
            AgentToolSchema.function(
                name = "capability_list",
                description = "查看 web_search / fetch_url / search_images 三个能力当前由谁提供（内置或某个站点操作）。" +
                    "改能力本身用 site_read / site_update，改归属用 capability_bind / capability_unbind，验证用 capability_test。",
                parameters = objectSchema(JSONObject()),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "capability_bind",
                description = "把某个内置能力交给一个站点操作，模型就能像管理站点一样自定义该能力的接口、登录、签名与卡片。" +
                    "需要 capability（web_search|fetch_url|search_images）、site（站点 id）、operation（操作名）。" +
                    "接管是抢占式的：会先摘掉别处对同一能力的声明再写，不报冲突。" +
                    "站点被停用、或操作写了 tool_name 时会被拒绝。",
                parameters = objectSchema(
                    JSONObject()
                        .put("capability", JSONObject().put("type", "string").put("description", "能力名：web_search / fetch_url / search_images"))
                        .put("site", JSONObject().put("type", "string").put("description", "站点 id"))
                        .put("operation", JSONObject().put("type", "string").put("description", "站点里的操作名")),
                ),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "capability_unbind",
                description = "解除某个能力的站点接管，回到内置实现。需要 capability。",
                parameters = objectSchema(
                    JSONObject().put("capability", JSONObject().put("type", "string").put("description", "能力名：web_search / fetch_url / search_images")),
                ),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = "capability_test",
                description = "试跑某个能力。有站点接管就试跑那份站点操作；没有接管则直接试跑当前生效的后端" +
                    "（内置 / DeepSeek / 自定义接口）。需要 capability；arguments 是传给站点操作的参数对象（内置后端忽略它）。",
                parameters = objectSchema(
                    JSONObject()
                        .put("capability", JSONObject().put("type", "string").put("description", "能力名：web_search / fetch_url / search_images"))
                        .put("arguments", JSONObject().put("type", "object").put("description", "传给站点操作的参数")),
                ),
            ),
        )
    }


    private fun objectSchema(properties: JSONObject): JSONObject =
        JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("additionalProperties", false)
}
