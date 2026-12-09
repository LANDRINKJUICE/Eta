package io.github.mangi.eta.agent.site

import org.json.JSONObject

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
    /**
     * 是否用桌面 UA。目前**不从 JSON 解析、也不开放配置**，恒为 true；
     * 只有 SiteSessions.headersFor 读它。要支持站点自定义 UA 需要先补解析与使用方。
     */
    val desktopUa: Boolean = true,
    /** 内置站点写在代码里；导入的站点写在文件里。界面据此决定能不能删。 */
    val builtin: Boolean = true,
    /** 站点自己声明的能力；内置站点也可以带，导入站点从 JSON 里读。 */
    val operations: List<SiteOperation> = emptyList(),
    /**
     * 站点级登录：一份"请求步骤"描述（字段同 flow 的单步）。
     *
     * 有它的话，调用任何 operation 之前会先跑一次登录并把 capture 到的变量缓存起来，
     * 过期才重登。没有它就只能靠浏览器 cookie。
     */
    val auth: JSONObject? = null,
    /** 账号密码/密钥；单独存文件，不导出、不进模型上下文，只能通过 `${secret.x}` 引用。 */
    val secrets: Map<String, String> = emptyMap(),
)

internal object SiteCatalog {
    const val DESKTOP_UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /**
     * bilibili 视频搜索：WBI 搜索接口免登录可用，返回标题/UP主/播放量/时长/封面。
     *
     * 封面 `pic` 是协议相对写法（`//i0.hdslb.com/...`），渲染时补 https 后再下载。
     * 结果标题带 `<em class="keyword">` 高亮标签，渲染时会剥掉。
     */
    private val BILIBILI_SEARCH_VIDEO = SiteOperation(
        siteId = "bilibili",
        name = "search_video",
        title = "搜视频",
        description = "按关键词搜索 bilibili 视频，返回标题、UP主、播放量、时长与封面。默认按综合排序。",
        writes = false,
        parametersJson = "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\",\"description\":\"搜索关键词\"},\"page\":{\"type\":\"integer\",\"description\":\"页码，从 1 开始\",\"default\":1}},\"required\":[\"keyword\"],\"additionalProperties\":false}",
        request = SiteRequest(
            mode = "http",
            page = "https://www.bilibili.com/",
            method = "GET",
            url = "https://api.bilibili.com/x/web-interface/wbi/search/type",
            query = mapOf(
                "search_type" to "video",
                "keyword" to "\${keyword}",
                "page" to "\${page}",
            ),
            body = null,
            contentType = "application/json",
            sign = "",
        ),
        extract = "$.data.result[*]",
        card = JSONObject(
            "{\"kind\":\"gallery\",\"title\":\"bilibili · 搜视频\",\"subtitle\":\"\${keyword}\",\"item\":{" +
                "\"title\":\"\${item.title}\",\"subtitle\":\"\${item.author}\"," +
                "\"meta\":\"▶ \${item.play} · \${item.duration}\"," +
                // 图床缩略后缀。480w 只有 12KB 但手机上明显糊；1280w 是 28KB、
                // 不到原图（340~850KB）的十分之一，全屏看也够锐利——清晰度和流量的平衡点。
                "\"image\":\"\${item.pic}@1280w_720h_1c.webp\"," +
                // 用 bvid 拼干净链接；接口给的 arcurl 是 http 且带 av 号，不如 BV 号通用。
                "\"link\":\"https://www.bilibili.com/video/\${item.bvid}\"}}",
        ),
        modelText = "bilibili 搜索「\${keyword}」返回 \${count} 条，封面已展示在会话里。",
    )

