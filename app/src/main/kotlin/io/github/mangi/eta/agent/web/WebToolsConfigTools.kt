package io.github.mangi.eta.agent.web

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.model.CustomWebFetchConfig
import io.github.mangi.eta.data.model.CustomWebImageConfig
import io.github.mangi.eta.data.model.CustomWebSearchConfig
import io.github.mangi.eta.data.model.WebHttpMethod
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 让模型自己管理三个网页能力的自定义接口配置。
 *
 * 与设置页共用同一份 Repository：模型写完后界面立刻看到，界面改完后 status 读到的也是同一份。
 * 每个能力可以存多份具名接口（CustomEndpoint），其中一份生效；status/list 只回 id、名字、
 * 遮蔽后的地址与布尔密钥状态，正文与请求头只在生效接口的 custom 里出现，且同样遮蔽。
 * 密钥走独立的加密凭据存储：旧字段按能力一份、接口级按 endpoint_id 一份，一律只写不读。
 * 写盘与回读失败都带 code / stage / 原因，不做静默降级。
 */
internal object WebToolsConfigTools {
    const val SEARCH = "web_search_config"
    const val FETCH = "fetch_url_config"
    const val IMAGES = "search_images_config"

    private val names: Set<String> = setOf(SEARCH, FETCH, IMAGES)

    private const val STATUS = "status"
    private const val LIST = "list"
    private const val SET = "set"
    private const val USE = "use"
    private const val DELETE = "delete"
    private const val CLEAR = "clear"

    /** 顺序就是报错里给模型的清单顺序：读现状 → 列清单 → 写 / 切 / 删 → 清空。 */
    private val ACTIONS = listOf(STATUS, LIST, SET, USE, DELETE, CLEAR)

    /** 只接受 action 的 action：其余字段传进来必须报错，否则 clear 会被当成 delete 用掉。 */
    private val META_FIELDS = setOf("action")

    /** 只接受 action + endpoint_id 的 action。 */
    private val ENDPOINT_ID_FIELDS = setOf("action", "endpoint_id")

    /** 只随 status 的 custom 块与生效状态出现的字段：list 要撤掉整块，不能留下半截遮蔽标记。 */
    private val CUSTOM_FIELDS = listOf(
        "custom", "custom_source",
        "url_masked", "url_note", "body_masked", "body_note", "headers_masked", "headers_note",
        "body_ignored", "body_disabled_note", "content_field_note",
    )

    internal const val MAX_FIELD_NAME_CHARS = 128
    internal const val MAX_TEMPLATE_CHARS = 16_000
    internal const val MAX_KEY_CHARS = 2_048
    internal const val MAX_NAME_CHARS = 64
    internal const val MAX_ID_CHARS = 64

    /**
     * 写法合法的占位符：`{{` 紧接标识符、紧接着 `}}`，中间不留空白。
     *
     * 运行时是字面量 `replace("{{query}}", …)`，所以 `{{ query }}`（带空格）原样发给接口、
     * 永远不被替换。以前校验先 trim 再比对，等于认定它会替换，模型存进一份看着合法、
     * 跑起来带着 `{{ query }}` 的死配置。这里按运行时的严格形状认，宽松形状只用来抓出来报错。
     *
     * 结尾两个 `}` 必须转义：Android 的正则不认裸 `}`，写成 `}}` 会在类初始化时抛
     * PatternSyntaxException，整个工具对象连带 ExceptionInInitializerError 一起崩。
     */
    private val PLACEHOLDER = Regex("""\{\{([A-Za-z0-9_]+)\}\}""")

    /** 长得像占位符就抓出来：写法不规范的（含空白、中文、`)` 之类）也要报错，不能当成普通文本放过去。 */
    private val PLACEHOLDER_TOKEN = Regex("""\{\{[^{}]*\}\}""")

    /**
     * 每个能力运行时真正会替换的占位符。校验比运行时宽，等于让模型存进一份
     * 「看着合法、跑起来原样带着 {{…}}」的死配置，所以这里必须和运行时一样窄。
     */
    private val ALLOWED_URL_PLACEHOLDERS: Map<String, Set<String>> = mapOf(
        SEARCH to setOf("query", "raw_query", "count"),
        FETCH to setOf("url", "raw_url"),
        IMAGES to setOf("query", "raw_query", "query_json", "count", "page"),
    )

    // body 渲染器比 URL 窄：搜索/搜图 body 不替换 raw_query，读取 body 只有 url/url_json。
    private val ALLOWED_BODY_PLACEHOLDERS: Map<String, Set<String>> = mapOf(
        SEARCH to setOf("query", "query_json", "count"),
        FETCH to setOf("url", "url_json"),
        IMAGES to setOf("query", "query_json", "count", "page"),
    )

    /** 名字里带这些片段的一律当凭据：auth/sign/pass 覆盖 X-Auth、X-Signature、X-Password，其余覆盖 key/token/cookie 类。 */
    private val SENSITIVE_NAME = Regex("auth|sign|pass|key|token|secret|cookie", RegexOption.IGNORE_CASE)

    /** `"名字": 值` 整对；第二个分组是名字，第三个分组是要打码的值。占有量词避免长模板上回溯爆炸。 */
    private val JSON_FIELD = Regex(
        "(\"((?:[^\"\\\\]|\\\\.)*+)\"\\s*:\\s*)(\"(?:[^\"\\\\]|\\\\.)*+\"|[-+]?\\d++(?:\\.\\d++)?|true|false|null)",
    )

    /** 表单体（a=1&b=2）没有引号，JSON 规则盖不到，按同样的名字规则再扫一遍。 */
    private val FORM_FIELD = Regex("([A-Za-z0-9_.-]++)=([^&\\s\"']*)")

