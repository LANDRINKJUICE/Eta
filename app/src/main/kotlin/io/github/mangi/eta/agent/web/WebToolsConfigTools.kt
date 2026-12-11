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

    /** 地址模板里允许出现 {{query}} / {{url}} 等占位符，校验前代入探针值。 */
    private val PLACEHOLDER = Regex("\\{\\{[^{}]*}}")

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
            failure(tool, "", "WEB_CONFIG_FAILED", "unexpected", describe(error))
        }
    }

    private suspend fun update(context: Context, tool: String, action: String, args: JSONObject): JSONObject {
        rejectUnknownFields(tool, args)
        val draft = parseDraft(args) ?: throw invalid("set 时必须给 url（完整 HTTP(S) 地址）")
        val state = readState(context)
        val keyField = keyField(tool)
        var keyWritten = false
        if (draft.apiKey != null) {
            val credentials = when (tool) {
                SEARCH -> state.credentials.copy(customSearchApiKey = draft.apiKey)
                FETCH -> state.credentials.copy(customFetchApiKey = draft.apiKey)
                else -> state.credentials.copy(customImageApiKey = draft.apiKey)
            }
            persist("credentials") { WebToolsSettingsRepository.saveCredentials(context, credentials) }
            keyWritten = true
        }
        val current = state.settings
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
        val state = readState(context)
        val credentials = when (tool) {
            SEARCH -> state.credentials.copy(customSearchApiKey = "")
            FETCH -> state.credentials.copy(customFetchApiKey = "")
            else -> state.credentials.copy(customImageApiKey = "")
        }
        persist("credentials") { WebToolsSettingsRepository.saveCredentials(context, credentials) }
        val settings = when (tool) {
            SEARCH -> state.settings.copy(searchBackend = WebToolBackend.BUILTIN, customSearch = CustomWebSearchConfig())
            FETCH -> state.settings.copy(fetchBackend = WebToolBackend.BUILTIN, customFetch = CustomWebFetchConfig())
            else -> state.settings.copy(imageBackend = WebToolBackend.BUILTIN, customImage = CustomWebImageConfig())
        }
        persist("settings") { WebToolsSettingsRepository.save(settings) }
        return snapshot(context, tool, action, readState(context)).apply {
            put("cleared", JSONArray().put("custom_config").put("api_key"))
            put("note", "已清空自定义接口配置与密钥，并切回内置来源。${sitePriorityNote(context, tool)}")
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
            ).put("site_note", "配置不生效，站点优先：$capability 已由站点「${provider.siteName}」" +
                "（${provider.siteId}）的操作 ${provider.operation} 接管；先 capability_unbind 才能让这里的配置生效。")
        }
        return when (tool) {
            SEARCH -> result
                .put("backend", state.settings.searchBackend.name)
                .put("custom", customSearchJson(state.settings.customSearch))
                .put("api_key_configured", state.credentials.customSearchApiKey.isNotBlank())
            FETCH -> result
                .put("backend", state.settings.fetchBackend.name)
                .put("custom", customFetchJson(state.settings.customFetch))
                .put("api_key_configured", state.credentials.customFetchApiKey.isNotBlank())
            else -> result
                .put("backend", state.settings.imageBackend.name)
                .put("custom", customImageJson(state.settings.customImage))
                .put("api_key_configured", state.credentials.customImageApiKey.isNotBlank())
        }.also { json ->
            val headers = json.optJSONObject("custom")?.optString("headers_text").orEmpty()
            val normalized = headers.lineSequence().joinToString("\n")
            val masked = maskHeaders(headers)
            if (masked != normalized) {
                json.put("headers_masked", true)
                    .put("headers_note", "headers_text 中敏感请求头的值已用 *** 遮蔽；不要把遮蔽值原样写回。")
                json.getJSONObject("custom").put("headers_text", masked)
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

    private fun parseDraft(args: JSONObject): Draft? {
        val url = optionalText(args, "url")?.let { validateUrl(it) } ?: return null
        return Draft(
            method = optionalText(args, "method")?.let(::validateMethod),
            url = url,
            headersText = optionalText(args, "headers_text")?.let(::validateHeaders),
            bodyTemplate = optionalText(args, "body_template")?.let { limitedText("body_template", it, MAX_TEMPLATE_CHARS) },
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

    private fun validateUrl(raw: String): String {
        val value = raw.trim()
        val probe = PLACEHOLDER.replace(value.replace("{{url}}", "https://example.com"), "eta")
        val failure = runCatching { WebHttpTransport.validateUrl(probe) }.exceptionOrNull()
        if (failure != null) {
            throw invalid("url 必须是完整的 HTTP(S) 地址，当前是「${value.take(160)}」；原因：${failure.message ?: describe(failure)}")
        }
        return value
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
                throw invalid("headers_text 第 ${index + 1} 行应为 Header: Value，当前是「${trimmed.take(80)}」")
            }
            val name = trimmed.substring(0, separator).trim()
            if (name.any { it.isWhitespace() || it.isISOControl() }) {
                throw invalid("headers_text 第 ${index + 1} 行的请求头名称无效：「${name.take(80)}」")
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
     * 只遮值不遮名字，模型仍能读出"配置了哪个头"。
     */
    private fun maskHeaders(raw: String): String = raw.lineSequence().map { line ->
        val separator = line.indexOf(':')
        if (separator <= 0) return@map line
        val name = line.substring(0, separator).trim().lowercase(Locale.ROOT)
        if (name == "authorization" || name == "cookie" ||
            name.contains("key") || name.contains("token") || name.contains("secret")
        ) "${line.substring(0, separator + 1)} ***" else line
    }.joinToString("\n")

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

    private data class State(val settings: WebToolsSettings, val credentials: WebToolsCredentials)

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
