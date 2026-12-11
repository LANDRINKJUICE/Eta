package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.web.ConfigurableWebBackends
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import io.github.mangi.eta.data.repository.WebToolsCredentialsUnavailable
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 校验不过的原因按当前语言在界面层解析；校验函数本身不碰 Context，只带 string key 与实参。 */
internal class CapabilityEndpointInvalid(
    @StringRes val messageRes: Int,
    val args: List<Any> = emptyList(),
    /** 下层解析器的原始原因：只说"格式无效"没告诉用户错在哪一行。 */
    val detail: String? = null,
) : IllegalArgumentException(detail ?: "invalid capability endpoint: $messageRes")

/** 与模型侧配置工具的 schema 对齐；那边的常量是 private，这里只能同值重声明。 */
private const val MAX_URL_CHARS = 8_192
private const val MAX_TEMPLATE_CHARS = 16_000
private const val MAX_KEY_CHARS = 2_048
private const val MAX_FIELD_NAME_CHARS = 128

/**
 * 二级页里 DeepSeek / 自定义接口表单的读写。
 *
 * 只拥有 deepSeek、customSearch、customFetch、customImage 四段配置和凭据；保存时先从磁盘重读再合并，
 * 因为来源切换由 CapabilityDetailState 写 searchBackend / fetchBackend，整份写回会把刚选中的来源覆盖回旧值。
 */
internal class CapabilityEndpointFormState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
    /** 表单一动，上一次测试连接的结果就作废。 */
    private val onEdited: () -> Unit = {},
) {
    var settings by mutableStateOf(WebToolsSettings())
        private set
    var credentials by mutableStateOf(WebToolsCredentials())
        private set
    var hasProviderDeepSeekKey by mutableStateOf(false)
        private set
    /** 读盘失败时保持 false：表单不显示、保存按钮不出现，避免拿默认值把磁盘上的真配置盖掉。 */
    var loaded by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var messageIsError by mutableStateOf(false)
        private set
    /** 读盘失败的可见提示（设置读不到 / 凭据解不开）；成功重读后清空。 */
    var readFailure by mutableStateOf<String?>(null)
        private set
    /** 有未保存修改时磁盘配置在别处变了：保留草稿并提示，保存会覆盖磁盘上的新值。 */
    var conflict by mutableStateOf<String?>(null)
        private set

    /** 磁盘上这四段与凭据的最后一次读数；草稿与它不同就是有未保存修改。 */
    private var savedSettings = WebToolsSettings()
    private var savedCredentials = WebToolsCredentials()

    /** 读盘与写盘共用一把锁：重读不能插在保存中间，否则草稿会被保存前的磁盘值盖回去。 */
    private val diskLock = Mutex()

    val hasUnsavedChanges: Boolean
        get() = !settings.sameEndpointsAs(savedSettings) || credentials != savedCredentials

    init {
        reload()
    }

    /** 回到前台时重读磁盘；有未保存编辑时只更新外部值，保留草稿。 */
    fun refresh() = reload()

    private fun reload() {
        scope.launch {
            diskLock.withLock { readDisk() }
        }
    }

    private suspend fun readDisk() {
        try {
            val diskSettings = WebToolsSettingsRepository.settings()
            val providerKey = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
            val diskCredentials = try {
                WebToolsSettingsRepository.credentials(context)
            } catch (_: WebToolsCredentialsUnavailable) {
                // 密钥解不开时不能让页面卡在加载态：给空表单 + 可见提示，让用户重填后保存。
                readFailure = context.getString(R.string.web_tools_credentials_lost)
                null
            }
            hasProviderDeepSeekKey = providerKey
            if (hasUnsavedChanges) {
                // 草稿优先：磁盘在别处被改过就明说，别让保存时悄悄覆盖。
                val changedElsewhere = !diskSettings.sameEndpointsAs(savedSettings) ||
                    (diskCredentials ?: WebToolsCredentials()) != savedCredentials
                if (changedElsewhere) conflict = context.getString(R.string.capability_form_conflict)
            } else {
                settings = diskSettings
                credentials = diskCredentials ?: WebToolsCredentials()
                savedSettings = diskSettings
                savedCredentials = credentials
                conflict = null
                if (diskCredentials != null) readFailure = null
            }
            loaded = true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            readFailure = context.getString(R.string.web_tools_load_failed)
        }
    }

    fun edit(value: WebToolsSettings) {
        settings = value
        message = null
        onEdited()
    }

    fun editCredentials(value: WebToolsCredentials) {
        credentials = value
        message = null
        onEdited()
    }

    /**
     * 只校验当前页正在编辑的那一段：另一项能力的来源可能停在未配置的自定义接口上，
     * 拿整份设置去校验会让用户在自己没打开的页面上被要求填地址。
     */
    fun save(source: CapabilitySource, onSaved: () -> Unit) {
        if (!loaded || saving) return
        val draft = settings
        val secrets = credentials
        saving = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    diskLock.withLock {
                        val merged = WebToolsSettingsRepository.settings().copy(
                            deepSeek = draft.deepSeek,
                            customSearch = draft.customSearch,
                            customFetch = draft.customFetch,
                            customImage = draft.customImage,
                        )
                        val latestProviderKey = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
                        validateCapabilityEndpoint(capability, source, merged, secrets, latestProviderKey)
                        WebToolsSettingsRepository.saveCredentials(context, secrets)
                        WebToolsSettingsRepository.save(merged)
                        merged to latestProviderKey
                    }
                }
                hasProviderDeepSeekKey = saved.second
                savedSettings = saved.first
                savedCredentials = secrets
                conflict = null
                readFailure = null
                message = context.getString(
                    if (settings === draft && credentials === secrets) {
                        R.string.speech_saved
                    } else {
                        R.string.speech_saved_with_pending
                    },
                )
                messageIsError = false
                onSaved()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val reason = (error as? CapabilityEndpointInvalid)
                    ?.let { problem ->
                        val text = context.getString(problem.messageRes, *problem.args.toTypedArray())
                        if (problem.detail.isNullOrBlank()) text else "$text: ${problem.detail}"
                    }
                    ?: context.getString(R.string.speech_save_retry)
                message = context.getString(R.string.speech_save_failed, reason)
                messageIsError = true
            } finally {
                saving = false
            }
        }
    }
}

