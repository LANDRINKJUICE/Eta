package io.github.mangi.eta.agent.web

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCardEnvelope
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.CustomWebImageConfig
import io.github.mangi.eta.data.model.WebHttpMethod
import io.github.mangi.eta.data.model.WebToolBackend
import java.io.File
import java.net.URLEncoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 图片搜索：找一个关键词的图片，下载到本地，直接以图墙形式显示在会话里。
 *
 * 为什么要有这个工具：web_search 只返回链接和摘要，模型拿不到图；read_image 只能读已有文件。
 * 想"搜几张图给我看"这件事，之前没有任何一条路能走通。
 *
 * 内置后端用 Bing 图片搜索的异步结果页（无需 API key）；自定义后端走用户自己的 JSON 接口。
 * 两条路都只负责拿到图片地址，下载与卡片产出共用一套实现——远程链接会过期或防盗链，
 * 图片必须落 filesDir，卡片只引用本地路径。
 */
internal class ImageSearchTools(
    private val context: Context,
    private val transport: WebHttpTransport,
    private val runtimeConfig: () -> WebToolsRuntimeConfig = { WebToolsRuntimeConfig() },
) {
    fun search(args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        if (query.isEmpty()) {
            return error("INVALID_ARGUMENT", "query 不能为空")
        }
        if (query.length > MAX_QUERY_CHARS) {
            return error("INVALID_ARGUMENT", "query 太长，最多 $MAX_QUERY_CHARS 个字符")
        }
        val count = args.optInt("count", DEFAULT_COUNT).coerceIn(1, MAX_COUNT)
        // 分页页码：很多图站接口要求请求里带 page，只靠响应里的 page_field 表达不了。
        val page = args.optInt("page", 1).coerceIn(1, MAX_PAGE)

        val config = runtimeConfig()
        return when (config.imageBackend) {
            WebToolBackend.BUILTIN -> searchBuiltin(query, count)
            WebToolBackend.CUSTOM -> searchCustom(query, count, page, config)
            // 枚举里有 DeepSeek 但没有搜图协议；静默回 Bing 会让用户以为 DeepSeek 生效了。
            WebToolBackend.DEEPSEEK -> error(
                "IMAGE_BACKEND_UNSUPPORTED",
                "搜图没有 DeepSeek 后端，请把搜图来源改为内置或自定义",
            )
        }
    }

    private fun searchBuiltin(query: String, count: Int): JSONObject {
        val page = runCatching { fetchResultPage(query, count) }
            .getOrElse { failure ->
                return error(
                    "IMAGE_SEARCH_FAILED",
                    "图片搜索请求失败：${failure.javaClass.simpleName}: ${failure.message ?: ""}",
                )
            }
        val candidates = parseCandidates(page)
        if (candidates.isEmpty()) {
            return error("IMAGE_SEARCH_EMPTY", "没有解析到图片结果；可能被要求人工验证，或关键词太生僻")
        }
        return saveAndRender(query, count, candidates, BING_ORIGIN)
    }

    private fun searchCustom(query: String, count: Int, page: Int, config: WebToolsRuntimeConfig): JSONObject {
        val custom = config.customImage
        if (custom.url.trim().isEmpty()) {
            return customError(
                "IMAGE_CONFIG_INCOMPLETE",
                "自定义搜图未配置接口地址（customImage.url 为空）",
                "config",
                "customImage.url=<空>",
            )
        }
        val request = runCatching { buildCustomRequest(custom, config.customImageApiKey, query, count, page) }
            .getOrElse { failure ->
                return customError(
                    "IMAGE_CONFIG_INVALID",
                    "自定义搜图请求配置无效：${CustomImageSearchParser.describeFailure(failure)}",
                    "config",
                    "customImage.url=${redactedUrl(custom.url)}",
                )
            }
        val resultsPath = custom.resultsPath.trim().ifEmpty { CustomWebImageConfig.DEFAULT_RESULTS_PATH }
        val trace = "${request.method} ${request.origin} resultsPath=$resultsPath"

        val response = runCatching {
            transport.request(
                rawUrl = request.url,
                method = request.method,
                headers = request.headers,
                body = request.body,
                contentType = if (request.body == null) null else "application/json; charset=utf-8",
            )
        }.getOrElse { failure ->
            return customError(
                "IMAGE_SEARCH_FAILED",
                "自定义搜图请求失败：${CustomImageSearchParser.describeFailure(failure)}",
                "request",
                trace,
            )
        }
        if (response.status !in 200..299) {
            return customError(
                "IMAGE_SEARCH_FAILED",
                "自定义搜图接口返回 HTTP ${response.status}${errorBodyHint(response)}",
                "request",
                "$trace → HTTP ${response.status}",
                response.status,
            )
        }
        if (response.truncated) {
            return customError(
                "IMAGE_SEARCH_FAILED",
                "自定义搜图响应超过 ${WebHttpTransport.MAX_RESPONSE_BYTES} 字节上限（已截断）",
                "request",
                "$trace → 响应截断",
                response.status,
            )
        }
        val decoded = runCatching { WebResponseDecoder.decode(response) }.getOrElse { failure ->
            return customError(
                "IMAGE_SEARCH_FAILED",
                "自定义搜图响应无法解码：${CustomImageSearchParser.describeFailure(failure)}",
                "parse",
                trace,
                response.status,
            )
        }
        if (decoded.lossy) {
            return customError(
                "IMAGE_SEARCH_FAILED",
                "自定义搜图响应包含无法可靠解码的内容（charset=${decoded.charset}）",
                "parse",
                trace,
                response.status,
            )
        }
        val parsed = runCatching { CustomImageSearchParser.parse(custom, decoded.text) }.getOrElse { failure ->
            return customError(
                (failure as? ImageSearchConfigException)?.code ?: "IMAGE_CONFIG_INVALID",
                failure.message ?: "自定义搜图响应解析失败",
                "parse",
                "$trace → HTTP ${response.status}",
                response.status,
            )
        }
        if (parsed.candidates.isEmpty()) {
            return JSONObject()
                .put("ok", true)
                .put("query", query)
                .put("count", 0)
                .put("items", JSONArray())
                .put("message", "接口返回 0 条（resultsPath=$resultsPath）")
                .put("note", "自定义搜图接口没有返回任何图片；换关键词或检查 resultsPath 配置。")
                .put("trace", "$trace → HTTP ${response.status} → 数组 0 条")
        }

        val extraNote = buildString {
            append("自定义接口解析到 ${parsed.candidates.size} 个可用地址")
            if (parsed.skipped > 0) append("，${parsed.skipped} 条因缺少图片地址被跳过")
        }
        val result = saveAndRender(query, count, parsed.candidates, request.origin, extraNote)
        if (!result.optBoolean("ok")) {
            result.put("stage", "download")
                .put("trace", "$trace → HTTP ${response.status} → ${parsed.candidates.size} 个地址")
        }
        return result
    }

    private fun saveAndRender(
        query: String,
        count: Int,
        candidates: List<ImageCandidate>,
        refererFallback: String,
        extraNote: String = "",
    ): JSONObject {
        val directory = File(context.filesDir, "image-search").apply { mkdirs() }
        val saved = mutableListOf<SavedImage>()
        var failed = 0
        for (candidate in candidates) {
            if (saved.size >= count) break
            val file = download(candidate, directory, refererFallback)
            if (file == null) {
                failed++
            } else {
                saved += SavedImage(candidate = candidate, file = file)
            }
        }
        if (saved.isEmpty()) {
            return error("IMAGE_DOWNLOAD_FAILED", "解析到 ${candidates.size} 个图片地址，但一张都没下载成功")
        }

        val card = JSONObject()
            .put("kind", "gallery")
            .put("title", "图片搜索")
            .put("subtitle", query)
            .put("items", JSONArray().also { array ->
                saved.forEach { item ->
                    array.put(
                        JSONObject()
                            .put("title", item.candidate.title.take(120))
                            .put("subtitle", item.candidate.sourceName)
                            .put("meta", item.sizeLabel())
                            .put("image", item.file.absolutePath),
                    )
                }
            })
            .put("total", saved.size)

        val items = JSONArray().also { array ->
            saved.forEach { item ->
                array.put(
                    JSONObject()
                        .put("title", item.candidate.title.take(120))
                        .put("page_url", item.candidate.pageUrl)
                        .put("image_url", item.candidate.imageUrl)
                        .put("local_path", item.file.absolutePath)
                        .put("bytes", item.file.length()),
                )
            }
        }
        val note = buildString {
            append("图片已下载到本地并显示在会话里；向用户描述图片内容时以 title 为依据，不要编造画面细节。")
            // 自定义接口的字段映射和下载失败都要留痕，否则用户只能看到"图少了几张"却不知道哪一步丢了。
            if (extraNote.isNotBlank()) {
                append("（").append(extraNote)
                if (failed > 0) append("；$failed 个地址下载失败，已跳过")
                append("）")
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", saved.size)
            .put("items", items)
            .put("card", SiteCardEnvelope.encode(SITE_ID, card))
            .put("note", note)
    }

    private fun fetchResultPage(query: String, count: Int): String {
        val url = buildString {
            append(ENDPOINT)
            append("?q=").append(URLEncoder.encode(query, "UTF-8"))
            append("&first=1&count=").append((count * 3).coerceAtMost(35))
            append("&mkt=zh-CN&adlt=off")
        }
        val response = transport.request(
            rawUrl = url,
            method = "GET",
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                "Accept" to "text/html,application/xhtml+xml",
                "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
            ),
        )
        if (response.status !in 200..299) {
            throw WebRequestException("IMAGE_SEARCH_HTTP_${response.status}", "搜索页返回 HTTP ${response.status}", response.status)
        }
        return String(response.bytes, Charsets.UTF_8)
    }

    /**
     * Bing 把每条结果塞在 `m="{...}"` 这个 HTML 属性里，JSON 经过实体转义。
     *
     * 不做通用 HTML 解析：这个属性是稳定的结构化数据，正则抓取比 DOM 遍历更抗改版。
     */
    private fun parseCandidates(html: String): List<ImageCandidate> {
        val pattern = Regex("m=\"(\\{[^\"]{40,6000}\\})\"")
        return pattern.findAll(html).mapNotNull { match ->
            val raw = unescape(match.groupValues[1])
            runCatching { JSONObject(raw) }.getOrNull()
        }.mapNotNull { json ->
            val imageUrl = json.optString("murl").ifBlank { json.optString("turl") }
            if (imageUrl.isBlank() || !imageUrl.startsWith("http")) return@mapNotNull null
            val pageUrl = json.optString("purl")
            ImageCandidate(
                title = json.optString("t").ifBlank { "图片" },
                imageUrl = imageUrl,
                pageUrl = pageUrl,
                sourceName = runCatching {
                    java.net.URI(pageUrl).host?.removePrefix("www.")
                }.getOrNull().orEmpty(),
            )
        }.distinctBy { it.imageUrl }.toList()
    }

    private fun buildCustomRequest(
        custom: CustomWebImageConfig,
        apiKey: String,
        query: String,
        count: Int,
        page: Int,
    ): CustomImageRequest {
        val template = custom.url.trim()
        val encodedQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val hasPlaceholder = listOf("{{query}}", "{{raw_query}}", "{{query_json}}", "{{count}}", "{{page}}")
            .any { it in template }
        val interpolated = template
            .replace("{{query_json}}", URLEncoder.encode(JSONObject.quote(query), Charsets.UTF_8.name()))
            .replace("{{query}}", encodedQuery)
            .replace("{{raw_query}}", query)
            .replace("{{count}}", count.toString())
            .replace("{{page}}", page.toString())
        val parsedUrl = WebHttpTransport.validateUrl(interpolated)
        val targetUrl = if (custom.method == WebHttpMethod.GET && !hasPlaceholder && parsedUrl.queryParameter("q") == null) {
            parsedUrl.newBuilder().addQueryParameter("q", query).build().toString()
        } else {
            parsedUrl.toString()
        }
        val headers = ConfigurableWebBackends.parseCustomHeaders(custom.headersText, apiKey).toMutableMap()
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) headers["Accept"] = "application/json"
        val body = if (custom.method == WebHttpMethod.POST) {
            val bodyTemplate = custom.bodyTemplate.trim().ifEmpty { CustomWebImageConfig.DEFAULT_BODY_TEMPLATE }
            renderImageBody(bodyTemplate, query, count, page).toByteArray(Charsets.UTF_8)
        } else {
            null
        }
        return CustomImageRequest(targetUrl, custom.method.name, headers, body, originOf(parsedUrl))
    }

    /** 和自定义搜索用同一套渲染规则，复制过来的接口模板不用为搜图改写一遍。 */
    private fun renderImageBody(template: String, query: String, count: Int, page: Int): String {
        val quotedQuery = JSONObject.quote(query)
        val escapedInner = quotedQuery.substring(1, quotedQuery.length - 1)
        return template
            .replace("{{query_json}}", quotedQuery)
            .replace("\"{{query}}\"", quotedQuery)
            .replace("{{query}}", escapedInner)
            .replace("{{count}}", count.toString())
            .replace("{{page}}", page.toString())
    }

    /** 诊断只留 origin：URL 的查询串里可能带着用户填的 API Key。 */
    private fun originOf(url: HttpUrl): String {
        val defaultPort = if (url.scheme == "https") 443 else 80
        val port = if (url.port == defaultPort) "" else ":${url.port}"
        return "${url.scheme}://${url.host}$port"
    }

    /**
     * 配置诊断只留 origin + path，查询串的值全部遮蔽：模板里的 `?api_key=` 是用户自己填的密钥，
     * 原样回给模型就等于把密钥写进对话。解析不出地址结构时只留问号前的部分。
     */
    private fun redactedUrl(raw: String): String {
        val trimmed = raw.trim()
        val url = trimmed.toHttpUrlOrNull() ?: return trimmed.substringBefore('?').take(MAX_URL_PREVIEW)
        val target = buildString {
            append(originOf(url)).append(url.encodedPath)
            val query = url.queryParameterNames.joinToString("&") { "$it=***" }
            if (query.isNotEmpty()) append('?').append(query)
        }
        return target.take(MAX_URL_PREVIEW)
    }

    /**
     * 4xx/5xx 的原因通常只写在正文里（限流、未登录、字段名写错），不带出来只能靠猜。
     * 正文可能回显带查询串的请求地址，所以地址后面的查询串整段丢掉。
     */
    private fun errorBodyHint(response: WebHttpResponse): String {
        val text = String(response.bytes, Charsets.UTF_8)
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        if (text.isEmpty()) return ""
        val scrubbed = ECHOED_URL_WITH_QUERY.replace(text) { "${it.value.substringBefore('?')}?***" }
        return "；响应：$scrubbed"
    }

    private fun download(candidate: ImageCandidate, directory: File, refererFallback: String): File? = runCatching {
        val response = transport.request(
            rawUrl = candidate.imageUrl,
            method = "GET",
            headers = buildMap {
                put("User-Agent", DESKTOP_UA)
                // 不少图站按 Referer 防盗链，带上来源页更像正常浏览；自定义接口没给来源页时用接口域名。
                put("Referer", candidate.pageUrl.ifBlank { refererFallback })
                put("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
            },
            maxBytes = WebHttpTransport.MAX_RESPONSE_BYTES,
        )
        if (response.status !in 200..299 || response.bytes.isEmpty()) return null
        if (response.truncated) return null
        val mime = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mime != null && !mime.startsWith("image/")) return null
        val extension = when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            else -> "jpg"
        }
        val file = File(directory, "img_${System.currentTimeMillis()}_${candidate.imageUrl.hashCode()}.$extension")
        file.writeBytes(response.bytes)
        file
    }.getOrElse { failure ->
        AndroidAgentLogger.warnThrottled("image_search_download_failed") {
            "图片下载失败：${candidate.imageUrl.take(120)} -> ${failure.javaClass.simpleName}"
        }
        null
    }

    private fun unescape(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)

    private fun customError(code: String, message: String, stage: String, trace: String, status: Int = 0): JSONObject {
        val result = JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .put("stage", stage)
            .put("trace", trace)
        if (status > 0) result.put("http_status", status)
        return result
    }

    private data class CustomImageRequest(
        val url: String,
        val method: String,
        val headers: Map<String, String>,
        val body: ByteArray?,
        val origin: String,
    )

    private data class SavedImage(val candidate: ImageCandidate, val file: File) {
        fun sizeLabel(): String = when {
            file.length() >= 1024 * 1024 -> "${file.length() / (1024 * 1024)} MB"
            else -> "${(file.length() / 1024).coerceAtLeast(1)} KB"
        }
    }

    private companion object {
        const val SITE_ID = "image_search"
        const val ENDPOINT = "https://www.bing.com/images/async"
        const val BING_ORIGIN = "https://www.bing.com/"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"
        const val MAX_QUERY_CHARS = 200
        const val DEFAULT_COUNT = 6
        const val MAX_COUNT = 12
        /** 页码上限：接口普遍只接受前几十页，给太大会被目标站按爬虫拦。 */
        const val MAX_PAGE = 100
        const val MAX_URL_PREVIEW = 200
        /** 斜杠写成 `\/` 的 JSON 正文里也会回显请求地址，两种写法都要认。 */
        private val ECHOED_URL_WITH_QUERY = Regex("https?:(?:\\\\?/){2}\\S*\\?\\S*")
    }
}

