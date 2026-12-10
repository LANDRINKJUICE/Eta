package io.github.mangi.eta.agent.site

import android.content.Context
import org.json.JSONObject

/**
 * 能力接管的查询层。
 *
 * 站点操作用 `capability` 声明接管某个内置能力后，工具名就是能力名；
 * UI 的「来源」与内置工具的遮蔽都问这里，不各写一套判断。
 */
internal object SiteCapabilities {
    const val WEB_SEARCH = "web_search"
    const val FETCH_URL = "fetch_url"
    const val SEARCH_IMAGES = "search_images"

    val ALL = listOf(WEB_SEARCH, FETCH_URL, SEARCH_IMAGES)

    data class Provider(
        val capability: String,
        val siteId: String,
        val siteName: String,
        val operation: String,
        val title: String,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("capability", capability)
            .put("site", siteId)
            .put("site_name", siteName)
            .put("operation", operation)
            .put("title", title)
    }

    /** 当前哪些能力被站点接管（正常只有一个，冲突在导入期就被拦）。 */
    fun providers(context: Context): List<Provider> {
        val result = mutableListOf<Provider>()
        SiteCatalog.all(context).forEach { site ->
            site.operations.forEach { operation ->
                if (operation.capability in ALL) {
                    result += Provider(
                        capability = operation.capability,
                        siteId = site.id,
                        siteName = site.name,
                        operation = operation.name,
                        title = operation.title,
                    )
                }
            }
        }
        return result
    }

    /** 某个能力当前的接管者；null 表示用内置实现。 */
    fun providerOf(context: Context, capability: String): Provider? =
        providers(context).firstOrNull { it.capability == capability }

    /** 内置工具目录用：被接管的能力不再注册内置实现。 */
    fun isTaken(context: Context, capability: String): Boolean = providerOf(context, capability) != null
}
