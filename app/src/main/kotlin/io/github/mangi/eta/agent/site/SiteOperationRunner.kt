package io.github.mangi.eta.agent.site

import io.github.mangi.eta.data.repository.SiteAuthHealthRepository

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
    /**
     * 本次运行读一次的站点目录。
     *
     * 以前 [headersFor] 每次请求都调一次 `SiteCatalog.all(context)`——那会重新读所有站点文件
     * 和每个站点的密钥文件；翻页 5 页就是 6 遍。放到实例级缓存里，一次运行只读一次。
     */
    private val sites: List<SiteDefinition> by lazy { SiteCatalog.all(context) }

    fun run(
        operation: SiteOperation,
        args: JSONObject,
        dryRun: Boolean = false,
        trace: Boolean = false,
    ): JSONObject = try {
        if (dryRun) runDryInternal(operation, args) else runInternal(operation, args, trace)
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

    private fun runInternal(operation: SiteOperation, args: JSONObject, trace: Boolean = false): JSONObject {
        if (!SiteSettingsRepository.isEnabled(context, operation.siteId)) {
            return failure(operation, "SITE_DISABLED", "${operation.siteId} 在站点页被关掉了，先打开开关")
        }
        currentSiteId = operation.siteId
        // 这些是"本次调用"的诊断量，实例可能被复用，先清空，避免上一次的残留串到这一次。
        tokenFailure = null
        paginationStop = null
        untilWarning = null
        paginationPages = 0
        // 这两个同样是"本次调用"的诊断量：runner 是长生命周期单例，不清零会串到下一个操作。
        rateLimitNote = null
        captureHeaderFailure = null
        // 先按 schema 校验：声明了 type/minimum/maximum 就要真的执行，
        // 否则 limit:"abc" 或超上限都能发出去，站点那边只会给个看不懂的错。
        SiteArguments.validate(operation, args)?.let { problem ->
            return failure(operation, "SITE_ARGS_INVALID", problem)
        }
        // 作用域一次性铺平：参数 + 参数别名 + 密钥 + 已捕获/登录态。
        val site = sites.firstOrNull { it.id == operation.siteId }
        val values = buildScope(operation, args, site)

        // 需要页面 token 的站点（GitHub 这类）：先取一次并缓存。
        val tokenTemplates = listOf(
            operation.request.url,
            operation.request.body.orEmpty(),
            operation.request.signSource,
            operation.request.signExpr,
            operation.request.headers.values.joinToString(" "),
        )
        // 裸 ${token} 才需要 token_source；${v.token} 是"登录后由 auth.outputs 提供"的，不能混为一谈。
        val needsBareToken = tokenTemplates.any { it.contains("\${token}") }
        val needsCapturedToken = tokenTemplates.any { it.contains("\${v.token}") }

        if (needsBareToken) {
            if (operation.request.tokenSource.isBlank()) {
                // 引用了 ${token} 却没配 token_source：模板会替换成空串，必须当场说清。
                return failure(
                    operation,
                    "SITE_TOKEN_MISSING",
                    "定义里用了 \${token}，但没写 token_source，没法从页面取 token",
                    "token",
                )
            }
            val token = resolveToken(operation, values)
            if (token.isNullOrEmpty()) {
                return failure(
                    operation,
                    "SITE_TOKEN_MISSING",
                    tokenFailure ?: "token_source 执行了但没拿到值",
                    "token",
                )
            }
            values["token"] = token
            values["v.token"] = token
        }

        // 站点级登录：没有有效缓存就先登录一次，登录返回的 outputs 会写进 v.*。
        ensureAuth(operation, site, values)

        // 登录之后才检查 ${v.token}：它本来就该由 auth.outputs 提供，之前在这里提前判空是错的。
        // 多步流程里 v.token 可能由第 1 步的 outputs 产出，不能在这里提前判空；
        // 单请求没有后续步骤，才在这里给出明确的"登录没拿到 token"。
        if (needsCapturedToken && operation.request.flow.isEmpty() && values["v.token"].isNullOrEmpty()) {
            val authOutputs = site?.auth?.optJSONObject("outputs")
            return failure(
                operation,
                "SITE_TOKEN_MISSING",
                if (authOutputs != null) {
                    "auth 执行完没有拿到 token：检查 auth.outputs 的路径（当前是 $authOutputs）"
                } else {
                    "定义用了 \${v.token}，但没有 auth、也没有捕获到 token：补 auth.outputs 或用 headers 直接写 \${secret.x}"
                },
                "token",
            )
        }

        if (operation.request.mode == "action") {
            return runActionSteps(operation, values)
        }

        val traceSink: MutableList<JSONObject>? = if (trace) mutableListOf() else null
        val executed: kotlin.Result<PagePayload> = if (operation.request.flow.isNotEmpty()) {
            runFlow(operation, site, values, traceSink)
        } else {
            val condition = operation.request.ifExpr.trim()
            when {
                operation.request.foreach.isNotBlank() &&
                    !Template.apply(operation.request.foreach, values).trim().startsWith("arg:") ->
                    kotlin.Result.failure(
                        SiteOperationException(
                            "SITE_FOREACH_NO_FLOW",
                            "foreach 用 $.路径 时需要上一步的响应，只能写在 flow 的步骤里；" +
                                "单请求操作请改成两步，或把 foreach 写成 arg:名字 从调用参数取数组",
                        ),
                    )
                condition.isNotEmpty() && !conditionHolds(condition, values) -> kotlin.Result.failure(
                    SiteOperationException(
                        "SITE_SKIPPED",
                        "条件不成立，本次没有发请求：if「$condition」",
                    ),
                )
                operation.request.foreach.isNotBlank() -> runForeach(
                    operation,
                    site,
                    stepFromRequest(operation.request),
                    values,
                    operation.request.mode,
                    operation.request.foreach,
                    null,
                    traceSink,
                )
                else -> performStep(
                    operation,
                    site,
                    stepFromRequest(operation.request),
                    values,
                    operation.request.mode,
                    trace = traceSink,
                )
            }
        }
        return executed.fold(
            onSuccess = { payload ->
                val mapped = mapResult(operation, payload, values).apply {
                    traceSink?.let { put("trace", JSONArray(it)) }
                }
                // 真正拿到数据：说明登录态有效，清掉"可能已过期"的标记。
                if (mapped.optBoolean("ok", false)) {
                    SiteAuthHealthRepository.markHealthy(context, operation.siteId)
                }
                mapped
            },
            onFailure = { error ->
                val code = when (error) {
                    is SiteOperationException -> error.code
                    is WebRequestException -> error.code
                    else -> "SITE_REQUEST_FAILED"
                }
                // 被要求重新登录：记下来，界面据此把"已登录"改成"未登录"，别让用户以为还有效。
                if (code in AUTH_FAILURE_CODES) {
                    SiteAuthHealthRepository.markExpired(context, operation.siteId)
                }
                failure(
                    operation,
                    code,
                    error.message ?: "站点请求失败",
                    (error as? SiteOperationException)?.stage
                        ?: stageForCode(code)
                        ?: "request",
                )
            },
        )
    }

    /**
     * dry_run：只拼请求、不发网络，把每一步"最终会发出去的 URL / 头 / body"摊给调用方看。
     *
     * 用途：调签名、调路径、调模板时不用真跑一次。不发请求 → 也不需要站点开启、不执行 auth/token，
     * 所以 ${v.x}（要靠上一步响应或登录态）用一个占位符代替，并在 note 里说明。
     */
    private fun runDryInternal(operation: SiteOperation, args: JSONObject): JSONObject {
        SiteArguments.validate(operation, args)?.let { problem ->
            return failure(operation, "SITE_ARGS_INVALID", problem)
        }
        val site = sites.firstOrNull { it.id == operation.siteId }
        val values = buildScope(operation, args, site)
        val steps = operation.request.flow.ifEmpty { listOf(stepFromRequest(operation.request)) }

        // 预置占位：outputs/auth 的变量在 dry-run 里拿不到真实值，但不能因此误报"缺变量"。
        val placeholder = "<dry-run 未执行>"
        fun seed(obj: JSONObject?) {
            obj?.keys()?.forEach { key ->
                if (!values.containsKey(key)) values[key] = placeholder
                values["v.$key"] = placeholder
            }
        }
        seed(site?.auth?.optJSONObject("outputs"))
        seed(site?.auth?.optJSONObject("capture"))
        steps.forEach { step -> seed(step.optJSONObject("outputs") ?: step.optJSONObject("capture")) }

        val requests = JSONArray()
        // 先把 auth 也拼一遍：dry_run 不执行登录，但能让调用方看到"登录请求长什么样"，
        // 以及密钥缺失时到底缺哪个——不用真跑一次才发现卡在 auth。
        site?.auth?.let { authStep ->
            prepareStep(operation, site, authStep, values, inheritQuery = false).fold(
                onSuccess = { prepared ->
                    requests.put(
                        JSONObject()
                            .put("step", 0)
                            .put("id", authStep.optString("id").ifBlank { "auth" })
                            .put("auth", true)
                            .put("method", prepared.method)
                            .put("url", prepared.url)
                            .put("content_type", prepared.contentType)
                            .put("headers", maskHeaders(prepared.headers))
                            .put("body", prepared.body?.let { maskText(it) } ?: JSONObject.NULL),
                    )
                },
                onFailure = { error ->
                    requests.put(
                        JSONObject()
                            .put("step", 0)
                            .put("id", authStep.optString("id").ifBlank { "auth" })
                            .put("auth", true)
                            .put("error", error.message ?: error.javaClass.simpleName),
                    )
                },
            )
        }
        steps.forEachIndexed { index, step ->
            val prepared = prepareStep(operation, site, step, values).getOrElse { error ->
                val code = (error as? SiteOperationException)?.code ?: "SITE_DRY_RUN_FAILED"
                return failure(
                    operation,
                    code,
                    "第 ${index + 1} 步拼请求失败：${error.message ?: error.javaClass.simpleName}",
                )
            }
            requests.put(
                JSONObject()
                    .put("step", index + 1)
                    .put("id", step.optString("id"))
                    .put("method", prepared.method)
                    .put("url", prepared.url)
                    .put("content_type", prepared.contentType)
                    .put("headers", maskHeaders(prepared.headers))
                    .put("body", prepared.body?.let { maskText(it) } ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_test")
            .put("dry_run", true)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("requests", requests)
            .put(
                "note",
                "dry_run 只拼请求、不发网络，也不执行 auth/token；v.* 是占位符。" +
                    "auth 也会列出来（step=0，auth=true）：拼不出时会带 error，说明缺什么。" +
                    "确认 URL/签名/body 无误后去掉 dry_run 真跑一次。",
            )
    }

    // ---- 通用执行器 ----

    /** 把所有可用变量铺平成一张表。命名空间：`${p.x}` 参数、`${secret.x}` 密钥、`${v.x}` 捕获/派生。 */
    private fun buildScope(
        operation: SiteOperation,
        args: JSONObject,
        site: SiteDefinition?,
    ): MutableMap<String, String> {
        val values = SiteArguments.resolve(operation, args)
        values.keys.toList().forEach { key -> values["p.$key"] = values[key].orEmpty() }
        site?.secrets?.forEach { (key, value) -> values["secret.$key"] = value }
        val (captured, _) = SiteRuntimeStore.loadState(context, operation.siteId)
        captured.forEach { (key, value) ->
            // 裸名只在调用方没同名参数时才用，避免把参数悄悄顶掉。
            if (!values.containsKey(key)) values[key] = value
            values["v.$key"] = value
        }
        return values
    }

    /** 把 request 拍平成"步骤"，单请求与 flow 步骤共用同一套执行逻辑。 */
    private fun stepFromRequest(request: SiteRequest): JSONObject = JSONObject().apply {
        put("method", request.method)
        put("url", request.url)
        put("query", JSONObject().also { obj -> request.query.forEach { (k, v) -> obj.put(k, v) } })
        request.body?.let { put("body", it) }
        put("content_type", request.contentType)
        put("body_format", request.bodyFormat)
        put("sign", request.sign)
        put("sign_source", request.signSource)
        put("sign_target", request.signTarget)
        put("sign_secret", request.signSecret)
        put("sign_expr", request.signExpr)
        put("sign_inputs", JSONObject().also { obj -> request.signInputs.forEach { (k, v) -> obj.put(k, v) } })
        request.signOptions?.let { put("sign_options", it) }
        put("headers", JSONObject().also { obj -> request.headers.forEach { (k, v) -> obj.put(k, v) } })
        request.capture?.let { put("outputs", it) }
        request.html?.let { put("html", it) }
        request.upload?.let { put("upload", it) }
        if (request.command.isNotEmpty()) put("command", request.command)
        // 单请求也要能声明期望状态码与成功判据：以前只有 flow 步骤认这两个字段，
        // 写在 request 里既不生效也不报错——典型的静默失败。
        request.expectedStatus?.let { put("expected_status", it) }
        if (request.successCriteria.isNotEmpty()) put("successCriteria", request.successCriteria)
        put("retry", request.retry)
        put("timeout_ms", request.timeoutMs)
        if (request.ifExpr.isNotBlank()) put("if", request.ifExpr)
        if (request.foreach.isNotBlank()) put("foreach", request.foreach)
        put("as", request.foreachAs)
        if (request.captureHeaders.isNotEmpty()) {
            put("capture_headers", JSONObject().also { obj -> request.captureHeaders.forEach { (k, v) -> obj.put(k, v) } })
        }
    }

    /** 每步重新算派生量：时间戳、随机串、方法、路径、query 串、body。 */
    private fun applyDerived(
        operation: SiteOperation,
        step: JSONObject,
        values: MutableMap<String, String>,
        inheritQuery: Boolean,
    ) {
        val nowMs = System.currentTimeMillis()
        values["ts_ms"] = nowMs.toString()
        // ts 单位可配：多数站点要秒，个别要毫秒。默认秒，显式写 ts_unit=ms 才用毫秒。
        values["ts"] = if (signOptionsOf(operation, step).optString("ts_unit") == "ms") {
            nowMs.toString()
        } else {
            (nowMs / 1000).toString()
        }
        values["uuid"] = java.util.UUID.randomUUID().toString()
        val nonceLength = signOptionsOf(operation, step).optInt("nonce_length", 16).coerceIn(6, 128)
        values["nonce"] = randomHex(nonceLength)
        val method = step.optString("method").ifBlank { operation.request.method }
        values["method"] = method.uppercase()
        val urlTemplate = step.optString("url").ifBlank { operation.request.url }
        val resolvedUrl = Template.apply(urlTemplate, values)
        val uri = runCatching { java.net.URI(resolvedUrl) }.getOrNull()
        values["path"] = uri?.rawPath?.ifBlank { "/" } ?: ""
        values["origin"] = if (uri?.scheme != null && !uri.host.isNullOrEmpty()) "${uri.scheme}://${uri.host}" else ""
        values["host"] = uri?.host.orEmpty()
        values["query_string"] = queryPairsOf(operation, step, values, inheritQuery).joinToString("&")
        values["body"] = bodyTemplateOf(operation, step).let { Template.apply(it, values) }
        // 裸名与 ${'$'}{v.名字} 两种写法都成立（手册用的是 v.*，早期只给了裸名）。
        SiteDerived.exposeAliases(values)
    }

    private fun signOptionsOf(operation: SiteOperation, step: JSONObject): JSONObject =
        step.optJSONObject("sign_options") ?: operation.request.signOptions ?: JSONObject()

    private fun randomHex(length: Int): String {
        val raw = java.util.UUID.randomUUID().toString().replace("-", "")
        val builder = StringBuilder(length)
        while (builder.length < length) builder.append(raw)
        return builder.substring(0, length)
    }

    /** 查询参数（已模板替换并编码）；步骤自己有 query 就用步骤的。 */
    private fun queryPairsOf(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
        inheritQuery: Boolean,
    ): List<String> {
        val pairs = mutableListOf<String>()
        val stepQuery = step.optJSONObject("query")
        if (stepQuery != null) {
            stepQuery.keys().forEach { key ->
                pairs += key + "=" + android.net.Uri.encode(Template.apply(stepQuery.optString(key), values))
            }
        } else if (inheritQuery) {
            // 只有"主请求"才继承 operation.query。auth 这类独立步骤不能把调用参数带进登录 URL。
            operation.request.query.forEach { (key, raw) ->
                pairs += key + "=" + android.net.Uri.encode(Template.apply(raw, values))
            }
        }
        return pairs
    }

    private fun bodyTemplateOf(operation: SiteOperation, step: JSONObject): String {
        val stepBody = step.opt("body")?.takeIf { it != JSONObject.NULL }?.toString()
        return stepBody?.takeIf { it.isNotEmpty() && it != "null" } ?: operation.request.body.orEmpty()
    }

    private fun resolveStepBody(
        operation: SiteOperation,
        step: JSONObject,
        values: MutableMap<String, String>,
    ): String? {
        val template = bodyTemplateOf(operation, step)
        if (template.isEmpty()) return null
        return Template.apply(template, values)
    }

    private fun buildStepUrl(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
        extraQuery: Map<String, String>,
        inheritQuery: Boolean = true,
    ): String {
        var base = Template.apply(step.optString("url").ifBlank { operation.request.url }, values)
        if (base.contains('{')) {
            values.forEach { (key, value) -> base = base.replace("{$key}", android.net.Uri.encode(value)) }
        }
        val pairs = queryPairsOf(operation, step, values, inheritQuery).toMutableList()
        extraQuery.forEach { (key, value) -> pairs += key + "=" + android.net.Uri.encode(value) }
        if (pairs.isEmpty()) return base
        val separator = if (base.contains('?')) '&' else '?'
        return base + separator + pairs.joinToString("&")
    }

    /** 执行一步：拼请求 → 签名 → 发 → 状态/断言/捕获。失败一定带得出原因。 */
    /** 一步要发出去的东西。拼请求与发请求分开，dry_run 才能"只拼不发"。 */
    private data class PreparedRequest(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String?,
        val contentType: String,
        val bodyFormat: String,
    )

    /**
     * 只拼请求、不发网络：派生量 → 缺变量检查 → 签名 → URL/body/headers。
     *
     * 失败一定返回具体原因（缺什么、哪个占位没替换、签名为什么算不出）。
     */
    private fun prepareStep(
        operation: SiteOperation,
        site: SiteDefinition?,
        step: JSONObject,
        values: MutableMap<String, String>,
        inheritQuery: Boolean = true,
    ): kotlin.Result<PreparedRequest> {
        applyDerived(operation, step, values, inheritQuery)
        checkUnresolved(operation, step, values)?.let { problem ->
            return kotlin.Result.failure(SiteOperationException("SITE_ARGS_MISSING", problem, "precheck"))
        }
        val extraQuery = mutableMapOf<String, String>()
        val extraHeaders = mutableMapOf<String, String>()
        applySignature(operation, step, values, extraQuery, extraHeaders)?.let { problem ->
            return kotlin.Result.failure(SiteOperationException("SIGN_FAILED", problem, "sign"))
        }
        val url = buildStepUrl(operation, step, values, extraQuery, inheritQuery)
        Regex("\\{[A-Za-z0-9_]{1,32}\\}").find(url)?.let { leftover ->
            return kotlin.Result.failure(
                SiteOperationException(
                    "SITE_URL_PLACEHOLDER",
                    "URL 里还有未替换的占位 ${leftover.value}；把 ${leftover.value} 对应的参数写进 parameters 并传值，" +
                        "或改用 \${p.名字} 的模板写法",
                    "url",
                ),
            )
        }
        val stepMethod = step.optString("method").ifBlank { operation.request.method }
        val stepBodyFormat = step.optString("body_format").ifBlank { operation.request.bodyFormat }
        val stepContentType = step.optString("content_type").ifBlank { operation.request.contentType }
        // 最终头 = 站点公共头（Referer/UA/token/自定义）+ 步骤头 + 签名头
        val headers = headersFor(operation, values) + resolveHeaders(step, values) + extraHeaders
        return kotlin.Result.success(
            PreparedRequest(
                method = stepMethod,
                url = url,
                headers = headers,
                body = resolveStepBody(operation, step, values),
                contentType = stepContentType,
                bodyFormat = stepBodyFormat,
            ),
        )
    }

    /** 真正执行一步：拼请求 → 发 → 状态/断言/捕获；trace 非空时记录每一步。 */
    private fun performStep(
        operation: SiteOperation,
        site: SiteDefinition?,
        step: JSONObject,
        values: MutableMap<String, String>,
        mode: String,
        allowAuthRetry: Boolean = true,
        trace: MutableList<JSONObject>? = null,
        inheritQuery: Boolean = true,
    ): kotlin.Result<PagePayload> {
        val prepared = prepareStep(operation, site, step, values, inheritQuery)
            .getOrElse { return kotlin.Result.failure(it) }
        if (operation.request.rateLimitRpm > 0) {
            val waited = rateLimiter.acquire(operation.siteId, operation.request.rateLimitRpm)
            if (waited > 0) {
                rateLimitNote = rateLimiter.snapshot(operation.siteId, operation.request.rateLimitRpm)
                    .put("waited_ms", waited)
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_rate_limited") {
                    "站点限速等待 ${waited}ms：${operation.siteId}/${operation.name}"
                }
            }
        }
        val uploadBytes = step.optJSONObject("upload")?.let { spec ->
            if (mode == "page") {
                return kotlin.Result.failure(
                    SiteOperationException(
                        "SITE_UPLOAD_PAGE_UNSUPPORTED",
                        "multipart 上传只支持 mode=http；page 模式请改用 http，或在页面里用浏览器动作上传",
                        "precheck",
                    ),
                )
            }
            buildUpload(operation, spec, values)
        }
        val upload = uploadBytes
        val response = when {
            mode == "external" -> runExternal(operation, step, values, trace)
            mode == "page" -> fetchInPage(operation, prepared.url, prepared.body, prepared.method, prepared.contentType)
            upload != null -> fetchDirect(
                operation,
                prepared.url,
                null,
                prepared.headers,
                prepared.method,
                "raw",
                prepared.contentType,
                bodyBytes = upload.first,
                contentTypeOverride = upload.second,
            )
            else -> fetchDirect(
                operation,
                prepared.url,
                prepared.body,
                prepared.headers,
                prepared.method,
                prepared.bodyFormat,
                prepared.contentType,
                retry = step.optInt("retry", operation.request.retry),
                timeoutMs = step.optLong("timeout_ms", operation.request.timeoutMs),
            )
        }
        val payload = response.getOrElse { error ->
            trace?.add(traceRecord(step, prepared, null, error.message))
            return kotlin.Result.failure(error)
        }

        // 401/403 且站点有 auth：清掉旧登录态重登一次再试，别让用户手动重来。
        if (allowAuthRetry && site?.auth != null && payload.status in setOf(401, 403)) {
            SiteRuntimeStore.clearState(context, operation.siteId)
            ensureAuth(operation, site, values)
            return performStep(
                operation, site, step, values, mode,
                allowAuthRetry = false, trace = trace, inheritQuery = inheritQuery,
            )
        }

        // 响应头捕获：token 常放在 header 里（X-CSRF-Token 之类），先于后续步骤写进变量。
        (step.optJSONObject("capture_headers"))?.let { capture ->
            val missing = mutableListOf<String>()
            capture.keys().forEach { key ->
                val headerName = capture.optString(key).lowercase()
                val value = payload.allHeaders[headerName]
                if (value.isNullOrBlank()) {
                    missing += if (mode == "page") {
                        "$key→$headerName（page 模式在页面里发请求，拿不到响应头）"
                    } else {
                        "$key→$headerName"
                    }
                } else {
                    values[key] = value
                    values["v.$key"] = value
                }
            }
            // 多步都要累积：后一步捕获成功不能把前一步的缺失抹掉。
            if (missing.isNotEmpty()) {
                val previous = captureHeaderFailure
                captureHeaderFailure = listOfNotNull(previous, missing.joinToString("、"))
                    .joinToString("；")
            }
        }
        return runCatching {
            checkExpectedStatus(step, payload)
            checkSuccessCriteria(step, payload)
            applyOutputs(step, payload, values)
            trace?.add(traceRecord(step, prepared, payload.status, null))
            payload
        }.recoverCatching { error ->
            // 给这一层的失败补上 stage，调用方一眼知道是断言、取值还是解析出的问题。
            if (error is SiteOperationException && error.stage == null) {
                throw SiteOperationException(error.code, error.message ?: error.code, stageForCode(error.code))
            }
            throw error
        }
    }

    /** 一条 trace：请求摘要 + 状态 + 捕获到的变量名（值脱敏）。 */
    private fun traceRecord(
        step: JSONObject,
        prepared: PreparedRequest,
        status: Int?,
        error: String?,
    ): JSONObject = JSONObject()
        .put("id", step.optString("id"))
        .put("method", prepared.method)
        .put("url", prepared.url)
        .put("headers", maskHeaders(prepared.headers))
        .put("body", prepared.body?.let { maskText(it) } ?: JSONObject.NULL)
        .put("status", status ?: JSONObject.NULL)
        .apply { error?.let { put("error", it) } }
        .apply {
            val outputs = step.optJSONObject("outputs") ?: step.optJSONObject("capture")
            if (outputs != null) {
                put("captured", JSONArray().also { arr -> outputs.keys().forEach { arr.put(it) } })
            }
        }

    /** 头里可能有 cookie/token/签名，trace 里只给"看得出来是什么、看不出值"的形态。 */
    private fun maskHeaders(headers: Map<String, String>): JSONObject =
        JSONObject().also { obj ->
            headers.forEach { (key, value) ->
                obj.put(key, if (isSensitiveHeader(key)) maskText(value) else value)
            }
        }

    private fun isSensitiveHeader(key: String): Boolean {
        val k = key.lowercase()
        return listOf("authorization", "cookie", "token", "sign", "csrf", "secret", "api-key", "apikey")
            .any { k.contains(it) }
    }

    private fun maskText(value: String): String =
        when {
            value.isEmpty() -> ""
            value.length <= 8 -> "***"
            else -> value.take(4) + "…(" + value.length + " 字符)"
        }

    /** 发请求前的缺参/缺密钥检查；规则在 [SitePrecheck]（纯函数，有单测覆盖）。 */
    private fun checkUnresolved(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
    ): String? = SitePrecheck.missing(operation, step, values)

    private fun resolveHeaders(step: JSONObject, values: Map<String, String>): Map<String, String> {
        val headers = step.optJSONObject("headers") ?: return emptyMap()
        val templates = buildMap { headers.keys().forEach { key -> put(key, headers.optString(key)) } }
        return TemplateMap.apply(templates, values)
    }

    private fun checkExpectedStatus(step: JSONObject, payload: PagePayload) {
        val expected = step.optJSONArray("expected_status") ?: return
        val allowed = (0 until expected.length()).map { expected.optInt(it) }
        if (allowed.isNotEmpty() && payload.status !in allowed) {
            throw SiteOperationException(
                "SITE_STATUS_UNEXPECTED",
                "状态码 ${payload.status} 不在期望的 ${allowed.joinToString("/")} 之内；返回片段：${payload.text.take(200)}",
            )
        }
    }

    /** successCriteria：支持 `status: [...]` 与 `json: {"$.path": {"not_empty": true | "equals": "x"}}`。 */
    private fun checkSuccessCriteria(step: JSONObject, payload: PagePayload) {
        val criteria = step.optJSONObject("successCriteria")
            ?: step.optJSONObject("success_criteria")
            ?: return
        criteria.optJSONArray("status")?.let { array ->
            val allowed = (0 until array.length()).map { array.optInt(it) }
            if (allowed.isNotEmpty() && payload.status !in allowed) {
                throw SiteOperationException(
                    "SITE_ASSERT_FAILED",
                    "successCriteria 要求状态码 ${allowed.joinToString("/")}，实际 ${payload.status}",
                )
            }
        }
        val json = criteria.optJSONObject("json") ?: return
        val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
            ?: runCatching { JSONArray(payload.text) }.getOrNull()
            ?: throw SiteOperationException("SITE_ASSERT_FAILED", "successCriteria 要求 JSON，但响应不是 JSON")
        json.keys().forEach { path ->
            val rule = json.optJSONObject(path) ?: return@forEach
            val value = JsonPath.select(parsed, path)
            if (rule.optBoolean("not_empty", false)) {
                val text = scalarToString(value)
                val empty = value == null || text.isBlank() || (value is JSONArray && value.length() == 0)
                if (empty) throw SiteOperationException("SITE_ASSERT_FAILED", "断言失败：$path 为空")
            }
            if (rule.has("equals")) {
                val expected = rule.optString("equals")
                val actual = scalarToString(value)
                if (actual != expected) {
                    throw SiteOperationException(
                        "SITE_ASSERT_FAILED",
                        "断言失败：$path 期望「$expected」，实际「$actual」",
                    )
                }
            }
        }
    }

    /** 把 outputs（别名 capture）里的变量写进作用域，供后续步骤引用。 */
    private fun applyOutputs(step: JSONObject, payload: PagePayload, values: MutableMap<String, String>) {
        val outputs = step.optJSONObject("outputs") ?: step.optJSONObject("capture") ?: return
        if (outputs.length() == 0) return
        val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
            ?: runCatching { JSONArray(payload.text) }.getOrNull()
            ?: throw SiteOperationException("SITE_OUTPUTS_INVALID", "响应不是 JSON，无法按 outputs 取值")
        outputs.keys().forEach { key ->
            val path = outputs.optString(key)
            val value = JsonPath.select(parsed, path)
                ?: throw SiteOperationException(
                    "SITE_OUTPUTS_MISSING",
                    "outputs「$key」按「$path」在响应里没取到值（响应可能是错误结构）",
                )
            val text = scalarToString(value)
            values[key] = text
            values["v.$key"] = text
        }
    }

    /** 按步骤顺序跑完整个 flow，最后一步的响应作为结果。 */
    private fun runFlow(
        operation: SiteOperation,
        site: SiteDefinition?,
        values: MutableMap<String, String>,
        trace: MutableList<JSONObject>? = null,
    ): kotlin.Result<PagePayload> {
        var last: PagePayload? = null
        var executed = 0
        operation.request.flow.forEachIndexed { index, step ->
            val mode = step.optString("mode").ifBlank { operation.request.mode }
            // 条件不成立就跳过这一步；记进 trace，不静默。
            val condition = step.optString("if", "").trim()
            if (condition.isNotEmpty() && !conditionHolds(condition, values)) {
                trace?.add(
                    JSONObject()
                        .put("step", step.optString("id").ifBlank { "#${index + 1}" })
                        .put("skipped", true)
                        .put("reason", "if 不成立：$condition"),
                )
                return@forEachIndexed
            }
            executed += 1
            val loop = step.optString("foreach", "").trim()
            val result = if (loop.isNotEmpty()) {
                runForeach(operation, site, step, values, mode, loop, last, trace)
            } else {
                performStep(operation, site, step, values, mode, trace = trace)
            }
            val payload = result.getOrElse { error ->
                val id = step.optString("id").ifBlank { "#${index + 1}" }
                val message = "第 ${index + 1} 步（$id）失败：${error.message ?: error.javaClass.simpleName}"
                return kotlin.Result.failure(
                    if (error is SiteOperationException) SiteOperationException(error.code, message)
                    else SiteOperationException("SITE_STEP_FAILED", message),
                )
            }
            last = payload
        }
        if (executed == 0) {
            return kotlin.Result.failure(
                SiteOperationException("SITE_FLOW_SKIPPED", "flow 的每一步都被 if 条件跳过；检查 if 表达式或 token 是否已拿到"),
            )
        }
        return last?.let { kotlin.Result.success(it) }
            ?: kotlin.Result.failure(SiteOperationException("SITE_FLOW_EMPTY", "flow 里没有任何步骤"))
    }

    /** 条件表达式：`${v.x}` 先做模板替换，支持 `==`、`!=`、前置 `!`、以及"非空即真"。 */
    private fun conditionHolds(expr: String, values: Map<String, String>): Boolean {
        fun unquote(raw: String): String {
            val v = raw.trim()
            return if (v.length >= 2 && (v.first() == '\'' || v.first() == '"') && v.last() == v.first()) {
                v.substring(1, v.length - 1)
            } else {
                v
            }
        }
        val text = Template.apply(expr, values).trim()
        if (text.startsWith("!") && !text.startsWith("!=")) {
            return !truthy(text.substring(1).trim())
        }
        val notEqual = text.indexOf("!=")
        if (notEqual >= 0) {
            return unquote(text.substring(0, notEqual)) != unquote(text.substring(notEqual + 2))
        }
        val equal = text.indexOf("==")
        if (equal >= 0) {
            return unquote(text.substring(0, equal)) == unquote(text.substring(equal + 2))
        }
        return truthy(text)
    }

    private fun truthy(value: String): Boolean {
        val v = value.trim()
        return v.isNotEmpty() && !v.equals("false", true) && v != "0" && v != "null" && v != "{}" && v != "[]"
    }

    /** `foreach`：对"上一步响应"里按路径取数组，逐个把元素绑到 `${it.字段}` 后执行本步骤。 */
    private fun runForeach(
        operation: SiteOperation,
        site: SiteDefinition?,
        step: JSONObject,
        values: MutableMap<String, String>,
        mode: String,
        loopPath: String,
        previous: PagePayload?,
        trace: MutableList<JSONObject>?,
    ): kotlin.Result<PagePayload> {
        val path = Template.apply(loopPath, values)
        // 数据源有两种：`arg:名字` 取调用参数（单请求也能循环）；`$.路径` 取上一步响应（flow 用）。
        val array: JSONArray = if (path.startsWith("arg:")) {
            val name = path.removePrefix("arg:").trim()
            val raw = values["p.$name"]?.takeIf { it.isNotBlank() } ?: values[name]
            if (raw.isNullOrBlank()) {
                return kotlin.Result.failure(
                    SiteOperationException(
                        "SITE_FOREACH_ARG_MISSING",
                        "foreach「$path」需要的参数「$name」没给；调用时把它作为 JSON 数组传入",
                    ),
                )
            }
            runCatching { JSONArray(raw) }.getOrNull()
                ?: return kotlin.Result.failure(
                    SiteOperationException(
                        "SITE_FOREACH_ARG_NOT_ARRAY",
                        "foreach「$path」：参数「$name」不是 JSON 数组（实际：${raw.take(60)}）",
                    ),
                )
        } else {
            val source = previous
                ?: return kotlin.Result.failure(
                    SiteOperationException(
                        "SITE_FOREACH_NO_SOURCE",
                        "foreach「$path」需要上一步的响应；把它放在 flow 的第二步或之后，" +
                            "或者改用 arg:名字 从调用参数取数组",
                    ),
                )
            val root = runCatching { JSONObject(source.text) }.getOrNull()
                ?: runCatching { JSONArray(source.text) }.getOrNull()
                ?: return kotlin.Result.failure(
                    SiteOperationException("SITE_FOREACH_NO_SOURCE", "上一步返回的不是 JSON，无法按 foreach 展开"),
                )
            val selected = JsonPath.select(root, path)
                ?: return kotlin.Result.failure(
                    SiteOperationException("SITE_FOREACH_NOT_FOUND", "按 foreach「$path」在上一步响应里没找到数组"),
                )
            selected as? JSONArray
                ?: return kotlin.Result.failure(
                    SiteOperationException("SITE_FOREACH_NOT_ARRAY", "foreach「$path」取到的不是数组"),
                )
        }
        if (array.length() == 0) {
            return kotlin.Result.failure(
                SiteOperationException("SITE_FOREACH_EMPTY", "foreach「$path」是空数组，没有可执行的条目"),
            )
        }
        val prefix = step.optString("as", "it").trim().ifBlank { "it" }
        val merged = JSONArray()
        for (index in 0 until array.length()) {
            val bound = bindElement(step, array.opt(index), prefix, index, array.length())
            val payload = performStep(operation, site, bound, values, mode, trace = trace)
                .getOrElse { error -> return kotlin.Result.failure(error) }
            val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
                ?: runCatching { JSONArray(payload.text) }.getOrNull()
            when {
                parsed is JSONArray -> for (i in 0 until parsed.length()) merged.put(parsed.opt(i))
                parsed != null -> merged.put(parsed)
                else -> merged.put(payload.text)
            }
        }
        trace?.add(
            JSONObject()
                .put("step", step.optString("id").ifBlank { "foreach" })
                .put("foreach", path)
                .put("source", if (path.startsWith("arg:")) "argument" else "previous_step")
                .put("items", array.length()),
        )
        return kotlin.Result.success(PagePayload(200, merged.toString()))
    }

    /** 深拷贝步骤并把 `${prefix.路径}` 换成元素里的值（只改字符串字段，不动结构）。 */
    private fun bindElement(
        step: JSONObject,
        element: Any?,
        prefix: String,
        index: Int = 0,
        total: Int = 0,
    ): JSONObject {
        val marker = Regex("""\$\{""" + Regex.escape(prefix) + """((?:\.[^}]*)?)\}""")
        val prefixIndex = prefix + "_index"
        val prefixCount = prefix + "_count"
        fun render(text: String): String {
            if (!text.contains("\${")) return text
            // ${it_index} / ${it_count} 是内置量，不走 JsonPath。
            val withIndex = text
                .replace("\${" + prefixIndex + "}", index.toString())
                .replace("\${" + prefixCount + "}", total.toString())
            return marker.replace(withIndex) { match ->
                scalarToString(JsonPath.select(element, "$" + match.groupValues[1]))
            }
        }
        val copy = JSONObject(step.toString())
        copy.keys().forEach { key ->
            when (val value = copy.opt(key)) {
                is String -> copy.put(key, render(value))
                is JSONObject -> value.keys().forEach { sub ->
                    val raw = value.optString(sub, "")
                    if (raw.isNotEmpty()) value.put(sub, render(raw))
                }
                else -> Unit
            }
        }
        return copy
    }

    /** 站点级登录：有缓存且未过期就直接用，否则跑一次 auth 并把 outputs 持久化。 */
    private fun ensureAuth(
        operation: SiteOperation,
        site: SiteDefinition?,
        values: MutableMap<String, String>,
    ) {
        val auth = site?.auth ?: return
        val (state, savedAt) = SiteRuntimeStore.loadState(context, operation.siteId)
        val ttlMinutes = auth.optLong("ttl_minutes", 0)
        val fresh = state.isNotEmpty() &&
            (ttlMinutes <= 0 || System.currentTimeMillis() - savedAt < ttlMinutes * 60_000)
        if (fresh) {
            state.forEach { (key, value) ->
                if (!values.containsKey(key)) values[key] = value
                values["v.$key"] = value
            }
            return
        }
        // 登录步骤本身不能走"401 就重登"的逻辑，否则会无限递归。
        performStep(
            operation,
            site,
            auth,
            values,
            auth.optString("mode").ifBlank { "http" },
            allowAuthRetry = false,
            inheritQuery = false,
        )
            .getOrElse { error ->
                throw SiteOperationException(
                    "SITE_AUTH_FAILED",
                    "站点登录失败：${error.message ?: error.javaClass.simpleName}；检查 auth 里的地址/账号/密码",
                )
            }
        val authOutputs = auth.optJSONObject("outputs") ?: auth.optJSONObject("capture")
        val captured = buildMap {
            authOutputs?.keys()?.forEach { key ->
                values["v.$key"]?.let { put(key, it) }
            }
        }
        if (captured.isNotEmpty()) {
            SiteRuntimeStore.saveState(context, operation.siteId, captured)
            captured.forEach { (key, value) -> values[key] = value }
        }
    }

    /** 计算签名：sign_expr 优先，其次 sign（内置算法名）。page: 交给 fetchInPage。 */
    private fun applySignature(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
        extraQuery: MutableMap<String, String>,
        extraHeaders: MutableMap<String, String>,
    ): String? {
        val expr = step.optString("sign_expr").ifBlank { operation.request.signExpr }.trim()
        if (expr.isNotEmpty()) {
            val exprVars = values.toMutableMap()
            // 签名变量自身的问题（引用了没有值的 secret、或解析为空）先拦下，别算出一个假签名。
            SitePrecheck.signInputsProblem(operation, step, values)?.let { return it }
            SitePrecheck.resolveSignInputs(operation, step, values).forEach { (key, value) ->
                exprVars[key] = value
            }
            // 表达式里用了没有值的变量：必须拦下，否则会算出一个"看起来对"的签名照发。
            // 放在求值前检查，且只认"真的没有"——sign_inputs 的键、派生量都算有值。
            val missingVars = SignExpression.referencedNames(expr).filter { it !in exprVars }
            if (missingVars.isNotEmpty()) {
                return "sign_expr 用了没有值的变量：${missingVars.joinToString("、")}；" +
                    "检查 sign_inputs / secrets / 参数是否提供了它"
            }
            val value = runCatching { SignExpression.evaluate(expr, exprVars) }.getOrElse { error ->
                return "sign_expr 求值失败：${error.message ?: error.javaClass.simpleName}"
            }
            return placeSignature(
                value,
                step.optString("sign_target").ifBlank { operation.request.signTarget },
                extraQuery,
                extraHeaders,
            )
        }
        val sign = step.optString("sign").ifBlank { operation.request.sign }.trim()
        if (sign.isEmpty() || sign.startsWith("page:")) return null
        val sourceTemplate = step.optString("sign_source").ifBlank { operation.request.signSource }
        if (sourceTemplate.isEmpty()) return "这个签名需要 sign_source 模板，站点定义里没给"
        val source = Template.apply(sourceTemplate, values)
        val secret = step.optString("sign_secret").ifBlank { operation.request.signSecret }
        val value = runCatching { SiteSigners.sign(sign, source, secret) }.getOrElse { error ->
            return "签名计算失败：${error.message ?: error.javaClass.simpleName}"
        }
        return placeSignature(
            value,
            step.optString("sign_target").ifBlank { operation.request.signTarget },
            extraQuery,
            extraHeaders,
        )
    }

    private fun placeSignature(
        value: String,
        target: String,
        extraQuery: MutableMap<String, String>,
        extraHeaders: MutableMap<String, String>,
    ): String? = when {
        target.startsWith("query:") -> {
            extraQuery[target.removePrefix("query:")] = value
            null
        }
        target.startsWith("header:") -> {
            extraHeaders[target.removePrefix("header:")] = value
            null
        }
        else -> "这个签名需要 sign_target（query:名 或 header:名），站点定义里没给"
    }

    /** 站点声明的域名才允许带 cookie，别的域名一律不带。 */
    private fun domainAllowed(site: SiteDefinition?, url: String): Boolean {
        if (site == null || site.domains.isEmpty()) return false
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isEmpty()) return false
        return site.domains.any { domain ->
            val d = domain.lowercase().removePrefix(".")
            host == d || host.endsWith(".$d")
        }
    }

    private fun siteCookieHeader(url: String): String? = runCatching {
        android.webkit.CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
    }.getOrElse { error ->
        io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_cookie_unavailable") {
            "读取站点 cookie 失败：${error.javaClass.simpleName}: ${error.message}"
        }
        null
    }

    private fun fetchDirect(
        operation: SiteOperation,
        url: String,
        body: String?,
        headers: Map<String, String>,
        method: String = operation.request.method,
        bodyFormat: String = operation.request.bodyFormat,
        contentType: String = operation.request.contentType,
        retry: Int = operation.request.retry,
        timeoutMs: Long = operation.request.timeoutMs,
        bodyBytes: ByteArray? = null,
        contentTypeOverride: String? = null,
    ): Result<PagePayload> {
        // 只重试瞬时错误（超时/网络），HTTP 4xx/5xx 和参数错误重试没有意义。
        // 次数由站点声明：request.retry（0–5），默认 1 次，保持原行为。
        val siteForCookie = sites.firstOrNull { it.id == currentSiteId }
        val cookieHeader = if (domainAllowed(siteForCookie, url)) siteCookieHeader(url) else null
        fun once(): Result<PagePayload> = runCatching {
            val response = transport().request(
                rawUrl = url,
                method = method,
                headers = if (cookieHeader != null && headers.keys.none { it.equals("Cookie", true) }) {
                    headers + ("Cookie" to cookieHeader)
                } else {
                    headers
                },
                body = bodyBytes ?: encodeBody(body, bodyFormat),
                contentType = contentTypeOverride ?: effectiveContentType(bodyFormat, contentType),
                timeoutMs = timeoutMs,
            )
            PagePayload(
                response.status,
                response.bytes.toString(Charsets.UTF_8),
                response.diagnosticHeaders,
                response.finalUrl,
                response.headers,
            )
        }
        val attempts = (retry + 1).coerceIn(1, 6)
        var last = once()
        var attempt = 1
        while (attempt < attempts) {
            val error = last.exceptionOrNull() ?: return last
            val retriable = error is WebRequestException &&
                error.code in setOf("WEB_TIMEOUT", "WEB_NETWORK_ERROR")
            if (!retriable) return last
            attempt += 1
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_fetch_retry") {
                "站点请求失败，第 $attempt 次尝试：${operation.siteId}/${operation.name} -> ${error.code}"
            }
            last = once()
        }
        val error = last.exceptionOrNull() ?: return last
        val reason = error.message ?: "未知原因"
        return Result.failure(
            WebRequestException(
                (error as? WebRequestException)?.code ?: "SITE_REQUEST_FAILED",
                "$reason（已尝试 $attempts 次；持续失败多为网络或站点暂时不可达）",
            ),
        )
    }

    /** 浏览器可能还没初始化：这里最多等 4 秒，别让站点操作直接失败。 */
    private fun awaitBrowser(): AgentBrowserSession? {
        browser()?.let { return it }
        repeat(40) {
            Thread.sleep(100)
            browser()?.let { return it }
        }
        return null
    }

    private fun fetchInPage(
        operation: SiteOperation,
        url: String,
        body: String?,
        method: String = operation.request.method,
        contentType: String = operation.request.contentType,
    ): Result<PagePayload> = runCatching {
        val session = awaitBrowser() ?: throw SiteOperationException(
            "BROWSER_UNAVAILABLE",
            "浏览器还没准备好（已等待 4 秒）。先在 App 里打开一次浏览器，再重试这个操作",
        )
        val signExpression = operation.request.sign
            .takeIf { it.startsWith("page:") }
            ?.removePrefix("page:")
        val result = session.fetchInSitePage(
            context = context,
            pageUrl = operation.request.page,
            requestUrl = url,
            method = method,
            body = body,
            contentType = contentType,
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
            ?: return failure(
                operation,
                "BROWSER_UNAVAILABLE",
                "浏览器还没准备好（已等待 4 秒）。先在 App 里打开一次浏览器，再重试这个操作",
                "browser",
            )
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
                when (val value = raw.opt(key)) {
                    is String -> step.put(key, Template.apply(value, values))
                    // 数值/布尔必须原样传：浏览器按 Number 取坐标与数量，
                    // 一律转成字符串会得到 INVALID_ARGUMENT（坐标点击一直用不了就是这个原因）。
                    is Number, is Boolean -> step.put(key, value)
                    else -> step.put(key, Template.apply(raw.optString(key), values))
                }
            }
            val rawAction = step.optString("do").ifBlank {
                return failure(operation, "SITE_STEP_INVALID", "第 ${index + 1} 步缺 do")
            }
            // read 是 get_readable 的别名：浏览器只认 get_text / get_readable，写 read 会 INVALID_ACTION。
            val action = if (rawAction == "read") "get_readable" else rawAction
            if (action != rawAction) step.put("do", action)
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
            if (action == "get_text" || action == "get_readable") {
                // 浏览器 get_text / get_readable 返回的字段名是 text，不是 content。
                // 读错名字不会报错，只会静默拿到空串——这一步差点又踩同一个坑。
                readContent = payload.optString("text")
                    .ifEmpty { payload.optString("content") }
            }
            performed.put(JSONObject().put("step", index + 1).put("do", action).put("ok", true))
        }
        val envelope = JSONObject()
            .put("ok", true)
            .put("engine", SiteSpec.ENGINE)
            .apply { rateLimitNote?.let { put("rate_limit", it) } }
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
            // 翻页要对"当前真正取数的那个步骤"再发一次：flow 的取数在最后一步，
            // 用主 request 拼会翻到错的端点。
            val resultStep = operation.request.flow.lastOrNull() ?: stepFromRequest(operation.request)
            val url = buildStepUrl(operation, resultStep, pageValues, emptyMap())
            val body = operation.request.body?.let { Template.apply(it, pageValues) }
            val response = when (operation.request.mode) {
                "page" -> fetchInPage(operation, url, body)
                else -> fetchDirect(operation, url, body, headersFor(operation, pageValues))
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
        // 固定 token（GitHub PAT、各种 apiKey）不需要 JS：直接写 secret:名字，从 secrets 取。
        // 这条路径不碰 WebView，确定性最高，是"固定 token"的首选写法。
        if (expression.startsWith("secret:")) {
            val name = expression.removePrefix("secret:").trim()
            val value = values["secret.$name"].orEmpty()
            if (value.isEmpty()) {
                tokenFailure = "token_source 写的是 secret:$name，但站点 secrets 里没有这个键"
                return null
            }
            return value
        }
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
    private fun encodeBody(body: String?, bodyFormat: String): ByteArray? {
        if (body == null) return null
        if (bodyFormat != "form") return body.toByteArray()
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
    private fun effectiveContentType(bodyFormat: String, contentType: String): String =
        if (bodyFormat == "form") "application/x-www-form-urlencoded" else contentType

    /** 直连请求的公共头：站点 Referer、桌面 UA、token、自定义头。页面内请求由页面自己决定。 */
    private fun headersFor(operation: SiteOperation, values: Map<String, String>): Map<String, String> {
        val site = sites.firstOrNull { it.id == operation.siteId }
        val base = if (site == null) {
            emptyMap()
        } else {
            mapOf("Referer" to site.referer, "User-Agent" to SiteCatalog.DESKTOP_UA)
        }
        // 自定义头可以引用参数/密钥（${p.x} / ${secret.x} / ${v.token}），站点自己声明的优先。
        val custom = TemplateMap.apply(operation.request.headers, values)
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
                "request",
            ).put("http_status", payload.status)
                .put("body_preview", payload.text.take(400))
                .apply {
                    if (payload.headers.isNotEmpty()) put("response_headers", JSONObject(payload.headers))
                }
        }
        if (payload.text.isBlank()) {
            return failure(operation, "SITE_EMPTY_BODY", "站点返回了空内容")
                .put("http_status", payload.status)
        }
        if (operation.request.resultFormat == "text" && operation.request.html != null) {
            return failure(
                operation,
                "SITE_HTML_CONFLICT",
                "html 与 result_format=text 互斥：html 已经把页面拆成字段，text 会把整页当正文",
                "extract",
            ).put("http_status", payload.status)
        }
        if (operation.request.resultFormat == "text") {
            return textEnvelope(operation, payload, values, payload.text)
        }
        // 配了 html 就不按 JSON 解析：把页面按正则拆成数组，之后照常走 extract / card / output。
        var htmlNotes: JSONObject? = null
        val htmlSpec = operation.request.html
        if (htmlSpec != null && operation.pagination != null) {
            return failure(
                operation,
                "SITE_HTML_PAGINATION_UNSUPPORTED",
                "html 提取暂不支持翻页（翻页会按 JSON 解析第二页）；" +
                    "请去掉 pagination，或在 flow 里用 foreach 逐页取",
                "extract",
            ).put("http_status", payload.status)
        }
        val parsed: Any? = if (htmlSpec != null) {
            val baseUrl = payload.finalUrl.ifBlank { operation.request.url }
            try {
                val extracted = SiteHtml.extract(payload.text, htmlSpec, baseUrl)
                htmlNotes = extracted.notes
                extracted.items
            } catch (error: SiteHtmlException) {
                return failure(operation, error.code, error.message ?: error.code, "extract")
                    .put("http_status", payload.status)
                    .put("body_preview", payload.text.take(400))
                    .apply { if (error.detail.length() > 0) put("detail", error.detail) }
            }
        } else {
            runCatching { JSONObject(payload.text) }.getOrNull()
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
        }
        // 有些站点把错误放在 HTTP 200 的 body 里（例如 {code:429,error:"1023",message:"too many requests"}）。
        // 不认出来就会表现成"extract 取不到值"，看不出是限流。
        if (parsed is JSONObject) {
            val apiCode = parsed.optInt("code", 200)
            if (apiCode >= 400) {
                val apiMessage = parsed.optString("message")
                    .ifBlank { parsed.optString("error") }
                    .ifBlank { "站点返回业务错误 code=$apiCode" }
                val code = if (apiCode == 429) "SITE_RATE_LIMITED" else "SITE_API_ERROR"
                return failure(operation, code, "站点返回业务错误 code=$apiCode：$apiMessage")
                    .put("http_status", payload.status)
                    .put("api_code", apiCode)
                    .put("body_preview", payload.text.take(400))
            }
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
            .put("engine", SiteSpec.ENGINE)
            .apply {
                rateLimitNote?.let { put("rate_limit", it) }
                htmlNotes?.let { put("html_notes", it) }
            }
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
        if (operation.request.output == "card") {
            operation.card?.let { card ->
                val built = buildCard(card, items, values)
                envelope.put("card", built)
                // 卡片没渲染出条目时在顶层也说一声：不然模型只看到一张空卡片，不知道是配置问题。
                built.optString("card_note").takeIf { it.isNotEmpty() }?.let { envelope.put("card_note", it) }
            }
        }
        val rawData = when (operation.request.output) {
            "text" -> scalarToString(items)
            "links" -> linkLines(operation, items, values)
            else -> if (items == null) "" else items.toString()
        }
        if (rawData.isBlank() && operation.request.output != "text") {
            envelope.put(
                "output_note",
                "结果为空：extract 没取到条目（检查路径），或接口返回了空数组",
            )
        }
        if (operation.request.output == "links") {
            when {
                rawData.isNotBlank() -> Unit
                // 空结果分两种：没写模板，或者模板在但一条也没取到。都要说清楚，不能交个空字符串。
                operation.card?.optJSONObject("item") == null ->
                    envelope.put("output_note", "output=links 需要 card.item 提供 title/link 模板，已回退为原始数据")
                else -> envelope.put(
                    "output_note",
                    "output=links 没有产出内容：extract 没取到条目，或 card.item 的 title/link 路径不对",
                )
            }
        }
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
        captureHeaderFailure?.let { reason ->
            envelope.put("capture_headers_missing", reason)
        }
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

    /** `result_format=text`：正文直接给模型，不做 JsonPath。 */
    private fun textEnvelope(
        operation: SiteOperation,
        payload: PagePayload,
        values: Map<String, String>,
        text: String,
    ): JSONObject {
        // 正文模式下同样要认风控页：否则会把验证页 HTML 当成内容交给模型。
        captchaMarker(text)?.let { marker ->
            return failure(
                operation,
                "SITE_CAPTCHA",
                "站点返回了验证/风控页面（命中「$marker」），不是正文",
                "extract",
            ).put("http_status", payload.status)
                .put("body_preview", text.take(400))
                .put("needs_user", true)
        }
        val preview = text.take(PREVIEW_CHARS)
        return JSONObject()
            .put("ok", true)
            .put("engine", SiteSpec.ENGINE)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("http_status", payload.status)
            .put(
                "model_text",
                resolveValue(
                    operation.modelText,
                    null,
                    values + mapOf("count" to text.length.toString(), "status" to payload.status.toString()),
                ).ifBlank { preview.take(200) },
            )
            .put("text", text.take(6_000))
            .put("preview", preview)
            .put("preview_chars", text.length)
            .apply {
                if (operation.extract.isNotBlank()) {
                    put("output_note", "result_format=text 时 extract 不生效；要按字段取请改回 json")
                }
            }
    }

    /** `output=links`：按 card.item 的 title/link 模板拼成"标题 — 链接"行。 */
    private fun linkLines(operation: SiteOperation, items: Any?, values: Map<String, String>): String {
        if (items !is JSONArray) return scalarToString(items)
        val template = operation.card?.optJSONObject("item")
        val lines = mutableListOf<String>()
        for (index in 0 until minOf(items.length(), MAX_CARD_ITEMS)) {
            val element = items.opt(index)
            val scoped = values + mapOf("i" to index.toString(), "item" to elementToString(element))
            val title = template?.optString("title")
                ?.takeIf { it.isNotBlank() }
                ?.let { resolveValue(it, element, scoped) }
                .orEmpty()
            val link = template?.optString("link")
                ?.takeIf { it.isNotBlank() }
                ?.let { resolveValue(it, element, scoped) }
                .orEmpty()
            lines += listOf(title, link).filter { it.isNotBlank() }.joinToString(" — ")
        }
        return lines.filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun buildCard(card: JSONObject, items: Any?, values: Map<String, String>): JSONObject {
        val output = JSONObject()
            .put("kind", card.optString("kind", "list"))
            .put("title", Template.apply(card.optString("title"), values))
        card.optString("subtitle").takeIf { it.isNotEmpty() }?.let {
            output.put("subtitle", Template.apply(it, values))
        }
        val itemTemplate = card.optJSONObject("item")
        // extract 指向单个对象（"$" / "$.data"）时也要出卡片：把它当成一条。
        // 以前只认数组，结果是 card 静默没有 items——用户只看到一张空卡片。
        val list: JSONArray? = when (items) {
            is JSONArray -> items
            is JSONObject -> JSONArray().put(items)
            else -> null
        }
        if (itemTemplate == null) {
            output.put("card_note", "card 没写 item 模板，不会渲染条目；补上 card.item 才能出卡片")
        } else if (list == null) {
            output.put(
                "card_note",
                "card.item 已配置但没有可渲染的数据：extract 取到的是 " +
                    (items?.javaClass?.simpleName ?: "null") + "（既不是数组也不是对象）",
            )
        }
        if (itemTemplate != null && list != null) {
            val rendered = JSONArray()
            // 配图参数都可由卡片声明；不写就用引擎默认值。
            // 这样调优只改站点 JSON，不用动源码。
            val imageMaxBytes = card.optLong("image_max_bytes", 0L)
                .takeIf { it > 0 }
                ?.coerceAtMost(WebHttpTransport.MAX_IMAGE_BYTES.toLong())
                ?.toInt()
                ?: WebHttpTransport.MAX_IMAGE_BYTES
            val imageTimeoutMs = card.optLong("image_timeout_ms", 0L)
                .takeIf { it > 0 }
                ?.coerceIn(500L, 30_000L)
                ?: IMAGE_DOWNLOAD_TIMEOUT_MS
            val imageWallClockMs = card.optLong("image_wall_clock_ms", 0L)
                .takeIf { it > 0 }
                ?.coerceIn(500L, 60_000L)
                ?: CARD_IMAGE_WALL_CLOCK_MS
            val imageConcurrency = card.optInt("image_concurrency", 0)
                .takeIf { it > 0 }
                ?.coerceIn(1, 16)
                ?: IMAGE_DOWNLOAD_CONCURRENCY
            // 卡片可声明 image_budget_mb；不写就用默认的 40MB。
            val budgetMb = card.optDouble("image_budget_mb", 0.0)
            val budgetTotal = if (budgetMb > 0.0) {
                (budgetMb * 1024 * 1024).toLong()
            } else {
                IMAGE_BUDGET_BYTES
            }
            var budgetLeft = budgetTotal
            // 先只拼文本、记下要下载的图，稍后并发下载：串行时 20 张图就是 20 个 RTT。
            val pendingImages = mutableListOf<Triple<Int, JSONObject, Pair<String, String>>>()
            // 卡片里真的取到过图片地址的条数：只有它才是"缺图"的分母。
            // 用渲染条数当分母会让纯文字卡片永远被判成"全军覆没"（见 image_state 的注释）。
            var imageRequested = 0
            for (index in 0 until minOf(list.length(), MAX_CARD_ITEMS)) {
                val element = list.opt(index)
                val scoped = values + mapOf(
                    "i" to index.toString(),
                    "item" to elementToString(element),
                )
                val item = renderItem(itemTemplate, element, scoped)
                val image = item.optString("image")
                if (image.isNotBlank()) imageRequested += 1
                if (image.isNotBlank() && pendingImages.size < MAX_DOWNLOADED_IMAGES && budgetLeft > 0) {
                    // 记下"改写后的地址 + 原始地址"：改写地址 404 时还能退回原图，不至于整条丢图。
                    val rewritten = CardImageRewrite.apply(card.optJSONArray("image_rewrite"), image)
                    pendingImages += Triple(rendered.length(), item, rewritten to image)
                } else if (image.isNotBlank()) {
                    // 超过下载额度：保留远程地址但标出来，UI 会显示占位。
                    item.put("image_remote_only", true)
                }
                rendered.put(item)
            }

            var downloadedImages = 0
            var tooLargeImages = 0
            var overBudgetImages = 0
            var failedImages = 0
            var timedOutImages = 0
            if (pendingImages.isNotEmpty()) {
                val budget = java.util.concurrent.atomic.AtomicLong(budgetLeft)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(
                    minOf(imageConcurrency, pendingImages.size),
                )
                val futures = pendingImages.map { (index, _, urls) ->
                    index to pool.submit(
                        java.util.concurrent.Callable {
                            val primary = budget.get()
                            val first = if (primary > 0L) {
                                fetchImage(urls.first, primary, imageMaxBytes)
                            } else {
                                ImageFetch.Failed(0, "预算已用尽")
                            }
                            if (first is ImageFetch.Ok) {
                                budget.addAndGet(-first.bytes)
                                return@Callable first
                            }
                            // 没有"原地址"可回退时，必须把首次的真实原因（超上限/HTTP 状态）带回去。
                            // 以前这里一律返回"预算已用尽"，把真正的归因盖掉了。
                            if (urls.second.isBlank() || urls.second == urls.first) {
                                return@Callable first
                            }
                            val fallback = budget.get()
                            if (fallback <= 0L) {
                                return@Callable ImageFetch.Failed(0, "预算已用尽（回退前剩 ${fallback}B）")
                            }
                            val second = fetchImage(urls.second, fallback, imageMaxBytes)
                            if (second is ImageFetch.Ok) {
                                budget.addAndGet(-second.bytes)
                                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_image_fallback") {
                                    "改写后的图片地址下载失败，已回退原图：${urls.first}"
                                }
                            }
                            second
                        },
                    )
                }
                val urlByIndex = pendingImages.associate { it.first to it.third.first }
                val imageFailures = JSONArray()
                fun noteImageFailure(index: Int, reason: String) {
                    if (imageFailures.length() >= 5) return
                    imageFailures.put(
                        JSONObject()
                            .put("url", (urlByIndex[index] ?: "").take(160))
                            .put("reason", reason),
                    )
                }
                val deadline = System.currentTimeMillis() + imageWallClockMs
                futures.forEach { (index, future) ->
                    // 单张超时/失败只影响那一张；整卡也有墙钟上限，慢图不拖住整张卡片。
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
                    val waitMs = minOf(imageTimeoutMs, remaining)
                    val result = runCatching {
                        future.get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    }.getOrElse { error ->
                        if (error is java.util.concurrent.TimeoutException) {
                            future.cancel(true)
                            timedOutImages += 1
                        } else {
                            failedImages += 1
                        }
                        null
                    }
                    val item = rendered.optJSONObject(index) ?: return@forEach
                    when (result) {
                        is ImageFetch.Ok -> {
                            item.put("image", result.path)
                            downloadedImages += 1
                        }
                        is ImageFetch.TooLarge -> {
                            item.remove("image")
                            tooLargeImages += 1
                            noteImageFailure(index, "超过单张上限（${result.bytes}B）")
                        }
                        is ImageFetch.OverBudget -> {
                            item.remove("image")
                            overBudgetImages += 1
                            noteImageFailure(index, "预算不足（${result.bytes}B > 剩 ${result.budget}B）")
                        }
                        is ImageFetch.Failed -> {
                            item.remove("image")
                            failedImages += 1
                            noteImageFailure(index, "下载失败（${result.detail}）")
                        }
                        null -> {
                            item.remove("image")
                            noteImageFailure(index, "超时或异常")
                        }
                    }
                }
                pool.shutdown()
                budgetLeft = budget.get()
                if (imageFailures.length() > 0) {
                    output.put("image_failures", imageFailures)
                }
            }
            output.put("items", rendered)
            val gallery = card.optString("kind", "list") == "gallery"
            if (gallery) {
                // 图片卡保持原样：只有截断时才带 total。
                if (list.length() > MAX_CARD_ITEMS) {
                    output.put("truncated", true).put("total", list.length())
                }
            } else {
                // 文字卡头部一直显示总数，不能只在截断时才出现。
                output.put("total", list.length())
                if (list.length() > MAX_CARD_ITEMS) {
                    output.put("truncated", true)
                }
            }
            // 图片卡保持原来的行为（缺图时给一句说明）；
            // 文字卡不写这句话——它和卡片数据没有绑定关系，纯文字卡片上必然误报。
            if (gallery) {
                val missingImage = rendered.length() - downloadedImages
                if (missingImage > 0) {
                    val usedMb = (budgetTotal - budgetLeft) / (1024 * 1024.0)
                    val reasons = buildList {
                        if (tooLargeImages > 0) add("超过单张上限 $tooLargeImages")
                        if (overBudgetImages > 0) add("预算不足 $overBudgetImages")
                        if (timedOutImages > 0) add("下载超时 $timedOutImages")
                        if (failedImages > 0) add("下载失败 $failedImages")
                    }
                    output.put(
                        "image_note",
                        "共 ${rendered.length()} 条，${downloadedImages} 条带本地高清图；" +
                            "其余 $missingImage 条没有图" +
                            (if (reasons.isEmpty()) "（接口未提供）" else "（${reasons.joinToString("、")}）") +
                            "。预算按原分辨率计，已用 ${"%.1f".format(usedMb)}MB；" +
                            "需要更多可以在 card 里设 image_budget_mb。",
                    )
                }
            } else if (itemTemplate.has("image")) {
                output.put(
                    "image_state",
                    JSONObject()
                        .put("declared", true)
                        .put("requested", imageRequested)
                        .put("downloaded", downloadedImages)
                        .put("too_large", tooLargeImages)
                        .put("over_budget", overBudgetImages)
                        .put("timed_out", timedOutImages)
                        .put("failed", failedImages)
                        .put("budget_bytes", budgetTotal)
                        .put("used_bytes", budgetTotal - budgetLeft),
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
     * 把图片下载到应用私有目录，UI 直接读本地文件。
     *
     * 走站点通道（带 cookie 与 Referer），pixiv / 小红书这类防盗链的图才拿得下来。
     * 单张失败只影响那一张，返回 null 由上层按"没有图"处理（不是整次失败）。
     */
    private sealed interface ImageFetch {
        data class Ok(val path: String, val bytes: Long) : ImageFetch
        data class TooLarge(val bytes: Int) : ImageFetch
        data class OverBudget(val bytes: Int, val budget: Long) : ImageFetch
        data class Failed(val status: Int, val detail: String) : ImageFetch
    }

    private fun fetchImage(url: String, budgetLeft: Long, maxBytes: Int): ImageFetch {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return ImageFetch.Failed(0, "不是 http(s) 地址")
        }
        return runCatching {
            val site = sites.firstOrNull { it.id == currentSiteId }
            val headers = site?.let {
                mapOf("Referer" to it.referer, "User-Agent" to SiteCatalog.DESKTOP_UA)
            }.orEmpty()
            val response = transport().request(
                rawUrl = url,
                method = "GET",
                headers = headers,
                maxBytes = maxBytes,
            )
            if (response.truncated) {
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_too_large") {
                    "卡片图片超过上限被截断，跳过：${url.take(120)}"
                }
                return ImageFetch.TooLarge(response.bytes.size)
            }
            if (response.status !in 200..299) {
                return ImageFetch.Failed(response.status, "HTTP ${response.status}")
            }
            if (response.bytes.isEmpty()) return ImageFetch.Failed(response.status, "响应为空")
            if (response.bytes.size > budgetLeft) {
                io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_budget") {
                    "卡片图片超出预算跳过：${url.take(120)}（${response.bytes.size}B）"
                }
                return ImageFetch.OverBudget(response.bytes.size, budgetLeft)
            }
            val directory = File(context.filesDir, "site-cards").apply { mkdirs() }
            val extension = when (response.contentType?.substringBefore(';')?.trim()?.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> "jpg"
            }
            val file = File(directory, "card_${System.currentTimeMillis()}_${url.hashCode()}.$extension")
            file.writeBytes(response.bytes)
            ImageFetch.Ok(file.absolutePath, response.bytes.size.toLong())
        }.getOrElse { error ->
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("site_card_image_failed") {
                "卡片图片下载失败：${url.take(120)} -> ${error.javaClass.simpleName}: ${error.message}"
            }
            ImageFetch.Failed(0, "${error.javaClass.simpleName}: ${error.message}".take(160))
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

    private fun failure(
        operation: SiteOperation,
        code: String,
        message: String,
        stage: String? = null,
    ): JSONObject =
        JSONObject()
            .put("ok", false)
            .put("site", operation.siteId)
            .put("operation", operation.name)
            .put("engine", SiteSpec.ENGINE)
            .apply { rateLimitNote?.let { put("rate_limit", it) } }
            .put("code", code)
            // message 不允许为空：空的报错等于没报错，调用方只能猜。
            .put("message", message.ifBlank { "站点操作失败（$code），但没有更多信息" })
            .apply {
                // hint 是"下一步该做什么"，让模型能直接把可执行建议转述给用户。
                hintFor(code)?.let { put("hint", it) }
                stage?.let { put("stage", it) }
                // 把本次调用的诊断量一并带上：失败时也要能看到"token 为什么没取到""翻页为什么停"。
                tokenFailure?.let { put("token_missing", it) }
                paginationStop?.let { put("pagination_stop", it) }
                untilWarning?.let { put("until_warning", it) }
                if (paginationPages > 0) put("pages_fetched", paginationPages)
                put("preview", "")
                put("preview_chars", 0)
            }

    private fun stageForCode(code: String): String? = when (code) {
        "SITE_ASSERT_FAILED", "SITE_STATUS_UNEXPECTED" -> "assert"
        "SITE_OUTPUTS_INVALID", "SITE_OUTPUTS_MISSING" -> "outputs"
        "SITE_NOT_JSON", "SITE_EXTRACT_MISSING", "SITE_EMPTY_BODY" -> "extract"
        "SITE_HTTP_ERROR", "SITE_RATE_LIMITED", "SITE_API_ERROR" -> "http"
        else -> null
    }

    /** 修复建议只有一份：SiteSpec。引擎里不再各写一张表，避免两边漂移。 */
    private fun hintFor(code: String): String? = SiteSpec.errorFix(code)


    private data class PagePayload(
        val status: Int,
        val text: String,
        /** 诊断用响应头（限流/鉴权），失败时写进返回。 */
        val headers: Map<String, String> = emptyMap(),
        val finalUrl: String = "",
        /** 全部响应头（键小写）：capture_headers 按名字取任意头。 */
        val allHeaders: Map<String, String> = emptyMap(),
    )

    @Volatile
    private var currentSiteId: String = ""

    /**
     * 构造 multipart 请求体。返回 (字节, Content-Type)。
     *
     * files 的值写成 `arg:参数名`，参数值是本地文件路径；文件读不到就报明确原因，
     * 不发一个空 body 让站点回 400 让人猜。
     */
    private fun buildUpload(
        operation: SiteOperation,
        spec: JSONObject,
        values: Map<String, String>,
    ): Pair<ByteArray, String> {
        val fields = spec.optJSONObject("fields")
        val files = spec.optJSONObject("files")
        val parts = mutableListOf<MultipartPart>()
        val fileParts = mutableListOf<MultipartFilePart>()
        fields?.keys()?.forEach { key ->
            val raw = fields.optString(key)
            parts += MultipartPart(key, Template.apply(raw, values))
        }
        files?.keys()?.forEach { key ->
            val argName = files.optString(key).removePrefix("arg:").trim()
            val path = values["p.$argName"]?.takeIf { it.isNotBlank() } ?: values[argName]
            if (path.isNullOrBlank()) {
                throw SiteOperationException(
                    "SITE_UPLOAD_ARG_MISSING",
                    "upload.files「$key」要用的参数「$argName」没给；调用时传本地文件路径",
                    "precheck",
                )
            }
            val file = File(path.removePrefix("file://").trim())
            if (!file.isFile) {
                throw SiteOperationException(
                    "SITE_UPLOAD_FILE_MISSING",
                    "upload.files「$key」指向的文件不存在：${file.absolutePath}",
                    "precheck",
                )
            }
            val bytes = runCatching { file.readBytes() }.getOrElse { error ->
                throw SiteOperationException(
                    "SITE_UPLOAD_FILE_UNREADABLE",
                    "upload.files「$key」读取失败：${error.javaClass.simpleName}: ${error.message}",
                    "precheck",
                )
            }
            fileParts += MultipartFilePart(
                name = key,
                fileName = file.name,
                contentType = uploadContentType(file.name),
                bytes = bytes,
            )
        }
        val boundary = SiteMultipart.boundary()
        return try {
            SiteMultipart.build(boundary, parts, fileParts) to SiteMultipart.contentType(boundary)
        } catch (error: SiteMultipartException) {
            throw SiteOperationException(error.code, error.message ?: error.code, "precheck")
        }
    }

    private fun uploadContentType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /**
     * `mode=external`：在 Linux 环境执行命令，stdout 当 JSON 喂给后续 extract / card / output。
     *
     * 这是"用成熟上游（yt-dlp / RSSHub 等）而不是自己造规则"的出口：
     * 上游更新只要升级包，不用改这里的代码。
     */
    private fun runExternal(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
        trace: MutableList<JSONObject>?,
    ): kotlin.Result<PagePayload> {
        val raw = step.optString("command").trim()
        if (raw.isEmpty()) {
            return kotlin.Result.failure(
                SiteOperationException("SITE_EXTERNAL_EMPTY_COMMAND", "mode=external 但这一步没有 command", "precheck"),
            )
        }
        val command = Template.apply(raw, values)
        val timeoutMs = step.optLong("timeout_ms", operation.request.timeoutMs)
        val result = SiteExternalRunner.run(context, command, timeoutMs)
        trace?.add(
            JSONObject()
                .put("step", step.optString("id").ifBlank { "external" })
                .put("mode", "external")
                .put("command", result.command)
                .put("exit_code", result.exitCode)
                .put("duration_ms", result.durationMs)
                .put("ok", result.ok),
        )
        if (!result.ok) {
            return kotlin.Result.failure(
                SiteOperationException(
                    result.failureCode,
                    result.failureMessage,
                    if (result.timedOut) "request" else "transport",
                ),
            )
        }
        return kotlin.Result.success(PagePayload(200, result.stdout))
    }

    /** 站点级限速器：同一站点的所有操作共用一个窗口（进程内共用，见 companion）。 */
    private val rateLimiter: SiteRateLimiter get() = sharedRateLimiter

    /** 本次被限速等待的情况；写进返回，让模型知道"慢是因为限速"而不是网络。 */
    @Volatile
    private var rateLimitNote: JSONObject? = null

    /** capture_headers 没取到的那些；写进返回，避免"变量是空的但不知道为什么"。 */
    @Volatile
    private var captureHeaderFailure: String? = null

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
         * 进程内共用的限速器。
         *
         * 试跑（site_test）每次都会新建 runner；限速器放在实例上会让两条通道各算各的窗口，
         * 表现为"试跑不限速、正式调用才限速"。
         */
        internal val sharedRateLimiter = SiteRateLimiter()

        /**
         * 嵌在文本里的 JSON 路径：`$.a.b`、`$.a[0]`、`$.a[*]`。
         *
         * 用"点号开头、到空白或标点为止"的宽松匹配，因为卡片模板里它常和中文混排。
         */
        val PATH_MARKER = Regex("""\$\.[A-Za-z0-9_\-]+(?:\.[A-Za-z0-9_\-]+|\[[^\]]{1,20}\])*""")

        const val PREVIEW_CHARS = 2_000

        /** 这些失败说明"登录态不可信"，需要把站点标记为已过期。 */
        val AUTH_FAILURE_CODES = setOf(
            "SITE_LOGIN_REQUIRED", "SITE_FORBIDDEN", "SITE_TOKEN_MISSING", "SITE_AUTH_FAILED",
        )

        /** 引擎每步自动提供的派生变量，缺参数检查时要放行。 */
        val DERIVED_KEYS = setOf(
            "ts", "ts_ms", "nonce", "uuid", "method", "path", "origin", "host",
            "query_string", "body", "token", "i", "item",
        )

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
        const val IMAGE_BUDGET_BYTES = 40L * 1024 * 1024

        /** 卡片配图下载并发数：8 能更吃满带宽；单张失败不影响其它。 */
        const val IMAGE_DOWNLOAD_CONCURRENCY = 8

        /**
         * 单张图最长等待。
         *
         * 3 秒对国内图床够，但梯子慢时会误杀（12MB 的图可能只下了三分之一）。
         * 5 秒在"慢网也能拿到图"和"不无限等"之间取中；主图排在最前，先拿到的就是它。
         */
        const val IMAGE_DOWNLOAD_TIMEOUT_MS = 8_000L

        /**
         * 整卡配图总墙钟上限。
         *
         * 到点先出卡片，没下完的条目在 image_state 里给数字原因。
         * 8 秒是上限而不是常态：正常网络 1–2 秒就全部完成。
         */
        const val CARD_IMAGE_WALL_CLOCK_MS = 12_000L
    }
}

internal class SiteOperationException(
    val code: String,
    message: String,
    /** 失败发生在哪一步：precheck / sign / url / auth / http / assert / outputs / extract / card。 */
    val stage: String? = null,
) : RuntimeException(message)