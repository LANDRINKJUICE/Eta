package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.web.WebHttpTransport
import org.json.JSONObject

/**
 * 界面上的"试跑"：拿当前登录态真打一次，只回状态与预览。
 *
 * 和模型调用同一个执行器，保证"界面能跑通 = 模型也能跑通"，不搞两套逻辑。
 */
internal object SiteTester {
    fun test(
        context: Context,
        siteId: String,
        operationName: String,
        arguments: JSONObject = JSONObject(),
        dryRun: Boolean = false,
        trace: Boolean = false,
    ): JSONObject {
        val site = SiteCatalog.all(context).firstOrNull { it.id == siteId }
            ?: return failure("SITE_NOT_FOUND", "站点不存在：$siteId")
        val operation = site.operations.firstOrNull { it.name == operationName }
            ?: return failure("SITE_OPERATION_NOT_FOUND", "站点没有操作「$operationName」")

        val transport = WebHttpTransport(
            AgentHttpClient.client,
            SiteSessions.load(SiteCatalog.all(context)).cookieJar(),
        )
        return try {
            val runner = SiteOperationRunner(
                context = context,
                browser = { BrowserSessionRegistry.get("site-test-$siteId") },
                transport = { transport },
            )
            // 参数与模型调用走同一条解析：定义里的 default 会先填上，再被 arguments 覆盖。
            // 之前这里固定传空对象，导致"定义写着可选、试跑却报必填"。
            val result = runner.run(operation, arguments, dryRun = dryRun, trace = trace)
            JSONObject()
                .put("ok", result.optBoolean("ok", false))
                .put("http_status", result.optInt("http_status", 0))
                .put("code", result.optString("code"))
                .put("message", result.optString("message"))
                .put("model_text", result.optString("model_text"))
                // Runner 已经给出 preview / preview_chars，直接透传。
                // 之前这里读 data 自己截，而 runSiteTest 又读 preview，字段名断了两次。
                .put("preview_chars", result.optInt("preview_chars", 0))
                .put("preview", result.optString("preview"))
                // 诊断字段必须透传：不带上的话，试跑界面和模型都看不到
                // "token 没取到""翻页为什么停"，只能靠猜。
                .apply {
                    listOf("token_missing", "token_note", "pagination_stop", "until_warning")
                        .forEach { key ->
                            if (result.has(key)) put(key, result.opt(key))
                        }
                    if (result.has("pages_fetched")) {
                        put("pages_fetched", result.optInt("pages_fetched", 0))
                    }
                    if (result.has("dry_run")) put("dry_run", result.optBoolean("dry_run", false))
                    if (result.has("requests")) put("requests", result.optJSONArray("requests"))
                    if (result.has("trace")) put("trace", result.optJSONArray("trace"))
                    if (result.has("note")) put("note", result.optString("note"))
                }
        } catch (error: Throwable) {
            failure("TEST_FAILED", error.message ?: "试跑失败")
        } finally {
            runCatching { transport.close() }
            // 试跑用的是一次性会话：用完就释放它的 WebView，否则每试跑一个站点就多留一个
            // （每个几十 MB），几个站点下来会把内存吃紧到卡死。
            runCatching { BrowserSessionRegistry.releaseIdlePage("site-test-$siteId") }
        }
    }

    private fun failure(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)
}