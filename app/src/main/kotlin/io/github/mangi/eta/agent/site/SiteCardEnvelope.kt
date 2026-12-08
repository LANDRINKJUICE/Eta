package io.github.mangi.eta.agent.site

import org.json.JSONObject

/**
 * 会话里渲染站点结果的卡片信封。
 *
 * 和生图卡片同一条通道：ToolResult.command → 持久化到 TYPE_TOOL → 聊天里按 [KIND] 渲染。
 * 只放展示需要的内容，不放 cookie、不放请求头。
 */
internal object SiteCardEnvelope {
    const val KIND = "site_card"

    fun encode(siteId: String, card: JSONObject): String =
        JSONObject()
            .put("kind", KIND)
            .put("site", siteId)
            .put("card", card)
            .toString()
}