    fun execute(context: Context, name: String, args: JSONObject): JSONObject = runBlocking {
        val tool = name.takeIf { it in names }
            ?: return@runBlocking failure(name, "", "UNKNOWN_TOOL", "validate", "未知配置工具：$name")
        var action = ""
        try {
            action = optionalText(args, "action")?.trim()?.lowercase(Locale.ROOT)
                ?: throw invalid("action 必填：${ACTIONS.joinToString(" / ")}")
            // 所有 action 都先过字段校验：status 带 api_key 曾经静默成功，密钥就这么丢了。
            rejectUnknownFields(tool, action, args)
            when (action) {
                STATUS -> snapshot(context, tool, action, readState(context))
                LIST -> listing(context, tool, action)
                SET -> update(context, tool, action, args)
                USE -> switchTo(context, tool, action, args)
                DELETE -> remove(context, tool, action, args)
                CLEAR -> reset(context, tool, action)
                else -> throw invalid("action 只能是 ${ACTIONS.joinToString(" / ")}，当前是「$action」")
            }
        } catch (problem: ConfigFailure) {
            failure(
                tool,
                action,
                problem.code,
                problem.stage,
                problem.message.orEmpty(),
                JSONObject()
                    .put("attempt", JSONObject().put("tool", tool).put("action", action))
                    .put("expected", problem.code),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 意外失败也要带 action：模型只看返回分不清是 status 读炸了还是 set 写炸了。
            AndroidAgentLogger.warnThrottled("web_config_failure") {
                "配置工具意外失败 tool=$tool action=$action error=${error.javaClass.name}: ${error.message}"
            }
            failure(tool, action, "WEB_CONFIG_FAILED", "unexpected", describe(error), diagnose(error, tool, action, capabilityOfTool(tool)))
        } catch (error: Throwable) {
            // ExceptionInInitializerError / NoClassDefFoundError 不是 Exception：
            // 类初始化失败时整个工具都用不了，必须报稳定的 code，不能把混淆后的类名丢给模型。
            failure(
                tool,
                action,
                "WEB_CONFIG_TOOL_UNAVAILABLE",
                "init",
                "配置工具初始化失败：${describe(error)}",
                diagnose(error, tool, action, capabilityOfTool(tool)),
            )
        }
    }

    /**
     * 列表只回清单：要看某一份的完整字段，先 use 它再 status。
     * 模型拿不到别的接口的 body，就不会把一份接口的正文抄进另一份。
     */
    private suspend fun listing(context: Context, tool: String, action: String): JSONObject =
        snapshot(context, tool, action, readState(context)).apply {
            // 带 custom 的那几个字段（含遮蔽标记）跟着 custom 一起撤掉，否则会出现"有遮蔽说明却没有内容"。
            CUSTOM_FIELDS.forEach { field -> remove(field) }
            put("note", "以上是该能力已保存的接口；body、请求头与遮蔽标记只在 status 里给，展示当前生效接口。")
        }

    private suspend fun update(context: Context, tool: String, action: String, args: JSONObject): JSONObject {
        val capability = capability(tool)
        val draft = parseDraft(tool, args)
        val requestedId = optionalEndpointId(args)
        val requestedName = optionalText(args, "name")?.trim()?.takeIf { it.isNotEmpty() }
        if (requestedId == null && draft.url == null) {
            throw invalid("set 新建接口时必须给 url（完整 HTTP(S) 地址）；要改已有接口请带 endpoint_id")
        }
        if (requestedId != null && !draft.hasConfig && draft.apiKey == null && requestedName == null) {
            throw invalid("set 没有任何要改的字段；只想切换生效接口请用 action=use，只改名请带 name")
        }
        // 读-改-写走事务：两次 set 交错时，后写者会用旧列表覆盖前一份刚存的新接口。
        val next = persist("settings") {
            WebToolsSettingsRepository.updateSettings { settings ->
                val existing = WebToolsSettingsRepository.endpointsFor(settings, capability)
                val target = requestedId?.let { id ->
                    existing.firstOrNull { it.id == id } ?: throw missingEndpoint(id, existing, settings)
                }
                val base = target ?: seedEndpoint(tool, capability)
                val merged = base.copy(
                    id = target?.id.orEmpty(),
                    method = draft.method ?: base.method,
                    url = draft.url ?: base.url,
                    headersText = draft.headersText ?: base.headersText,
                    bodyTemplate = draft.bodyTemplate ?: base.bodyTemplate,
                    resultsPath = draft.resultsPath ?: base.resultsPath,
                    titleField = draft.titleField ?: base.titleField,
                    urlField = draft.urlField ?: base.urlField,
                    snippetField = draft.snippetField ?: base.snippetField,
                    contentField = draft.contentField ?: base.contentField,
                    imageField = draft.imageField ?: base.imageField,
                    thumbField = draft.thumbField ?: base.thumbField,
                    pageField = draft.pageField ?: base.pageField,
                )
                val knownIds = existing.map { it.id }.toSet()
                val renamed = merged.copy(name = endpointName(requestedName, target, existing, merged))
                val upserted = WebToolsSettingsRepository.upsertEndpoint(settings, renamed)
                // 新建时 id 由仓库生成，只能在返回结果里认回来。
                // **必须只在本次能力里找**：整个 endpoints 里"不在本能力旧集合"的第一份，
                // 可能是别家能力的 legacy-search，认回来就会拿它去 selectEndpoint(本能力) 而炸。
                val written = upserted.endpoints.firstOrNull {
                    it.capability == capability &&
                        (if (target == null) it.id !in knownIds else it.id == target.id)
                } ?: throw ConfigFailure(
                    "WEB_CONFIG_UNWRITABLE",
                    "settings",
                    "保存后没能在设置里找回这份接口（$tool）；已保存的接口：${
                        upserted.endpoints.filter { it.capability == capability }.joinToString { it.id }
                            .ifBlank { "无" }
                    }。密钥未写入",
                )
                // 认回来的必须属于本次能力：跨能力认领会把别家的 id 拿去 selectEndpoint 直接炸。
                check(written.capability == capability) {
                    "内部错误：认领到别家能力的接口 ${written.id}（${written.capability}）"
                }
                WebToolsSettingsRepository.selectEndpoint(upserted, capability, written.id)
                    .withBackend(tool, WebToolBackend.CUSTOM)
            }
        }
        val updated = WebToolsSettingsRepository.activeEndpoint(next, capability)
            ?: throw ConfigFailure(
                "WEB_CONFIG_UNWRITABLE",
                "settings",
                "接口没有落在生效位（$tool），密钥未写入；重试同一组参数即可",
            )
        var keyNote = ""
        val apiKey = draft.apiKey
        if (apiKey != null) {
            keyNote = try {
                // 写密钥也走事务与同一个入口：legacy 接口要顺带写老字段，清空要两边一起清。
                persist("credentials") {
                    WebToolsSettingsRepository.updateCredentials(context) { credentials ->
                        WebToolsSettingsRepository.withEndpointApiKey(credentials, updated.id, capability, apiKey)
                    }
                }
                // 传空串是"清密钥"，回"已写入"就是假话。
                if (apiKey.isBlank()) "密钥已清除。" else "密钥已写入（只写不读）。"
            } catch (problem: ConfigFailure) {
                // 配置已经在盘上了：必须点名 id，模型带 endpoint_id 重试只补密钥，不必重写整份接口。
                throw ConfigFailure(
                    problem.code,
                    problem.stage,
                    "接口「${WebToolsSettingsRepository.endpointName(updated)}」（${updated.id}）已保存，但密钥未写入：" +
                        "${problem.message.orEmpty()}；带 endpoint_id=${updated.id} 和 api_key 重试即可只补密钥",
                )
            }
        }
        // GET 带请求体是"存了但不会发"：不说明的话，模型会以为 body_template 生效，
        // 对着一个只收到 URL 的接口反复调参。
        val bodyIgnored = updated.method == WebHttpMethod.GET && updated.bodyTemplate.isNotBlank()
        // body_ignored 由 snapshot 统一给出，这里只补一句人话：本轮的 note 要说清"保存了但不生效"。
        return snapshot(context, tool, action, readState(context)).apply {
            put("endpoint_id", updated.id)
            put("endpoint_name", WebToolsSettingsRepository.endpointName(updated))
            put("created", requestedId == null)
            put("updated_fields", JSONArray(allowedFields(tool).filter { it != "action" && args.has(it) }))
            put("note", buildString {
                append(if (requestedId == null) "已新建接口「" else "已更新接口「")
                append(WebToolsSettingsRepository.endpointName(updated))
                append("」（${updated.id}）并设为生效；未传的字段")
                append(if (requestedId == null) "取该能力默认值。" else "保持原值。")
                if (bodyIgnored) {
                    append("注意：method=GET 不会发送请求体，已保存的 body_template 不会带出去；要用请求体请把 method 改成 POST。")
                }
                append(keyNote)
                append(sitePriorityNote(context, tool))
            })
        }
    }

