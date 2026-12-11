package io.github.mangi.eta.agent.web

import android.content.Context
import android.os.SystemClock
import io.github.mangi.eta.agent.device.LocalNetworkPermission
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内置来源的连通性探针：界面上的「测试连接」对内置搜索 / 读取 / 搜图真跑一次。
 *
 * 为什么直接用 AgentWebTools / ImageSearchTools 而不是另写请求：这样"界面跑通"才等于"模型调用也跑通"，
 * 参数解析、失败 code 与登录态处理都只有一份实现。
 */
internal object WebToolsProbe {
    private const val WEB_SEARCH = "web_search"
    private const val FETCH_URL = "fetch_url"
    private const val SEARCH_IMAGES = "search_images"
    private const val PREVIEW_CHARS = 200
    private val HTTP_STATUS_IN_MESSAGE = Regex("HTTP (\\d{3})")

    /**
     * 对一个能力真跑一次最小调用。
     * capability 只能是 web_search / fetch_url / search_images。
     * 失败必须带 code + 可执行的 message，禁止静默。
     *
     * 阻塞调用：读 CookieManager 与发请求都不能在主线程上做，调用方要放在 Dispatchers.IO（和 SiteTester.test 一样）。
     */
    fun probe(
        context: Context,
        capability: String,
        runtimeConfig: () -> WebToolsRuntimeConfig = { WebToolsRuntimeConfig() },
    ): JSONObject {
        val started = SystemClock.elapsedRealtime()
        if (capability != WEB_SEARCH && capability != FETCH_URL && capability != SEARCH_IMAGES) {
            return base(capability, SystemClock.elapsedRealtime() - started)
                .put("code", "UNSUPPORTED_CAPABILITY")
                .put("message", "只支持 $WEB_SEARCH / $FETCH_URL / $SEARCH_IMAGES，当前是 $capability")
        }
        return try {
            runProbe(context, capability, started, runtimeConfig)
        } catch (failure: Exception) {
            val name = failure.javaClass.simpleName
            base(capability, SystemClock.elapsedRealtime() - started)
                .put("code", name)
                .put("message", "$name: ${failure.message ?: "无详细信息"}")
        }
    }

    private fun runProbe(
        context: Context,
        capability: String,
        started: Long,
        runtimeConfig: () -> WebToolsRuntimeConfig,
    ): JSONObject {
        val sessions = SiteSessions.current(context)
        val transport = WebHttpTransport(AgentHttpClient.client, sessions.cookieJar())
        var webTools: AgentWebTools? = null
        var raw: JSONObject? = null
        return try {
            val text = when (capability) {
                WEB_SEARCH, FETCH_URL -> AgentWebTools(
                    transport = transport,
                    sessions = sessions,
                    localNetworkAccess = { LocalNetworkPermission.accessState(context).name.lowercase(Locale.ROOT) },
                    // 探针只测内置来源：后端固定 BUILTIN。跟着设置走的话，用户选了 DeepSeek/自定义时，
                    // 这张卡会把远端后端的结果算到「内置」头上。
                    runtimeConfig = runtimeConfig,
                ).also { webTools = it }.execute(capability, probeArguments(capability))
                else -> ImageSearchTools(context, transport, runtimeConfig = runtimeConfig)
                    .search(probeArguments(capability)).toString()
            }
            val parsed = JSONObject(text).also { raw = it }
            summarize(capability, parsed, SystemClock.elapsedRealtime() - started)
        } finally {
            if (capability == SEARCH_IMAGES) raw?.optJSONArray("items")?.let(::deleteProbeImages)
            // AgentWebTools.close() 内部就是 transport.close()；两处都关，工具没构造成功时通道也不漏。
            runCatching { webTools?.close() }
            runCatching { transport.close() }
        }
    }

    /** 参数固定，失败时不用先怀疑探测词：固定词、3 条、500 字。 */
    private fun probeArguments(capability: String): JSONObject = when (capability) {
        WEB_SEARCH -> JSONObject().put("query", "example").put("max_results", 3)
        FETCH_URL -> JSONObject().put("url", "https://example.com/").put("max_chars", 500)
        else -> JSONObject().put("query", "example").put("count", 3)
    }