    /**
     * pixiv 搜索插画：热门优先，返回标题/作者/收藏数 + 缩略图。
     *
     * 用 `ajax/search/artworks/{keyword}`；图片走 `pximg.net`，下载时靠站点 Referer 过防盗链。
     */
    private val PIXIV_SEARCH = SiteOperation(
        siteId = "pixiv",
        name = "search",
        title = "搜插画",
        description = "按关键词搜索 pixiv 插画，默认按热门排序，返回标题、作者、收藏数与缩略图。",
        writes = false,
        parametersJson = "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\",\"description\":\"搜索关键词\"},\"page\":{\"type\":\"integer\",\"description\":\"页码，从 1 开始\",\"default\":1}},\"required\":[\"keyword\"],\"additionalProperties\":false}",
        request = SiteRequest(
            mode = "http",
            page = "https://www.pixiv.net/",
            method = "GET",
            url = "https://www.pixiv.net/ajax/search/artworks/\${keyword}",
            query = mapOf(
                "word" to "\${keyword}",
                "order" to "popular_d",
                "mode" to "all",
                "p" to "\${page}",
                "s_mode" to "s_tag",
                "type" to "all",
                "lang" to "zh",
            ),
            body = null,
            contentType = "application/json",
            sign = "",
        ),
        extract = "$.body.illustManga.data[*]",
        card = JSONObject(
            "{\"kind\":\"gallery\",\"title\":\"pixiv · 搜图\",\"subtitle\":\"\${keyword}\",\"item\":{" +
                "\"title\":\"\${item.title}\",\"subtitle\":\"\${item.userName}\"," +
                // 实测这个接口的 illustManga.data 里**没有 bookmarkCount**，
                // 原来写 "♥ ${item.bookmarkCount}" 永远只剩一个♥。用 pageCount（稳定存在），
                // 并补上作品链接，卡片才有"打开原页"按钮。
                "\"meta\":\"\${item.pageCount} 页\"," +
                "\"image\":\"\${item.url}\"," +
                "\"link\":\"https://www.pixiv.net/artworks/\${item.id}\"}," +
                // 站点知识写在这里，不写进 Kotlin：pixiv 的缩略图有两层裁切，
                // 路径前缀 /c/250x250_80_a2/ + 文件名 _square1200/_custom1200（居中裁方）。
                // 实测 _master1200 才是完整比例。以后别的图床也照这个结构加规则。
                "\"image_rewrite\":[" +
                "{\"from\":\"/c/\\\\d+x\\\\d+_\\\\d+_[a-z0-9]+/\",\"to\":\"/\"}," +
                "{\"from\":\"_square1200\",\"to\":\"_master1200\"}," +
                "{\"from\":\"_custom1200\",\"to\":\"_master1200\"}]}",
        ),
        modelText = "pixiv 搜索「\${keyword}」返回 \${count} 条，图片已展示在会话里。",
    )


    val builtin: List<SiteDefinition> = listOf(
        SiteDefinition(
            id = "bilibili",
            name = "哔哩哔哩",
            domains = listOf("bilibili.com"),
            loginUrl = "https://passport.bilibili.com/login",
            loginCookie = "SESSDATA",
            referer = "https://www.bilibili.com/",
            operations = listOf(BILIBILI_SEARCH_VIDEO),
        ),
        SiteDefinition(
            id = "pixiv",
            name = "pixiv",
            domains = listOf("pixiv.net", "pximg.net"),
            loginUrl = "https://accounts.pixiv.net/login",
            loginCookie = "PHPSESSID",
            referer = "https://www.pixiv.net/",
            operations = listOf(PIXIV_SEARCH),
        ),
        SiteDefinition(
            id = "github",
            name = "GitHub",
            domains = listOf("github.com", "githubusercontent.com"),
            loginUrl = "https://github.com/login",
            loginCookie = "user_session",
            referer = "https://github.com/",
        ),
        SiteDefinition(
            id = "xiaohongshu",
            name = "小红书",
            domains = listOf("xiaohongshu.com", "xhscdn.com"),
            loginUrl = "https://www.xiaohongshu.com/login",
            loginCookie = "web_session",
            referer = "https://www.xiaohongshu.com/",
        ),
    )

    fun byId(id: String): SiteDefinition? = builtin.firstOrNull { it.id == id }

    /**
     * 内置 + 导入的站点合成一张表；调用方不必区分来源。
     *
     * 覆盖规则：同 id 的导入定义替换内置定义；被删除的内置站点整条剔除
     * （见 [SiteOverrides]）。这样内置接口失效时，用户改一份 JSON 就能救，不用等发版。
     */
    fun all(context: android.content.Context): List<SiteDefinition> = cache.get(context)

    /**
     * 站点目录的短缓存。
     *
     * 没有缓存时，每个模型请求（构建工具目录）、每次 HTTP 请求（补 Referer/UA）都会重读
     * 所有站点 JSON 和每个站点的密钥文件——站点多了以后这部分会明显拖慢甚至卡住。
     * 写入/删除/改密钥时用 [invalidate] 立即失效，不靠 TTL 猜。
     */
    private object cache {
        private const val TTL_MS = 3_000L
        private var value: List<SiteDefinition>? = null
        private var cachedAt = 0L

        @Synchronized
        fun get(context: android.content.Context): List<SiteDefinition> {
            val now = android.os.SystemClock.elapsedRealtime()
            value?.let { cached ->
                if (now - cachedAt < TTL_MS) return cached
            }
            val started = android.os.SystemClock.elapsedRealtime()
            val fresh = SiteOverrides.apply(context, builtin, SiteStore.load(context))
            val cost = android.os.SystemClock.elapsedRealtime() - started
            if (cost >= 120) {
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_catalog_slow") {
                    "读取站点目录耗时 ${cost}ms（${fresh.size} 个站点）；这会让工具列表和请求变慢"
                }
            }
            value = fresh
            cachedAt = now
            return fresh
        }

        @Synchronized
        fun invalidate() {
            value = null
            cachedAt = 0L
        }
    }

    /** 站点定义/密钥发生变化时调用，避免继续用旧目录。 */
    fun invalidateCache() = cache.invalidate()
}