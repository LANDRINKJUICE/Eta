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


    // ---- 哔咔（PicACG）----
    // 签名 = hmac_sha256(apiSecret, lower(path + ts + nonce + method + apiKey))。
    // api_key / api_secret 是客户端公开常量、email / password 是账号——
    // 全部走 secrets，不写进源码。首次使用需用 site_update 提交一次 secrets（见 README 的站点说明）。
    private const val PICACG_SIGN_EXPR =
        "hmac_sha256(apiSecret, lower(path + ts + nonce + method + apiKey))"

    private fun picacgHeaders(withAuth: Boolean): Map<String, String> = buildMap {
        put("api-key", "\${secret.api_key}")
        put("nonce", "\${v.nonce}")
        put("time", "\${v.ts}")
        put("app-platform", "android")
        put("app-version", "2.2.1.3.3.4")
        put("app-build-Version", "45")
        put("app-channel", "3")
        put("app-uuid", "defaultUuid")
        put("image-quality", "original")
        put("accept", "application/vnd.picacomic.com.v1+json")
        if (withAuth) put("authorization", "\${v.token}")
    }

    private fun picacgSignInputs(): Map<String, String> = mapOf(
        "apiKey" to "\${secret.api_key}",
        "apiSecret" to "\${secret.api_secret}",
    )

    private val PICACG_AUTH = JSONObject().apply {
        put("id", "sign_in")
        put("method", "POST")
        put("url", "https://picaapi.picacomic.com/auth/sign-in")
        put("body", JSONObject().put("email", "\${secret.email}").put("password", "\${secret.password}"))
        put("headers", JSONObject().also { obj -> picacgHeaders(withAuth = false).forEach { (k, v) -> obj.put(k, v) } })
        put("sign_expr", PICACG_SIGN_EXPR)
        put("sign_inputs", JSONObject().also { obj -> picacgSignInputs().forEach { (k, v) -> obj.put(k, v) } })
        put("sign_target", "header:signature")
        put("outputs", JSONObject().put("token", "$.data.token"))
        put("ttl_minutes", 1440)
    }

    private val PICACG_SEARCH = SiteOperation(
        siteId = "picacg",
        name = "search",
        title = "搜漫画",
        description = "按关键词搜索哔咔漫画，返回标题/作者/喜欢数/封面，支持自动翻页。首次用需配置密钥（api_key/api_secret/email/password），缺哪个会提示用 site_set_secret 设置。",
        writes = false,
        parametersJson = "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\",\"description\":\"搜索关键词\"},\"page\":{\"type\":\"integer\",\"description\":\"页码，从 1 开始\",\"default\":1}},\"required\":[\"keyword\"],\"additionalProperties\":false}",
        request = SiteRequest(
            mode = "http",
            page = "https://picaapi.picacomic.com/",
            method = "GET",
            url = "https://picaapi.picacomic.com/comics/search",
            query = mapOf("keyword" to "\${keyword}", "page" to "\${page}"),
            body = null,
            contentType = "application/json",
            sign = "",
            headers = picacgHeaders(withAuth = true),
            signExpr = PICACG_SIGN_EXPR,
            signInputs = picacgSignInputs(),
            signTarget = "header:signature",
            signOptions = JSONObject().put("nonce_length", 32),
        ),
        extract = "$.data.comics.docs[*]",
        card = JSONObject(
            "{\"kind\":\"gallery\",\"title\":\"哔咔 · 搜索\",\"subtitle\":\"\${keyword}\",\"item\":{" +
                "\"title\":\"\${item.title}\",\"subtitle\":\"\${item.author}\"," +
                "\"meta\":\"♥ \${item.likesCount}\"," +
                "\"image\":\"\${item.thumb.path}\"," +
                "\"link\":\"https://picacomic.com/comic/\${item._id}\"}," +
                "\"image_rewrite\":[{\"from\":\"^//\",\"to\":\"https://\"}]}",
        ),
        pagination = JSONObject("{\"param\":\"page\",\"start\":1,\"max_pages\":5,\"until\":\"$.data.comics.docs.length=0\"}"),
        modelText = "哔咔搜索「\${keyword}」返回 \${count} 条，封面已展示。",
    )

    private val PICACG_PUNCH = SiteOperation(
        siteId = "picacg",
        name = "punch_in",
        title = "打卡",
        description = "每日签到打卡（写操作）。首次用需配置密钥（api_key/api_secret/email/password），缺哪个会提示用 site_set_secret 设置。",
        writes = true,
        parametersJson = "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
        request = SiteRequest(
            mode = "http",
            page = "https://picaapi.picacomic.com/",
            method = "POST",
            url = "https://picaapi.picacomic.com/users/punch-in",
            query = emptyMap(),
            body = null,
            contentType = "application/json",
            sign = "",
            headers = picacgHeaders(withAuth = true),
            signExpr = PICACG_SIGN_EXPR,
            signInputs = picacgSignInputs(),
            signTarget = "header:signature",
            signOptions = JSONObject().put("nonce_length", 32),
        ),
        extract = "$.data.res",
        card = null,
        modelText = "打卡结果：\${status}",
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
            id = "picacg",
            name = "哔咔漫画",
            domains = listOf("picacomic.com"),
            // 哔咔没有网页登录页（邮箱/密码走 API auth），loginUrl 留空，避免点"登录"打开 API 根报 accept 错。
            loginUrl = "",
            loginCookie = "",
            referer = "https://picaapi.picacomic.com/",
            auth = PICACG_AUTH,
            operations = listOf(PICACG_SEARCH, PICACG_PUNCH),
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
        SiteDefinition(
            id = "coolapk",
            name = "酷安",
            domains = listOf("coolapk.com"),
            loginUrl = "https://account.coolapk.com/auth/login",
            loginCookie = "uid",
            referer = "https://www.coolapk.com/",
        ),
    )

    fun byId(id: String): SiteDefinition? = builtin.firstOrNull { it.id == id }

    /**
     * 内置 + 导入的站点合成一张表；调用方不必区分来源。
     *
     * 覆盖规则：同 id 的导入定义替换内置定义；被删除的内置站点整条剔除
     * （见 [SiteOverrides]）。这样内置接口失效时，用户改一份 JSON 就能救，不用等发版。
     */
    fun all(context: android.content.Context): List<SiteDefinition> =
        SiteOverrides.apply(context, builtin, SiteStore.load(context))

}