    private fun summarize(capability: String, raw: JSONObject, elapsedMs: Long): JSONObject {
        val result = base(capability, elapsedMs)
        if (!raw.optBoolean("ok", false)) return toolFailure(result, raw)
        if (capability == FETCH_URL) {
            val text = raw.optString("text")
            val status = raw.optInt("http_status", 0)
            // 工具自己把 200 空正文标成 empty_content（"不算取到内容"）并给了改用 browser_use 的建议；
            // 探针跟着判失败，否则界面上是一张"成功但 0 字"的卡。
            val emptyNote = raw.optString("empty_content")
            if (emptyNote.isNotBlank()) {
                return result.put("code", "EMPTY_CONTENT").put("message", emptyNote).put("http_status", status)
            }
            return result.put("ok", true).put("http_status", status)
                .put("count", text.length)
                .put("preview", takeCompleteCharacters(text, PREVIEW_CHARS))
        }
        val imageSearch = capability == SEARCH_IMAGES
        val items = raw.optJSONArray(if (imageSearch) "items" else "results")
        // web_search / search_images 的成功结果不带 http_status（工具没透出）：保持 0 = 未知，
        // 不填一个没观测到的 200。
        return result.put("ok", true)
            .put("count", items?.length() ?: 0)
            .put("preview", listPreview(items, if (imageSearch) "page_url" else "url"))
    }

    private fun toolFailure(result: JSONObject, raw: JSONObject): JSONObject {
        val message = raw.optString("message").ifBlank { "工具返回失败但没有给出原因" }
        // 超时 / 网络 / 鉴权失败时工具会附带本地网络授权状态，固定字段放不下，只能并进 message。
        val access = raw.optString("local_network_access")
        return result
            .put("code", raw.optString("code").ifBlank { "TOOL_FAILURE" })
            .put("message", if (access.isBlank()) message else "$message（本地网络访问：$access）")
            .put("http_status", failureStatus(raw))
    }

    /**
     * ImageSearchTools 把搜索页的 WebRequestException 统一吞成 IMAGE_SEARCH_FAILED，状态码只剩在 message 里；
     * 不改现有文件，只能从这句里还原，界面的 HTTP 行才有值。匹配不到就是 0（未知）。
     */
    private fun failureStatus(raw: JSONObject): Int =
        raw.optInt("http_status", 0).takeIf { it > 0 }
            ?: HTTP_STATUS_IN_MESSAGE.find(raw.optString("message"))?.groupValues?.get(1)?.toIntOrNull()
            ?: 0

    /** 搜索与搜图的结果都是「标题 + 链接」；拼成能直接读的几行再截断，原始 JSON 没人看得下去。 */
    private fun listPreview(items: JSONArray?, linkKey: String): String {
        if (items == null) return ""
        val lines = (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            "${index + 1}. ${item.optString("title")} ${item.optString(linkKey)}".trim()
        }
        return takeCompleteCharacters(lines.joinToString("\n"), PREVIEW_CHARS)
    }

    /**
     * 探针的结果卡只有文本预览，这几张图没人引用；不删的话每点一次测试就在 filesDir 里多留最多 6MB 孤儿文件
     * （每张上限 2MB × 3 张）。删不掉只留日志，不影响探测结论。
     */
    private fun deleteProbeImages(items: JSONArray?) {
        if (items == null) return
        for (index in 0 until items.length()) {
            val path = items.optJSONObject(index)?.optString("local_path").orEmpty()
            if (path.isBlank()) continue
            val deleted = runCatching { File(path).delete() }.getOrDefault(false)
            if (!deleted) {
                AndroidAgentLogger.warnThrottled("web_tools_probe_image_cleanup_failed") {
                    "探针图片清理失败：$path"
                }
            }
        }
    }

    /** 八个字段永远齐全：调用方按固定键名读，缺一个键在界面上就是"没反应"。 */
    private fun base(capability: String, elapsedMs: Long): JSONObject = JSONObject()
        .put("ok", false)
        .put("capability", capability)
        .put("code", "")
        .put("message", "")
        .put("http_status", 0)
        .put("count", 0)
        .put("elapsed_ms", elapsedMs)
        .put("preview", "")
}