    /** 只切生效项，不动配置：改字段用 set，别为了切换顺手重写一份接口。 */
    private suspend fun switchTo(context: Context, tool: String, action: String, args: JSONObject): JSONObject {
        val capability = capability(tool)
        val endpointId = requireEndpointId(action, args)
        val next = persist("settings") {
            WebToolsSettingsRepository.updateSettings { settings ->
                val existing = WebToolsSettingsRepository.endpointsFor(settings, capability)
                val target = existing.firstOrNull { it.id == endpointId }
                    ?: throw missingEndpoint(endpointId, existing, settings)
                WebToolsSettingsRepository.selectEndpoint(settings, capability, target.id)
                    .withBackend(tool, WebToolBackend.CUSTOM)
            }
        }
        val active = WebToolsSettingsRepository.activeEndpoint(next, capability)
            ?: throw ConfigFailure("WEB_CONFIG_UNWRITABLE", "settings", "切换后没有生效接口（$tool）；请重试")
        val name = WebToolsSettingsRepository.endpointName(active)
        return snapshot(context, tool, action, readState(context)).apply {
            put("endpoint_id", endpointId)
            put("endpoint_name", name)
            put("note", "已切换到接口「$name」（$endpointId），配置未改。${sitePriorityNote(context, tool)}")
        }
    }

    private suspend fun remove(context: Context, tool: String, action: String, args: JSONObject): JSONObject {
        val capability = capability(tool)
        val endpointId = requireEndpointId(action, args)
        var removed: CustomEndpoint? = null
        var wasActive = false
        persist("settings") {
            WebToolsSettingsRepository.updateSettings { settings ->
                val existing = WebToolsSettingsRepository.endpointsFor(settings, capability)
                val target = existing.firstOrNull { it.id == endpointId }
                    ?: throw missingEndpoint(endpointId, existing, settings)
                removed = target
                wasActive = WebToolsSettingsRepository.activeEndpoint(settings, capability)?.id == endpointId
                var after = WebToolsSettingsRepository.deleteEndpoint(settings, capability, endpointId)
                if (WebToolsSettingsRepository.endpointsFor(after, capability).isEmpty()) {
                    // 仓库删到空会自己回内置；这里再钉一次，免得后端停在 CUSTOM 指向一份不存在的接口。
                    after = after.withBackend(tool, WebToolBackend.BUILTIN)
                }
                after
            }
        }
        val deleted = removed ?: throw ConfigFailure(
            "WEB_CONFIG_UNWRITABLE",
            "settings",
            "删除后没能确认被删的接口（$tool），密钥未清；请到设置页手动清除",
        )
        // 删掉的接口还要把它的密钥一起清：legacy 接口的密钥在老字段里，不清 status 会谎报"已配置"。
        val keyNote = dropEndpointKey(context, capability, deleted)
        val name = WebToolsSettingsRepository.endpointName(deleted)
        return snapshot(context, tool, action, readState(context)).apply {
            put("deleted_endpoint_id", endpointId)
            put("deleted_endpoint_name", name)
            put("was_active", wasActive)
            put("note", buildString {
                append("已删除接口「$name」（$endpointId）")
                if (wasActive) append("，它原来是生效项，已自动切到剩余第一份；没有剩余则回内置来源")
                append("。")
                append(keyNote)
                append(sitePriorityNote(context, tool))
            })
        }
    }

    private suspend fun reset(context: Context, tool: String, action: String): JSONObject {
        val capability = capability(tool)
        val removed = mutableListOf<String>()
        persist("settings") {
            WebToolsSettingsRepository.updateSettings { settings ->
                val existing = WebToolsSettingsRepository.endpointsFor(settings, capability)
                removed.clear()
                removed.addAll(existing.map { it.id })
                // 逐份删走仓库：生效 id 的回落规则在仓库里，自己过滤 endpoints 会漏掉那份状态。
                var after = settings
                existing.forEach { after = WebToolsSettingsRepository.deleteEndpoint(after, capability, it.id) }
                when (tool) {
                    SEARCH -> after.copy(searchBackend = WebToolBackend.BUILTIN, customSearch = CustomWebSearchConfig())
                    FETCH -> after.copy(fetchBackend = WebToolBackend.BUILTIN, customFetch = CustomWebFetchConfig())
                    else -> after.copy(imageBackend = WebToolBackend.BUILTIN, customImage = CustomWebImageConfig())
                }
            }
        }
        // 凭据解不开时不能让整个 clear 失败：配置与来源已经回到内置，密钥尽力清并把原因带回去。
        var keySummary = "密钥已清"
        var keyCleared = false
        try {
            persist("credentials") {
                WebToolsSettingsRepository.updateCredentials(context) { credentials ->
                    var cleared = credentials
                    // 接口没了密钥还在，等于把秘密留在加密存储里没人认领：按 id 逐个清，走同一个入口。
                    removed.forEach { id ->
                        cleared = WebToolsSettingsRepository.withEndpointApiKey(cleared, id, capability, "")
                    }
                    // 老字段单独清：可能只填了密钥没填地址，此时 legacy 接口根本没被合成出来。
                    when (tool) {
                        SEARCH -> cleared.copy(customSearchApiKey = "")
                        FETCH -> cleared.copy(customFetchApiKey = "")
                        else -> cleared.copy(customImageApiKey = "")
                    }
                }
            }
            keyCleared = true
        } catch (problem: ConfigFailure) {
            keySummary = "密钥未清（${problem.code}：${problem.message.orEmpty()}），请到设置页手动清除"
        }
        return snapshot(context, tool, action, readStateAfterClear(context)).apply {
            put("cleared", JSONArray().apply {
                put("custom_config")
                put("endpoints")
                if (keyCleared) put("api_key")
            })
            put("deleted_endpoint_ids", JSONArray(removed.toList()))
            put("note", "已删除 $capability 的全部 ${removed.size} 份已保存接口、清空自定义配置并切回内置来源；$keySummary。${sitePriorityNote(context, tool)}")
        }
    }

