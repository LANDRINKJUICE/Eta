package io.github.mangi.eta.agent.site

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 能力接管的写入层：把某个内置能力交给某个站点操作，或交还给内置实现。
 *
 * 只改站点定义 JSON 里的 `capability` 字段，走 [SiteStore.import] 落盘，
 * 因此唯一性、互斥、工具名这些校验与手动导入完全一致——UI 不需要自己判断。
 */
internal object SiteCapabilityBinding {
    /** 写回失败时带 code 的异常，UI 直接把 message 给用户看。 */
    class BindingException(val code: String, message: String) : IllegalArgumentException(message)

    /**
     * 把 [capability] 交给 [siteId] 的 [operationName]；两者为空表示恢复内置实现。
     *
     * 会先清掉其它站点对同一能力的声明：全局只能有一个来源。
     */
    fun bind(
        context: Context,
        capability: String,
        siteId: String?,
        operationName: String?,
    ) {
        if (capability !in SiteCapabilities.ALL) {
            throw BindingException("SITE_CAPABILITY_INVALID", "能力只能是 web_search / fetch_url / search_images")
        }
        val sites = SiteCatalog.all(context)
        // 先清掉现有声明者（可能不止一个：老数据或并发写入）。
        sites.filter { site ->
            site.operations.any { it.capability == capability }
        }.forEach { site ->
            rewrite(context, site) { operations ->
                operations.forEach { op ->
                    if (op.optString("capability") == capability) op.remove("capability")
                }
            }
        }
        if (siteId.isNullOrBlank()) return

        val target = SiteCatalog.all(context).firstOrNull { it.id == siteId }
            ?: throw BindingException("SITE_NOT_FOUND", "没有 id 为「$siteId」的站点")
        val operation = target.operations.firstOrNull { it.name == operationName }
            ?: throw BindingException(
                "SITE_OPERATION_NOT_FOUND",
                "站点「${target.name}」里没有名为「$operationName」的操作",
            )
        if (operation.request.toolNameOverride.isNotEmpty()) {
            throw BindingException(
                "SITE_CAPABILITY_INVALID",
                "操作「${operation.name}」写了 tool_name，不能再接管能力；先去掉 tool_name",
            )
        }
        rewrite(context, target) { operations ->
            operations.forEach { op ->
                if (op.optString("name") == operationName) op.put("capability", capability)
            }
        }
    }

    /** 读出站点定义、改 operations、再写回；失败把底层原因带出来，不静默。 */
    private fun rewrite(context: Context, site: SiteDefinition, edit: (List<JSONObject>) -> Unit) {
        // 磁盘上有原始定义就基于它改：重新序列化会丢掉解析器尚未建模的字段。
        val json = SiteStore.rawDefinition(context, site.id)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: JSONObject(SiteJson.encodeForRewrite(site))
        val operations = json.optJSONArray("operations") ?: JSONArray()
        val list = (0 until operations.length()).mapNotNull { operations.optJSONObject(it) }
        edit(list)
        json.put("operations", JSONArray().also { array -> list.forEach { array.put(it) } })
        SiteStore.import(context, json.toString()).getOrElse { error ->
            throw BindingException(
                (error as? SiteImportException)?.code ?: "INVALID_SITE",
                error.message ?: "写回站点定义失败",
            )
        }
    }
}