private fun WebToolsSettings.sameEndpointsAs(other: WebToolsSettings): Boolean =
    deepSeek == other.deepSeek &&
        customSearch == other.customSearch &&
        customFetch == other.customFetch &&
        customImage == other.customImage

/** 与运行时同一套判定：地址按占位符代入探针值后再校验，请求头走引擎自己的解析器。 */
internal fun validateCapabilityEndpoint(
    capability: CapabilityKind,
    source: CapabilitySource,
    settings: WebToolsSettings,
    credentials: WebToolsCredentials,
    hasProviderDeepSeekKey: Boolean,
) {
    if (source == CapabilitySource.DeepSeek) {
        if (credentials.deepSeekApiKey.isBlank() && !hasProviderDeepSeekKey) {
            throw CapabilityEndpointInvalid(R.string.ui_misc_web_deepseek_key_required)
        }
        val tool = if (capability == CapabilityKind.Read) "fetch" else "search"
        runCatching {
            ConfigurableWebBackends.deepSeekEndpoint(settings.deepSeek.baseUrl, tool)
        }.getOrElse {
            throw CapabilityEndpointInvalid(R.string.ui_misc_web_deepseek_url_invalid)
        }
    }
    if (source != CapabilitySource.Custom) return
    when (capability) {
        CapabilityKind.Search -> {
            val config = settings.customSearch
            val rawUrl = config.url.trim()
            checkCustomText(
                url = config.url,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                apiKey = credentials.customSearchApiKey,
                fields = listOf(
                    "results_path" to config.resultsPath,
                    "title_field" to config.titleField,
                    "url_field" to config.urlField,
                    "snippet_field" to config.snippetField,
                ),
            )
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_search_url_required)
            }
            rejectUnknownPlaceholders(CapabilityKind.Search, "url", rawUrl, body = false)
            rejectUnknownPlaceholders(CapabilityKind.Search, "body_template", config.bodyTemplate, body = true)
            val probeUrl = rawUrl
                .replace("{{query}}", "eta")
                .replace("{{raw_query}}", "eta")
                .replace("{{count}}", "5")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_search_url_invalid)
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    config.headersText,
                    credentials.customSearchApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    R.string.ui_misc_web_custom_search_headers_invalid,
                    detail = it.message,
                )
            }
        }
        CapabilityKind.Read -> {
            val config = settings.customFetch
            val rawUrl = config.url.trim()
            checkCustomText(
                url = config.url,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                apiKey = credentials.customFetchApiKey,
                fields = listOf(
                    "content_field" to config.contentField,
                    "title_field" to config.titleField,
                ),
            )
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_fetch_url_required)
            }
            rejectUnknownPlaceholders(CapabilityKind.Read, "url", rawUrl, body = false)
            rejectUnknownPlaceholders(CapabilityKind.Read, "body_template", config.bodyTemplate, body = true)
            val probeUrl = rawUrl
                .replace("{{url}}", "https%3A%2F%2Fexample.com")
                .replace("{{raw_url}}", "https://example.com")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_fetch_url_invalid)
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    config.headersText,
                    credentials.customFetchApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    R.string.ui_misc_web_custom_fetch_headers_invalid,
                    detail = it.message,
                )
            }
        }
        CapabilityKind.Image -> {
            val config = settings.customImage
            val rawUrl = config.url.trim()
            // 运行时把两个图片字段都空判为 IMAGE_CONFIG_INVALID：保存时拦住，比等搜图工具报错早。
            if (config.imageField.isBlank() && config.thumbField.isBlank()) {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_image_field_required)
            }
            checkCustomText(
                url = config.url,
                headersText = config.headersText,
                bodyTemplate = config.bodyTemplate,
                apiKey = credentials.customImageApiKey,
                fields = listOf(
                    "results_path" to config.resultsPath,
                    "image_field" to config.imageField,
                    "thumb_field" to config.thumbField,
                    "page_field" to config.pageField,
                    "title_field" to config.titleField,
                ),
            )
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_image_url_required)
            }
            rejectUnknownPlaceholders(CapabilityKind.Image, "url", rawUrl, body = false)
            rejectUnknownPlaceholders(CapabilityKind.Image, "body_template", config.bodyTemplate, body = true)
            val probeUrl = rawUrl
                .replace("{{query}}", "eta")
                .replace("{{raw_query}}", "eta")
                .replace("{{count}}", "5")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_image_url_invalid)
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    config.headersText,
                    credentials.customImageApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    R.string.ui_misc_web_custom_image_headers_invalid,
                    detail = it.message,
                )
            }
        }
    }
}

