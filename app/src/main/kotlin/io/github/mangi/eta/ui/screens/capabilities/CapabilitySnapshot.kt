package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import kotlinx.coroutines.CancellationException

internal data class CapabilitySite(
    val id: String,
    val name: String,
    /** 第一个带图集卡片的操作；搜图用它。 */
    val gallery: SiteOperation?,
    /** 第一个非写操作；搜索/读取用它。 */
    val primary: SiteOperation?,
    /** 这个站点声明过的所有能力，便于界面显示它将被接管成什么。 */
    val capabilities: List<String>,
    val loggedIn: Boolean,
    val enabled: Boolean,
)

internal data class CapabilitySnapshot(
    val searchBackend: WebToolBackend,
    val fetchBackend: WebToolBackend,
    val imageBackend: WebToolBackend,
    val deepSeekConfigured: Boolean,
    val deepSeekBaseUrl: String,
    /**
     * 密钥库读不出来时的诊断串。
     *
     * 非空表示"配没配密钥"其实是不知道：把它当成"没配"，界面就会和工具侧的
     * api_key_configured=null 给出相反结论。
     */
    val credentialsReadFailure: String?,
    val customSearchConfigured: Boolean,
    val customFetchConfigured: Boolean,
    val customImageConfigured: Boolean,
    val sites: List<CapabilitySite>,
    val expiredCount: Int,
    /** 读 cookie 库失败时所有站点都按未登录算；不显示出来用户只会以为登录掉了。 */
    val sessionReadFailure: String?,
    /** 被站点 capability 接管的能力 → 站点名 · 操作名。 */
    val taken: Map<String, String>,
    /** 能力 → 接管站点 id / 操作名；试跑必须用真正生效的这一对，不能随便取列表第一个。 */
    val takenSite: Map<String, String>,
    val takenOperation: Map<String, String>,
    /** 同一能力被多个操作声明；UI 与执行取同一个，但要让用户看到异常。 */
    val duplicateWarnings: List<String>,
    /** 定义文件损坏而被目录丢弃的站点。 */
    val brokenWarnings: List<String>,
    /** 三个能力各自已保存的自定义接口与生效项；详情页按当前能力取。 */
    val endpointsByCapability: Map<String, List<io.github.mangi.eta.data.model.CustomEndpoint>>,
    val activeEndpointByCapability: Map<String, String>,
)

/** 一级宫格与二级页读同一份数据；文件与 cookie 都在调用方的 IO 线程里读。 */
internal suspend fun loadCapabilitySnapshot(context: Context): CapabilitySnapshot {
    val settings = WebToolsSettingsRepository.settings()
    // 密钥库解不开时不能当成"没有密钥"：调用方要能分开"未配置"与"读不到"这两种结论。
    var credentialsFailure: String? = null
    val credentials = try {
        WebToolsSettingsRepository.credentials(context)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        credentialsFailure = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.name
        null
    }
    val sites = SiteCatalog.all(context)
    val expired = SiteAuthHealthRepository.expiredSiteIds(context)
    val sessions = SiteSessions.load(sites, expired)
    val providers = SiteCapabilities.providers(context)
    val providerOf = SiteCapabilities.ALL.associateWith { name ->
        providers.firstOrNull { it.capability == name }
    }
    return CapabilitySnapshot(
        searchBackend = settings.searchBackend,
        fetchBackend = settings.fetchBackend,
        imageBackend = settings.imageBackend,
        // 运行时优先网页工具专用密钥，其次模型提供商密钥；UI 判定必须与之一致。
        deepSeekBaseUrl = settings.deepSeek.baseUrl,
        deepSeekConfigured = credentials?.deepSeekApiKey?.isNotBlank() == true ||
            WebToolsSettingsRepository.deepSeekProviderCredentials() != null,
        credentialsReadFailure = credentialsFailure,
        // 多份接口后新配置不写老字段：一律看当前生效的那份。
        customSearchConfigured = WebToolsSettingsRepository.activeEndpoint(settings, SiteCapabilities.WEB_SEARCH) != null,
        customFetchConfigured = WebToolsSettingsRepository.activeEndpoint(settings, SiteCapabilities.FETCH_URL) != null,
        customImageConfigured = WebToolsSettingsRepository.activeEndpoint(settings, SiteCapabilities.SEARCH_IMAGES) != null,
        sites = sites.map { site ->
            CapabilitySite(
                id = site.id,
                name = site.name,
                gallery = site.operations.firstOrNull { it.card?.optString("kind") == "gallery" },
                primary = site.operations.firstOrNull { !it.writes },
                capabilities = site.operations.mapNotNull { it.capability.takeIf { c -> c.isNotBlank() } },
                loggedIn = sessions.isLoggedIn(site),
                enabled = SiteSettingsRepository.isEnabled(context, site.id),
            )
        },
        expiredCount = expired.count { id -> sites.any { it.id == id } },
        sessionReadFailure = sessions.readFailure(),
        taken = providerOf.mapValues { (_, provider) -> provider?.let { "${it.siteName} · ${it.title}" } ?: "" }
            .filterValues { it.isNotEmpty() },
        takenSite = providerOf.mapValues { (_, provider) -> provider?.siteId.orEmpty() }
            .filterValues { it.isNotEmpty() },
        takenOperation = providerOf.mapValues { (_, provider) -> provider?.operation.orEmpty() }
            .filterValues { it.isNotEmpty() },
        duplicateWarnings = SiteCapabilities.duplicates(context).map { (name, list) ->
            "$name 被 ${list.size} 个操作同时声明，实际生效：${list.first().siteName} · ${list.first().title}"
        },
        brokenWarnings = SiteStore.broken(context).map { (file, reason) -> "$file：$reason" },
        endpointsByCapability = SiteCapabilities.ALL.associateWith { name ->
            WebToolsSettingsRepository.endpointsFor(settings, name)
        },
        activeEndpointByCapability = SiteCapabilities.ALL.associateWith { name ->
            WebToolsSettingsRepository.activeEndpoint(settings, name)?.id.orEmpty()
        },
    )
}
