package io.github.mangi.eta.agent.web

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCapabilities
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
 * 密钥走独立的加密凭据存储，status 只回布尔；写盘与回读失败都带 code / stage / 原因。
 * 用户填的密钥值一律不回显：api_key 只写不读，url 查询串、body_template 敏感字段、敏感请求头
 * 在 status 与失败信息里都打码——模型上下文里出现过一次，就等于把密钥交出去了。
 */
internal object WebToolsConfigTools {
    const val SEARCH = "web_search_config"
    const val FETCH = "fetch_url_config"
    const val IMAGES = "search_images_config"

    val names: Set<String> = setOf(SEARCH, FETCH, IMAGES)

    private const val STATUS = "status"
    private const val SET = "set"
    private const val CLEAR = "clear"
    private const val MAX_FIELD_NAME_CHARS = 128
    private const val MAX_TEMPLATE_CHARS = 16_000
    private const val MAX_KEY_CHARS = 2_048

    /** 模板里的 {{…}} 占位符；校验前代入探针值，运行时只会替换白名单里的那几个。 */
    private val PLACEHOLDER = Regex("\\{\\{[^{}]*}}")

    /**
     * 每个能力运行时真正会替换的占位符。校验比运行时宽，等于让模型存进一份
     * 「看着合法、跑起来原样带着 {{…}}」的死配置，所以这里必须和运行时一样窄。
     */
    private val ALLOWED_URL_PLACEHOLDERS: Map<String, Set<String>> = mapOf(
        SEARCH to setOf("query", "raw_query", "count"),
        FETCH to setOf("url", "raw_url"),
        IMAGES to setOf("query", "raw_query", "query_json", "count"),
    )

