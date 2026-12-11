package io.github.mangi.eta.agent.web

import android.content.Context
import android.os.SystemClock
import io.github.mangi.eta.agent.device.LocalNetworkPermission
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 联网能力的连通性探针：界面上的「测试连接」与 capability_test 对一个能力真跑一次。
 *
 * 为什么直接用 AgentWebTools / ImageSearchTools 而不是另写请求：这样"界面跑通"才等于"模型调用也跑通"，
 * 参数解析、失败 code 与登录态处理都只有一份实现。测哪个来源由 runtimeConfig 决定：调用方传就用传入的，
 * 不传就按磁盘上当前生效的那份（以前不传默认内置，等于永远在测内置）。
 */
internal object WebToolsProbe {
    private const val WEB_SEARCH = "web_search"
    private const val FETCH_URL = "fetch_url"
    private const val SEARCH_IMAGES = "search_images"
    private const val PREVIEW_CHARS = 200
    /** 工具没给 reason 时的兜底：0 条结果在界面上仍要显示成"通了但没数据"。 */
    private const val EMPTY = "EMPTY"

    /**
     * 对一个能力真跑一次最小调用。
     * capability 只能是 web_search / fetch_url / search_images。
     * 失败必须带 code + 可执行的 message，禁止静默。
     *
     * runtimeConfig 传了就以传入的为准（界面按选中的来源构造）；不传则读磁盘上当前生效的来源，
     * 这样 capability_test 测的是真正会跑的那个后端，而不是永远内置。
     *
     * 阻塞调用：读 CookieManager 与发请求都不能在主线程上做，调用方要放在 Dispatchers.IO（和 SiteTester.test 一样）。
     */
    fun probe(
        context: Context,
        capability: String,
        runtimeConfig: (() -> WebToolsRuntimeConfig)? = null,
    ): JSONObject {
        val started = SystemClock.elapsedRealtime()
        if (capability != WEB_SEARCH && capability != FETCH_URL && capability != SEARCH_IMAGES) {
            return base(capability, SystemClock.elapsedRealtime() - started)
                .put("code", "UNSUPPORTED_CAPABILITY")
                .put("message", "只支持 $WEB_SEARCH / $FETCH_URL / $SEARCH_IMAGES，当前是 $capability")
        }
        // 没传配置就按磁盘上当前生效的那份探：以前默认 WebToolsRuntimeConfig() 是 BUILTIN，
        // capability_test 与界面上没指定来源的两个入口永远在测内置，配了自定义也报"内置可用"。
        val config: () -> WebToolsRuntimeConfig = runtimeConfig ?: { resolvedConfig(context) }
        return try {
            runProbe(context, capability, started, config)
        } catch (failure: Exception) {
            // code 不能用 javaClass.simpleName：Release 混淆后是 v57，结果卡上只剩一个看不懂的编号。
            AndroidAgentLogger.warnThrottled("web_tools_probe_failed") {
                "连通性探测抛异常 capability=$capability error=${failure.javaClass.name}: ${failure.message}"
            }
            base(capability, SystemClock.elapsedRealtime() - started)
                .put("code", failureCode(failure))
                .put(
                    "message",
                    failure.message?.takeIf { it.isNotBlank() } ?: "探测没跑完，工具没给出原因，详见应用日志",
                )
        }
    }

    /**
     * 一次探测内只解析一次：探针会在多处读配置（选后端、拼参数），
     * 中途重读磁盘可能出现「后端取的是 A、密钥取的是 B」。阻塞调用，调用方已在 IO 线程。
     */
    private fun resolvedConfig(context: Context): WebToolsRuntimeConfig =
        runBlocking { WebToolsSettingsRepository.resolveRuntimeConfig(context) }

    /** 内层异常自带的 code 比笼统的 PROBE_FAILED 更能定位问题，有就透传。 */
    private fun failureCode(failure: Throwable): String = when (failure) {
        is WebRequestException -> failure.code
        is WebSearchException -> failure.code
        is WebPageContentException -> failure.code
        is ImageSearchConfigException -> failure.code
        else -> "PROBE_FAILED"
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
                    // 探针按调用方传入配置跑：选中的来源是 DeepSeek/自定义时必须真打那个后端，
                    // 否则结果卡会把远端后端的结果算到「内置」头上。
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
        val count = items?.length() ?: 0
        result.put("ok", true)
            .put("count", count)
            .put("preview", listPreview(items, if (imageSearch) "page_url" else "url"))
        // 0 条是「通了但没数据」，不是失败（工具两种后端都回 ok=true / count=0 / reason=EMPTY）。
        // 只写 count=0 的话，界面上是一张"成功但空白"的卡，所以把工具的 note 挂到 output_note，
        // 结果卡在成功分支会把它当提示显示。
        if (count == 0) {
            result.put("code", raw.optString("reason").ifBlank { EMPTY })
                .put("output_note", raw.optString("note").ifBlank { raw.optString("message") })
        }
        return result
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

    /** 只认工具显式给出的 http_status；从 message 里正则抠状态码已删除（改一句文案就丢，且永远比字段慢一拍）。 */
    private fun failureStatus(raw: JSONObject): Int = raw.optInt("http_status", 0).takeIf { it > 0 } ?: 0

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
