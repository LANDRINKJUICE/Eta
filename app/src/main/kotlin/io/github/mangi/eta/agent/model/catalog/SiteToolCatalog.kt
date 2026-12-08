package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点管理工具：模型可以自己查看、导入、开关、删除站点，不用人去设置页点。
 *
 * 只暴露管理动作；站点内部的取数能力由站点自己声明的 operations 提供（另一套目录）。
 */
internal object SiteToolCatalog {
    fun appendTo(tools: JSONArray) {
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
                description = "导入一个自定义站点。json 是站点定义（eta_site/id/name/domains/login/http 等字段），" +
                    "格式不对会返回具体哪一项不合格。导入后默认启用，登录态从浏览器里读。",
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
                name = "site_remove",
                description = "删除一个导入的站点。内置站点不能删除，会明确拒绝。",
                parameters = objectSchema(
                    JSONObject().put("id", JSONObject().put("type", "string").put("description", "站点 id。")),
                ).put("required", JSONArray().put("id")),
            ),
        )
    }

    private fun objectSchema(properties: JSONObject): JSONObject =
        JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("additionalProperties", false)
}
