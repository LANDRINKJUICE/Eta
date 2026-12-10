package io.github.mangi.eta.agent.site

import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点定义 ↔ JSON 文本。
 *
 * 编辑内置站点时要把代码里的定义变成一份可改的 JSON，[encode] 负责这一步；
 * 写回时仍走 [SiteStore] 的校验，保证"导入"和"覆盖"是同一种格式、同一套规则。
 */
internal object SiteJson {
    /**
     * 内部改写用：保留 sign_secret。
     *
     * site_read / 编辑器必须继续走 encode()，否则密钥会回显给模型；
     * 但 capability 绑定只是改一个字段并写回，不能把原有 sign_secret 抹掉。
     */
    fun encodeForRewrite(site: SiteDefinition): String = encode(site, includeSignSecret = true)

    /** 给模型和编辑器看：sign_secret 只回"已配置"，不回明文。 */
    fun encode(site: SiteDefinition): String = encode(site, includeSignSecret = false)

    private fun encode(site: SiteDefinition, includeSignSecret: Boolean): String = JSONObject()
        .put("eta_site", 1)
        .put("id", site.id)
        .put("name", site.name)
        .put("domains", JSONArray(site.domains))
        .put(
            "login",
            JSONObject()
                .put("url", site.loginUrl)
                .put("cookie", site.loginCookie),
        )
        .put("http", JSONObject().put("referer", site.referer))
        // 只导出 auth；secrets 永远不导出（否则编辑一次就把密码写进文本了）。
        .apply { site.auth?.let { put("auth", it) } }
        .put(
            "operations",
            JSONArray().also { array ->
                site.operations.forEach { operation -> array.put(encodeOperation(operation, includeSignSecret)) }
            },
        )
        .toString(2)

    private fun encodeOperation(operation: SiteOperation, includeSignSecret: Boolean): JSONObject = JSONObject()
        .put("name", operation.name)
        .put("title", operation.title)
        .put("description", operation.description)
        .put("writes", operation.writes)
        .put("parameters", JSONObject(operation.parametersJson))
        .apply { operation.request.html?.let { put("html", it) } }
        .apply { if (operation.capability.isNotEmpty()) put("capability", operation.capability) }
        .put(
            "request",
            JSONObject()
                .put("mode", operation.request.mode)
                .put("page", operation.request.page)
                .put("method", operation.request.method)
                .put("url", operation.request.url)
                .put("query", JSONObject().also { query ->
                    operation.request.query.forEach { (key, value) -> query.put(key, value) }
                })
                .put("body", operation.request.body ?: JSONObject.NULL)
                .put("content_type", operation.request.contentType)
                .put("sign", operation.request.sign)
                .put("sign_source", operation.request.signSource)
                .put("sign_target", operation.request.signTarget)
                // sign_secret 不导出：它会被 site_read 直接回给模型，等于明文泄密。
                // 需要密钥的签名请用 sign_expr + ${'$'}{secret.x}（密钥存在独立文件里）。
                .apply {
                    if (operation.request.signSecret.isNotEmpty()) {
                        if (includeSignSecret) {
                            put("sign_secret", operation.request.signSecret)
                        } else {
                            put("sign_secret_configured", true)
                        }
                    }
                }
                .put("headers", JSONObject().also { headers ->
                    operation.request.headers.forEach { (key, value) -> headers.put(key, value) }
                })
                .put("body_format", operation.request.bodyFormat)
                .put("token_source", operation.request.tokenSource)
                .put("token_header", operation.request.tokenHeader)
                .put("token_prefix", operation.request.tokenPrefix)
                .put("steps", JSONArray().also { steps ->
                    operation.request.steps.forEach { step -> steps.put(step) }
                })
                .put("flow", JSONArray().also { flow ->
                    operation.request.flow.forEach { step -> flow.put(step) }
                })
                .put("sign_expr", operation.request.signExpr)
                .put("sign_inputs", JSONObject().also { inputs ->
                    operation.request.signInputs.forEach { (key, value) -> inputs.put(key, value) }
                })
                .apply { operation.request.signOptions?.let { put("sign_options", it) } }
                .apply { operation.request.capture?.let { put("outputs", it) } }
                // 漏导出这两个字段会让"绑定能力时重写定义"把它们静默抹掉。
                .apply { operation.request.expectedStatus?.let { put("expected_status", it) } }
                .apply {
                    if (operation.request.successCriteria.isNotEmpty()) {
                        put("successCriteria", operation.request.successCriteria)
                    }
                }
                .put("rate_limit_rpm", operation.request.rateLimitRpm)
                .apply {
                    operation.request.upload?.let { put("upload", it) }
                    if (operation.request.command.isNotEmpty()) put("command", operation.request.command)
                }
                .put("retry", operation.request.retry)
                .put("timeout_ms", operation.request.timeoutMs)
                .apply {
                    if (operation.request.captureHeaders.isNotEmpty()) {
                        put("capture_headers", JSONObject().also { obj ->
                            operation.request.captureHeaders.forEach { (k, v) -> obj.put(k, v) }
                        })
                    }
                    if (operation.request.ifExpr.isNotEmpty()) put("if", operation.request.ifExpr)
                    if (operation.request.foreach.isNotEmpty()) put("foreach", operation.request.foreach)
                    if (operation.request.foreachAs != "it") put("as", operation.request.foreachAs)
                }
                .put("result_format", operation.request.resultFormat)
                .put("output", operation.request.output)
                .apply {
                    if (operation.request.toolNameOverride.isNotEmpty()) {
                        put("tool_name", operation.request.toolNameOverride)
                    }
                }
        )
        .put("extract", operation.extract)
        .put("card", operation.card ?: JSONObject.NULL)
        .put("model_text", operation.modelText)
        .apply { operation.pagination?.let { put("pagination", it) } }
}