    /** site_taken 与执行侧、目录侧用同一个查询入口，避免界面说 A、实际跑 B。 */
    private fun snapshot(context: Context, tool: String, action: String, state: State): JSONObject {
        val capability = capability(tool)
        val provider = SiteCapabilities.providerOf(context, capability)
        val active = WebToolsSettingsRepository.activeEndpoint(state.settings, capability)
        // 生效接口存在时 custom 展示它而不是旧字段：模型读 status 是为了知道"现在跑的是什么"。
        val custom = active?.let { endpointConfigJson(tool, it) } ?: legacyConfigJson(tool, state.settings)
        val keyState = keyState(state, tool, active)
        val result = JSONObject()
            .put("ok", true)
            .put("tool", tool)
            .put("action", action)
            .put("capability", capability)
            .put("site_taken", provider != null)
            .put("backend", backend(tool, state.settings).name)
            .put("custom", custom)
            .put("custom_source", if (active != null) "endpoint" else "legacy")
            .put("api_key_configured", keyState.first)
            .put("api_key_source", keyState.second)
        if (provider != null) {
            result.put(
                "site",
                JSONObject()
                    .put("id", provider.siteId)
                    .put("name", provider.siteName)
                    .put("operation", provider.operation),
            ).put(
                "site_note",
                "$capability 已由站点「${provider.siteName}」（${provider.siteId}）的操作 ${provider.operation} 接管；" +
                    "该能力已被站点接管，内置配置不生效；请用能力工具解除接管，或在设置里解除。",
            )
        }
        return result.also { json ->
            state.credentialsProblem?.let { json.put("api_key_note", "凭据读取失败，无法确认密钥状态：$it") }
            attachEndpoints(json, state, tool, capability, active)
            val customJson = json.getJSONObject("custom")
            val url = customJson.optString("url")
            val body = customJson.optString("body_template")
            val headers = customJson.optString("headers_text")
            val maskedUrl = maskUrl(url)
            val maskedBody = maskBodyTemplate(body)
            val maskedHeaders = maskHeaders(headers)
            customJson.put("url", maskedUrl).put("body_template", maskedBody).put("headers_text", maskedHeaders)
            if (maskedUrl != url) {
                json.put("url_masked", true)
                    .put("url_note", "url 的查询参数值已用 *** 遮蔽；不要把遮蔽值原样写回，改地址请重新给完整 url。")
            }
            if (maskedBody != body) {
                json.put("body_masked", true)
                    .put("body_note", "body_template 中敏感字段的值已用 *** 遮蔽；不要把遮蔽值原样写回。")
            }
            if (maskedHeaders != headers.lineSequence().joinToString("\n")) {
                json.put("headers_masked", true)
                    .put("headers_note", "headers_text 中敏感请求头的值已用 *** 遮蔽；不要把遮蔽值原样写回。")
            }
            // GET 不发送请求体：body_template 非空就是"存了但不生效"，status 里必须写出来，
            // 否则模型看着一份带请求体的配置，却永远调试不出发出去的请求为什么没有它。
            val bodyIgnored = customJson.optString("method").equals("GET", true) && body.isNotBlank()
            json.put("body_ignored", bodyIgnored)
            if (bodyIgnored) {
                json.put(
                    "body_disabled_note",
                    "method=GET 不发送请求体：body_template 已保存但不会带出去；要用请求体请把 method 改成 POST。",
                )
            }
            // 读取接口的 content_field 留空是"直接取响应原文"，不是"没配"：不写清楚，
            // 模型会照着 search 的习惯以为空值等于取默认字段。
            if (tool == FETCH && customJson.optString("content_field").isBlank()) {
                json.put(
                    "content_field_note",
                    "content_field 为空＝不解析 JSON，直接把响应原文当正文（新建接口默认留空）；要按 JSON 字段取正文就填字段名。",
                )
            }
        }
    }

