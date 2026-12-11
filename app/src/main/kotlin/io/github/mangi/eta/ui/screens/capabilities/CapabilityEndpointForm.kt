package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.web.ConfigurableWebBackends
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import io.github.mangi.eta.data.repository.WebToolsCredentialsUnavailable
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 校验不过的原因要原样给用户看，保存失败的提示直接显示它。 */
internal class CapabilityEndpointInvalid(val userMessage: String) : IllegalArgumentException(userMessage)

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

    init {
        load()
    }

    private fun load() {
        scope.launch {
            try {
                settings = WebToolsSettingsRepository.settings()
                hasProviderDeepSeekKey = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
                try {
                    credentials = WebToolsSettingsRepository.credentials(context)
                } catch (_: WebToolsCredentialsUnavailable) {
                    // 密钥解不开时不能让页面卡在加载态：给空表单 + 可见提示，让用户重填后保存。
                    message = context.getString(R.string.web_tools_credentials_lost)
                    messageIsError = true
                }
                loaded = true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message = context.getString(R.string.web_tools_load_failed)
                messageIsError = true
            }
        }
    }

    fun edit(value: WebToolsSettings) {
        settings = value
        message = null
    }

    fun editCredentials(value: WebToolsCredentials) {
        credentials = value
        message = null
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
                val providerKey = withContext(Dispatchers.IO) {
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
                    latestProviderKey
                }
                hasProviderDeepSeekKey = providerKey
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
                val reason = (error as? CapabilityEndpointInvalid)?.userMessage
                    ?: context.getString(R.string.speech_save_retry)
                message = context.getString(R.string.speech_save_failed, reason)
                messageIsError = true
            } finally {
                saving = false
            }
        }
    }
}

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
            throw CapabilityEndpointInvalid(
                AppStrings.get(
                    R.string.ui_misc_web_deepseek_key_required,
                    "请填写 DeepSeek API Key，或先在模型提供商中配置 DeepSeek",
                ),
            )
        }
        val tool = if (capability == CapabilityKind.Read) "fetch" else "search"
        runCatching {
            ConfigurableWebBackends.deepSeekEndpoint(settings.deepSeek.baseUrl, tool)
        }.getOrElse {
            throw CapabilityEndpointInvalid(
                AppStrings.get(
                    R.string.ui_misc_web_deepseek_url_invalid,
                    "DeepSeek Base URL 须为合法的 HTTP(S) 地址",
                ),
            )
        }
    }
    if (source != CapabilitySource.Custom) return
    when (capability) {
        CapabilityKind.Search -> {
            val rawUrl = settings.customSearch.url.trim()
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_search_url_required,
                        "请填写自定义搜索接口地址",
                    ),
                )
            }
            val probeUrl = rawUrl
                .replace("{{query}}", "eta")
                .replace("{{raw_query}}", "eta")
                .replace("{{count}}", "5")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_search_url_invalid,
                        "自定义搜索接口须为合法的 HTTP(S) 地址",
                    ),
                )
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    settings.customSearch.headersText,
                    credentials.customSearchApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    it.message ?: AppStrings.get(
                        R.string.ui_misc_web_custom_search_headers_invalid,
                        "自定义搜索请求头格式无效",
                    ),
                )
            }
        }
        CapabilityKind.Read -> {
            val rawUrl = settings.customFetch.url.trim()
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_fetch_url_required,
                        "请填写自定义读取接口地址",
                    ),
                )
            }
            val probeUrl = rawUrl
                .replace("{{url}}", "https%3A%2F%2Fexample.com")
                .replace("{{raw_url}}", "https://example.com")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_fetch_url_invalid,
                        "自定义读取接口须为合法的 HTTP(S) 地址",
                    ),
                )
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    settings.customFetch.headersText,
                    credentials.customFetchApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    it.message ?: AppStrings.get(
                        R.string.ui_misc_web_custom_fetch_headers_invalid,
                        "自定义读取请求头格式无效",
                    ),
                )
            }
        }
        CapabilityKind.Image -> {
            val rawUrl = settings.customImage.url.trim()
            if (rawUrl.isEmpty()) {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_image_url_required,
                        "请填写自定义搜图接口地址",
                    ),
                )
            }
            val probeUrl = rawUrl
                .replace("{{query}}", "eta")
                .replace("{{raw_query}}", "eta")
                .replace("{{count}}", "5")
            runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_image_url_invalid,
                        "自定义搜图接口须为合法的 HTTP(S) 地址",
                    ),
                )
            }
            runCatching {
                ConfigurableWebBackends.parseCustomHeaders(
                    settings.customImage.headersText,
                    credentials.customImageApiKey,
                )
            }.getOrElse {
                throw CapabilityEndpointInvalid(
                    it.message ?: AppStrings.get(
                        R.string.ui_misc_web_custom_image_headers_invalid,
                        "自定义搜图请求头格式无效",
                    ),
                )
            }
            // 运行时把两个图片字段都空判为 IMAGE_CONFIG_INVALID：保存时拦住，比等搜图工具报错早。
            if (settings.customImage.imageField.isBlank() && settings.customImage.thumbField.isBlank()) {
                throw CapabilityEndpointInvalid(
                    AppStrings.get(
                        R.string.ui_misc_web_custom_image_field_required,
                        "原图字段与缩略图字段不能同时为空",
                    ),
                )
            }
        }
    }
}
