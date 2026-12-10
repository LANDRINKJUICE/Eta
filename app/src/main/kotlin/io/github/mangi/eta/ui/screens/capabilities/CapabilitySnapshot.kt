package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository

internal data class CapabilitySite(
    val id: String,
    val name: String,
    /** 第一个带图集卡片的操作；搜图的站点列表只收有它的站点。 */
    val gallery: SiteOperation?,
    /** 第一个非写操作；搜索/读取接管用它。 */
    val primary: SiteOperation?,
    val loggedIn: Boolean,
)

internal data class CapabilitySnapshot(
    val searchBackend: WebToolBackend,
    val fetchBackend: WebToolBackend,
    val deepSeekConfigured: Boolean,
    val customSearchConfigured: Boolean,
    val customFetchConfigured: Boolean,
    val sites: List<CapabilitySite>,
    val expiredCount: Int,
    /** 读 cookie 库失败时所有站点都按未登录算；不显示出来用户只会以为登录掉了。 */
    val sessionReadFailure: String?,
    /** 被站点 capability 接管的能力 → 站点名/操作名；UI 据此显示"已由站点接管"。 */
    val taken: Map<String, String>,
)

/** 一级宫格与二级页读同一份数据；文件与 cookie 都在调用方的 IO 线程里读。 */
internal suspend fun loadCapabilitySnapshot(context: Context): CapabilitySnapshot {
    val settings = WebToolsSettingsRepository.settings()
    val sites = SiteCatalog.all(context)
    val expired = SiteAuthHealthRepository.expiredSiteIds(context)
    val sessions = SiteSessions.load(sites, expired)
    return CapabilitySnapshot(
        searchBackend = settings.searchBackend,
        fetchBackend = settings.fetchBackend,
        deepSeekConfigured = WebToolsSettingsRepository.deepSeekProviderCredentials() != null,
        customSearchConfigured = settings.customSearch.url.isNotBlank(),
        customFetchConfigured = settings.customFetch.url.isNotBlank(),
        sites = sites.map { site ->
            CapabilitySite(
                id = site.id,
                name = site.name,
                gallery = site.operations.firstOrNull { it.card?.optString("kind") == "gallery" },
                primary = site.operations.firstOrNull { !it.writes },
                loggedIn = sessions.isLoggedIn(site),
            )
        },
        // 已删除的站点还留在过期表里，按目录里真实存在的算，否则宫格上的数字对不上站点页。
        expiredCount = expired.count { id -> sites.any { it.id == id } },
        sessionReadFailure = sessions.readFailure(),
        taken = SiteCapabilities.providers(context).associate {
            it.capability to "${it.siteName} · ${it.title}"
        },
    )
}