    /**
     * 接口清单：id 与名字用来操作，url 只给遮蔽值，字段只给映射摘要（键名与值），密钥只给布尔。
     * body 与 headers 只在 status 的 custom 里出现，这样模型没法把一份接口的正文抄进另一份。
     */
    private fun attachEndpoints(
        json: JSONObject,
        state: State,
        tool: String,
        capability: String,
        active: CustomEndpoint?,
    ) {
        val saved = WebToolsSettingsRepository.endpointsFor(state.settings, capability)
        val activeId = active?.id
        json.put("endpoint_count", saved.size)
            .put("active_endpoint_id", activeId ?: JSONObject.NULL)
            .put("endpoints", JSONArray().apply {
                saved.forEach { endpoint -> put(endpointJson(tool, endpoint, activeId, state.credentials)) }
            })
        // 用户选的那份被删掉时，归一化会把指针悄悄改成第一份。这里把"原本要哪份 / 实际用了哪份"
        // 都给出来，否则模型看到 active_endpoint_id 指向一个自己没选过的接口，完全无法判断发生过什么。
        val selection = runCatching {
            runBlocking { WebToolsSettingsRepository.endpointSelection(capability) }
        }.getOrNull()
        if (selection != null) {
            json.put("requested_endpoint_id", selection.requestedId.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("resolved_endpoint_id", selection.resolvedId.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            if (selection.fellBack) {
                json.put(
                    "endpoint_note",
                    "你之前选的接口（${selection.requestedId.ifEmpty { "无" }}）已不存在，" +
                        "现在实际生效的是 ${selection.resolvedId.ifEmpty { "内置来源" }}。",
                )
            }
        }
    }

    private fun endpointJson(
        tool: String,
        endpoint: CustomEndpoint,
        activeId: String?,
        credentials: WebToolsCredentials?,
    ): JSONObject {
        val maskedUrl = maskUrl(endpoint.url)
        return JSONObject()
            .put("id", endpoint.id)
            // 仓库的 endpointName 兜底成域名：存的名字是空的时候，这里与设置页显示保持一致。
            .put("name", WebToolsSettingsRepository.endpointName(endpoint))
            .put("method", endpoint.method.name)
            .put("url", maskedUrl)
            .put("url_masked", maskedUrl != endpoint.url)
            .put("active", endpoint.id == activeId)
            .put("fields", fieldsJson(tool, endpoint))
            .put("has_headers", endpoint.headersText.isNotBlank())
            .put("has_body", endpoint.bodyTemplate.isNotBlank())
            .put(
                "api_key_configured",
                credentials?.let { WebToolsSettingsRepository.endpointApiKey(it, endpoint).isNotBlank() }
                    ?: JSONObject.NULL,
            )
    }

    /** 字段摘要：只看「这份接口把 JSON 的哪几个键映射到哪」，不含 body 与请求头内容。 */
    private fun fieldsJson(tool: String, endpoint: CustomEndpoint): JSONObject = when (tool) {
        SEARCH -> JSONObject()
            .put("results_path", endpoint.resultsPath)
            .put("title_field", endpoint.titleField)
            .put("url_field", endpoint.urlField)
            .put("snippet_field", endpoint.snippetField)
        FETCH -> JSONObject()
            .put("content_field", endpoint.contentField)
            .put("title_field", endpoint.titleField)
        else -> JSONObject()
            .put("results_path", endpoint.resultsPath)
            .put("image_field", endpoint.imageField)
            .put("thumb_field", endpoint.thumbField)
            .put("page_field", endpoint.pageField)
            .put("title_field", endpoint.titleField)
    }

    private fun legacyConfigJson(tool: String, settings: WebToolsSettings): JSONObject = when (tool) {
        SEARCH -> customSearchJson(settings.customSearch)
        FETCH -> customFetchJson(settings.customFetch)
        else -> customImageJson(settings.customImage)
    }

    /** 与 legacyConfigJson 的键完全一致：模型不用为「生效的是接口还是旧字段」换一套读法。 */
    private fun endpointConfigJson(tool: String, endpoint: CustomEndpoint): JSONObject = JSONObject()
        .put("method", endpoint.method.name)
        .put("url", endpoint.url)
        .put("headers_text", endpoint.headersText)
        .put("body_template", endpoint.bodyTemplate)
        .apply {
            when (tool) {
                SEARCH -> put("results_path", endpoint.resultsPath)
                    .put("title_field", endpoint.titleField)
                    .put("url_field", endpoint.urlField)
                    .put("snippet_field", endpoint.snippetField)
                FETCH -> put("content_field", endpoint.contentField)
                    .put("title_field", endpoint.titleField)
                else -> put("results_path", endpoint.resultsPath)
                    .put("image_field", endpoint.imageField)
                    .put("thumb_field", endpoint.thumbField)
                    .put("page_field", endpoint.pageField)
                    .put("title_field", endpoint.titleField)
            }
        }

    private fun customSearchJson(config: CustomWebSearchConfig): JSONObject = JSONObject()
        .put("method", config.method.name)
        .put("url", config.url)
        .put("headers_text", config.headersText)
        .put("body_template", config.bodyTemplate)
        .put("results_path", config.resultsPath)
        .put("title_field", config.titleField)
        .put("url_field", config.urlField)
        .put("snippet_field", config.snippetField)

    private fun customFetchJson(config: CustomWebFetchConfig): JSONObject = JSONObject()
        .put("method", config.method.name)
        .put("url", config.url)
        .put("headers_text", config.headersText)
        .put("body_template", config.bodyTemplate)
        .put("content_field", config.contentField)
        .put("title_field", config.titleField)

    private fun customImageJson(config: CustomWebImageConfig): JSONObject = JSONObject()
        .put("method", config.method.name)
        .put("url", config.url)
        .put("headers_text", config.headersText)
        .put("body_template", config.bodyTemplate)
        .put("results_path", config.resultsPath)
        .put("image_field", config.imageField)
        .put("thumb_field", config.thumbField)
        .put("page_field", config.pageField)
        .put("title_field", config.titleField)

    private fun parseDraft(tool: String, args: JSONObject): Draft = Draft(
        method = optionalText(args, "method")?.let(::validateMethod),
        // url 在「改已有接口」时可省：只想换名字或补 body 时逼着重发一遍地址没有意义。
        url = optionalText(args, "url")?.let { validateUrl(tool, it) },
        headersText = optionalText(args, "headers_text")?.let(::validateHeaders),
        bodyTemplate = optionalText(args, "body_template")?.let { validateBodyTemplate(tool, it) },
        resultsPath = optionalText(args, "results_path")?.let { validateFieldName("results_path", it) },
        titleField = optionalText(args, "title_field")?.let { validateFieldName("title_field", it) },
        urlField = optionalText(args, "url_field")?.let { validateFieldName("url_field", it) },
        snippetField = optionalText(args, "snippet_field")?.let { validateFieldName("snippet_field", it) },
        contentField = optionalText(args, "content_field")?.let { validateFieldName("content_field", it) },
        imageField = optionalText(args, "image_field")?.let { validateFieldName("image_field", it) },
        thumbField = optionalText(args, "thumb_field")?.let { validateFieldName("thumb_field", it) },
        pageField = optionalText(args, "page_field")?.let { validateFieldName("page_field", it) },
        apiKey = optionalText(args, "api_key")?.let { limitedText("api_key", it, MAX_KEY_CHARS) },
    )

    private fun validateUrl(tool: String, raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) throw invalid("url 不能为空；不想改就别传这个字段")
        rejectUnknownPlaceholders(tool, "url", value)
        val probe = PLACEHOLDER.replace(value.replace("{{url}}", "https://example.com"), "eta")
        val failure = runCatching { WebHttpTransport.validateUrl(probe) }.exceptionOrNull()
        if (failure != null) {
            // 失败信息也会进模型上下文：查询串里可能就是密钥，回显必须走同一个遮蔽函数。
            throw invalid("url 必须是完整的 HTTP(S) 地址，当前是「${maskUrl(value).take(160)}」；原因：${failure.message ?: describe(failure)}")
        }
        return value
    }

    private fun validateBodyTemplate(tool: String, raw: String): String {
        val value = limitedText("body_template", raw, MAX_TEMPLATE_CHARS)
        rejectUnknownPlaceholders(tool, "body_template", value)
        return value
    }

    /**
     * 未知占位符运行时不会被替换，存进去就是死配置；报错要点名占位符和这个能力允许的清单。
     *
     * 两种错分开报：名字不在白名单，与写法不规范（`{{ query }}`、`{{ 查询 }}`）都是"不会替换"，
     * 但改法不同——前者要换名字，后者要去掉空白，混成一句模型只能改错一边。
     */
    private fun rejectUnknownPlaceholders(tool: String, field: String, raw: String) {
        val allowed = if (field == "url") {
            ALLOWED_URL_PLACEHOLDERS.getValue(tool)
        } else {
            ALLOWED_BODY_PLACEHOLDERS.getValue(tool)
        }
        val names = mutableListOf<String>()
        val malformed = mutableListOf<String>()
        PLACEHOLDER_TOKEN.findAll(raw).forEach { match ->
            val strict = PLACEHOLDER.matchEntire(match.value)
            if (strict == null) malformed += match.value else names += strict.groupValues[1]
        }
        val unknown = names.filter { it !in allowed }.distinct()
        if (malformed.isNotEmpty()) {
            throw invalid(
                "$field 里有写法不规范的占位符 ${malformed.distinct().joinToString(", ") { "「$it」" }}；" +
                    "占位符必须是 {{名字}}，{{ 后面不能有空格、中文或别的符号，只允许 " +
                    allowed.joinToString(", ") { "{{$it}}" },
            )
        }
        if (unknown.isEmpty()) return
        throw invalid(
            "$field 含有 $tool 不支持的占位符 ${unknown.joinToString(", ") { "{{$it}}" }}；" +
                "只允许 ${allowed.joinToString(", ") { "{{$it}}" }}",
        )
    }

    private fun validateMethod(raw: String): WebHttpMethod = when (raw.trim().uppercase(Locale.ROOT)) {
        "GET" -> WebHttpMethod.GET
        "POST" -> WebHttpMethod.POST
        else -> throw invalid("method 只能是 GET 或 POST，当前是「${raw.take(40)}」")
    }

    /** 运行时的 JSON 路径按点分段；下标写法不会被解析，提前报错比静默取不到值好。 */
    /**
     * 字段名一律允许空串，语义统一成"清除该项、回到该能力的默认值"。
     *
     * 以前空串被拒、body_template 空串又不生效、api_key/headers_text 空串却能清，
     * 三种语义混在一起，模型只能靠试。
     */
    private fun validateFieldName(name: String, raw: String): String {
        val value = raw.trim()
        val problem = when {
            value.length > MAX_FIELD_NAME_CHARS -> "$name 不能超过 $MAX_FIELD_NAME_CHARS 个字符"
            '[' in value || ']' in value -> "$name 不支持 [n] 下标，数组请写成点分段（如 results.0.url）"
            value.any { it.isWhitespace() || it.isISOControl() } -> "$name 不能包含空白或控制字符"
            else -> null
        }
        if (problem != null) throw invalid("$problem，当前是「${value.take(80)}」")
        return value
    }

    private fun validateHeaders(raw: String): String {
        raw.lineSequence().forEachIndexed { index, line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            // 请求头不参与模板渲染：写进来的 {{query}} 会原样发给服务器，接口把它当普通字符串，
            // 模型却以为参数带出去了。这类"不报错也不生效"的配置必须当场拦下。
            PLACEHOLDER_TOKEN.find(trimmed)?.let { hit ->
                throw invalid(
                    "headers_text 第 ${index + 1} 行含有占位符「${hit.value}」：请求头不支持占位符，" +
                        "参数只能放 URL 或 body_template",
                )
            }
            val separator = trimmed.indexOf(':')
            if (separator <= 0) {
                // 少冒号的行多半是把密钥直接粘了进来：只报行号和长度，回显内容等于回显密钥。
                throw invalid("headers_text 第 ${index + 1} 行应为 Header: Value（当前行没有冒号，共 ${trimmed.length} 个字符）")
            }
            val name = trimmed.substring(0, separator).trim()
            if (name.any { it.isWhitespace() || it.isISOControl() }) {
                throw invalid("headers_text 第 ${index + 1} 行的请求头名称无效（名称含空白或控制字符，共 ${name.length} 个字符）")
            }
        }
        return limitedText("headers_text", raw, MAX_TEMPLATE_CHARS)
    }

    private fun validateName(raw: String): String {
        val value = raw.trim()
        if (value.length > MAX_NAME_CHARS) {
            throw invalid("name 不能超过 $MAX_NAME_CHARS 个字符，当前是 ${value.length}")
        }
        if (value.any { it.isISOControl() }) {
            throw invalid("name 不能包含换行或控制字符，当前是「${value.take(40)}」")
        }
        return value
    }

    private fun limitedText(name: String, raw: String, max: Int): String {
        if (raw.length > max) throw invalid("$name 不能超过 $max 个字符，当前是 ${raw.length}")
        return raw
    }

    /**
     * 请求头是常见的手工藏密钥位置：值回显进模型上下文就等于回显了密钥。
     * 只遮值不遮名字，模型仍能读出"配置了哪个头"；名单按名字片段匹配，
     * 自造的 X-Auth / X-Signature / X-Password 一类头才不会漏。
     */
    private fun maskHeaders(raw: String): String = raw.lineSequence().map { line ->
        val separator = line.indexOf(':')
        if (separator <= 0) return@map line
        val name = line.substring(0, separator).trim()
        if (SENSITIVE_NAME.containsMatchIn(name)) "${line.substring(0, separator + 1)} ***" else line
    }.joinToString("\n")

    /**
     * 查询串是第二个藏密钥的位置（?key=sk-…）：回显只留 origin + path 和参数名，值一律打码。
     * 不走 URL 解析器：模板里的 {{query}} 会被规范化成 %7B%7B，模型照抄回去就把模板写坏了。
     */
    private fun maskUrl(raw: String): String {
        val schemeEnd = raw.indexOf("://")
        val authorityStart = if (schemeEnd >= 0) schemeEnd + 3 else 0
        val queryStart = raw.indexOf('?', authorityStart)
        if (queryStart < 0) return raw
        val fragmentStart = raw.indexOf('#', queryStart).let { if (it < 0) raw.length else it }
        val maskedQuery = raw.substring(queryStart + 1, fragmentStart).split('&').joinToString("&") { pair ->
            val equals = pair.indexOf('=')
            // 没有 '=' 的裸参数本身就是值（?sk-…），整个打码。
            if (equals < 0) "***" else "${pair.substring(0, equals + 1)}***"
        }
        return raw.substring(0, queryStart + 1) + maskedQuery + raw.substring(fragmentStart)
    }

    /**
     * body_template 里同样能夹带密钥（{"api_key": "sk-…"}、token=…）：按字段名打码，
     * 不靠值的长相猜——猜错一次就是回显密钥。
     */
    private fun maskBodyTemplate(raw: String): String {
        val jsonMasked = JSON_FIELD.replace(raw) { match ->
            if (SENSITIVE_NAME.containsMatchIn(match.groupValues[2])) "${match.groupValues[1]}\"***\"" else match.value
        }
        return FORM_FIELD.replace(jsonMasked) { match ->
            if (SENSITIVE_NAME.containsMatchIn(match.groupValues[1])) "${match.groupValues[1]}=***" else match.value
        }
    }

    /**
     * 生效接口有密钥才算"已配置"：运行时只认当前生效那份的密钥，老配置由 legacy 接口直接读老字段。
     * 没有生效接口（从没存过 / 刚清空）时，老字段才是这台机器配没配密钥的答案。
     */
    private fun keyState(state: State, tool: String, active: CustomEndpoint?): Pair<Any, String> {
        val credentials = state.credentials ?: return JSONObject.NULL to "unknown"
        if (active != null) {
            val key = WebToolsSettingsRepository.endpointApiKey(credentials, active)
            if (key.isNotBlank()) {
                // 自己的 map 里有值才算 endpoint，否则就是从老字段读出来的。
                val own = credentials.endpointApiKeys[active.id].orEmpty().isNotBlank()
                return true to if (own) "endpoint" else "legacy"
            }
            return false to "none"
        }
        return if (legacyKey(credentials, tool).isNotBlank()) true to "legacy" else false to "none"
    }

    private fun legacyKey(credentials: WebToolsCredentials, tool: String): String = when (tool) {
        SEARCH -> credentials.customSearchApiKey
        FETCH -> credentials.customFetchApiKey
        else -> credentials.customImageApiKey
    }

    /**
     * 删掉接口后清它的密钥：legacy 接口的密钥存在老字段里，必须走同一个入口才能两边都清掉，
     * 否则 status 会照着老字段谎报"已配置"。
     */
    private suspend fun dropEndpointKey(context: Context, capability: String, endpoint: CustomEndpoint): String {
        var hadKey = false
        return try {
            persist("credentials") {
                WebToolsSettingsRepository.updateCredentials(context) { credentials ->
                    hadKey = WebToolsSettingsRepository.endpointApiKey(credentials, endpoint).isNotBlank()
                    WebToolsSettingsRepository.withEndpointApiKey(credentials, endpoint.id, capability, "")
                }
            }
            if (hadKey) "该接口的密钥已一并清除。" else ""
        } catch (problem: ConfigFailure) {
            "该接口的密钥未清（${problem.code}：${problem.message.orEmpty()}），请到设置页手动清除。"
        }
    }

    /**
     * 新建接口的底子：字段取该能力的默认值（body 模板、结果路径、字段名）。
     * 不继承上一份接口：把别人家的请求头带进新接口，等于把 A 的密钥发给 B。
     */
    private fun seedEndpoint(tool: String, capability: String): CustomEndpoint = when (tool) {
        SEARCH -> {
            val config = CustomWebSearchConfig()
            CustomEndpoint(
                capability = capability,
                method = config.method,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                resultsPath = config.resultsPath,
                titleField = config.titleField,
                urlField = config.urlField,
                snippetField = config.snippetField,
            )
        }
        FETCH -> {
            val config = CustomWebFetchConfig()
            // contentField 故意不取 config 的默认值 "content"：空串在运行时是"直接取响应原文"
            // （仓库的 toFetchConfig 保留空值正是为此），填上 "content" 就等于让"工具新建"
            // 与"界面留空"对同一句"没配"给出两种请求行为。
            CustomEndpoint(
                capability = capability,
                method = config.method,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                titleField = config.titleField,
            )
        }
        else -> {
            val config = CustomWebImageConfig()
            CustomEndpoint(
                capability = capability,
                method = config.method,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                resultsPath = config.resultsPath,
                titleField = config.titleField,
                imageField = config.imageField,
                thumbField = config.thumbField,
                pageField = config.pageField,
            )
        }
    }

    /**
     * 名字：显式给的必须唯一，没给就按接口域名生成（仓库的 endpointName 兜底），撞名再加序号。
     * 两份接口同名在清单里分不出谁是谁，所以不传 name 也不留空。
     */
    private fun endpointName(
        requested: String?,
        target: CustomEndpoint?,
        saved: List<CustomEndpoint>,
        candidate: CustomEndpoint,
    ): String {
        if (requested != null) {
            val name = validateName(requested)
            val clash = saved.firstOrNull { it.name == name && it.id != target?.id }
            if (clash != null) {
                throw invalid("已有同名接口「${clash.name}」（${clash.id}）；换个名字，或带 endpoint_id 直接改那一份")
            }
            return name
        }
        if (target != null) return target.name.ifBlank { WebToolsSettingsRepository.endpointName(target) }
        val base = WebToolsSettingsRepository.endpointName(candidate)
        var name = base
        var index = 2
        while (saved.any { it.name == name }) {
            name = "$base $index"
            index++
        }
        return name
    }

    private fun missingEndpoint(endpointId: String, saved: List<CustomEndpoint>, settings: WebToolsSettings): ConfigFailure {
        val other = settings.endpoints.firstOrNull { it.id == endpointId }
        val detail = if (other != null) {
            "该 id 属于能力「${other.capability}」，不是本能力的接口"
        } else if (saved.isEmpty()) {
            "本能力还没有已保存的接口，先用 action=set 新建一份"
        } else {
            "本能力已有 ${saved.joinToString("、") { "${it.name}（${it.id}）" }}"
        }
        return invalid("接口不存在：$endpointId；$detail")
    }

    /**
     * set / use / delete 共用的 endpoint_id 读写口：空＝没给，超长＝不是 id。
     *
     * 超长时不回显原值：这段文本多半是模型把密钥或整份配置粘进了 id 字段，
     * 回显就等于把它写进对话。只给长度，够模型判断该 action=list 重取。
     */
    private fun optionalEndpointId(args: JSONObject): String? {
        val raw = optionalText(args, "endpoint_id")?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.length > MAX_ID_CHARS) {
            throw invalid(
                "endpoint_id 不能超过 $MAX_ID_CHARS 个字符，当前是 ${raw.length} 个；先 action=list 看已保存接口的真实 id",
            )
        }
        return raw
    }

