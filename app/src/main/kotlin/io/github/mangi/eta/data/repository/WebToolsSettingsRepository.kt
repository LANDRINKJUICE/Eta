package io.github.mangi.eta.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.agent.web.WebToolsRuntimeConfig
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.model.CustomWebFetchConfig
import io.github.mangi.eta.data.model.CustomWebImageConfig
import io.github.mangi.eta.data.model.CustomWebSearchConfig
import io.github.mangi.eta.data.model.DeepSeekWebConfig
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.provider.ProviderSourceRegistry
import java.net.URI
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal object WebToolsSettingsRepository {
    private const val PREFS_NAME = "eta_web_tools_secrets"
    private const val KEY_CREDENTIALS = "credentials"
    private const val KEYSTORE_ALIAS = "eta_web_tools_credentials_v1"
    /** 运行时配置读不出来时的日志节流键：每次工具调用都会解析一遍配置，热路径不能每次都打日志。 */
    private const val READ_FAILED_LOG_KEY = "web_tools_runtime_config_read_failed"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val settingsWriteMutex = Mutex()
    private val credentialsWriteMutex = Mutex()

    private data class LegacyEndpoint(val id: String, val name: String, val capability: String)

    private val LEGACY_ENDPOINT_IDS: Set<String> get() = LEGACY_ENDPOINTS.mapTo(mutableSetOf()) { it.id }

    /**
     * 老配置只有一份接口，迁移时给它一个固定 id：固定值才能让后续的改名/改配置落回同一份，
     * 随机 id 每次读取都会多出一份新的。名字是随端点存盘的数据，不是界面文案，所以不走 strings.xml。
     */
    private val LEGACY_ENDPOINTS = listOf(
        LegacyEndpoint("legacy-search", "默认搜索", SiteCapabilities.WEB_SEARCH),
        LegacyEndpoint("legacy-fetch", "默认读取", SiteCapabilities.FETCH_URL),
        LegacyEndpoint("legacy-image", "默认搜图", SiteCapabilities.SEARCH_IMAGES),
    )

    fun settingsFlow(): Flow<WebToolsSettings> = SettingsDataStore.webToolsSettingsFlow().map(::normalized)

    suspend fun settings(): WebToolsSettings = normalized(SettingsDataStore.webToolsSettings())

    suspend fun save(settings: WebToolsSettings) = SettingsDataStore.setWebToolsSettings(settings)

    /**
     * 事务式改设置：读-改-写必须串行。
     *
     * 界面与模型工具各写各的时候，后写者会用旧列表覆盖前一份新接口——用户看到"刚存的接口没了"。
     */
    suspend fun updateSettings(transform: (WebToolsSettings) -> WebToolsSettings): WebToolsSettings =
        settingsWriteMutex.withLock {
            // 写盘与返回都用归一化后的形态：调用方拿它当"已保存基线"比较，
            // 基线不归一的话，页面里的归一形态永远和它不相等，界面就一直显示"未保存"。
            val next = normalized(transform(settings()))
            SettingsDataStore.setWebToolsSettings(next)
            next
        }

    /** 事务式改凭据：同样要串行，否则会抹掉别人刚写的接口密钥。 */
    suspend fun updateCredentials(
        context: Context,
        transform: (WebToolsCredentials) -> WebToolsCredentials,
    ): WebToolsCredentials = credentialsWriteMutex.withLock {
        val next = transform(credentials(context))
        saveCredentials(context, next)
        next
    }

    fun endpointsFor(settings: WebToolsSettings, capability: String): List<CustomEndpoint> =
        normalized(settings).endpoints.filter { it.capability == capability }

    fun activeEndpoint(settings: WebToolsSettings, capability: String): CustomEndpoint? =
        activeEndpointOf(normalized(settings), capability)

    /**
     * 用户选的是哪份、实际生效的是哪份。
     *
     * [activeEndpoint] 在指针失效时会回落到第一份，调用方只看得到"跑的是谁"，
     * 于是"用户选了 A、实际跑 B"这件事没有任何痕迹。诊断要把两份 id 分开说出来。
     */
    internal data class EndpointSelection(
        val requestedId: String,
        val resolvedId: String,
        val fellBack: Boolean,
    )

    /**
     * 从存盘设置算选择与实际生效。
     *
     * 必须吃归一化之前的设置：`normalized` 会把失效指针改写成第一份，改写后就永远看不出回落了。
     */
    suspend fun endpointSelection(capability: String): EndpointSelection = withContext(Dispatchers.IO) {
        endpointSelection(SettingsDataStore.webToolsSettings(), capability)
    }

    /** 纯函数版本，入参是归一化之前的设置才有意义（见上面那条）。 */
    fun endpointSelection(settings: WebToolsSettings, capability: String): EndpointSelection {
        val requested = rawSelectedId(settings, capability)
        // endpointsFor 内部会归一化：resolved 与 activeEndpoint 的取值必须一致，否则诊断和运行时两套说法。
        val candidates = endpointsFor(settings, capability)
        val resolved = candidates.firstOrNull { it.id == requested }?.id
            ?: candidates.firstOrNull()?.id.orEmpty()
        return EndpointSelection(requested, resolved, requested.isNotEmpty() && resolved != requested)
    }

    /**
     * 存盘的指针原文，不做回落。
     *
     * 只给诊断用：正常读写一律走 [settings] / [activeEndpoint]，它们要的是能用的那份而不是用户原话。
     */
    fun rawSelectedId(settings: WebToolsSettings, capability: String): String = selectedId(settings, capability)

    /**
     * 新增或覆盖一份端点；[CustomEndpoint.id] 为空时按能力前缀生成。
     *
     * 该能力此前没有任何端点时顺手选中它：刚建完却不生效，用户会以为没保存成功。
     */
    fun upsertEndpoint(settings: WebToolsSettings, endpoint: CustomEndpoint): WebToolsSettings {
        val current = normalized(settings)
        val id = endpoint.id.trim().ifBlank { generateEndpointId(endpoint.capability, current.endpoints) }
        // legacy-* 端点的能力由 id 定：允许改能力的话，同一份配置会挂到别的能力的老字段上，读回就串了。
        val capability = LEGACY_ENDPOINTS.firstOrNull { it.id == id }?.capability ?: endpoint.capability
        val merged = endpoint.copy(id = id, capability = capability, name = endpoint.name.trim())
        // 命中必须"同 id 且同能力"：只按 id 命中的话，传入别家能力已存在的 id 会把那条记录
        // 连能力一起改写，原能力的指针随后被无痕收敛成空——配置就这么丢了。
        val hit = current.endpoints.any { it.id == id && it.capability == capability }
        val endpoints = if (hit) {
            current.endpoints.map { if (it.id == id) merged else it }
        } else {
            current.endpoints + merged
        }
        var next = current.copy(endpoints = endpoints)
        // 别名端点只能经老字段读回：不写回去，下次读取就被老字段重建覆盖，这次编辑等于白做。
        if (LEGACY_ENDPOINTS.any { it.id == id }) next = writeLegacyField(next, merged)
        val selected = selectedId(current, capability)
        val keepSelected = endpoints.any { it.id == selected && it.capability == capability }
        next = withSelectedId(next, capability, if (keepSelected) selected else id)
        return normalized(next)
    }

    /**
     * 删一份端点；删的是当前生效那份就退到该能力第一份，一份不剩则退回内置。
     *
     * 没有这一份就抛 [WebToolsEndpointNotFound]：静默返回原值时调用方以为删掉了，
     * 用户看到接口还在、日志里一个字都没有。调用点（配置工具 remove / 界面删除）
     * 本来就在删之前查过清单，先抛不会让它们变成双重报错。
     */
    fun deleteEndpoint(
        settings: WebToolsSettings,
        capability: String,
        endpointId: String,
    ): WebToolsSettings {
        val current = normalized(settings)
        // current 已经归一化，再走 endpointsFor 只会白跑一遍归一化。
        val candidates = current.endpoints.filter { it.capability == capability }
        if (candidates.none { it.id == endpointId }) {
            throw WebToolsEndpointNotFound(capability, endpointId, candidates.map { it.id })
        }
        val remaining = current.endpoints.filterNot { it.id == endpointId }
        val selected = selectedId(current, capability)
        val nextId = if (selected == endpointId) {
            remaining.firstOrNull { it.capability == capability }?.id.orEmpty()
        } else {
            selected
        }
        var next = current.copy(endpoints = remaining)
        next = withSelectedId(next, capability, nextId)
        // 别名端点必须连老字段一起删：老字段还留着地址，下次读取会把它当成一份新端点合成回来。
        // 不管删的是不是 legacy 那份，指针空了就说明该能力已经没有接口：
        // 老字段还留着地址的话，status 仍会回一份"看起来还在用"的 custom，与运行时相反。
        if (nextId.isBlank() || LEGACY_ENDPOINTS.any { it.id == endpointId }) {
            next = clearLegacyField(next, capability)
        }
        if (nextId.isBlank()) next = withBackend(next, capability, WebToolBackend.BUILTIN)
        return normalized(next)
    }

    fun selectEndpoint(settings: WebToolsSettings, capability: String, endpointId: String): WebToolsSettings {
        val current = normalized(settings)
        require(current.endpoints.any { it.id == endpointId && it.capability == capability }) {
            "能力 $capability 没有端点 $endpointId，先 upsertEndpoint 再选中"
        }
        return normalized(withSelectedId(current, capability, endpointId))
    }

    /** 列表行的一行摘要：只留 host + path，查询串里可能带着用户填的密钥。 */
    fun endpointHost(endpoint: CustomEndpoint): String {
        val url = endpoint.url.trim()
        if (url.isEmpty()) return ""
        return runCatching {
            val parsed = url.toHttpUrlOrNull() ?: return@runCatching hostOf(url)
            parsed.host + parsed.encodedPath.trimEnd('/')
        }.getOrElse { hostOf(url) }
    }

    /**
     * 列表里显示的名字：没起名就用地址的 host，两个不同接口至少要能分开。
     *
     * 空标签在列表里就是一格空白，所以解析不出 host 时退回能力名，不返回空串。
     */
    fun endpointName(endpoint: CustomEndpoint): String {
        val named = endpoint.name.trim()
        if (named.isNotEmpty()) return named
        val host = hostOf(endpoint.url)
        if (host.isNotEmpty()) return host
        return when (endpoint.capability) {
            SiteCapabilities.WEB_SEARCH -> "自定义搜索"
            SiteCapabilities.FETCH_URL -> "自定义读取"
            SiteCapabilities.SEARCH_IMAGES -> "自定义搜图"
            else -> "自定义接口"
        }
    }

    /** 地址里常带 {{query}} 这类占位符，URI 会直接拒绝；解析不了就按第一个斜杠切，别为个花括号把名字丢掉。 */
    private fun hostOf(url: String): String {
        val raw = url.trim()
        if (raw.isEmpty()) return ""
        runCatching { URI(raw).host }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return raw.substringAfter("://", raw)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore(':')
            .trim()
    }

    suspend fun credentials(context: Context): WebToolsCredentials = withContext(Dispatchers.IO) {
        val encoded = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CREDENTIALS, null) ?: return@withContext WebToolsCredentials()
        try {
            val bytes = Base64.getDecoder().decode(encoded)
            require(bytes.size > 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12))
            json.decodeFromString<WebToolsCredentials>(
                cipher.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8),
            )
        } catch (failure: Exception) {
            // 原始异常挂成 cause：给用户看的仍是那句"重新填一次"，但日志里要能看出是密钥库坏了还是数据坏了。
            throw WebToolsCredentialsUnavailable(failure)
        }
    }

    suspend fun saveCredentials(context: Context, credentials: WebToolsCredentials) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(json.encodeToString(credentials).toByteArray(Charsets.UTF_8))
        check(
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CREDENTIALS, Base64.getEncoder().encodeToString(encrypted))
                .commit(),
        ) {
            AppStrings.get(
                R.string.repo_err_web_tools_credentials_save_failed,
                "网页工具凭据保存失败",
            )
        }
    }

    /** 查找模型提供商中已配置的 DeepSeek API Key 与 Base URL，供网页工具零配置复用。 */
    suspend fun deepSeekProviderCredentials(): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val builtin = ProviderRepository.providerById(BuiltinProviders.DEEPSEEK_ID)
                ?.takeIf { it.apiKey.isNotBlank() }
            val provider = builtin ?: ProviderRepository.allProviders().firstOrNull {
                ProviderSourceRegistry.resolve(it) == ProviderSourceTypes.DEEPSEEK && it.apiKey.isNotBlank()
            }
            provider?.let { it.apiKey.trim() to it.baseUrl.trim() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 读失败与"用户没配 provider key"在调用点长得一样，只能靠日志留痕：
            // 没这条，DeepSeek 后端会一直表现成"未配置密钥"，用户就去重填一把没坏的 key。
            AndroidAgentLogger.warnThrottled(READ_FAILED_LOG_KEY) {
                "读取模型提供商里的 DeepSeek 配置失败，按未配置继续：${describeChain(failure)}"
            }
            null
        }
    }

    /**
     * 运行时配置 + 读取时被降级的原因。
     *
     * 读设置或凭据失败时不能悄悄当成"一份都没配"：用户会照着"未配置密钥"去重填一把本来没坏的 key，
     * 而真实原因是存储或密钥库读不出来。原因必须跟着配置一起传出去，调用方才报得清。
     */
    internal data class WebToolsResolvedRuntimeConfig(
        val config: WebToolsRuntimeConfig,
        val configProblem: String? = null,
        /** 设置本身没读出来：这时连"该用哪个后端"都不知道，[config] 里的后端只是默认值，不是用户选的。 */
        val settingsUnreadable: Boolean = false,
    )

    suspend fun resolveRuntimeConfig(context: Context): WebToolsRuntimeConfig =
        resolveRuntimeConfigWithProblem(context).config

    suspend fun resolveRuntimeConfigWithProblem(context: Context): WebToolsResolvedRuntimeConfig =
        withContext(Dispatchers.IO) {
            val (settings, settingsProblem) = readOrDefault("网页工具设置", WebToolsSettings()) { settings() }
            val (credentials, credentialsProblem) = readOrDefault("网页工具凭据", WebToolsCredentials()) {
                credentials(context)
            }
            val configProblem = listOfNotNull(settingsProblem, credentialsProblem)
                .joinToString("；")
                .takeIf { it.isNotEmpty() }
            val providerDeepSeek = deepSeekProviderCredentials()
            val deepSeekApiKey = credentials.deepSeekApiKey.trim().ifEmpty {
                providerDeepSeek?.first.orEmpty()
            }
            val configuredDeepSeekUrl = settings.deepSeek.baseUrl.trim()
            val deepSeekBaseUrl = when {
                configuredDeepSeekUrl.isNotEmpty() && configuredDeepSeekUrl != DeepSeekWebConfig.DEFAULT_BASE_URL ->
                    configuredDeepSeekUrl
                providerDeepSeek != null && providerDeepSeek.second.isNotEmpty() ->
                    providerDeepSeek.second
                configuredDeepSeekUrl.isNotEmpty() -> configuredDeepSeekUrl
                else -> DeepSeekWebConfig.DEFAULT_BASE_URL
            }
            // 这里把"当前生效的那份端点"解析成运行时要的配置；ConfigurableWebBackends / ImageSearchTools
            // 照旧读 customSearch / customFetch / customImage，不必知道有多份配置。
            val search = activeEndpointOf(settings, SiteCapabilities.WEB_SEARCH)
            val fetch = activeEndpointOf(settings, SiteCapabilities.FETCH_URL)
            val image = activeEndpointOf(settings, SiteCapabilities.SEARCH_IMAGES)
            // 没有生效端点时完全走老路径，行为与只有单份配置时一致。
            val searchKey = search?.let { endpointApiKey(credentials, it) } ?: credentials.customSearchApiKey.trim()
            val fetchKey = fetch?.let { endpointApiKey(credentials, it) } ?: credentials.customFetchApiKey.trim()
            val imageKey = image?.let { endpointApiKey(credentials, it) } ?: credentials.customImageApiKey.trim()
            WebToolsResolvedRuntimeConfig(
                config = WebToolsRuntimeConfig(
                    searchBackend = settings.searchBackend,
                    fetchBackend = settings.fetchBackend,
                    deepSeekBaseUrl = deepSeekBaseUrl,
                    deepSeekApiKey = deepSeekApiKey,
                    customSearch = search?.toSearchConfig() ?: settings.customSearch,
                    customSearchApiKey = searchKey,
                    customFetch = fetch?.toFetchConfig() ?: settings.customFetch,
                    customFetchApiKey = fetchKey,
                    imageBackend = settings.imageBackend,
                    customImage = image?.toImageConfig() ?: settings.customImage,
                    customImageApiKey = imageKey,
                    configProblem = configProblem,
                ),
                configProblem = configProblem,
                settingsUnreadable = settingsProblem != null,
            )
        }

    /**
     * 读一份解析运行时配置必须拿到的存储；失败时把原因交出去，不在这里咽成"没有配置"。
     *
     * 取消必须原样抛：当成普通失败吞掉之后，协程明明已经取消，这里还会拿空配置继续往下跑。
     */
    private suspend fun <T> readOrDefault(stage: String, fallback: T, block: suspend () -> T): Pair<T, String?> =
        try {
            block() to null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 类名只进日志：Release 会把它混淆成 v57，写进给用户看的文案等于没写。
            AndroidAgentLogger.warnThrottled(READ_FAILED_LOG_KEY) {
                "读取${stage}失败，运行时按空配置继续：${describeChain(failure)}"
            }
            val reason = failure.message?.takeIf { it.isNotBlank() }
                ?: failure.cause?.message?.takeIf { it.isNotBlank() }
            val suffix = reason?.let { "：$it" }.orEmpty()
            fallback to "读取${stage}失败$suffix"
        }

    /** 异常链（最多 3 层）：混淆后的类名单独看没有意义，要和 message 一起才定位得到。 */
    private fun describeChain(failure: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = failure
        while (current != null && parts.size < 3) {
            parts += "${current.javaClass.name}: ${current.message ?: "无详细信息"}"
            current = current.cause
        }
        return parts.joinToString(" ← ")
    }

    /**
     * 读路径的统一入口：把"老的一份配置"补成端点列表，并把三个生效指针指到真实存在的端点。
     *
     * 迁移不落盘——读一次设置就写一次盘会让每个读取方都变成写入方，而老写入方（web_config 工具、
     * 旧界面）只写 customXxx 字段，落盘还得多维护一套同步。所以 legacy-* 端点每次读取都从老字段
     * 重建：老字段改了什么，运行时立刻拿到什么。
     *
     * 公开出来是为了让纯逻辑测试能覆盖迁移规则，它自己不改盘。
     */
    fun normalized(settings: WebToolsSettings): WebToolsSettings {
        val legacyDerived = LEGACY_ENDPOINTS.mapNotNull { legacyEndpointOf(settings, it) }
        val endpoints = if (settings.endpoints.isEmpty()) {
            legacyDerived
        } else {
            settings.endpoints.mapNotNull { stored ->
                if (LEGACY_ENDPOINTS.none { it.id == stored.id }) return@mapNotNull stored
                val derived = legacyDerived.firstOrNull { it.id == stored.id } ?: return@mapNotNull null
                derived.copy(name = stored.name.ifBlank { derived.name })
            }
        }
        val next = settings.copy(
            endpoints = endpoints,
            searchEndpointId = resolveEndpointId(endpoints, settings.searchEndpointId, SiteCapabilities.WEB_SEARCH),
            fetchEndpointId = resolveEndpointId(endpoints, settings.fetchEndpointId, SiteCapabilities.FETCH_URL),
            imageEndpointId = resolveEndpointId(endpoints, settings.imageEndpointId, SiteCapabilities.SEARCH_IMAGES),
        )
        // 设置流每帧都会走这里：已经是规范形态就原样返回，别每次新建一份对象让 Compose 白重绘。
        return if (next == settings) settings else next
    }

    /** 指针指向不存在的端点（外部改坏、并发删除）时按"该能力第一份"收敛，与 activeEndpoint 的取值保持一致。 */
    private fun resolveEndpointId(endpoints: List<CustomEndpoint>, current: String, capability: String): String {
        val ids = endpoints.filter { it.capability == capability }.map { it.id }
        val trimmed = current.trim()
        return if (trimmed in ids) trimmed else ids.firstOrNull().orEmpty()
    }

    /** 老字段里填了地址才有这份端点；没地址就不合成，避免列表里出现一份打不出去的接口。 */
    private fun legacyEndpointOf(settings: WebToolsSettings, spec: LegacyEndpoint): CustomEndpoint? =
        when (spec.capability) {
            SiteCapabilities.WEB_SEARCH -> settings.customSearch
                .takeIf { it.url.isNotBlank() }
                ?.let { search ->
                    CustomEndpoint(
                        id = spec.id,
                        name = spec.name,
                        capability = spec.capability,
                        method = search.method,
                        url = search.url,
                        headersText = search.headersText,
                        bodyTemplate = search.bodyTemplate,
                        resultsPath = search.resultsPath,
                        titleField = search.titleField,
                        urlField = search.urlField,
                        snippetField = search.snippetField,
                    )
                }

            SiteCapabilities.FETCH_URL -> settings.customFetch
                .takeIf { it.url.isNotBlank() }
                ?.let { fetch ->
                    CustomEndpoint(
                        id = spec.id,
                        name = spec.name,
                        capability = spec.capability,
                        method = fetch.method,
                        url = fetch.url,
                        headersText = fetch.headersText,
                        bodyTemplate = fetch.bodyTemplate,
                        contentField = fetch.contentField,
                        titleField = fetch.titleField,
                    )
                }

            SiteCapabilities.SEARCH_IMAGES -> settings.customImage
                .takeIf { it.url.isNotBlank() }
                ?.let { image ->
                    CustomEndpoint(
                        id = spec.id,
                        name = spec.name,
                        capability = spec.capability,
                        method = image.method,
                        url = image.url,
                        headersText = image.headersText,
                        bodyTemplate = image.bodyTemplate,
                        resultsPath = image.resultsPath,
                        imageField = image.imageField,
                        thumbField = image.thumbField,
                        pageField = image.pageField,
                        titleField = image.titleField,
                    )
                }

            else -> null
        }

    /** 该能力当前生效的那份；指针失效时退到第一份，不能让"有端点却解析不出配置"。 */
    private fun activeEndpointOf(settings: WebToolsSettings, capability: String): CustomEndpoint? {
        val candidates = settings.endpoints.filter { it.capability == capability }
        if (candidates.isEmpty()) return null
        val selected = selectedId(settings, capability)
        return candidates.firstOrNull { it.id == selected } ?: candidates.first()
    }

    private fun selectedId(settings: WebToolsSettings, capability: String): String = when (capability) {
        SiteCapabilities.WEB_SEARCH -> settings.searchEndpointId
        SiteCapabilities.FETCH_URL -> settings.fetchEndpointId
        SiteCapabilities.SEARCH_IMAGES -> settings.imageEndpointId
        else -> ""
    }.trim()

    private fun withSelectedId(settings: WebToolsSettings, capability: String, id: String): WebToolsSettings =
        when (capability) {
            SiteCapabilities.WEB_SEARCH -> settings.copy(searchEndpointId = id)
            SiteCapabilities.FETCH_URL -> settings.copy(fetchEndpointId = id)
            SiteCapabilities.SEARCH_IMAGES -> settings.copy(imageEndpointId = id)
            else -> settings
        }

    private fun withBackend(
        settings: WebToolsSettings,
        capability: String,
        backend: WebToolBackend,
    ): WebToolsSettings = when (capability) {
        SiteCapabilities.WEB_SEARCH -> settings.copy(searchBackend = backend)
        SiteCapabilities.FETCH_URL -> settings.copy(fetchBackend = backend)
        SiteCapabilities.SEARCH_IMAGES -> settings.copy(imageBackend = backend)
        else -> settings
    }

    private fun clearLegacyField(settings: WebToolsSettings, capability: String): WebToolsSettings =
        when (capability) {
            SiteCapabilities.WEB_SEARCH -> settings.copy(customSearch = CustomWebSearchConfig())
            SiteCapabilities.FETCH_URL -> settings.copy(customFetch = CustomWebFetchConfig())
            SiteCapabilities.SEARCH_IMAGES -> settings.copy(customImage = CustomWebImageConfig())
            else -> settings
        }

    private fun writeLegacyField(settings: WebToolsSettings, endpoint: CustomEndpoint): WebToolsSettings =
        when (endpoint.capability) {
            SiteCapabilities.WEB_SEARCH -> settings.copy(customSearch = endpoint.toSearchConfig())
            SiteCapabilities.FETCH_URL -> settings.copy(customFetch = endpoint.toFetchConfig())
            SiteCapabilities.SEARCH_IMAGES -> settings.copy(customImage = endpoint.toImageConfig())
            else -> settings
        }

    /**
     * 只认这份接口自己的密钥，不做跨端点回落。
     *
     * 回落到老字段时，新建接口的第一次请求就带着别家厂商的 key，而且"清空密钥"等于没清。
     * 老配置那唯一一把 key 属于 legacy-* 端点（它在老字段里），不走 map。
     */
    fun endpointApiKey(credentials: WebToolsCredentials, endpoint: CustomEndpoint): String {
        val own = credentials.endpointApiKeys[endpoint.id].orEmpty().trim()
        if (own.isNotEmpty()) return own
        // legacy 端点代表"老配置里那一份"：老配置只有一个密钥，直接读老字段，
        // 不往 map 里复制一份——复制后删端点会复活，清密钥也清不掉。
        if (endpoint.id in LEGACY_ENDPOINT_IDS) return legacyApiKeyOf(credentials, endpoint.capability)
        return ""
    }

    /** 改一份接口的密钥：legacy 端点写老字段，其余写 map。清空时两边都清，避免清不掉。 */
    fun withEndpointApiKey(
        credentials: WebToolsCredentials,
        endpointId: String,
        capability: String,
        key: String,
    ): WebToolsCredentials {
        // legacy 端点的能力由 id 定死：调用方传错能力时，会把密钥写进别家老字段。
        val bound = LEGACY_ENDPOINTS.firstOrNull { it.id == endpointId }?.capability
        require(bound == null || bound == capability) {
            "端点 $endpointId 属于能力 $bound，不能按 $capability 写密钥"
        }
        val value = key.trim()
        if (bound != null) {
            // legacy 端点写老字段，同时把 map 里可能残留的同名条目删掉。
            // 早期版本往 map 里写过 legacy id，只清老字段的话读回仍拿到那份旧 key——"清不掉"就是这么来的。
            val cleaned = credentials.endpointApiKeys.toMutableMap().also { it.remove(endpointId) }
            val base = credentials.copy(endpointApiKeys = cleaned)
            return when (capability) {
                SiteCapabilities.WEB_SEARCH -> base.copy(customSearchApiKey = value)
                SiteCapabilities.FETCH_URL -> base.copy(customFetchApiKey = value)
                SiteCapabilities.SEARCH_IMAGES -> base.copy(customImageApiKey = value)
                else -> base
            }
        }
        val keys = credentials.endpointApiKeys.toMutableMap()
        if (value.isEmpty()) keys.remove(endpointId) else keys.put(endpointId, value)
        return credentials.copy(endpointApiKeys = keys)
    }

    private fun legacyApiKeyOf(credentials: WebToolsCredentials, capability: String): String =
        when (capability) {
            SiteCapabilities.WEB_SEARCH -> credentials.customSearchApiKey
            SiteCapabilities.FETCH_URL -> credentials.customFetchApiKey
            SiteCapabilities.SEARCH_IMAGES -> credentials.customImageApiKey
            else -> ""
        }.trim()

    /** id 只能含小写字母数字与短横线；时间戳打底保证同毫秒连续新建也不撞，撞了就加序号，绝不复用别人的 id。 */
    private fun generateEndpointId(capability: String, existing: List<CustomEndpoint>): String {
        val prefix = when (capability) {
            SiteCapabilities.WEB_SEARCH -> "search"
            SiteCapabilities.FETCH_URL -> "fetch"
            SiteCapabilities.SEARCH_IMAGES -> "image"
            else -> "endpoint"
        }
        val taken = existing.mapTo(mutableSetOf()) { it.id }
        val base = "$prefix-${System.currentTimeMillis().toString(36)}"
        if (base !in taken) return base
        var index = 2
        while ("$base-$index" in taken) index++
        return "$base-$index"
    }

    private fun CustomEndpoint.toSearchConfig(): CustomWebSearchConfig = CustomWebSearchConfig(
        method = method,
        url = url,
        headersText = headersText,
        bodyTemplate = bodyTemplate.ifBlank { CustomWebSearchConfig.DEFAULT_BODY_TEMPLATE },
        resultsPath = resultsPath.ifBlank { CustomWebSearchConfig.DEFAULT_RESULTS_PATH },
        titleField = titleField.ifBlank { CustomWebSearchConfig.DEFAULT_TITLE_FIELD },
        urlField = urlField.ifBlank { CustomWebSearchConfig.DEFAULT_URL_FIELD },
        snippetField = snippetField.ifBlank { CustomWebSearchConfig.DEFAULT_SNIPPET_FIELD },
    )

    private fun CustomEndpoint.toFetchConfig(): CustomWebFetchConfig = CustomWebFetchConfig(
        method = method,
        url = url,
        headersText = headersText,
        bodyTemplate = bodyTemplate.ifBlank { CustomWebFetchConfig.DEFAULT_BODY_TEMPLATE },
        // 留空有语义（直接取响应原文），填默认值会让老配置升级后从"取原文"变成"取 JSON 的 content 字段"。
        contentField = contentField,
        titleField = titleField.ifBlank { CustomWebFetchConfig.DEFAULT_TITLE_FIELD },
    )

    private fun CustomEndpoint.toImageConfig(): CustomWebImageConfig = CustomWebImageConfig(
        method = method,
        url = url,
        headersText = headersText,
        bodyTemplate = bodyTemplate.ifBlank { CustomWebImageConfig.DEFAULT_BODY_TEMPLATE },
        resultsPath = resultsPath.ifBlank { CustomWebImageConfig.DEFAULT_RESULTS_PATH },
        imageField = imageField.ifBlank { CustomWebImageConfig.DEFAULT_IMAGE_FIELD },
        thumbField = thumbField.ifBlank { CustomWebImageConfig.DEFAULT_THUMB_FIELD },
        pageField = pageField.ifBlank { CustomWebImageConfig.DEFAULT_PAGE_FIELD },
        titleField = titleField.ifBlank { CustomWebImageConfig.DEFAULT_TITLE_FIELD },
    )

    @Synchronized
    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }
}

/**
 * 凭据解不开：给用户看的仍是"重新填一次"，[cause] 只用来进日志（密钥库坏了与数据坏了要能分开）。
 */
internal class WebToolsCredentialsUnavailable(cause: Throwable? = null) : Exception(
    AppStrings.get(
        R.string.repo_err_web_tools_credentials_unavailable,
        "网页工具凭据无法解密，请重新填写并保存",
    ),
    cause,
)

/**
 * 删一份不存在的端点：带能力、id 与实际清单，静默返回原值时这三样都拿不到。
 *
 * [code] 是给调用方按契约分支用的；现有调用点都在删之前查过清单，所以它们不会走到这里。
 */
internal class WebToolsEndpointNotFound(
    capability: String,
    endpointId: String,
    existingIds: List<String>,
) : IllegalStateException(
    "能力 $capability 没有端点 $endpointId，未删除任何配置；该能力当前的接口：" +
        existingIds.joinToString("、").ifEmpty { "（空）" },
) {
    val code: String = CODE

    companion object {
        const val CODE = "ENDPOINT_NOT_FOUND"
    }
}