    // body 渲染器比 URL 窄：搜索/搜图 body 不替换 raw_query，读取 body 只有 url/url_json。
    private val ALLOWED_BODY_PLACEHOLDERS: Map<String, Set<String>> = mapOf(
        SEARCH to setOf("query", "query_json", "count"),
        FETCH to setOf("url", "url_json"),
        IMAGES to setOf("query", "query_json", "count"),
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
                ?: throw invalid("action 必填：status / set / clear")
            when (action) {
                STATUS -> snapshot(context, tool, action, readState(context))
                SET -> update(context, tool, action, args)
                CLEAR -> reset(context, tool, action)
                else -> throw invalid("action 只能是 status / set / clear，当前是「$action」")
            }
        } catch (problem: ConfigFailure) {
            failure(tool, action, problem.code, problem.stage, problem.message.orEmpty())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 意外失败也要带 action：模型只看返回分不清是 status 读炸了还是 set 写炸了。
            failure(tool, action, "WEB_CONFIG_FAILED", "unexpected", describe(error))
        }
    }

    private suspend fun update(context: Context, tool: String, action: String, args: JSONObject): JSONObject {
        rejectUnknownFields(tool, args)
        val draft = parseDraft(tool, args) ?: throw invalid("set 时必须给 url（完整 HTTP(S) 地址）")
        val current = read("设置") { WebToolsSettingsRepository.settings() }
        val stored = read("凭据") { WebToolsSettingsRepository.credentials(context) }
        val keyField = keyField(tool)
        var keyWritten = false
        if (draft.apiKey != null) {
            val credentials = when (tool) {
                SEARCH -> stored.copy(customSearchApiKey = draft.apiKey)
                FETCH -> stored.copy(customFetchApiKey = draft.apiKey)
                else -> stored.copy(customImageApiKey = draft.apiKey)
            }
            persist("credentials") { WebToolsSettingsRepository.saveCredentials(context, credentials) }
            keyWritten = true
        }
        val settings = when (tool) {
            SEARCH -> current.copy(
                searchBackend = WebToolBackend.CUSTOM,
                customSearch = current.customSearch.copy(
                    method = draft.method ?: current.customSearch.method,
                    url = draft.url,
                    headersText = draft.headersText ?: current.customSearch.headersText,
                    bodyTemplate = draft.bodyTemplate ?: current.customSearch.bodyTemplate,
                    resultsPath = draft.resultsPath ?: current.customSearch.resultsPath,
                    titleField = draft.titleField ?: current.customSearch.titleField,
                    urlField = draft.urlField ?: current.customSearch.urlField,
                    snippetField = draft.snippetField ?: current.customSearch.snippetField,
                ),
            )
            FETCH -> current.copy(
                fetchBackend = WebToolBackend.CUSTOM,
                customFetch = current.customFetch.copy(
                    method = draft.method ?: current.customFetch.method,
                    url = draft.url,
                    headersText = draft.headersText ?: current.customFetch.headersText,
                    bodyTemplate = draft.bodyTemplate ?: current.customFetch.bodyTemplate,
                    contentField = draft.contentField ?: current.customFetch.contentField,
                    titleField = draft.titleField ?: current.customFetch.titleField,
                ),
            )
            else -> current.copy(
                imageBackend = WebToolBackend.CUSTOM,
                customImage = current.customImage.copy(
                    method = draft.method ?: current.customImage.method,
                    url = draft.url,
                    headersText = draft.headersText ?: current.customImage.headersText,
                    bodyTemplate = draft.bodyTemplate ?: current.customImage.bodyTemplate,
                    resultsPath = draft.resultsPath ?: current.customImage.resultsPath,
                    imageField = draft.imageField ?: current.customImage.imageField,
                    thumbField = draft.thumbField ?: current.customImage.thumbField,
                    pageField = draft.pageField ?: current.customImage.pageField,
                    titleField = draft.titleField ?: current.customImage.titleField,
                ),
            )
        }
        try {
            persist("settings") { WebToolsSettingsRepository.save(settings) }
        } catch (problem: ConfigFailure) {
            // 凭据先落盘：失败时明确说出哪一半写进去了，重试同一组参数即可补齐。
            val detail = if (keyWritten) "；$keyField 已写入，接口配置未写入，重试同一组参数即可补齐" else ""
            throw ConfigFailure(problem.code, problem.stage, problem.message.orEmpty() + detail)
        }
        return snapshot(context, tool, action, readState(context)).apply {
            put("updated_fields", JSONArray(allowedFields(tool).filter(args::has)))
            put("note", "已切到自定义接口；未传的字段保持原值。${sitePriorityNote(context, tool)}")
        }
    }

    private suspend fun reset(context: Context, tool: String, action: String): JSONObject {
        val settings = read("设置") { WebToolsSettingsRepository.settings() }
        // 凭据解不开时不能让整个 clear 失败：密钥尽力清（读得到才清），配置与来源必须回到内置。
        var keySummary = "密钥已清"
        var keyCleared = false
        val credentials = try {
            read("凭据") { WebToolsSettingsRepository.credentials(context) }
        } catch (problem: ConfigFailure) {
            keySummary = "密钥未清（${problem.code}：${problem.message.orEmpty()}），请到设置页手动清除"
            null
        }
        if (credentials != null) {
            val cleared = when (tool) {
                SEARCH -> credentials.copy(customSearchApiKey = "")
                FETCH -> credentials.copy(customFetchApiKey = "")
                else -> credentials.copy(customImageApiKey = "")
            }
            try {
                persist("credentials") { WebToolsSettingsRepository.saveCredentials(context, cleared) }
                keyCleared = true
            } catch (problem: ConfigFailure) {
                keySummary = "密钥未清（${problem.code}：${problem.message.orEmpty()}），请到设置页手动清除"
            }
        }
        val next = when (tool) {
            SEARCH -> settings.copy(searchBackend = WebToolBackend.BUILTIN, customSearch = CustomWebSearchConfig())
            FETCH -> settings.copy(fetchBackend = WebToolBackend.BUILTIN, customFetch = CustomWebFetchConfig())
            else -> settings.copy(imageBackend = WebToolBackend.BUILTIN, customImage = CustomWebImageConfig())
        }
        try {
            persist("settings") { WebToolsSettingsRepository.save(next) }
        } catch (problem: ConfigFailure) {
            // 半写必须说清：密钥清了但配置还在，照着重试即可；不说清用户会以为全清了。
            throw ConfigFailure(problem.code, problem.stage, "${problem.message.orEmpty()}；$keySummary，配置未清，可重试")
        }
        return snapshot(context, tool, action, readStateAfterClear(context)).apply {
            put("cleared", JSONArray().apply {
                put("custom_config")
                if (keyCleared) put("api_key")
            })
            put("note", "已清空自定义接口配置并切回内置来源；$keySummary。${sitePriorityNote(context, tool)}")
        }
    }

    /** site_taken 与执行侧、目录侧用同一个查询入口，避免界面说 A、实际跑 B。 */
    private fun snapshot(context: Context, tool: String, action: String, state: State): JSONObject {
        val capability = capability(tool)
        val provider = SiteCapabilities.providerOf(context, capability)
        val result = JSONObject()
            .put("ok", true)
            .put("tool", tool)
            .put("action", action)
            .put("capability", capability)
            .put("site_taken", provider != null)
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
        return when (tool) {
            SEARCH -> result
                .put("backend", state.settings.searchBackend.name)
                .put("custom", customSearchJson(state.settings.customSearch))
                .put("api_key_configured", keyConfigured(state) { it.customSearchApiKey })
            FETCH -> result
                .put("backend", state.settings.fetchBackend.name)
                .put("custom", customFetchJson(state.settings.customFetch))
                .put("api_key_configured", keyConfigured(state) { it.customFetchApiKey })
            else -> result
                .put("backend", state.settings.imageBackend.name)
                .put("custom", customImageJson(state.settings.customImage))
                .put("api_key_configured", keyConfigured(state) { it.customImageApiKey })
        }.also { json ->
            state.credentialsProblem?.let { json.put("api_key_note", "凭据读取失败，无法确认密钥状态：$it") }
            val custom = json.getJSONObject("custom")
            val url = custom.optString("url")
            val body = custom.optString("body_template")
            val headers = custom.optString("headers_text")
            val maskedUrl = maskUrl(url)
            val maskedBody = maskBodyTemplate(body)
            val maskedHeaders = maskHeaders(headers)
            custom.put("url", maskedUrl).put("body_template", maskedBody).put("headers_text", maskedHeaders)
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

    private fun parseDraft(tool: String, args: JSONObject): Draft? {
        val url = optionalText(args, "url")?.let { validateUrl(tool, it) } ?: return null
        return Draft(
            method = optionalText(args, "method")?.let(::validateMethod),
            url = url,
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
    }

    private fun validateUrl(tool: String, raw: String): String {
        val value = raw.trim()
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

    /** 未知占位符运行时不会被替换，存进去就是死配置；报错要点名占位符和这个能力允许的清单。 */
    private fun rejectUnknownPlaceholders(tool: String, field: String, raw: String) {
        val allowed = if (field == "url") {
            ALLOWED_URL_PLACEHOLDERS.getValue(tool)
        } else {
            ALLOWED_BODY_PLACEHOLDERS.getValue(tool)
        }
        val unknown = PLACEHOLDER.findAll(raw)
            .map { it.value.removePrefix("{{").removeSuffix("}}").trim() }
            .filter { it !in allowed }
            .distinct()
            .toList()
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
    private fun validateFieldName(name: String, raw: String): String {
        val value = raw.trim()
        val problem = when {
            value.isEmpty() -> "$name 不能为空；不想改就别传这个字段"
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

    /** 凭据读不出来时不能谎报"没配密钥"：用 null 表示未知，由 api_key_note 说明原因。 */
    private fun keyConfigured(state: State, key: (WebToolsCredentials) -> String): Any =
        state.credentials?.let { key(it).isNotBlank() } ?: JSONObject.NULL

    private fun rejectUnknownFields(tool: String, args: JSONObject) {
        val allowed = allowedFields(tool)
        val unknown = args.keys().asSequence().filter { it !in allowed }.toList()
        if (unknown.isNotEmpty()) {
            throw invalid("未知字段 ${unknown.joinToString(", ")}；$tool 只接受 ${allowed.joinToString(", ")}")
        }
    }

    private fun allowedFields(tool: String): List<String> = when (tool) {
        SEARCH -> listOf(
            "action", "method", "url", "headers_text", "body_template",
            "results_path", "title_field", "url_field", "snippet_field", "api_key",
        )
        FETCH -> listOf(
            "action", "method", "url", "headers_text", "body_template",
            "content_field", "title_field", "api_key",
        )
        else -> listOf(
            "action", "method", "url", "headers_text", "body_template", "results_path",
            "image_field", "thumb_field", "page_field", "title_field", "api_key",
        )
    }

    private fun capability(tool: String): String = when (tool) {
        SEARCH -> SiteCapabilities.WEB_SEARCH
        FETCH -> SiteCapabilities.FETCH_URL
        else -> SiteCapabilities.SEARCH_IMAGES
    }

    private fun keyField(tool: String): String = when (tool) {
        SEARCH -> "customSearchApiKey"
        FETCH -> "customFetchApiKey"
        else -> "customImageApiKey"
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

    private fun failure(tool: String, action: String, code: String, stage: String, message: String): JSONObject =
        JSONObject()
            .put("ok", false)
            .put("tool", tool)
            .put("action", action)
            .put("code", code)
            .put("stage", stage)
            .put("message", message)

    private fun describe(error: Throwable): String =
        "${error.javaClass.simpleName}: ${error.message ?: "无详细信息"}"

    private data class State(
        val settings: WebToolsSettings,
        val credentials: WebToolsCredentials?,
        val credentialsProblem: String? = null,
    )

    private data class Draft(
        val method: WebHttpMethod?,
        val url: String,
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
    )

    private class ConfigFailure(
        val code: String,
        val stage: String,
        message: String,
    ) : Exception(message)
}