    private fun requireEndpointId(action: String, args: JSONObject): String =
        optionalEndpointId(args) ?: throw invalid("$action 需要 endpoint_id；先 action=list 看已保存接口的 id")

    private fun backend(tool: String, settings: WebToolsSettings): WebToolBackend = when (tool) {
        SEARCH -> settings.searchBackend
        FETCH -> settings.fetchBackend
        else -> settings.imageBackend
    }

    private fun WebToolsSettings.withBackend(tool: String, value: WebToolBackend): WebToolsSettings = when (tool) {
        SEARCH -> copy(searchBackend = value)
        FETCH -> copy(fetchBackend = value)
        else -> copy(imageBackend = value)
    }

    private fun rejectUnknownFields(tool: String, action: String, args: JSONObject) {
        val allowed = allowedFields(tool)
        val unknown = args.keys().asSequence().filter { it !in allowed }.toList()
        if (unknown.isNotEmpty()) {
            throw invalid("未知字段 ${unknown.joinToString(", ")}；$tool 只接受 ${allowed.joinToString(", ")}")
        }
        val accepted = fieldsFor(action, tool)
        val ignored = args.keys().asSequence().filter { it !in accepted }.toList()
        if (ignored.isNotEmpty()) {
            // 静默忽略最坏：模型以为 clear 只删了一份，实际把全部接口删了。
            throw invalid("$action 不接受字段 ${ignored.joinToString(", ")}；只接受 ${accepted.joinToString(", ")}${actionHint(action)}")
        }
    }

