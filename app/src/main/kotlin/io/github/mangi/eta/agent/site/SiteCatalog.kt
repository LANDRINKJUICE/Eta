package io.github.mangi.eta.agent.site

/**
 * 一个站点：它允许访问的域名、登录页、判定登录用的 cookie、发请求时要带上的来源页。
 *
 * 站点表是"登录态复用"的唯一事实来源：只有登记在这里的域名才可能带上用户的 cookie，
 * 其余请求仍然按匿名处理，避免把身份带去无关站点。
 */
internal data class SiteDefinition(
    val id: String,
    val name: String,
    /** 主域与其子域都算这个站点：bilibili.com 覆盖 api.bilibili.com。 */
    val domains: List<String>,
    val loginUrl: String,
    /** 登录后才会出现的 cookie 名；留空表示"任意非空 cookie 即视为已登录"。 */
    val loginCookie: String,
    /** 站点校验 Referer 时必须带上，例如 pixiv 的图片服务器。 */
    val referer: String,
    /** 部分站点对移动端 UA 返回另一套结构，这里统一用桌面 UA。 */
    val desktopUa: Boolean = true,
)

internal object SiteCatalog {
    const val DESKTOP_UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    val builtin: List<SiteDefinition> = listOf(
        SiteDefinition(
            id = "bilibili",
            name = "哔哩哔哩",
            domains = listOf("bilibili.com"),
            loginUrl = "https://passport.bilibili.com/login",
            loginCookie = "SESSDATA",
            referer = "https://www.bilibili.com/",
        ),
        SiteDefinition(
            id = "pixiv",
            name = "pixiv",
            domains = listOf("pixiv.net", "pximg.net"),
            loginUrl = "https://accounts.pixiv.net/login",
            loginCookie = "PHPSESSID",
            referer = "https://www.pixiv.net/",
        ),
        SiteDefinition(
            id = "v2ex",
            name = "V2EX",
            domains = listOf("v2ex.com"),
            loginUrl = "https://www.v2ex.com/signin",
            loginCookie = "",
            referer = "https://www.v2ex.com/",
        ),
    )

    fun byId(id: String): SiteDefinition? = builtin.firstOrNull { it.id == id }

    /** 按主机名匹配站点：`api.bilibili.com` 命中 `bilibili.com`，未知主机返回 null。 */
    fun byHost(host: String): SiteDefinition? {
        val normalized = host.lowercase().trimEnd('.')
        if (normalized.isEmpty()) return null
        return builtin.firstOrNull { site ->
            site.domains.any { domain -> normalized == domain || normalized.endsWith(".$domain") }
        }
    }
}