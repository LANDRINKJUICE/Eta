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
            // 整份透传：引擎新增的诊断字段（output_note / image_state / image_failures /
            // capture_headers_missing / engine …）以前被白名单裁掉，导致"引擎写了、试跑看不到"，
            // 测试报告只能看到一句 message。
            JSONObject(result.toString()).apply {
                put("ok", result.optBoolean("ok", false))
                put("http_status", result.optInt("http_status", 0))
                if (!has("preview")) put("preview", result.optString("preview"))
                if (!has("preview_chars")) put("preview_chars", result.optInt("preview_chars", 0))
                if (!has("model_text")) put("model_text", result.optString("model_text"))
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
