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
    /** 试跑预览长度：400 太短，47 条热搜只能看到前几条，字段结构都认不全。 */
    private const val PREVIEW_CHARS = 2_000

    fun test(
        context: Context,
        siteId: String,
        operationName: String,
        arguments: JSONObject = JSONObject(),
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
            val result = runner.run(operation, arguments)
            JSONObject()
                .put("ok", result.optBoolean("ok", false))
                .put("http_status", result.optInt("http_status", 0))
                .put("code", result.optString("code"))
                .put("message", result.optString("message"))
                .put("model_text", result.optString("model_text"))
                // 完整数据长度：让调用方知道被截掉多少，而不是只看到开头。
                .put("preview_chars", result.optString("data").length)
                .put("preview", result.optString("data").take(PREVIEW_CHARS))
        } catch (error: Throwable) {
            failure("TEST_FAILED", error.message ?: "试跑失败")
        } finally {
            runCatching { transport.close() }
        }
    }

    private fun failure(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)
}