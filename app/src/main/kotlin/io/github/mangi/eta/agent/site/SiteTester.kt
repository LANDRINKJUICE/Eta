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
    fun test(context: Context, siteId: String, operationName: String): JSONObject {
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
            val result = runner.run(operation, JSONObject())
            JSONObject()
                .put("ok", result.optBoolean("ok", false))
                .put("http_status", result.optInt("http_status", 0))
                .put("code", result.optString("code"))
                .put("message", result.optString("message"))
                .put("model_text", result.optString("model_text"))
                .put("preview", result.optString("data").take(600))
        } catch (error: Throwable) {
            failure("TEST_FAILED", error.message ?: "试跑失败")
        } finally {
            runCatching { transport.close() }
        }
    }

    private fun failure(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)
}