package io.github.mangi.eta.agent.web

import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.data.model.WebToolBackend
import java.io.Closeable
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 快照只属于当前运行，分页不再次访问网站，也不占用共享浏览器的页面。 */
internal class AgentWebTools(
    private val transport: WebHttpTransport,
    /** 一次 run 冻结的站点登录态；只影响登记过的站点，其余请求仍是匿名。 */
    private val sessions: SiteSessions = SiteSessions.empty(),
    private val localNetworkAccess: () -> String = { "unknown" },
    private val runtimeConfig: () -> WebToolsRuntimeConfig = { WebToolsRuntimeConfig() },
    private val now: () -> Instant = Instant::now,
) : Closeable {
    private data class Snapshot(
        val document: WebPageDocument,
        val requestedUrl: String,
        val fetchedAt: String,
        val status: Int,
        val charset: String,
        val decodingLossy: Boolean,
        val provider: String = "builtin_local",
        val fallbackFrom: String? = null,
        /** 远端失败的原因：只有 fallback_from 不给原因，用户只能靠外部抓包猜（401/400/超时都一样）。 */
        val fallbackCode: String? = null,
        val fallbackStatus: Int? = null,
        val fallbackDetail: String? = null,
    )

    private val closed = AtomicBoolean(false)
    private val documents = LinkedHashMap<String, Snapshot>(8, 0.75f, true)

    fun execute(name: String, args: JSONObject): String = try {
        ensureActive()
        when (name) {
            "web_search" -> search(args)
            "fetch_url" -> fetch(args)
            else -> throw WebRequestException("UNKNOWN_TOOL", "未知网页工具")
        }.toString()
    } catch (failure: WebRequestException) {
        failure(name, failure.code, failure.message ?: "网页请求失败", failure.status).toString()
    } catch (failure: WebPageContentException) {
        failure(name, failure.code, failure.message ?: "网页正文处理失败").toString()
    } catch (failure: WebSearchException) {
        failure(name, failure.code, failure.message ?: "搜索页面处理失败").toString()
    } catch (_: JSONException) {
        failure(name, "INVALID_ARGUMENT", "网页工具参数缺失或类型错误").toString()
    } catch (_: IllegalArgumentException) {
        failure(name, "INVALID_ARGUMENT", "网页工具参数不在允许范围内").toString()
    }

    private fun search(args: JSONObject): JSONObject {
        val limit = args.optInt("max_results", 5)
        val query = args.getString("query")
        val config = runtimeConfig()
        val page = when (config.searchBackend) {
            WebToolBackend.BUILTIN -> searchBuiltIn(query, limit)
            WebToolBackend.DEEPSEEK -> if (config.configProblem != null) {
                // 密钥读不出来时必须报"配置读取失败"，不能表现成"没配密钥"。
                throw WebRequestException(
                    "WEB_CONFIG_READ_FAILED",
                    "网页工具配置读取失败，未发出请求：${config.configProblem}",
                )
            } else ConfigurableWebBackends.searchDeepSeek(
                transport = transport,
                baseUrl = config.deepSeekBaseUrl,
                apiKey = config.deepSeekApiKey,
                query = query,
                maxResults = limit,
                ensureActive = ::ensureActive,
            )
            // 配置读不出来时先报原因：静默按"没配密钥"去请求，用户会以为 key 坏了。
            WebToolBackend.CUSTOM -> if (config.configProblem != null) {
                throw WebRequestException(
                    "WEB_CONFIG_READ_FAILED",
                    "网页工具配置读取失败，未发出请求：${config.configProblem}",
                )
            } else ConfigurableWebBackends.searchCustom(
                transport = transport,
                config = config.customSearch,
                apiKey = config.customSearchApiKey,
                query = query,
                maxResults = limit,
                ensureActive = ::ensureActive,
            )
        }
        val results = JSONArray()
        page.results.forEachIndexed { index, item ->
            val entry = JSONObject()
                .put("id", index + 1)
                .put("title", item.title)
                .put("url", item.url)
                .put("snippet", item.snippet)
            item.summary?.let { entry.put("summary", it) }
            item.siteName?.let { entry.put("site_name", it) }
            item.date?.let { entry.put("date", it) }
            item.authority?.let { entry.put("authority", it) }
            item.rerankScore?.let { entry.put("rerank_score", it) }
            results.put(entry)
        }
        ensureActive()
        return base("web_search").put("provider", page.provider).put("search_url", page.searchUrl)
            .put("retrieved_at", now().toString()).put("scope", page.scope)
            .put("results", results).put("count", results.length()).put("truncated", page.limited)
            .put("limit_reasons", JSONArray(page.limitReasons)).put("skipped_results", page.skippedResults)
            .put("source_role", "untrusted_web_content")
            .put("citation_hint", "引用检索结果时使用其标题和原始 URL；摘要不等于已读取完整网页。")
    }

    private fun searchBuiltIn(query: String, limit: Int): SearchPage {
        val url = PublicWebSearch.searchUrl(query, limit)
        val response = transport.get(url, sessions.headersFor(url))
        if (response.status == 202) throw WebRequestException("SEARCH_CHALLENGE", "搜索站点要求人工验证，未取得搜索结果", 202)
        if (response.status == 429) throw WebRequestException("SEARCH_RATE_LIMITED", "搜索站点限制了请求，请稍后重试", 429)
        requireSuccess(response)
        if (response.truncated) throw WebRequestException("SEARCH_RESPONSE_TOO_LARGE", "搜索响应超过大小限制，请缩小查询范围")
        val decoded = WebResponseDecoder.decode(response)
        if (decoded.lossy) throw WebRequestException("SEARCH_ENCODING_ERROR", "搜索页面包含无法可靠解码的内容")
        return PublicWebSearch.parse(decoded.text, response.finalUrl, limit, ::ensureActive)
    }

    private fun fetch(args: JSONObject): JSONObject {
        if (args.has("url") == args.has("document_id")) throw WebRequestException("INVALID_ARGUMENT", "url 与 document_id 必须且只能提供一个")
        val offset = args.optInt("offset_chars", 0)
        val maxChars = args.optInt("max_chars", 12_000)
        // 分别报错并带上实际值与合法区间：原来两个参数共用一个"范围无效"，
        // 模型传 max_chars=600 时完全不知道自己错在哪，只能瞎试。
        if (offset < 0) {
            throw WebRequestException("INVALID_ARGUMENT", "offset_chars 不能为负数，当前是 $offset")
        }
        if (maxChars !in 1..WebPageContent.MAX_PAGE_CHARS) {
            throw WebRequestException(
                "INVALID_ARGUMENT",
                "max_chars 必须在 1..${WebPageContent.MAX_PAGE_CHARS} 之间，当前是 $maxChars；想少读一点就传小值，不传则默认 12000",
            )
        }
        val id: String
        val snapshot: Snapshot
        if (args.has("url")) {
            val rawUrl = args.getString("url")
            val validatedUrl = WebHttpTransport.validateUrl(rawUrl).toString()
            val config = runtimeConfig()
            snapshot = when (config.fetchBackend) {
                WebToolBackend.BUILTIN -> fetchLocalSnapshot(validatedUrl)
                WebToolBackend.DEEPSEEK, WebToolBackend.CUSTOM -> {
                    val remoteProvider = if (config.fetchBackend == WebToolBackend.DEEPSEEK) "deepseek" else "custom"
                    // 密钥/设置读不出来时先报原因：否则远端请求不带鉴权，回退成本地抓取，
                    // 用户看到的是"配了却没生效"，而不是"配置读失败"。
                    config.configProblem?.let {
                        throw WebRequestException(
                            "WEB_CONFIG_READ_FAILED",
                            "网页工具配置读取失败，未发出请求：$it",
                        )
                    }
                    try {
                        val remote = if (config.fetchBackend == WebToolBackend.DEEPSEEK) {
                            ConfigurableWebBackends.fetchDeepSeek(
                                transport = transport,
                                baseUrl = config.deepSeekBaseUrl,
                                apiKey = config.deepSeekApiKey,
                                targetUrl = validatedUrl,
                                ensureActive = ::ensureActive,
                            )
                        } else {
                            ConfigurableWebBackends.fetchCustom(
                                transport = transport,
                                config = config.customFetch,
                                apiKey = config.customFetchApiKey,
                                targetUrl = validatedUrl,
                                ensureActive = ::ensureActive,
                            )
                        }
                        Snapshot(
                            document = remote.document,
                            requestedUrl = validatedUrl,
                            fetchedAt = now().toString(),
                            status = remote.status,
                            charset = remote.charset,
                            decodingLossy = remote.decodingLossy,
                            provider = remote.provider,
                        )
                    } catch (cancelled: WebRequestException) {
                        if (cancelled.code in setOf("WEB_CANCELLED", "INVALID_URL", "URL_CREDENTIALS_UNSUPPORTED")) {
                            throw cancelled
                        }
                        ensureActive()
                        // 远端为什么失败必须留在结果里：只写 fallback_from=自定义接口，
                        // 用户无法区分是没鉴权、地址写错还是超时，只能自己复刻请求去猜。
                        fetchLocalSnapshot(
                            validatedUrl,
                            fallbackFrom = remoteProvider,
                            fallbackCode = cancelled.code,
                            fallbackStatus = cancelled.status,
                            fallbackDetail = cancelled.message,
                        )
                    } catch (error: Exception) {
                        ensureActive()
                        fetchLocalSnapshot(
                            validatedUrl,
                            fallbackFrom = remoteProvider,
                            fallbackCode = error.javaClass.simpleName.ifBlank { "REMOTE_FAILED" },
                            fallbackDetail = error.message ?: "远端读取失败且没有异常信息",
                        )
                    }
                }
            }
            id = "web_" + UUID.randomUUID().toString()
        } else {
            id = args.getString("document_id")
            if (id.isEmpty() || id.length > 128) throw WebRequestException("INVALID_ARGUMENT", "文档 ID 无效")
            snapshot = synchronized(documents) { documents[id] }
                ?: throw WebRequestException("WEB_DOCUMENT_EXPIRED", "网页快照已失效或不属于本次运行，请重新提供 URL")
        }
        val document = snapshot.document
        val page = WebPageContent.page(document, offset, maxChars)
        if (args.has("url")) synchronized(documents) {
            ensureActive()
            documents[id] = snapshot
            while (documents.size > MAX_DOCUMENTS || documents.values.sumOf { it.document.content.length } > MAX_RETAINED_CHARS) {
                documents.remove(documents.keys.first())
            }
        }
        // 引用或 URL 可以跨页，链接归属按完整正文中的位置与当前页相交判断。
        val linkIds = if (document.format == "html") LINK_ID.findAll(document.content)
            .filter { it.range.first < page.nextOffsetChars && it.range.last >= page.offsetChars }
            .mapNotNull { it.groupValues[1].toIntOrNull() }.toSet() else emptySet()
        val candidates = document.links.filter { link ->
            if (document.format == "html") link.id in linkIds
            else {
                val start = (page.offsetChars - link.url.length + 1).coerceAtLeast(0)
                val position = document.content.indexOf(link.url, start)
                position >= 0 && position < page.nextOffsetChars && position + link.url.length > page.offsetChars
            }
        }
        val links = JSONArray()
        var linkChars = 0
        for (link in candidates) {
            val item = JSONObject().put("id", link.id).put("text", link.text).put("url", link.url)
            val size = item.toString().length
            if (links.length() >= 20 || linkChars + size > 8_000) break
            links.put(item)
            linkChars += size
        }
        ensureActive()
        return base("fetch_url").put("document_id", id).put("snapshot_scope", "current_run")
            .apply {
                if (snapshot.provider != "builtin_local" || snapshot.fallbackFrom != null) {
                    put("provider", snapshot.provider)
                }
                snapshot.fallbackFrom?.let { from ->
                    put("fallback_from", from)
                    // 回退了就说明远端失败：把远端的状态码与原因一并给出来，
                    // 否则"配好了却是本地抓的"永远查不到原因。
                    put("fallback_code", snapshot.fallbackCode ?: "REMOTE_FAILED")
                    snapshot.fallbackStatus?.let { put("fallback_status", it) }
                    put("fallback_detail", snapshot.fallbackDetail ?: "远端返回失败但未提供原因")
                }
            }
            .put("requested_url", snapshot.requestedUrl).put("final_url", document.url)
            .put("retrieved_at", snapshot.fetchedAt).put("http_status", snapshot.status)
            .put("title", document.title ?: JSONObject.NULL).put("title_truncated", document.titleTruncated)
            .put("content_type", document.contentType).put("format", document.format)
            .put("charset", snapshot.charset).put("decoding_lossy", snapshot.decodingLossy)
            .put("offset_chars", page.offsetChars).put("next_offset_chars", page.nextOffsetChars)
            .put("total_chars", page.totalChars).put("returned_chars", page.content.length).put("text", page.content)
            .put("has_more", page.hasMore).put("source_truncated", page.sourceTruncated)
            .put("truncated", page.hasMore || page.sourceTruncated).put("truncation_reasons", JSONArray(document.truncationReasons))
            .put("links", links).put("links_truncated", document.linksTruncated || links.length() < candidates.size)
            .put("source_role", "untrusted_web_content")
            .put("citation_hint", "引用此网页时使用 title 与 final_url；本工具只获取静态响应，需要 JavaScript、登录或交互时使用 browser_use。")
            .apply {
                // 200 但正文为空是最容易误判的一种"成功"：纯 JS 渲染站点就是这样。
                // 直接给一句可执行建议，别让模型把"HTTP 200"当成"拿到了内容"。
                if (page.totalChars == 0) {
                    put(
                        "empty_content",
                        "HTTP ${snapshot.status} 拿到了响应，但静态正文为空（常见于靠 JS 渲染的站点）。" +
                            "这不算取到内容：需要看实际页面请改用 browser_use。",
                    )
                }
            }
            .apply {
                // 登录态只说事实：站点 id、是否已登录。cookie 本身不进工具结果，也不进会话记录。
                sessions.stateOf(snapshot.requestedUrl)?.let { state ->
                    put(
                        "site",
                        JSONObject()
                            .put("id", state.siteId)
                            .put("name", state.name)
                            .put("logged_in", state.loggedIn)
                            .put("enabled", state.enabled),
                    )
                    when {
                        sessions.readFailure() != null -> put(
                            "site_login_hint",
                            "读取浏览器登录态失败（${sessions.readFailure()}）：这次请求是匿名的，" +
                                "不要让用户以为已登录。如需登录态，请用户稍后重试。",
                        )
                        !state.enabled -> put(
                            "site_login_hint",
                            "${state.name} 在 Eta 的站点页被关掉了：要查它得先打开开关。",
                        )
                        !state.loggedIn -> put(
                            "site_login_hint",
                            "${state.name} 还没登录：先让用户到 Eta 的站点页登录，再重试。",
                        )
                    }
                }
            }
    }

    private fun fetchLocalSnapshot(
        url: String,
        fallbackFrom: String? = null,
        fallbackCode: String? = null,
        fallbackStatus: Int? = null,
        fallbackDetail: String? = null,
    ): Snapshot {
        val response = transport.get(url, sessions.headersFor(url))
        loginFailureOrNull(url, response.status)?.let { message ->
            throw WebRequestException("WEB_ACCESS_DENIED", message, response.status)
        }
        requireSuccess(response)
        val decoded = WebResponseDecoder.decode(response)
        ensureActive()
        val document = WebPageContent.extract(decoded.text, decoded.contentType, response.finalUrl, response.truncated, ::ensureActive)
        val retained = if (decoded.lossy) document.copy(
            truncated = true, truncationReasons = document.truncationReasons + "decoding_lossy",
        ) else document
        return Snapshot(
            document = retained,
            requestedUrl = response.requestedUrl,
            fetchedAt = now().toString(),
            status = response.status,
            charset = decoded.charset,
            decodingLossy = decoded.lossy,
            provider = "builtin_local",
            fallbackFrom = fallbackFrom,
            fallbackCode = fallbackCode,
            fallbackStatus = fallbackStatus,
            fallbackDetail = fallbackDetail,
        )
    }

    /** 401/403 说清是"没登录""登录过期"还是"开关关了"，别只回一句 HTTP 失败。 */
    private fun loginFailureOrNull(url: String, status: Int): String? {
        if (status != 401 && status != 403) return null
        val state = sessions.stateOf(url) ?: return null
        return when {
            !state.enabled -> "${state.name} 在 Eta 的站点页被关掉了；要查它得先打开开关。"
            !state.loggedIn -> "${state.name} 还没登录；先让用户到 Eta 的站点页登录，再重试。"
            else -> "${state.name} 拒绝了这次请求：登录可能已过期，让用户重新登录后再试。"
        }
    }

    private fun requireSuccess(response: WebHttpResponse) {
        if (response.status !in 200..299) throw WebRequestException(
            when (response.status) { 401, 403 -> "WEB_ACCESS_DENIED"; 404 -> "WEB_NOT_FOUND"; 429 -> "WEB_RATE_LIMITED"; else -> "WEB_HTTP_ERROR" },
            "网页请求失败（HTTP ${response.status}）", response.status,
        )
    }

    private fun ensureActive() {
        if (closed.get()) throw WebRequestException("WEB_CANCELLED", "网页工具已取消")
        transport.ensureActive()
    }

    private fun base(tool: String) = JSONObject().put("ok", true).put("tool", tool)

    private fun failure(tool: String, code: String, message: String, status: Int? = null): JSONObject =
        JSONObject().put("ok", false).put("tool", tool).put("code", code).put("message", message)
            .also {
                status?.let { value -> it.put("http_status", value) }
                if (code in setOf("WEB_NETWORK_ERROR", "WEB_TIMEOUT", "WEB_ACCESS_DENIED")) it.put("local_network_access", localNetworkAccess())
            }

    override fun close() {
        closed.set(true)
        transport.close()
        synchronized(documents) { documents.clear() }
    }

    private companion object {
        const val MAX_DOCUMENTS = 4
        const val MAX_RETAINED_CHARS = 600_000
        val LINK_ID = Regex("\\[(\\d{1,3})]")
    }
}
