package io.github.mangi.eta.agent.site

import org.json.JSONArray

/**
 * 站点卡片的静态体检：导入/更新时把"能导入但用起来会缺东西"的定义当场指出来。
 *
 * 这里只做**提示**，不拦导入——站点定义本来就是让用户和模型自由改的，
 * 硬性拒绝会把"先搭骨架再补字段"这种正常流程也堵死。
 *
 * 判据全部来自卡片 JSON 本身，不看运行时数据：导入时还没有任何响应，
 * 只能检查"声明了什么"，不能检查"取到了什么"。
 */
internal object SiteCardChecks {
    /** 每条警告都带 code，方便模型按 code 查 site_schema.error_fixes。 */
    fun warnings(site: SiteDefinition): List<CardWarning> = buildList {
        site.operations.forEach { operation ->
            val card = operation.card ?: return@forEach
            val item = card.optJSONObject("item") ?: return@forEach
            val kind = card.optString("kind", "list")
            val where = "${operation.name}.card"

            // 没有 link 的卡片点不动：用户会以为坏了，其实是数据里没有地址。
            if (!item.has("link")) {
                add(
                    CardWarning(
                        code = "SITE_CARD_LINK_MISSING",
                        operation = operation.name,
                        message = "$where.item 没有 link，卡片条目点击无效；" +
                            "补一个指向详情的字段，例如 \"link\": \"\${item.html_url}\"",
                    ),
                )
            }
            // gallery 但没有 image：这张卡会退化成纯文字，且用户看不到任何图。
            if (kind == "gallery" && !item.has("image")) {
                add(
                    CardWarning(
                        code = "SITE_CARD_IMAGE_MISSING",
                        operation = operation.name,
                        message = "$where 声明了 kind=gallery，但 item 没有 image，" +
                            "这张卡会退化成纯文字；补 \"image\": \"\${item.封面字段}\" 或把 kind 改回 list",
                    ),
                )
            }
        }
    }

    fun toJson(warnings: List<CardWarning>): JSONArray = JSONArray().also { array ->
        warnings.forEach { warning ->
            array.put(
                org.json.JSONObject()
                    .put("code", warning.code)
                    .put("operation", warning.operation)
                    .put("message", warning.message),
            )
        }
    }
}

internal data class CardWarning(
    val code: String,
    val operation: String,
    val message: String,
)
