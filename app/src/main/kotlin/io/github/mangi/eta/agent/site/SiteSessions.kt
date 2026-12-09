package io.github.mangi.eta.agent.site

import android.content.Context
import android.webkit.CookieManager
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 一次运行内冻结的登录态。
 *
 * 快照在 run 开始时读一次，整轮都用它：站点页面上刚刷新的 cookie 不会在中途改变结果，
 * 也不会因为网络线程反复读 WebView 而抖动。写回仍然实时进行——服务器下发的续期 cookie
 * 会立刻交给 WebView 的 cookie 库，下次运行刷新登录态时就能续上。
 */
/** 站点登录态：给界面与工具结果用的一句事实，不含任何 cookie 内容。 */
internal data class SiteLoginState(
    val siteId: String,
    val name: String,
    val loggedIn: Boolean,
    val enabled: Boolean,
    val loginUrl: String,
)

internal class SiteSessions private constructor(
    private val sites: List<SiteDefinition>,
    private val cookiesByDomain: Map<String, List<Cookie>>,
    /** 上次请求被要求重新登录的站点：cookie 还在，但登录态已不可信。 */
    private val expiredSiteIds: Set<String> = emptySet(),
) {
    private val lastFlushAt = java.util.concurrent.atomic.AtomicLong(0L)

    /** 读 cookie 库失败的原始原因；非空时所有站点都只能按"未登录"处理。 */
    private var cookieReadError: String? = null

    /** 判定"已登录"：登记了 cookie 名的看那个字段，没登记的只看有没有 cookie。 */
    fun isLoggedIn(site: SiteDefinition): Boolean {
        cookieReadError?.let { return false }
        // cookie 过期后仍在库里：只按存在判断会一直显示"已登录"，这里以最近一次请求结果为准。
        if (site.id in expiredSiteIds) return false
        val cookies = cookiesFor(site) ?: return false
        if (site.loginCookie.isBlank()) return cookies.isNotEmpty()
        return cookies.any { it.name == site.loginCookie && it.value.isNotBlank() }
    }

    /**
     * 登录态判定的补充说明：只在"看起来该登录却没登录"时给一句可执行的提示。
     *
     * 场景：站点定义里的 loginCookie 名字写错了（例如抖音写成 `session` 而实际叫 `sessionid`），
     * 界面上就一直显示未登录，用户完全不知道是自己填错了。
     * 这里不去猜哪个才是对的，只把"有这个站点 cookie 但匹配不上你填的名字"这件事说出来。
     */
    fun loginHint(site: SiteDefinition): String? {
        cookieReadError?.let { return "读取浏览器登录态失败：$it" }
        // cookie 还在、但最近一次请求被要求重新登录：直接把原因说清楚，别让人以为登录还有效。
        if (site.id in expiredSiteIds) {
            return "上次请求被要求重新登录，登录态可能已过期（cookie 还在但已失效）。点「登录」重新登录一次即可。"
        }
        if (site.loginCookie.isBlank()) return null
        if (isLoggedIn(site)) return null
        val cookies = cookiesFor(site).orEmpty()
        if (cookies.isEmpty()) return null
        return "这个站点有 ${cookies.size} 个 cookie，但没有名为「${site.loginCookie}」的。" +
            "如果你确实登录过，多半是站点定义里的 login.cookie 写错了；" +
            "可以编辑定义改成真实存在的 cookie 名，或留空表示任意非空 cookie 即视为已登录。"
    }

    /** 只有登记过的站点才带 Referer 与桌面 UA；其它站点保持原样，不做任何身份提示。 */
    fun headersFor(url: String): Map<String, String> {
        val site = match(hostOf(url) ?: return emptyMap()) ?: return emptyMap()
        return buildMap {
            put("Referer", site.referer)
            if (site.desktopUa) put("User-Agent", SiteCatalog.DESKTOP_UA)
        }
    }

    /** 按 URL 取站点登录态；不是登记站点时返回 null。 */
    fun stateOf(url: String): SiteLoginState? {
        val host = hostOf(url) ?: return null
        val site = match(host) ?: return null
        val enabled = site in sites
        return SiteLoginState(
            siteId = site.id,
            name = site.name,
            loggedIn = enabled && isLoggedIn(site),
            enabled = enabled,
            loginUrl = site.loginUrl,
        )
    }

    /**
     * 给终端用的 Netscape cookie 行：`域名 \t TRUE \t / \t FALSE \t 0 \t 名 \t 值`。
     *
     * 只导出已启用站点的 cookie；没有 cookie 的站点不出现在结果里。
     */
    fun netscapeCookies(): Map<String, List<String>> =
        sites.associate { site ->
            val domain = site.domains.first()
            site.id to cookiesByDomain[domain].orEmpty().map { cookie ->
                // WebView 只给值，不给 HttpOnly 标记；统一加 #HttpOnly_ 前缀，
                // curl 会照常发送，而不会当成注释行丢掉（SESSDATA 这类关键 cookie 就是 HttpOnly）。
                listOf(
                    "#HttpOnly_.$domain",
                    "TRUE",
                    "/",
                    "TRUE",
                    "0",
                    cookie.name,
                    cookie.value,
                ).joinToString("\t")
            }
        }.filterValues { it.isNotEmpty() }

    /** 读 cookie 库失败时的原因；null 表示读取正常。 */
    fun readFailure(): String? = cookieReadError

    /** 按主机名找站点：`api.bilibili.com` 命中 `bilibili.com`。 */
    private fun match(host: String): SiteDefinition? {
        val normalized = host.lowercase().trimEnd('.')
        if (normalized.isEmpty()) return null
        return sites.firstOrNull { site ->
            site.domains.any { domain -> normalized == domain || normalized.endsWith(".$domain") }
        }
    }

    /** 交给 OkHttp 的 cookie 来源；服务器下发的续期 cookie 会写回 WebView。 */
    fun cookieJar(): CookieJar = object : CookieJar {
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val site = match(url.host) ?: return emptyList()
            return cookiesByDomain[site.domains.first()].orEmpty()
                .filter { cookie -> url.host == cookie.domain.trimStart('.') || url.host.endsWith("." + cookie.domain.trimStart('.')) }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val manager = runCatching { CookieManager.getInstance() }.getOrElse { failure ->
                AndroidAgentLogger.warnThrottled("site_cookie_write_unavailable") {
                    "登录态写回失败：${failure.javaClass.simpleName}"
                }
                return
            }
            cookies.forEach { cookie ->
                runCatching {
                    manager.setCookie(url.toString(), "${cookie.name}=${cookie.value}; path=/")
                }.onFailure { failure ->
                    AndroidAgentLogger.warnThrottled("site_cookie_write_failed") {
                        "登录态写回失败：${failure.javaClass.simpleName}"
                    }
                }
            }
            // 续期 cookie 只有落到磁盘才能跨进程存活；两秒一次足够，避免每个响应都刷盘。
            val now = System.currentTimeMillis()
            val previous = lastFlushAt.get()
            if (now - previous >= FLUSH_INTERVAL_MS && lastFlushAt.compareAndSet(previous, now)) {
                runCatching { manager.flush() }.onFailure { failure ->
                    AndroidAgentLogger.warnThrottled("site_cookie_flush_failed") {
                        "登录态刷盘失败：${failure.javaClass.simpleName}"
                    }
                }
            }
        }
    }

    private fun cookiesFor(site: SiteDefinition): List<Cookie>? =
        site.domains.firstNotNullOfOrNull { cookiesByDomain[it] }

    internal companion object {
        private const val FLUSH_INTERVAL_MS = 2_000L

        private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.host

        private fun cookieDomain(host: String): String = host.lowercase().trimEnd('.')

        /** WebView 只给 "a=1; b=2" 这种串，没有属性；这里补成最小可用 cookie。 */
        private fun parseCookies(domain: String, header: String?): List<Cookie> {
            if (header.isNullOrBlank()) return emptyList()
            var dropped = 0
            val cookies = header.split(';').mapNotNull { part ->
                val name = part.substringBefore('=', "").trim()
                val value = part.substringAfter('=', "").trim()
                if (name.isEmpty()) return@mapNotNull null
                runCatching {
                    Cookie.Builder()
                        .domain(cookieDomain(domain))
                        .path("/")
                        .name(name)
                        .value(value)
                        .build()
                }.getOrElse {
                    dropped += 1
                    null
                }
            }
            if (dropped > 0) {
                // 个别 cookie 名字/值不合法会被 Cookie.Builder 拒掉；不静默，留一条可查的记录。
                AndroidAgentLogger.warnThrottled("site_cookie_parse_dropped") {
                    "$domain 有 $dropped 条 cookie 无法解析，已跳过"
                }
            }
            return cookies
        }

        /**
         * 读 WebView 现有的登录态。主域与其 www 子域各读一次再合并：
         * cookie 可能落在 `.bilibili.com` 上，也可能落在 `www.bilibili.com` 上。
         */
        private fun readSite(site: SiteDefinition): Pair<Map<String, List<Cookie>>, String?> {
            val manager = runCatching { CookieManager.getInstance() }.getOrElse { failure ->
                AndroidAgentLogger.warnThrottled("site_cookie_read_unavailable") {
                    "读取登录态失败：${failure.javaClass.simpleName}: ${failure.message}"
                }
                return emptyMap<String, List<Cookie>>() to "${failure.javaClass.simpleName}: ${failure.message}"
            }
            val cookies = site.domains.associateWith { domain ->
                buildList {
                    fun read(url: String) {
                        runCatching { manager.getCookie(url) }.onSuccess { header ->
                            addAll(parseCookies(domain, header))
                        }.onFailure { failure ->
                            AndroidAgentLogger.warnThrottled("site_cookie_read_failed") {
                                "读取 $url 的 cookie 失败：${failure.javaClass.simpleName}"
                            }
                        }
                    }
                    read("https://$domain/")
                    read("https://www.$domain/")
                }.distinctBy { it.name }
            }
            return cookies to null
        }

        fun load(
            enabledSites: List<SiteDefinition>,
            expiredSiteIds: Set<String> = emptySet(),
        ): SiteSessions {
            val started = android.os.SystemClock.elapsedRealtime()
            val cookies = mutableMapOf<String, List<Cookie>>()
            var readError: String? = null
            enabledSites.forEach { site ->
                val (siteCookies, error) = readSite(site)
                cookies.putAll(siteCookies)
                if (error != null && readError == null) readError = error
            }
            val cost = android.os.SystemClock.elapsedRealtime() - started
            if (cost >= 200) {
                AndroidAgentLogger.warnThrottled("site_sessions_slow") {
                    "读取站点登录态耗时 ${cost}ms（${enabledSites.size} 个站点）；CookieManager 查询偏慢时界面会卡"
                }
            }
            return SiteSessions(enabledSites, cookies, expiredSiteIds).also { it.cookieReadError = readError }
        }

        /** 关掉登录态复用时使用：任何站点都不带 cookie 与来源页。 */
        fun empty(): SiteSessions = SiteSessions(emptyList(), emptyMap())

        /** 按总开关与站点开关取一次快照；关着时返回空快照，请求与没有这个功能时完全一致。 */
        fun current(context: Context): SiteSessions =
            if (Prefs.isEnabled(Prefs.Keys.AGENT_SITE_SESSIONS)) {
                load(SiteSettingsRepository.enabledSites(context))
            } else {
                empty()
            }
    }
}