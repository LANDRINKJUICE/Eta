package io.github.mangi.eta.data.repository

import android.content.Context

/**
 * 登录态是否"已经失效"的轻量记录。
 *
 * cookie 还在 ≠ 登录有效：GitHub 这类站点 cookie 过期后仍留在库里，
 * 只看 cookie 存在会一直显示"已登录"，直到用户点进去才发现要重新登录。
 *
 * 规则很简单：请求被要求重新登录（401/403、登录跳转、token 取不到）就标记为过期；
 * 任何一次成功请求就清掉标记。界面据此把"已登录"改成"未登录"。
 */
internal object SiteAuthHealthRepository {
    private const val PREFERENCES_NAME = "eta_site_auth"
    private const val KEY_EXPIRED_SITES = "expired_sites"

    fun expiredSiteIds(context: Context): Set<String> =
        preferences(context).getStringSet(KEY_EXPIRED_SITES, emptySet()).orEmpty().toSet()

    fun isExpired(context: Context, siteId: String): Boolean = siteId in expiredSiteIds(context)

    fun markExpired(context: Context, siteId: String) {
        val current = expiredSiteIds(context)
        if (siteId in current) return
        runCatching { preferences(context).edit().putStringSet(KEY_EXPIRED_SITES, current + siteId).apply() }
    }

    fun markHealthy(context: Context, siteId: String) {
        val current = expiredSiteIds(context)
        if (siteId !in current) return
        runCatching { preferences(context).edit().putStringSet(KEY_EXPIRED_SITES, current - siteId).apply() }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}
