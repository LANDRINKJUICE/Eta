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

    private data class Pending(val siteId: String, val json: String)

    /**
     * 把 [capability] 交给 [siteId] 的 [operationName]；两者为空表示恢复内置实现。
     *
     * 写盘顺序：先校验目标，再一次性校验所有要写的文件，最后才落盘。
     * 以前"先清后校验"会在失败时把能力变成内置且不恢复——这是静默破坏。
     */
    @Synchronized
    fun bind(
        context: Context,
        capability: String,
        siteId: String?,
        operationName: String?,
    ) {
        if (capability !in SiteCapabilities.ALL) {
            throw BindingException("SITE_CAPABILITY_INVALID", "能力只能是 web_search / fetch_url / search_images")
        }

        // 1) 目标校验必须在任何写盘之前。
        val target: SiteDefinition? = if (siteId.isNullOrBlank()) {
            null
        } else {
            val found = SiteCatalog.all(context).firstOrNull { it.id == siteId }
                ?: throw BindingException("SITE_NOT_FOUND", "没有 id 为「$siteId」的站点")
            if (!io.github.mangi.eta.data.repository.SiteSettingsRepository.isEnabled(context, found.id)) {
                throw BindingException(
                    "SITE_DISABLED",
                    "站点「${found.name}」已被停用；先在站点页启用它再接管能力",
                )
            }
            val operation = found.operations.firstOrNull { it.name == operationName }
                ?: throw BindingException(
                    "SITE_OPERATION_NOT_FOUND",
                    "站点「${found.name}」里没有名为「$operationName」的操作",
                )
            if (operation.request.toolNameOverride.isNotEmpty()) {
                throw BindingException(
                    "SITE_CAPABILITY_INVALID",
                    "操作「${operation.name}」写了 tool_name，不能再接管能力；先去掉 tool_name",
                )
            }
            found
        }

        // 2) 构造所有要写的文件，先解析校验一遍，再落盘。
        val pending = mutableListOf<Pending>()
        SiteCatalog.all(context).forEach { site ->
            val hasClaim = site.operations.any { it.capability == capability }
            val isTarget = target != null && site.id == target.id
            if (!hasClaim && !isTarget) return@forEach
            pending += Pending(site.id, buildJson(context, site) { operations ->
                operations.forEach { op ->
                    if (isTarget && op.optString("name") == operationName) {
                        op.put("capability", capability)
                    } else if (op.optString("capability") == capability) {
                        op.remove("capability")
                    }
                }
            })
        }
        pending.forEach { item ->
            runCatching { SiteStore.parse(item.json) }.getOrElse { error ->
                throw BindingException(
                    "INVALID_SITE",
                    "站点「${item.siteId}」改写后不合法：${error.message}；没有写入任何文件",
                )
            }
        }
        pending.forEach { item ->
            SiteStore.import(context, item.json).getOrElse { error ->
                throw BindingException(
                    (error as? SiteImportException)?.code ?: "INVALID_SITE",
                    error.message ?: "写回站点定义失败",
                )
            }
        }
    }

    /** 生成改写后的定义 JSON；优先基于磁盘原始文件，避免重新序列化丢字段。 */
    private fun buildJson(context: Context, site: SiteDefinition, edit: (List<JSONObject>) -> Unit): String {
        val raw = SiteStore.rawDefinition(context, site.id)
        val json = if (!raw.isNullOrBlank()) {
            runCatching { JSONObject(raw) }.getOrNull()
                ?: throw BindingException("INVALID_SITE", "站点「${site.id}」的本地定义文件损坏，无法改写")
        } else {
            // 没有覆盖文件时不能重新序列化：会把源码里的 sign_secret 写进存储。
            // 守卫只有一份，在 SiteJson.encodeForRewrite 里。
            runCatching { JSONObject(SiteJson.encodeForRewrite(site)) }.getOrElse { error ->
                throw BindingException("SITE_CAPABILITY_UNSAFE", error.message ?: "该站点无法安全改写")
            }
        }
        val operations = json.optJSONArray("operations") ?: JSONArray()
        val list = (0 until operations.length()).mapNotNull { operations.optJSONObject(it) }
        edit(list)
        json.put("operations", JSONArray().also { array -> list.forEach { array.put(it) } })
        return json.toString()
    }
}