    private fun fieldsFor(action: String, tool: String): Set<String> = when (action) {
        STATUS, LIST, CLEAR -> META_FIELDS
        USE, DELETE -> ENDPOINT_ID_FIELDS
        else -> allowedFields(tool).toSet()
    }

    private fun actionHint(action: String): String = when (action) {
        CLEAR -> "；只删一份请用 action=delete 带 endpoint_id"
        USE, DELETE -> "；配置字段用 action=set 改"
        LIST, STATUS -> "；写配置用 action=set"
        else -> ""
    }

    private fun allowedFields(tool: String): List<String> = when (tool) {
        SEARCH -> listOf(
            "action", "endpoint_id", "name", "method", "url", "headers_text", "body_template",
            "results_path", "title_field", "url_field", "snippet_field", "api_key",
        )
        FETCH -> listOf(
            "action", "endpoint_id", "name", "method", "url", "headers_text", "body_template",
            "content_field", "title_field", "api_key",
        )
        else -> listOf(
            "action", "endpoint_id", "name", "method", "url", "headers_text", "body_template",
            "results_path", "image_field", "thumb_field", "page_field", "title_field", "api_key",
        )
    }

    private fun capability(tool: String): String = when (tool) {
        SEARCH -> SiteCapabilities.WEB_SEARCH
        FETCH -> SiteCapabilities.FETCH_URL
        else -> SiteCapabilities.SEARCH_IMAGES
    }