/** 字段名与文本长度按模型侧配置工具的 schema 拦一遍：同一份配置，UI 和工具不能有松有紧。 */
private fun checkCustomText(
    url: String,
    headersText: String,
    bodyTemplate: String,
    apiKey: String,
    fields: List<Pair<String, String>>,
) {
    checkTextLimit("url", url, MAX_URL_CHARS)
    checkTextLimit("headers_text", headersText, MAX_TEMPLATE_CHARS)
    checkTextLimit("body_template", bodyTemplate, MAX_TEMPLATE_CHARS)
    checkTextLimit("api_key", apiKey, MAX_KEY_CHARS)
    fields.forEach { (name, value) -> checkFieldName(name, value) }
}

private fun checkTextLimit(name: String, raw: String, max: Int) {
    if (raw.length > max) throw tooLong(name, max, raw.length)
}

/** 运行时的 JSON 路径按点分段：下标写法不会被解析，空白与控制字符也进不了键名。 */
private fun checkFieldName(name: String, raw: String) {
    val value = raw.trim()
    when {
        value.isEmpty() -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_empty,
            listOf(name),
        )
        value.length > MAX_FIELD_NAME_CHARS -> throw tooLong(name, MAX_FIELD_NAME_CHARS, value.length)
        '[' in value || ']' in value -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_subscript,
            listOf(name),
        )
        value.any { it.isWhitespace() || it.isISOControl() } -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_whitespace,
            listOf(name),
        )
    }
}

private fun tooLong(name: String, max: Int, actual: Int) =
    CapabilityEndpointInvalid(R.string.ui_misc_web_text_too_long, listOf(name, max, actual))

/**
 * 运行时不会替换的占位符会原样发给接口，存进去就是死配置；
 * 这里按各能力 URL/body 实际渲染规则拦下，和模型工具的校验保持一致。
 */
private val URL_PLACEHOLDERS: Map<CapabilityKind, Set<String>> = mapOf(
    CapabilityKind.Search to setOf("query", "raw_query", "count"),
    CapabilityKind.Read to setOf("url", "raw_url"),
    CapabilityKind.Image to setOf("query", "raw_query", "query_json", "count"),
)

private val BODY_PLACEHOLDERS: Map<CapabilityKind, Set<String>> = mapOf(
    CapabilityKind.Search to setOf("query", "query_json", "count"),
    CapabilityKind.Read to setOf("url", "url_json"),
    CapabilityKind.Image to setOf("query", "query_json", "count"),
)

private val PLACEHOLDER_REGEX = Regex("""\{\{([a-zA-Z0-9_]+)\}\}""")

private fun rejectUnknownPlaceholders(
    kind: CapabilityKind,
    field: String,
    raw: String,
    body: Boolean,
) {
    val allowed = if (body) BODY_PLACEHOLDERS.getValue(kind) else URL_PLACEHOLDERS.getValue(kind)
    val unknown = PLACEHOLDER_REGEX.findAll(raw)
        .map { it.groupValues[1] }
        .filter { it !in allowed }
        .distinct()
        .toList()
    if (unknown.isEmpty()) return
    throw CapabilityEndpointInvalid(
        R.string.capability_error_unknown_placeholder,
        args = listOf(
            field,
            unknown.joinToString(", ") { "{{$it}}" },
            allowed.joinToString(", ") { "{{$it}}" },
        ),
    )
}
}
