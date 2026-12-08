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

        // 需要 token 的站点：从页面取一次并缓存。headers/url/body 里的 ${token} 都靠它。
        val referencesToken = listOf(
            operation.request.url,
            operation.request.body.orEmpty(),
            operation.request.signSource,
            operation.request.headers.values.joinToString(" "),
        ).any { it.contains("\${token}") }
        if (referencesToken) {
            if (operation.request.tokenSource.isBlank()) {
                // 引用了 ${token} 却没配 token_source：模板会把它替换成空串，
                // 请求照发、站点报个看不懂的错。这种必须当场说清楚。
                tokenFailure = "定义里用了 \${token}，但没写 token_source，没法从页面取 token"
            } else {
                resolveToken(operation, values)?.let { values["token"] = it }
            }
        }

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
        if (operation.request.mode == "action") {
            return runActionSteps(operation, values)
        }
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
    ): Result<PagePayload> {
        // 网络抖动重试一次：WEB_TIMEOUT / WEB_NETWORK_ERROR 是瞬时的，
        // 一次失败就报错会让"偶尔打不开"变成"这个站点不能用"。
        // 只重试这两类，HTTP 4xx/5xx 和参数错误重试没有意义。
        fun once(): Result<PagePayload> = runCatching {
            val response = transport().request(
                rawUrl = url,
                method = operation.request.method,
                headers = headersFor(operation, values) + extraHeaders,
                body = encodeBody(operation, body, values),
                contentType = effectiveContentType(operation),
            )
            PagePayload(response.status, response.bytes.toString(Charsets.UTF_8))
        }
        val first = once()
        val error = first.exceptionOrNull()
        val retriable = error is WebRequestException &&
            error.code in setOf("WEB_TIMEOUT", "WEB_NETWORK_ERROR")
        if (!retriable) return first
        io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_fetch_retry") {
            "站点请求失败，重试一次：${operation.siteId}/${operation.name} -> ${error?.code}"
        }
        val second = once()
        if (second.isFailure) {
            // 两次都失败：把"已重试过"写进错误信息，免得用户以为是单次抖动。
            val reason = second.exceptionOrNull()?.message ?: "未知原因"
            return Result.failure(
                WebRequestException(
                    (second.exceptionOrNull() as? WebRequestException)?.code ?: "SITE_REQUEST_FAILED",
                    "$reason（已自动重试 1 次）",
                ),
            )
        }
        return second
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
     * `mode=action`：按 steps 顺序在站点页面里点、填、等、读。
     *
     * 返回每一步的结果，任何一步失败就停下并说清是第几步——写操作最怕"点了一半不知道到哪了"。
     * `read` 步的正文会作为 data/preview 给模型看，方便确认操作结果。
     */
    private fun runActionSteps(
        operation: SiteOperation,
        values: Map<String, String>,
    ): JSONObject {
        val steps = operation.request.steps
        if (steps.isEmpty()) {
            return failure(operation, "SITE_STEP_MISSING", "mode=action 需要在 request.steps 里写操作步骤")
        }
        val session = runCatching { browser() }.getOrNull()
            ?: return failure(operation, "BROWSER_UNAVAILABLE", "浏览器还没准备好，稍后重试")
        val performed = JSONArray()
        var readContent = ""

        // page 自动导航：action 的语义是"在这个页面上操作"，第一步先过去。
        // 之前要求调用方手写 {do:"navigate"}，但 template 示例里没写，照着配就必失败。
        val pageUrl = Template.apply(operation.request.page, values).trim()
        val hasExplicitNavigate = steps.any { it.optString("do").equals("navigate", ignoreCase = true) }
        if (pageUrl.startsWith("https://") && !hasExplicitNavigate) {
            val navStep = JSONObject().put("do", "navigate").put("url", pageUrl)
            val navResult = runCatching { session.runStep(context, navStep, userInitiated = false) }
                .getOrElse { error ->
                    return failure(
                        operation,
                        "SITE_STEP_FAILED",
                        "打开页面失败（${pageUrl.take(120)}）：${error.message ?: error.javaClass.simpleName}",
                    ).put("failed_step", 0)
                }
            val navPayload = runCatching { JSONObject(navResult.content) }.getOrNull()
            if (navPayload != null && !navPayload.optBoolean("ok", true)) {
                return failure(
                    operation,
                    "SITE_STEP_FAILED",
                    "打开页面失败（${pageUrl.take(120)}）：${navPayload.optString("message")}",
                ).put("failed_step", 0)
            }
            performed.put(JSONObject().put("step", 0).put("do", "navigate").put("ok", true))
        }

        steps.forEachIndexed { index, raw ->
            // 每步的参数都可以引用 ${keyword} 这类模板。
            val step = JSONObject()
            raw.keys().forEach { key ->
                step.put(key, Template.apply(raw.optString(key), values))
            }
            val action = step.optString("do").ifBlank {
                return failure(operation, "SITE_STEP_INVALID", "第 ${index + 1} 步缺 do")
            }
            // userInitiated 的意思是"用户亲自点的"，和 writes 无关。
            // 站点操作永远是 agent 发起的，所以传 false：用户正在接管浏览器时就应该让路，
            // 而不是因为它是写操作反而获得更高权限。
            val result = runCatching { session.runStep(context, step, userInitiated = false) }
                .getOrElse { error ->
                    return failure(
                        operation,
                        "SITE_STEP_FAILED",
                        "第 ${index + 1} 步（$action）失败：${error.message ?: error.javaClass.simpleName}",
                    ).put("failed_step", index + 1)
                }
            // 浏览器返回的不是 JSON 时不能当成功：那说明这一步的结果完全不可信。
            val payload = runCatching { JSONObject(result.content) }.getOrElse { error ->
                val reason = error.message ?: "无法解析"
                return failure(
                    operation,
                    "SITE_STEP_FAILED",
                    "第 ${index + 1} 步（$action）返回的不是 JSON：$reason；" +
                        "原始内容片段：${result.content.take(200)}",
                ).put("failed_step", index + 1)
            }
            if (!payload.optBoolean("ok", true)) {
                return failure(
                    operation,
                    "SITE_STEP_FAILED",
                    "第 ${index + 1} 步（$action）失败：${payload.optString("message")}",
                ).put("failed_step", index + 1)
                    .put("step_code", payload.optString("code"))
            }
            if (action == "read" || action == "get_text" || action == "get_readable") {
                // 浏览器 get_text / get_readable 返回的字段名是 text，不是 content。
                // 读错名字不会报错，只会静默拿到空串——这一步差点又踩同一个坑。
                readContent = payload.optString("text")
                    .ifEmpty { payload.optString("content") }
            }
            performed.put(JSONObject().put("step", index + 1).put("do", action).put("ok", true))
        }
        val envelope = JSONObject()
            .put("ok", true)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("mode", "action")
            .put("steps_done", performed.length())
            .put("steps", performed)
            .put(
                "model_text",
                resolveValue(operation.modelText, null, values + mapOf("count" to "0", "status" to "ok")),
            )
        envelope.put("data", if (readContent.isEmpty()) JSONObject.NULL else readContent.take(6_000))
        envelope.put("preview", readContent.take(PREVIEW_CHARS))
        envelope.put("preview_chars", readContent.length)
        return envelope
    }

    /**
     * 自动翻页：按 `pagination` 声明的页码参数与停止条件连续取若干页，合并成一个数组。
     *
     * 没有这项时调用方只能手动传 page，"一次取满 50 条"写不出来。
     * 取到的页数与是否提前停止都会体现在返回的 `pages_fetched` 里，不静默。
     */
    private fun collectPages(
        operation: SiteOperation,
        values: Map<String, String>,
        firstItems: Any?,
        firstParsed: Any?,
        pagination: JSONObject,
        extractPath: String,
    ): Any? {
        if (firstItems !is JSONArray) return firstItems
        val param = pagination.optString("param", "page").ifBlank { "page" }
        val start = pagination.optInt("start", 1)
        val maxPages = pagination.optInt("max_pages", 5).coerceIn(1, 20)
        val until = pagination.optString("until", "")

        // 页码参数必须真的被用到，否则每页请求完全相同，翻页只会重复同一批数据。
        val paramUsed = operation.request.url.contains("{$param}") ||
            operation.request.url.contains("\${$param}") ||
            operation.request.query.values.any { it.contains("\${$param}") } ||
            operation.request.body.orEmpty().contains("\${$param}")
        if (!paramUsed) {
            paginationStop = "pagination.param「$param」没在 url/query/body 里被引用，" +
                "每页会请求同一份数据，已只取第 1 页；请把 query 里写成 \"${'$'}{$param}\""
            return firstItems
        }

        val merged = JSONArray()
        for (index in 0 until firstItems.length()) merged.put(firstItems.opt(index))
        paginationPages = 1
        if (shouldStopPaging(firstItems, firstParsed, until)) return merged

        var page = start + 1
        var fetched = 1
        while (fetched < maxPages) {
            val pageValues = values + mapOf(param to page.toString())
            val url = buildUrl(operation, pageValues, emptyMap())
            val body = operation.request.body?.let { Template.apply(it, pageValues) }
            val response = when (operation.request.mode) {
                "page" -> fetchInPage(operation, url, body)
                else -> fetchDirect(operation, url, body, emptyMap(), pageValues)
            }
            // 每个 break 都要留下原因：静默停止会让"怎么只有 20 条"变成无解之谜。
            // break 不能写在 lambda 里，先判 Result 再跳出循环。
            if (response.isFailure) {
                val error = response.exceptionOrNull()
                paginationStop = "第 $page 页请求失败：${error?.message ?: error?.javaClass?.simpleName ?: "未知原因"}"
                break
            }
            val payload = response.getOrThrow()
            if (payload.status !in 200..299) {
                paginationStop = "第 $page 页返回 HTTP ${payload.status}"
                break
            }
            if (payload.text.isBlank()) {
                paginationStop = "第 $page 页内容为空"
                break
            }
            val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
                ?: runCatching { JSONArray(payload.text) }.getOrNull()
            if (parsed == null) {
                paginationStop = "第 $page 页返回不是 JSON（可能是风控页）"
                break
            }
            val pageItems = if (extractPath.isNotBlank()) JsonPath.select(parsed, extractPath) else parsed
            if (pageItems !is JSONArray) {
                paginationStop = "第 $page 页按 extract「$extractPath」取到的不是数组"
                break
            }
            if (pageItems.length() == 0) {
                paginationStop = "第 $page 页没有更多数据（正常结束）"
                break
            }
            for (index in 0 until pageItems.length()) merged.put(pageItems.opt(index))
            fetched += 1
            paginationPages = fetched
            if (shouldStopPaging(pageItems, parsed, until)) break
            page += 1
        }
        return merged
    }

    /**
     * 停止条件。
     *
     * 三种写法：
     * - 不写 until：当前页为空就停；
     * - `$.data.has_more=false`：在整条响应上取字段，等于右侧值就停；
     * - `$.data.end`：取到空 / false / 0 就停。
     *
     * 条件作用在**整条响应**上，因为 `has_more` 这类字段通常和列表平级。
     */
    private fun shouldStopPaging(items: JSONArray, parsed: Any?, until: String): Boolean {
        if (items.length() == 0) return true
        if (until.isBlank()) return false
        val parts = until.split('=', limit = 2)
        val path = parts[0].trim()
        val value = JsonPath.select(parsed, path)
        if (value == null) {
            // 条件取不到值：不是"继续翻页"，而是"这个条件写错了"。
            // 静默返回 false 会让人以为 until 生效了，其实只是翻到 max_pages 才停。
            if (untilWarning == null) {
                untilWarning = "until 条件「$path」在返回里取不到值，已忽略；" +
                    "检查路径是否正确（数组长度用 .length）"
            }
            return false
        }
        val actual = scalarToString(value)
        return if (parts.size == 2) {
            actual.equals(parts[1].trim(), ignoreCase = true)
        } else {
            actual.isEmpty() || actual.equals("false", ignoreCase = true) || actual == "0"
        }
    }

    /**
     * 风控/验证码特征。命中就把画面交给用户，而不是让 agent 反复撞。
     *
     * 只认足够具体的词，避免把正常页面里出现"验证"二字误判成验证码。
     */
    private fun captchaMarker(text: String): String? {
        if (text.isBlank()) return null
        val lower = text.lowercase()
        return CAPTCHA_MARKERS.firstOrNull { lower.contains(it) }
    }

    /**
     * 从站点页面提取 token 并缓存。
     *
     * 浏览器 cookie 里往往没有鉴权 token（GitHub、Twitter 都是这样），
     * 真正认的是 Authorization 头。这里在站点页面里执行定义给的 JS 表达式，
     * 取到的值按站点缓存，同一次运行内不重复开页面。
     */
    private fun resolveToken(operation: SiteOperation, values: Map<String, String>): String? {
        val siteId = operation.siteId
        tokenCache[siteId]?.let { return it.takeIf { value -> value.isNotEmpty() } }
        val expression = operation.request.tokenSource.trim()
        if (expression.isEmpty()) {
            // 走到这里说明调用方已经判定"需要 token"，却没配 token_source——定义写漏了。
            tokenFailure = "站点定义没写 token_source，无法提取 token"
            return null
        }
        val session = runCatching { browser() }.getOrElse { error ->
            tokenFailure = "浏览器不可用，取不到 token：${error.message ?: error.javaClass.simpleName}"
            return null
        } ?: run {
            tokenFailure = "浏览器还没准备好，取不到 token"
            return null
        }
        // 取 token 必须有个真实页面。page 为空时退回 url 的 origin，
        // 否则会拿着空地址去导航，最后又是一句"取不到"。
        val pageUrl = operation.request.page.ifBlank {
            runCatching {
                val resolved = Template.apply(operation.request.url, values)
                val uri = java.net.URI(resolved)
                "${uri.scheme}://${uri.host}"
            }.getOrNull().orEmpty()
        }
        if (!pageUrl.startsWith("https://") && !pageUrl.startsWith("http://")) {
            tokenFailure = "取 token 需要一个可打开的站点页面：请给站点定义 request.page 或 login.url"
            return null
        }
        val result = runCatching {
            session.evaluateInSitePage(
                context = context,
                pageUrl = pageUrl,
                expression = expression,
                // 强制导航：不能相信 currentUrl 这个状态字符串，页面可能已经变成 about:blank。
                forceNavigate = true,
            )
        }.getOrElse { error ->
            tokenFailure = "执行 token 表达式抛异常：${error.message ?: error.javaClass.simpleName}"
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_token_failed") {
                "取 token 抛异常：$siteId -> ${error.javaClass.simpleName}: ${error.message}"
            }
            return null
        }
        val payload = runCatching { JSONObject(result.content) }.getOrElse { error ->
            tokenFailure = "浏览器返回的不是 JSON，取不到 token：${error.message}"
            return null
        }
        if (!payload.optBoolean("ok", false)) {
            val code = payload.optString("code")
            val message = payload.optString("message").take(200)
            tokenFailure = if (code.isBlank()) {
                "取 token 失败：$message"
            } else {
                "取 token 失败[$code]：$message"
            }
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_token_failed") {
                "取 token 失败：$siteId -> $code ${message.take(120)}"
            }
            return null
        }
        val token = payload.optString("value").trim()
        if (token.isEmpty()) {
            // 表达式跑通了但结果是空的：常见于还没登录，或选择器/键名写错。
            tokenFailure = "token 表达式返回空值（是不是还没登录，或键名写错了？）"
            return null
        }
        tokenCache[siteId] = token
        return token
    }

    /**
     * 请求体编码。`body_format: form` 时把 JSON 对象转成 `a=1&b=2`。
     *
     * 很多站点（尤其是登录、点赞、收藏这类写操作）只认表单提交，
     * 之前只能发 JSON，写操作基本覆盖不了。
     */
    private fun encodeBody(operation: SiteOperation, body: String?, values: Map<String, String>): ByteArray? {
        if (body == null) return null
        if (operation.request.bodyFormat != "form") return body.toByteArray()
        val json = runCatching { JSONObject(body) }.getOrElse { error ->
            // 声明了 form 但 body 不是 JSON：原样发出去，但必须说一声，
            // 否则用户只会看到站点报"格式错误"而不知道为什么。
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_body_form_fallback") {
                "body_format=form 但 body 不是 JSON 对象，已按原文发送：${error.message}"
            }
            return body.toByteArray()
        }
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
        // 没在 headers 里显式写 token 时，按定义给的位置补一个。
        val extra = buildMap {
            val token = values["token"].orEmpty()
            if (token.isNotEmpty()) {
                val header = operation.request.tokenHeader.ifBlank { "Authorization" }
                if (custom.keys.none { it.equals(header, ignoreCase = true) }) {
                    put(header, operation.request.tokenPrefix + token)
                }
            }
        }
        return base + extra + custom
    }

    private fun mapResult(
        operation: SiteOperation,
        payload: PagePayload,
        values: Map<String, String>,
    ): JSONObject {
        if (payload.status !in 200..299) {
            // 先认风控页：这类页面直接交给用户过验证，比让 agent 反复重试有用得多。
            captchaMarker(payload.text)?.let { marker ->
                return failure(
                    operation,
                    "SITE_CAPTCHA",
                    "站点返回了验证/风控页面（命中「$marker」），不是接口数据",
                ).put("http_status", payload.status)
                    .put("body_preview", payload.text.take(400))
                    .put("needs_user", true)
            }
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
            ?: run {
                captchaMarker(payload.text)?.let { marker ->
                    return failure(
                        operation,
                        "SITE_CAPTCHA",
                        "站点返回了验证/风控页面（命中「$marker」），不是接口数据",
                    ).put("http_status", payload.status)
                        .put("body_preview", payload.text.take(400))
                        .put("needs_user", true)
                }
                return failure(
                    operation,
                    "SITE_NOT_JSON",
                    "站点返回的不是 JSON（可能是登录页、风控页或接口已改版）",
                ).put("http_status", payload.status)
                    .put("body_preview", payload.text.take(400))
            }
        // extract 也套模板：这样 `$.data.list[0:${limit}]` 能真正按参数截断，
        // 否则定义里声明 limit 只是个摆设。
        val extractPath = Template.apply(operation.extract, values)
        // extract 支持多个路径（逗号分隔）：一次取多个字段拼成对象，比只取一个数组灵活。
        var items = if (extractPath.isNotBlank()) {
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
        // 配了 pagination 就自动翻页，把后续页的结果并进来。
        operation.pagination?.let { pagination ->
            items = collectPages(operation, values, items, parsed, pagination, extractPath)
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
                // model_text 也要能引用返回字段：`共 ${count} 条，第一个是 $.data.list[0].title`。
                // 只引用参数的话，摘要里永远看不到具体数据，只能靠 card。
                resolveValue(
                    operation.modelText,
                    items,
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
        if (paginationPages > 1) {
            envelope.put("pages_fetched", paginationPages)
        }
        // 不静默：token 取不到、翻页提前停止，都要在返回里说清楚。
        // 否则模型只会看到一个 401/403 或者"怎么只有这么几条"，根本无从排查。
        tokenFailure?.let { reason ->
            envelope.put("token_missing", true)
                .put("token_note", "$reason；这次请求没有带上 token，站点多半会返回 401/403")
        }
        paginationStop?.let { reason -> envelope.put("pagination_stop", reason) }
        untilWarning?.let { reason -> envelope.put("until_warning", reason) }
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
            // 卡片可声明 image_budget_mb；不写就用默认的 24MB。
            val budgetMb = card.optDouble("image_budget_mb", 0.0)
            val budgetTotal = if (budgetMb > 0.0) {
                (budgetMb * 1024 * 1024).toLong()
            } else {
                IMAGE_BUDGET_BYTES
            }
            var budgetLeft = budgetTotal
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
                // 用本次实际预算算，而不是常量：卡片可以覆盖 image_budget_mb。
                val usedMb = (budgetTotal - budgetLeft) / (1024 * 1024.0)
                output.put(
                    "image_note",
                    "共 ${rendered.length()} 条，${downloadedImages} 条带本地高清图；" +
                        "其余 $missingImage 条没有图（接口未提供，或超出预算）。" +
                        "预算按原分辨率计，已用 ${"%.1f".format(usedMb)}MB；" +
                        "需要更多可以在 card 里设 image_budget_mb。",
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
        // pixiv 有两层缩略：
        // 1) `/c/250x250_80_a2/` 这段路径前缀 —— 去掉即可；
        // 2) 文件名结尾 `_square1200.jpg` / `_custom1200.jpg` —— 这是居中裁成正方形的版本，
        //    光去前缀拿到的仍是 1:1 裁切图（实测 1200x1200），必须换成 `_master1200`
        //    才是完整比例（实测 818x1200）。
        if ("pximg.net" in url) {
            val stripped = url.replace(Regex("/c/\\d+x\\d+_\\d+_[a-z0-9]+/"), "/")
            return stripped.replace(
                Regex("_(?:square|custom)\\d+\\.(jpg|jpeg|png|webp)$", RegexOption.IGNORE_CASE),
                "_master1200.$1",
            )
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
        "SITE_STEP_MISSING" -> "mode=action 要在 request.steps 里写步骤，例如 [{&quot;do&quot;:&quot;click&quot;,&quot;selector&quot;:&quot;#like&quot;}]"
        "SITE_STEP_INVALID" -> "每步都要有 do；可用的动作：click / type / wait_for_selector / get_text / get_readable"
        "SITE_STEP_FAILED" -> "看 failed_step 是第几步；选择器可能变了，或页面还没加载完（加一步 wait_for_selector）"
        "SITE_CAPTCHA" ->
            "这是验证/风控页，不是接口数据。调用 present_to_user 把当前浏览器画面交给用户，" +
                "等用户过完验证再重试；不要反复重试，会加重风控"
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

    /** until 条件失效的原因；非空时写进返回结果，不静默。 */
    @Volatile
    private var untilWarning: String? = null

    /** token 取不到的原因；非空时写进返回结果，不静默。 */
    @Volatile
    private var tokenFailure: String? = null

    /** 自动翻页提前停止的原因；非空时写进返回结果，不静默。 */
    @Volatile
    private var paginationStop: String? = null

    /** 本次运行实际翻了几页；写进返回结果，不静默。 */
    @Volatile
    private var paginationPages: Int = 0

    /** 每个站点的 token 缓存；同一次运行内复用，避免每发一个请求就开一次页面。 */
    private val tokenCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private companion object {
        /**
         * 嵌在文本里的 JSON 路径：`$.a.b`、`$.a[0]`、`$.a[*]`。
         *
         * 用"点号开头、到空白或标点为止"的宽松匹配，因为卡片模板里它常和中文混排。
         */
        val PATH_MARKER = Regex("""\$\.[A-Za-z0-9_\-]+(?:\.[A-Za-z0-9_\-]+|\[[^\]]{1,20}\])*""")

        const val PREVIEW_CHARS = 2_000

        /** 风控/验证码页的强特征；命中即判定"需要用户本人接管"。 */
        val CAPTCHA_MARKERS = listOf(
            "captcha",
            "verify-center",
            "verify_center",
            "geetest",
            "slider",
            "challenge-platform",
            "cf-challenge",
            "安全验证",
            "验证码",
            "人机验证",
            "滑块验证",
            "请完成验证",
        )

        const val MAX_CARD_ITEMS = 20

        /**
         * 卡片图片下载额度。
         *
         * 原来固定 8 张：B站返回 20 条、Pixiv 60 条，第 9 条起全是 image_remote_only，
         * 会话不渲染外链图，卡片里大半没图。改成按"总字节预算"控制而不是按张数——
         * 缩略图（B站 @480w 约 12KB）能下很多张，原图（几百 KB）会早早触顶。
         */
        const val MAX_DOWNLOADED_IMAGES = MAX_CARD_ITEMS

        /**
         * 默认图片总预算。
         *
         * 宁可多占一点存储，也不降画质：pixiv 原图约 187KB~800KB，
         * 20 条约 4~16MB，6MB 会砍掉一半。24MB 让整页条目基本都能带原图。
         * 卡片里可以用 `image_budget_mb` 单独调，说明里也会写清楚实际值。
         */
        const val IMAGE_BUDGET_BYTES = 24L * 1024 * 1024
    }
}

internal class SiteOperationException(val code: String, message: String) : RuntimeException(message)