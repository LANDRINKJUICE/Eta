package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.agent.web.WebRequestException
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * 执行站点自己声明的 operation。
 *
 * 三种取数：直接 HTTP（带 cookie）、页面内请求（连签名一起交给页面）、内置签名器。
 * 结果按 extract / card 映射成「模型摘要 + 卡片 JSON」。
 */
internal class SiteOperationRunner(
    private val context: Context,
    private val browser: () -> AgentBrowserSession?,
    private val transport: () -> WebHttpTransport,
) {
    fun run(operation: SiteOperation, args: JSONObject): JSONObject = try {
        runInternal(operation, args)
    } catch (error: SiteOperationException) {
        failure(operation, error.code, error.message ?: "站点请求失败")
    } catch (error: WebRequestException) {
        failure(operation, error.code, error.message ?: "站点请求失败")
    } catch (error: Throwable) {
        // 任何没预料到的异常也要变成结构化错误，不能连栈一起抛给上层变成一句"工具错误"。
        io.github.mangi.eta.core.AndroidAgentLogger.warn(
            "site operation failed: ${operation.siteId}/${operation.name} -> ${error.javaClass.simpleName}: ${error.message}",
        )
        failure(operation, "SITE_INTERNAL_ERROR", error.message ?: error.javaClass.simpleName)
    }

    private fun runInternal(operation: SiteOperation, args: JSONObject): JSONObject {
        if (!SiteSettingsRepository.isEnabled(context, operation.siteId)) {
            return failure(operation, "SITE_DISABLED", "${operation.siteId} 在站点页被关掉了，先打开开关")
        }
        currentSiteId = operation.siteId
        // 先按 schema 校验：声明了 type/minimum/maximum 就要真的执行，
        // 否则 limit:"abc" 或超上限都能发出去，站点那边只会给个看不懂的错。
        SiteArguments.validate(operation, args)?.let { problem ->
            return failure(operation, "SITE_ARGS_INVALID", problem)
        }
        // 先填参数默认值，再被实际传参覆盖；否则 `${page}` 这种可选参数会被当成"缺参数"。
        val values = SiteArguments.resolve(operation, args)
        // 签名常用到的三个派生量，模板里可用 ${ts} / ${nonce} / ${path}。
        values["ts"] = (System.currentTimeMillis() / 1000).toString()
        values["nonce"] = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        values["path"] = android.net.Uri.parse(Template.apply(operation.request.url, values)).encodedPath.orEmpty()

        val sign = operation.request.sign.trim()
        val extraQuery = mutableMapOf<String, String>()
        val extraHeaders = mutableMapOf<String, String>()
        if (sign.isNotEmpty() && !sign.startsWith("page:")) {
            val source = Template.apply(operation.request.signSource, values)
                .ifEmpty { throw SiteOperationException("SIGN_SOURCE_MISSING", "这个签名需要 sign_source 模板，站点定义里没给") }
            val value = SiteSigners.sign(sign, source, operation.request.signSecret)
            when {
                operation.request.signTarget.startsWith("query:") ->
                    extraQuery[operation.request.signTarget.removePrefix("query:")] = value
                operation.request.signTarget.startsWith("header:") ->
                    extraHeaders[operation.request.signTarget.removePrefix("header:")] = value
                else -> throw SiteOperationException(
                    "SIGN_TARGET_MISSING",
                    "这个签名需要 sign_target（query:名 或 header:名），站点定义里没给",
                )
            }
        }

        // 模板里引用了没传的参数，直接报出来，别把空字符串悄悄发出去。
        val missing = buildList {
            addAll(Template.unresolved(operation.request.url, values))
            operation.request.query.values.forEach { addAll(Template.unresolved(it, values)) }
            operation.request.body?.let { addAll(Template.unresolved(it, values)) }
            addAll(Template.unresolved(operation.request.signSource, values))
        }.distinct()
        if (missing.isNotEmpty()) {
            // 明确区分"必填没给"和"定义里就没这个参数"：前者是调用方的问题，后者是定义写错了。
            val required = SiteArguments.required(operation)
            val declared = SiteArguments.defaults(operation).keys + required
            val undeclared = missing.filter { it !in declared && it !in setOf("ts", "nonce", "path") }
            val detail = buildString {
                append("缺少参数：").append(missing.joinToString("、")).append("。")
                if (required.isNotEmpty()) append("必填：").append(required.joinToString("、")).append("。")
                if (undeclared.isNotEmpty()) {
                    append("其中 ").append(undeclared.joinToString("、"))
                        .append(" 没有在 parameters 里声明，检查定义是否漏写。")
                }
            }
            return failure(operation, "SITE_ARGS_MISSING", detail)
        }

        val url = buildUrl(operation, values, extraQuery)
        val body = operation.request.body?.let { Template.apply(it, values) }
        val response = when (operation.request.mode) {
            "page" -> fetchInPage(operation, url, body)
            else -> fetchDirect(operation, url, body, extraHeaders, values)
        }
        return response.fold(
            onSuccess = { payload -> mapResult(operation, payload, values) },
            onFailure = { error ->
                val code = when (error) {
                    is SiteOperationException -> error.code
                    is WebRequestException -> error.code
                    else -> "SITE_REQUEST_FAILED"
                }
                failure(operation, code, error.message ?: "站点请求失败")
            },
        )
    }

    private fun buildUrl(
        operation: SiteOperation,
        values: Map<String, String>,
        extraQuery: Map<String, String>,
    ): String {
        // 先套 ${x} 模板，再处理 RESTful 的 {id} 写法（很多接口路径里直接带参数）。
        var base = Template.apply(operation.request.url, values)
        if (base.contains('{')) {
            values.forEach { (key, value) ->
                base = base.replace("{$key}", android.net.Uri.encode(value))
            }
        }
        val pairs = buildList {
            operation.request.query.entries.forEach { (key, raw) ->
                add("$key=" + android.net.Uri.encode(Template.apply(raw, values)))
            }
            extraQuery.entries.forEach { (key, value) ->
                add("$key=" + android.net.Uri.encode(value))
            }
        }
        if (pairs.isEmpty()) return base
        val separator = if (base.contains('?')) '&' else '?'
        return base + separator + pairs.joinToString("&")
    }

    private fun fetchDirect(
        operation: SiteOperation,
        url: String,
        body: String?,
        extraHeaders: Map<String, String>,
        values: Map<String, String>,
    ): Result<PagePayload> = runCatching {
        val response = transport().request(
            rawUrl = url,
            method = operation.request.method,
            headers = headersFor(operation, values) + extraHeaders,
            body = encodeBody(operation, body, values),
            contentType = effectiveContentType(operation),
        )
        PagePayload(response.status, response.bytes.toString(Charsets.UTF_8))
    }

    private fun fetchInPage(operation: SiteOperation, url: String, body: String?): Result<PagePayload> = runCatching {
        val session = browser() ?: throw SiteOperationException("BROWSER_UNAVAILABLE", "浏览器还没准备好，稍后重试")
        val signExpression = operation.request.sign
            .takeIf { it.startsWith("page:") }
            ?.removePrefix("page:")
        val result = session.fetchInSitePage(
            context = context,
            pageUrl = operation.request.page,
            requestUrl = url,
            method = operation.request.method,
            body = body,
            contentType = operation.request.contentType,
            signExpression = signExpression,
        )
        val json = runCatching { JSONObject(result.content) }.getOrElse {
            throw SiteOperationException("PAGE_RESULT_INVALID", "页面没有返回可读结果")
        }
        if (!json.optBoolean("ok", false)) {
            throw SiteOperationException(
                json.optString("code", "PAGE_FETCH_FAILED"),
                json.optString("message", "页面内请求失败"),
            )
        }
        PagePayload(json.optInt("status", 0), json.optString("text"))
    }

    /** 直连时按站点补 Referer 与桌面 UA；页面内请求由页面自己决定，不用这些。 */
    /**
     * 请求体编码。`body_format: form` 时把 JSON 对象转成 `a=1&b=2`。
     *
     * 很多站点（尤其是登录、点赞、收藏这类写操作）只认表单提交，
     * 之前只能发 JSON，写操作基本覆盖不了。
     */
    private fun encodeBody(operation: SiteOperation, body: String?, values: Map<String, String>): ByteArray? {
        if (body == null) return null
        if (operation.request.bodyFormat != "form") return body.toByteArray()
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return body.toByteArray()
        val pairs = json.keys().asSequence().map { key ->
            key + "=" + android.net.Uri.encode(json.optString(key))
        }
        return pairs.joinToString("&").toByteArray()
    }

    /** form 提交要换成表单的 Content-Type，否则服务端不认。 */
    private fun effectiveContentType(operation: SiteOperation): String =
        if (operation.request.bodyFormat == "form") {
            "application/x-www-form-urlencoded"
        } else {
            operation.request.contentType
        }

    private fun headersFor(operation: SiteOperation, values: Map<String, String>): Map<String, String> {
        val site = SiteCatalog.all(context).firstOrNull { it.id == operation.siteId }
        val base = if (site == null) {
            emptyMap()
        } else {
            mapOf("Referer" to site.referer, "User-Agent" to SiteCatalog.DESKTOP_UA)
        }
        // 自定义头可以引用参数（${token} 之类），站点自己声明的优先。
        val custom = operation.request.headers.mapValues { (_, raw) -> Template.apply(raw, values) }
        return base + custom
    }

    private fun mapResult(
        operation: SiteOperation,
        payload: PagePayload,
        values: Map<String, String>,
    ): JSONObject {
        if (payload.status !in 200..299) {
            return failure(
                operation,
                statusCode(payload.status),
                "站点返回 HTTP ${payload.status}",
            ).put("http_status", payload.status)
                .put("body_preview", payload.text.take(400))
        }
        if (payload.text.isBlank()) {
            return failure(operation, "SITE_EMPTY_BODY", "站点返回了空内容")
                .put("http_status", payload.status)
        }
        val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
            ?: runCatching { JSONArray(payload.text) }.getOrNull()
            ?: return failure(
                operation,
                "SITE_NOT_JSON",
                "站点返回的不是 JSON（可能是登录页、风控页或接口已改版）",
            ).put("http_status", payload.status)
                .put("body_preview", payload.text.take(400))
        // extract 也套模板：这样 `$.data.list[0:${limit}]` 能真正按参数截断，
        // 否则定义里声明 limit 只是个摆设。
        val extractPath = Template.apply(operation.extract, values)
        // extract 支持多个路径（逗号分隔）：一次取多个字段拼成对象，比只取一个数组灵活。
        val items = if (extractPath.isNotBlank()) {
            if (extractPath.contains(',') && !extractPath.contains("[")) {
                val combined = JSONObject()
                extractPath.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { path ->
                    val key = path.trimStart('$', '.').substringAfterLast('.')
                    combined.put(key, JsonPath.select(parsed, path) ?: JSONObject.NULL)
                }
                combined
            } else {
                JsonPath.select(parsed, extractPath)
            }
        } else {
            parsed
        }
        if (extractPath.isNotBlank() && items == null) {
            return failure(
                operation,
                "SITE_EXTRACT_MISSING",
                "按 extract「$extractPath」在返回里没找到对应字段，接口结构可能变了",
            ).put("http_status", payload.status)
                .put("body_preview", payload.text.take(400))
        }
        val envelope = JSONObject()
            .put("ok", true)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("http_status", payload.status)
            .put(
                "model_text",
                Template.apply(
                    operation.modelText,
                    values + mapOf(
                        "count" to itemCount(items).toString(),
                        "status" to payload.status.toString(),
                    ),
                ),
            )
        operation.card?.let { card ->
            envelope.put("card", buildCard(card, items, values))
        }
        // 给模型看的是原文片段，避免它只看到卡片而不知道字段。
        val rawData = if (items == null) "" else items.toString()
        envelope.put("data", if (rawData.isEmpty()) JSONObject.NULL else rawData.take(6_000))
        // 直接给一份 preview 与完整长度：调用方（site_test / 界面）不必再去猜字段名。
        // 之前 SiteTester 读 data、runSiteTest 又读 preview，中间断过一次，试跑看不到数据。
        envelope.put("preview", rawData.take(PREVIEW_CHARS))
        envelope.put("preview_chars", rawData.length)
        val count = itemCount(items)
        if (count == 0) {
            envelope.put("empty_result", true)
                .put("notice", "调用成功但结果为空——关键词太窄、没有权限，或接口参数不对")
        }
        return envelope
    }

    private fun buildCard(card: JSONObject, items: Any?, values: Map<String, String>): JSONObject {
        val output = JSONObject()
            .put("kind", card.optString("kind", "list"))
            .put("title", Template.apply(card.optString("title"), values))
        card.optString("subtitle").takeIf { it.isNotEmpty() }?.let {
            output.put("subtitle", Template.apply(it, values))
        }
        val itemTemplate = card.optJSONObject("item")
        if (itemTemplate != null && items is JSONArray) {
            val rendered = JSONArray()
            var downloadedImages = 0
            var budgetLeft = IMAGE_BUDGET_BYTES
            for (index in 0 until minOf(items.length(), MAX_CARD_ITEMS)) {
                val element = items.opt(index)
                val scoped = values + mapOf(
                    "i" to index.toString(),
                    "item" to elementToString(element),
                )
                val item = renderItem(itemTemplate, element, scoped)
                val image = item.optString("image")
                if (image.isNotBlank() && downloadedImages < MAX_DOWNLOADED_IMAGES && budgetLeft > 0) {
                    val downloaded = downloadImage(image, budgetLeft)
                    if (downloaded != null) {
                        item.put("image", downloaded.first)
                        downloadedImages += 1
                        budgetLeft -= downloaded.second
                    } else {
                        item.remove("image")
                    }
                } else if (image.isNotBlank()) {
                    // 超过下载额度：保留远程地址但标出来，UI 会显示占位。
                    item.put("image_remote_only", true)
                }
                rendered.put(item)
            }
            output.put("items", rendered)
            if (items.length() > MAX_CARD_ITEMS) {
                output.put("truncated", true).put("total", items.length())
            }
            // 把"为什么有的条目没图"说清楚：不然用户只看到一堆文字，不知道是策略还是失败。
            val missingImage = rendered.length() - downloadedImages
            if (missingImage > 0) {
                output.put(
                    "image_note",
                    "共 ${rendered.length()} 条，${downloadedImages} 条带本地图片；" +
                        "其余 $missingImage 条没有图（接口未提供，或超出 6MB 预算）。",
                )
            }
        }
        return output
    }

    /**
     * 卡片字段取值支持三种写法：
     * - `$.note_card.title`：相对当前条目取 JSON 路径；
     * - `${item.note_card.title}`：等价写法，方便和普通模板混用；
     * - `${keyword}` / `${i}`：取本次参数或下标。
     */
    private fun renderItem(template: JSONObject, element: Any?, scoped: Map<String, String>): JSONObject {
        val item = JSONObject()
        template.keys().forEach { key ->
            item.put(key, CardText.clean(resolveValue(template.optString(key), element, scoped)))
        }
        return item
    }

    /**
     * 模板取值。`${item.x}` 支持**嵌在字符串中间**：`"${item.pic}@480w_270h_1c.webp"`
     * 这种拼后缀的写法很常见（bilibili 图床靠后缀出缩略图），只匹配整串会让它静默变空。
     */
    private fun resolveValue(raw: String, element: Any?, scoped: Map<String, String>): String {
        if (raw.isEmpty()) return raw
        // 整串就是一个路径：直接取值，不做任何文本处理（保持数字/布尔的原样）。
        if (raw == "$" || (raw.startsWith("$.") && !raw.contains(' '))) {
            return scalarToString(JsonPath.select(element, raw))
        }
        // 嵌在文本里的路径也要替换。`"热度 $.hot_value"`、`"排名 $.position · 标签 $.label"`
        // 是最常见的自定义卡片写法；原来只认整串，这些会原样显示成字面量。
        var text = raw
        if (text.contains("$.")) {
            text = PATH_MARKER.replace(text) { match ->
                // 整个匹配就是路径本身，没有捕获组。
                scalarToString(JsonPath.select(element, match.value))
            }
        }
        // `${item.x}` 与 `${参数}` 继续由模板处理。
        if (text.contains(Template.ITEM_MARKER)) {
            text = Template.ITEM_MARKER.replace(text) { match ->
                scalarToString(JsonPath.select(element, "$" + match.groupValues[1]))
            }
        }
        return if (text.contains('$')) Template.apply(text, scoped) else text
    }

    /**
     * 卡片里的远程图片下载到应用缓存，UI 直接读本地文件。
     *
     * 走站点通道（带 cookie 与 Referer），pixiv / 小红书这类防盗链的图才拿得下来。
     * 单张失败只影响那一张，返回 null 由上层显示占位。
     */
    /**
     * 把缩略图地址升级成更高清的版本。
     *
     * 站点接口普遍只给低清缩略图，卡片一放大就糊。这里按已知图床的规律改写：
     * - pixiv：`/c/250x250_80_a2/` 这类尺寸前缀去掉就是原图；
     * - bilibili：`@480w_270h_1c.webp` 提到 `@1280w_720h_1c.webp`。
     *
     * 只改自己认识的形式，其它 URL 原样返回——猜错会 404，比糊更糟。
     */
    private fun upgradeImageUrl(url: String): String {
        // pixiv：/c/<尺寸>_<质量>_<模式>/ 前缀
        val pixivThumb = Regex("/c/\\d+x\\d+_\\d+_[a-z0-9]+/")
        if ("pximg.net" in url && pixivThumb.containsMatchIn(url)) {
            return url.replace(pixivThumb, "/")
        }
        // bilibili 图床：@<宽>w_<高>h_<模式>，统一提到 1280w
        if ("hdslb.com" in url) {
            val biliThumb = Regex("@\\d+w_\\d+h_\\d+c(\\.webp)?$")
            if (biliThumb.containsMatchIn(url)) {
                val suffix = if (url.endsWith(".webp")) ".webp" else ""
                return url.replace(biliThumb, "@1280w_720h_1c$suffix")
            }
        }
        return url
    }

    private fun downloadImage(rawUrl: String, budgetLeft: Long): Pair<String, Long>? {
        if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) return null
        val url = upgradeImageUrl(rawUrl)
        return runCatching {
            val site = SiteCatalog.all(context).firstOrNull { it.id == currentSiteId }
            val headers = site?.let {
                mapOf("Referer" to it.referer, "User-Agent" to SiteCatalog.DESKTOP_UA)
            }.orEmpty()
            val response = transport().request(
                rawUrl = url,
                method = "GET",
                headers = headers,
                // 传输层上限 2MB；图片超限时截断会解码失败，这里沿用上限即可。
                maxBytes = WebHttpTransport.MAX_RESPONSE_BYTES,
            )
            if (response.truncated) {
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_too_large") {
                    "卡片图片超过 2MB 被截断，跳过：${url.take(120)}"
                }
                return null
            }
            if (response.status !in 200..299 || response.bytes.isEmpty()) return null
            // 超出剩余字节预算就不下：宁可少几张图，也不要把几十 MB 写进用户存储。
            if (response.bytes.size > budgetLeft) {
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_budget") {
                    "卡片图片超出预算跳过：${url.take(120)}（${response.bytes.size}B）"
                }
                return null
            }
            // 落 filesDir 而不是 cacheDir：卡片 JSON 会持久化到会话，图片被系统清缓存后就会变空白。
            val directory = File(context.filesDir, "site-cards").apply { mkdirs() }
            val extension = when (response.contentType?.substringBefore(';')?.trim()?.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> "jpg"
            }
            val file = File(directory, "card_${System.currentTimeMillis()}_${url.hashCode()}.$extension")
            file.writeBytes(response.bytes)
            file.absolutePath to response.bytes.size.toLong()
        }.getOrElse { error ->
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_failed") {
                "卡片图片下载失败：${url.take(120)} -> ${error.javaClass.simpleName}: ${error.message}"
            }
            null
        }
    }

    private fun itemCount(items: Any?): Int = when (items) {
        is JSONArray -> items.length()
        null -> 0
        else -> 1
    }

    private fun elementToString(element: Any?): String = when (element) {
        null -> ""
        is JSONObject, is JSONArray -> element.toString()
        else -> element.toString()
    }

    private fun scalarToString(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        else -> value.toString()
    }

    private fun statusCode(status: Int): String = when (status) {
        401 -> "SITE_LOGIN_REQUIRED"
        403 -> "SITE_FORBIDDEN"
        404 -> "SITE_NOT_FOUND"
        429 -> "SITE_RATE_LIMITED"
        else -> "SITE_HTTP_ERROR"
    }

    private fun failure(operation: SiteOperation, code: String, message: String): JSONObject =
        JSONObject()
            .put("ok", false)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("code", code)
            .put("message", message)
            .apply {
                // hint 是"下一步该做什么"，让模型能直接把可执行建议转述给用户。
                hintFor(code)?.let { put("hint", it) }
                // 失败时也给空的 preview 字段：调用方不用判断"有没有这个键"，
                // 语义上就是"这次没有可看的数据"。
                put("preview", "")
                put("preview_chars", 0)
            }

    private fun hintFor(code: String): String? = when (code) {
        "SITE_DISABLED" -> "到「设置 → 工具 → 站点」打开这个站点的开关"
        "SITE_LOGIN_REQUIRED", "SITE_FORBIDDEN" ->
            "到「设置 → 工具 → 站点」点这一行重新登录；移动版登录不了时先在浏览器「···」开桌面版网站"
        "SITE_RATE_LIMITED" -> "站点限流了，等一会儿再试，或减少调用频率"
        "SITE_NOT_FOUND" -> "接口路径可能变了；检查站点 JSON 里的 request.url/path"
        "SITE_ARGS_MISSING" -> "把提示里列出的参数补齐再调用"
        "SITE_ARGS_INVALID" -> "按提示把参数改成合法值；参数的类型与范围写在站点定义的 parameters 里"
        "SITE_NOT_JSON" -> "多半返回了登录页或风控页：先确认已登录，再考虑换接口"
        "SITE_EXTRACT_MISSING" -> "接口结构可能改了；用 site_test 看预览，再修 extract 路径"
        "SITE_EMPTY_BODY" -> "站点返回空内容；稍后重试或换接口"
        "SIGN_FN_NOT_FOUND" -> "页面里没有这个签名函数：站点改版了，改用内置签名器或换接口"
        "PAGE_FETCH_TIMEOUT" -> "页面内请求超时：确认页面能正常打开，或改用 mode=http"
        "BROWSER_UNAVAILABLE" -> "浏览器还没准备好，稍后重试"
        "SITE_WRITE_FAILED" -> "开关没落盘；检查存储权限后重试"
        "SITE_NOT_BUILTIN" -> "这不是内置站点，没有可还原的默认定义"
        else -> null
    }

    private data class PagePayload(val status: Int, val text: String)

    @Volatile
    private var currentSiteId: String = ""

    private companion object {
        /**
         * 嵌在文本里的 JSON 路径：`$.a.b`、`$.a[0]`、`$.a[*]`。
         *
         * 用"点号开头、到空白或标点为止"的宽松匹配，因为卡片模板里它常和中文混排。
         */
        val PATH_MARKER = Regex("""\$\.[A-Za-z0-9_\-]+(?:\.[A-Za-z0-9_\-]+|\[[^\]]{1,20}\])*""")

        const val PREVIEW_CHARS = 2_000

        const val MAX_CARD_ITEMS = 20

        /**
         * 卡片图片下载额度。
         *
         * 原来固定 8 张：B站返回 20 条、Pixiv 60 条，第 9 条起全是 image_remote_only，
         * 会话不渲染外链图，卡片里大半没图。改成按"总字节预算"控制而不是按张数——
         * 缩略图（B站 @480w 约 12KB）能下很多张，原图（几百 KB）会早早触顶。
         */
        const val MAX_DOWNLOADED_IMAGES = MAX_CARD_ITEMS
        const val IMAGE_BUDGET_BYTES = 6L * 1024 * 1024
    }
}

internal class SiteOperationException(val code: String, message: String) : RuntimeException(message)