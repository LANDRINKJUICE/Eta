package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.agent.web.WebRequestException
import io.github.mangi.eta.data.repository.SiteSettingsRepository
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
    fun run(operation: SiteOperation, args: JSONObject): JSONObject {
        if (!SiteSettingsRepository.isEnabled(context, operation.siteId)) {
            return failure(operation, "SITE_DISABLED", "${operation.siteId} 在站点页被关掉了，先打开开关")
        }
        val values = mutableMapOf<String, String>()
        args.keys().forEach { key -> values[key] = args.optString(key) }
        val url = buildUrl(operation, values)
        val body = operation.request.body?.let { Template.apply(it, values) }

        val sign = operation.request.sign.trim()
        if (sign.isNotEmpty() && !sign.startsWith("page:")) {
            // 内置签名器还没实现，明确说清楚，避免发一个注定被拒的请求让人猜。
            return failure(operation, "SIGNER_UNSUPPORTED", "内置签名器「$sign」还没有实现；先用 page: 语法交给页面，或去掉签名试试")
        }
        val response = when (operation.request.mode) {
            "page" -> fetchInPage(operation, url, body)
            else -> fetchDirect(operation, url, body)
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

    private fun buildUrl(operation: SiteOperation, values: Map<String, String>): String {
        val base = Template.apply(operation.request.url, values)
        if (operation.request.query.isEmpty()) return base
        val separator = if (base.contains('?')) '&' else '?'
        val query = operation.request.query.entries.joinToString("&") { (key, raw) ->
            "$key=" + android.net.Uri.encode(Template.apply(raw, values))
        }
        return base + separator + query
    }

    private fun fetchDirect(operation: SiteOperation, url: String, body: String?): Result<PagePayload> = runCatching {
        val response = transport().request(
            rawUrl = url,
            method = operation.request.method,
            headers = headersFor(operation),
            body = body?.toByteArray(),
            contentType = operation.request.contentType,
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
    private fun headersFor(operation: SiteOperation): Map<String, String> {
        val site = SiteCatalog.all(context).firstOrNull { it.id == operation.siteId } ?: return emptyMap()
        return mapOf("Referer" to site.referer, "User-Agent" to SiteCatalog.DESKTOP_UA)
    }

    private fun mapResult(
        operation: SiteOperation,
        payload: PagePayload,
        values: Map<String, String>,
    ): JSONObject {
        val parsed = runCatching { JSONObject(payload.text) }.getOrNull()
            ?: runCatching { JSONArray(payload.text) }.getOrNull()
        if (payload.status !in 200..299) {
            return failure(
                operation,
                statusCode(payload.status),
                "站点返回 HTTP ${payload.status}",
            ).put("http_status", payload.status)
                .put("body_preview", payload.text.take(400))
        }
        val items = if (operation.extract.isNotBlank()) JsonPath.select(parsed, operation.extract) else parsed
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
        envelope.put("data", if (items == null) JSONObject.NULL else items.toString().take(6_000))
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
            for (index in 0 until minOf(items.length(), MAX_CARD_ITEMS)) {
                val element = items.opt(index)
                val scoped = values + mapOf(
                    "i" to index.toString(),
                    "item" to elementToString(element),
                )
                rendered.put(renderItem(itemTemplate, element, scoped))
            }
            output.put("items", rendered)
            if (items.length() > MAX_CARD_ITEMS) {
                output.put("truncated", true).put("total", items.length())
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
            item.put(key, resolveValue(template.optString(key), element, scoped))
        }
        return item
    }

    private fun resolveValue(raw: String, element: Any?, scoped: Map<String, String>): String {
        if (raw.startsWith("$.") || raw == "$") {
            return scalarToString(JsonPath.select(element, raw))
        }
        val itemPattern = Regex("\\$\\{item(\\.[^}]*)?}")
        if (itemPattern.matches(raw)) {
            val suffix = itemPattern.matchEntire(raw)?.groupValues?.get(1).orEmpty()
            return scalarToString(JsonPath.select(element, "$" + suffix))
        }
        return Template.apply(raw, scoped)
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

    private data class PagePayload(val status: Int, val text: String)

    private companion object {
        const val MAX_CARD_ITEMS = 20
    }
}

internal class SiteOperationException(val code: String, message: String) : RuntimeException(message)