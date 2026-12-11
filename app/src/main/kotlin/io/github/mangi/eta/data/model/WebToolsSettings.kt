package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

@Serializable
internal enum class WebToolBackend {
    BUILTIN,
    DEEPSEEK,
    CUSTOM,
}

@Serializable
internal enum class WebHttpMethod {
    POST,
    GET,
}

@Serializable
internal data class DeepSeekWebConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
    }
}

@Serializable
internal data class CustomWebSearchConfig(
    val method: WebHttpMethod = WebHttpMethod.POST,
    val url: String = "",
    val headersText: String = "",
    val bodyTemplate: String = DEFAULT_BODY_TEMPLATE,
    val resultsPath: String = DEFAULT_RESULTS_PATH,
    val titleField: String = DEFAULT_TITLE_FIELD,
    val urlField: String = DEFAULT_URL_FIELD,
    val snippetField: String = DEFAULT_SNIPPET_FIELD,
) {
    companion object {
        const val DEFAULT_BODY_TEMPLATE = """{"query": {{query_json}}, "count": {{count}}}"""
        const val DEFAULT_RESULTS_PATH = "results"
        const val DEFAULT_TITLE_FIELD = "title"
        const val DEFAULT_URL_FIELD = "url"
        const val DEFAULT_SNIPPET_FIELD = "snippet"
    }
}

@Serializable
internal data class CustomWebFetchConfig(
    val method: WebHttpMethod = WebHttpMethod.POST,
    val url: String = "",
    val headersText: String = "",
    val bodyTemplate: String = DEFAULT_BODY_TEMPLATE,
    val contentField: String = DEFAULT_CONTENT_FIELD,
    val titleField: String = DEFAULT_TITLE_FIELD,
) {
    companion object {
        const val DEFAULT_BODY_TEMPLATE = """{"url": {{url_json}}}"""
        const val DEFAULT_CONTENT_FIELD = "content"
        const val DEFAULT_TITLE_FIELD = "title"
    }
}

@Serializable
internal data class CustomWebImageConfig(
    val method: WebHttpMethod = WebHttpMethod.GET,
    val url: String = "",
    val headersText: String = "",
    val bodyTemplate: String = DEFAULT_BODY_TEMPLATE,
    val resultsPath: String = DEFAULT_RESULTS_PATH,
    val imageField: String = DEFAULT_IMAGE_FIELD,
    val thumbField: String = DEFAULT_THUMB_FIELD,
    val pageField: String = DEFAULT_PAGE_FIELD,
    val titleField: String = DEFAULT_TITLE_FIELD,
) {
    companion object {
        const val DEFAULT_BODY_TEMPLATE = """{"query": {{query_json}}, "count": {{count}}}"""
        const val DEFAULT_RESULTS_PATH = "results"
        const val DEFAULT_IMAGE_FIELD = "url"
        const val DEFAULT_THUMB_FIELD = "thumbnail"
        const val DEFAULT_PAGE_FIELD = "page"
        const val DEFAULT_TITLE_FIELD = "title"
    }
}

/**
 * 一份可命名的自定义接口。
 *
 * 字段留空表示"用该能力的默认值"：默认值只在 CustomWeb*Config 的伴生对象里存一份，
 * 这里再抄一遍就会两处漂移（改了一处，另一处仍旧）。
 */
@Serializable
internal data class CustomEndpoint(
    val id: String = "",
    val name: String = "",
    /** web_search / fetch_url / search_images */
    val capability: String = "web_search",
    val method: WebHttpMethod = WebHttpMethod.POST,
    val url: String = "",
    val headersText: String = "",
    val bodyTemplate: String = "",
    // 搜索
    val resultsPath: String = "",
    val titleField: String = "",
    val urlField: String = "",
    val snippetField: String = "",
    // 读取
    val contentField: String = "",
    // 搜图
    val imageField: String = "",
    val thumbField: String = "",
    val pageField: String = "",
)

@Serializable
internal data class WebToolsSettings(
    val searchBackend: WebToolBackend = WebToolBackend.BUILTIN,
    val fetchBackend: WebToolBackend = WebToolBackend.BUILTIN,
    val deepSeek: DeepSeekWebConfig = DeepSeekWebConfig(),
    val customSearch: CustomWebSearchConfig = CustomWebSearchConfig(),
    val customFetch: CustomWebFetchConfig = CustomWebFetchConfig(),
    val imageBackend: WebToolBackend = WebToolBackend.BUILTIN,
    val customImage: CustomWebImageConfig = CustomWebImageConfig(),
    /**
     * 多份自定义接口；每个能力各记一份"当前生效"的 id。
     *
     * 上面三个 customXxx 不删：老配置只有它们，读取时由仓库合成 legacy-* 端点，之后它们就是
     * 那份端点的别名（改老字段等于改那份端点）。不把它们做成"当前生效项"的投影——投影会把
     * legacy 端点自己的地址踩成另一份的，等于随机丢配置。
     */
    val endpoints: List<CustomEndpoint> = emptyList(),
    val searchEndpointId: String = "",
    val fetchEndpointId: String = "",
    val imageEndpointId: String = "",
)

@Serializable
internal data class WebToolsCredentials(
    val deepSeekApiKey: String = "",
    val customSearchApiKey: String = "",
    val customFetchApiKey: String = "",
    val customImageApiKey: String = "",
    /** 每份端点各自的密钥，键是端点 id；legacy-* 端点的密钥存在 customXxxApiKey 老字段里，不进这张表。 */
    val endpointApiKeys: Map<String, String> = emptyMap(),
)