internal data class ImageCandidate(
    val title: String,
    val imageUrl: String,
    val pageUrl: String,
    val sourceName: String,
)

internal data class CustomImageParseResult(val candidates: List<ImageCandidate>, val skipped: Int)

internal class ImageSearchConfigException(val code: String, message: String) : IllegalArgumentException(message)

/**
 * 自定义搜图响应解析：不碰网络与 Android。
 *
 * 为什么单独抽出来：字段映射是最容易配错的一环（路径写错、字段名写错），
 * 要在单测里覆盖"取不到数组 / 字段全空 / 空数组"三种形态，而不是等真机上看到"没反应"再猜。
 */
internal object CustomImageSearchParser {
    private const val MAX_FIELD_PREVIEW = 100
    private const val MAX_KEYS = 12
    private const val DEFAULT_IMAGE_TITLE = "图片"

    fun parse(config: CustomWebImageConfig, body: String): CustomImageParseResult {
        val resultsPath = config.resultsPath.trim().ifEmpty { CustomWebImageConfig.DEFAULT_RESULTS_PATH }
        val imageField = config.imageField.trim()
        val thumbField = config.thumbField.trim()
        if (imageField.isEmpty() && thumbField.isEmpty()) {
            throw ImageSearchConfigException(
                "IMAGE_CONFIG_INVALID",
                "自定义搜图没有配置图片字段：imageField 与 thumbField 同时为空，resultsPath=$resultsPath",
            )
        }
        val root = runCatching { JSONTokener(body).nextValue() }.getOrElse { failure ->
            throw ImageSearchConfigException(
                "IMAGE_CONFIG_INVALID",
                "自定义搜图响应不是有效 JSON（resultsPath=$resultsPath）：${describeFailure(failure)}；响应开头：${preview(body)}",
            )
        }
        val results = ConfigurableWebBackends.resolveJsonPath(root, resultsPath)
        val array = results as? JSONArray ?: throw ImageSearchConfigException(
            "IMAGE_CONFIG_INVALID",
            "自定义搜图响应路径 resultsPath=$resultsPath 取不到数组（${describePathMiss(results, root)}）",
        )

        val candidates = mutableListOf<ImageCandidate>()
        val seen = hashSetOf<String>()
        var skipped = 0
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
            if (item == null) {
                skipped++
                continue
            }
            // 缩略图只作兜底：有原图时下载原图，和 Bing 的 murl -> turl 顺序一致。
            val imageUrl = stringAt(item, imageField)?.let(::httpUrlOrNull)
                ?: stringAt(item, thumbField)?.let(::httpUrlOrNull)
            if (imageUrl == null) {
                skipped++
                continue
            }
            if (!seen.add(imageUrl)) continue
            val pageUrl = stringAt(item, config.pageField.trim())?.let(::httpUrlOrNull).orEmpty()
            candidates += ImageCandidate(
                title = stringAt(item, config.titleField.trim())?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_IMAGE_TITLE,
                imageUrl = imageUrl,
                pageUrl = pageUrl,
                sourceName = hostOf(pageUrl).ifBlank { hostOf(imageUrl) },
            )
        }
        if (array.length() > 0 && candidates.isEmpty()) {
            val first = array.optJSONObject(0)
            val sample = if (first == null) "第一条不是 JSON 对象" else "第一条的字段是 [${keysOf(first)}]"
            throw ImageSearchConfigException(
                "IMAGE_CONFIG_INVALID",
                "自定义搜图字段全空：resultsPath=$resultsPath 下共 ${array.length()} 条，" +
                    "没有一条能按 imageField=$imageField / thumbField=$thumbField 取到 http(s) 图片地址；$sample",
            )
        }
        return CustomImageParseResult(candidates, skipped)
    }

    internal fun describeFailure(failure: Throwable): String = buildString {
        if (failure is WebRequestException) append("${failure.code}: ")
        append(failure.javaClass.simpleName).append(": ").append(failure.message ?: "无详细信息")
    }

    private fun stringAt(item: JSONObject, path: String): String? {
        if (path.isEmpty()) return null
        val value = ConfigurableWebBackends.resolveJsonPath(item, path) ?: return null
        return when (value) {
            is String -> value
            is JSONObject, is JSONArray -> null
            else -> value.toString()
        }
    }

    private fun httpUrlOrNull(raw: String): String? =
        runCatching { WebHttpTransport.validateUrl(raw.trim()).toString() }.getOrNull()

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull().orEmpty()

    private fun describeJson(value: Any?): String = when (value) {
        is JSONObject -> "对象（字段 [${keysOf(value)}]）"
        is JSONArray -> "数组（${value.length()} 条）"
        null -> "空"
        else -> value.javaClass.simpleName
    }

    /**
     * 路径取不到时把根上实际有哪些键列出来：用户照着把 resultsPath 改成 data 就能修好，
     * 只说"取不到"或"空"的话，界面和模型都猜不出该填什么。
     */
    private fun describePathMiss(results: Any?, root: Any?): String = when {
        results != null -> "实际是 ${describeJson(results)}"
        root is JSONObject -> "路径取不到；根对象字段 [${keysOf(root)}]"
        else -> "路径取不到；根是 ${describeJson(root)}"
    }

    private fun keysOf(value: JSONObject): String {
        val all = value.keys().asSequence().toList().sorted()
        return all.take(MAX_KEYS).joinToString(", ") + if (all.size > MAX_KEYS) "…" else ""
    }

    private fun preview(body: String): String {
        val flat = body.trim().replace('\n', ' ').replace('\r', ' ')
        return flat.take(MAX_FIELD_PREVIEW) + if (flat.length > MAX_FIELD_PREVIEW) "…" else ""
    }
}