    /** 站点接管后这些配置不会被使用；每次返回都提醒，免得模型以为改完就生效。 */
    private fun sitePriorityNote(context: Context, tool: String): String =
        if (SiteCapabilities.providerOf(context, capability(tool)) != null) "配置不生效，站点优先。" else ""

    private suspend fun readState(context: Context): State = State(
        settings = read("设置") { WebToolsSettingsRepository.settings() },
        credentials = read("凭据") { WebToolsSettingsRepository.credentials(context) },
    )

    /** clear 之后凭据仍可能解不开：快照不能因为读不到密钥，就把已经完成的清理报成失败。 */
    private suspend fun readStateAfterClear(context: Context): State {
        val settings = read("设置") { WebToolsSettingsRepository.settings() }
        return try {
            State(settings, read("凭据") { WebToolsSettingsRepository.credentials(context) })
        } catch (problem: ConfigFailure) {
            State(settings, null, problem.message.orEmpty())
        }
    }

    private suspend fun <T> read(stage: String, block: suspend () -> T): T = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        throw ConfigFailure("WEB_CONFIG_READ_FAILED", stage, "读取${label(stage)}（$stage）失败：${describe(error)}")
    }

    private suspend fun <T> persist(stage: String, block: suspend () -> T): T = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (problem: ConfigFailure) {
        // 事务里抛出的校验失败要原样带出去，不能被改写成"保存失败"。
        throw problem
    } catch (error: Exception) {
        throw ConfigFailure("WEB_CONFIG_UNWRITABLE", stage, "保存${label(stage)}（$stage）失败：${describe(error)}")
    }

    private fun label(stage: String): String = when (stage) {
        "settings" -> "网页工具设置"
        "credentials" -> "网页工具凭据"
        else -> stage
    }

    private fun optionalText(args: JSONObject, key: String): String? {
        if (!args.has(key) || args.isNull(key)) return null
        return args.opt(key) as? String ?: throw invalid("$key 必须是文本")
    }

    private fun invalid(message: String): ConfigFailure =
        ConfigFailure("WEB_CONFIG_INVALID", "validate", message)

    /**
     * 失败返回：code / stage / message 给模型看，diagnostics 留给我排查。
     *
     * 没有诊断就只能靠用户复述现象猜原因（这次 `v57` 就是这么来的）：
     * message 说人话，diagnostics 里放尝试了什么、实际拿到什么、异常链长什么样。
     */
    private fun failure(
        tool: String,
        action: String,
        code: String,
        stage: String,
        message: String,
        diagnostics: JSONObject? = null,
    ): JSONObject = JSONObject()
        .put("ok", false)
        .put("tool", tool)
        .put("action", action)
        .put("code", code)
        .put("stage", stage)
        .put("message", message)
        .apply { diagnostics?.let { put("diagnostics", it) } }

    /** 异常链：类名 + message。Release 下类名会被混淆，但它和 stage/action 一起仍能定位到具体分支。 */
    private fun exceptionChain(error: Throwable): JSONArray {
        val chain = JSONArray()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 4) {
            chain.put(
                JSONObject()
                    .put("class", current.javaClass.name)
                    .put("message", current.message.orEmpty()),
            )
            current = current.cause
            depth += 1
        }
        return chain
    }

    /** 出错时把这次调用的事实一并记下来：不写日志的失败等于没留下证据。 */
    private fun diagnose(error: Throwable, tool: String, action: String, capability: String): JSONObject =
        JSONObject()
            .put("attempt", JSONObject().put("tool", tool).put("action", action).put("capability", capability))
            .put("exception", exceptionChain(error))
            .put("hint", "同一条 message 会带 throttle key「web_config_failure」写进应用日志，含完整类名与堆栈")

    /**
     * 失败原因：**只用 message**。
     *
     * Release 会混淆本工程的类名，`javaClass.simpleName` 到了设备上就是 `v57` 这种东西——
     * 模型和用户都看不出哪里坏了，等于静默失败。类名只进日志，不进返回值。
     */
    /** 工具 → 能力名；报错时点名是哪个能力，不用模型去猜。 */
    private fun capabilityOfTool(tool: String): String = when (tool) {
        SEARCH -> SiteCapabilities.WEB_SEARCH
        FETCH -> SiteCapabilities.FETCH_URL
        IMAGES -> SiteCapabilities.SEARCH_IMAGES
        else -> tool
    }

    private fun describe(error: Throwable): String {
        error.message?.takeIf { it.isNotBlank() }?.let { return it }
        val cause = error.cause
        cause?.message?.takeIf { it.isNotBlank() }?.let { return it }
        AndroidAgentLogger.warnThrottled("web_config_failure") {
            "配置工具失败：${error.javaClass.name} / cause=${cause?.javaClass?.name}"
        }
        return when (error) {
            is ExceptionInInitializerError -> "工具类初始化失败（静态初始化抛了异常）"
            is NoClassDefFoundError -> "工具类未能加载（上一次初始化已失败）"
            is OutOfMemoryError -> "内存不足"
            else -> "内部错误，详见应用日志"
        }
    }

    private data class State(
        val settings: WebToolsSettings,
        val credentials: WebToolsCredentials?,
        val credentialsProblem: String? = null,
    )

    private data class Draft(
        val method: WebHttpMethod?,
        val url: String?,
        val headersText: String?,
        val bodyTemplate: String?,
        val resultsPath: String?,
        val titleField: String?,
        val urlField: String?,
        val snippetField: String?,
        val contentField: String?,
        val imageField: String?,
        val thumbField: String?,
        val pageField: String?,
        val apiKey: String?,
    ) {
        /** set 带 endpoint_id 时至少要改一个字段，否则「什么都没改」会被误读成更新成功。 */
        val hasConfig: Boolean
            get() = method != null || url != null || headersText != null || bodyTemplate != null ||
                resultsPath != null || titleField != null || urlField != null || snippetField != null ||
                contentField != null || imageField != null || thumbField != null || pageField != null
    }

    private class ConfigFailure(
        val code: String,
        val stage: String,
        message: String,
    ) : Exception(message)
}
