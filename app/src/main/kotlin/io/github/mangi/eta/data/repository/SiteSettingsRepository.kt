package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition

/**
 * 站点开关：只有开着的站点才会把浏览器登录态交给网页工具。
 *
 * 存成"关掉的站点 id 集合"而不是"开着的"，这样新增内置站点时默认就是可用的，
 * 老用户不会因为升级后多了一个站点而突然发现某个网站开始带身份请求。
 */
internal object SiteSettingsRepository {
    private const val PREFERENCES_NAME = "eta_site_settings"
    private const val KEY_DISABLED_SITES = "disabled_sites"

    fun disabledSiteIds(context: Context): Set<String> =
        preferences(context).getStringSet(KEY_DISABLED_SITES, emptySet()).orEmpty().toSet()

    fun isEnabled(context: Context, siteId: String): Boolean =
        siteId !in disabledSiteIds(context)

    /** 写开关；返回是否真的落盘。调用方用它决定要不要提示用户。 */
    fun setEnabled(context: Context, siteId: String, enabled: Boolean): Boolean {
        val current = disabledSiteIds(context).toMutableSet()
        val changed = if (enabled) current.remove(siteId) else current.add(siteId)
        if (!changed) return true
        return runCatching {
            preferences(context).edit().putStringSet(KEY_DISABLED_SITES, current).commit()
        }.getOrDefault(false)
    }

    /** 内置站点的启用状态快照，供一次运行读取。 */
    fun enabledSites(context: Context): List<SiteDefinition> {
        val disabled = disabledSiteIds(context)
        return SiteCatalog.all(context).filter { it.id !in disabled }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}