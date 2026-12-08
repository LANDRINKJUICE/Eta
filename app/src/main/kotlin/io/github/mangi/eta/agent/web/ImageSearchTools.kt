package io.github.mangi.eta.agent.web

import android.content.Context
import io.github.mangi.eta.agent.site.SiteCardEnvelope
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * 图片搜索：找一个关键词的图片，下载到本地，直接以图墙形式显示在会话里。
 *
 * 为什么要有这个工具：web_search 只返回链接和摘要，模型拿不到图；read_image 只能读已有文件。
 * 想"搜几张图给我看"这件事，之前没有任何一条路能走通。
 *
 * 取图用 Bing 图片搜索的异步结果页（无需 API key），解析出原图地址后逐张下载。
 * 图片落 filesDir，卡片只引用本地路径——远程链接会过期或防盗链，会话重开就变空白。
 */
internal class ImageSearchTools(
    private val context: Context,
    private val transport: WebHttpTransport,
) {
    fun search(args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        if (query.isEmpty()) {
            return error("INVALID_ARGUMENT", "query 不能为空")
        }
        if (query.length > MAX_QUERY_CHARS) {
            return error("INVALID_ARGUMENT", "query 太长，最多 $MAX_QUERY_CHARS 个字符")
        }
        val count = args.optInt("count", DEFAULT_COUNT).coerceIn(1, MAX_COUNT)

        val page = runCatching { fetchResultPage(query, count) }
            .getOrElse { failure ->
                return error(
                    "IMAGE_SEARCH_FAILED",
                    "图片搜索请求失败：${failure.javaClass.simpleName}: ${failure.message ?: ""}",
                )
            }
        val candidates = parseCandidates(page)
        if (candidates.isEmpty()) {
            return error("IMAGE_SEARCH_EMPTY", "没有解析到图片结果；可能被要求人工验证，或关键词太生僻")
        }

        val directory = File(context.filesDir, "image-search").apply { mkdirs() }
        val saved = mutableListOf<SavedImage>()
        for (candidate in candidates) {
            if (saved.size >= count) break
            val file = download(candidate, directory) ?: continue
            saved += SavedImage(candidate = candidate, file = file)
        }
        if (saved.isEmpty()) {
            return error("IMAGE_DOWNLOAD_FAILED", "解析到 ${candidates.size} 个图片地址，但一张都没下载成功")
        }

        val card = JSONObject()
            .put("kind", "gallery")
            .put("title", "图片搜索")
            .put("subtitle", query)
            .put("items", JSONArray().also { array ->
                saved.forEach { item ->
                    array.put(
                        JSONObject()
                            .put("title", item.candidate.title.take(120))
                            .put("subtitle", item.candidate.sourceName)
                            .put("meta", item.sizeLabel())
                            .put("image", item.file.absolutePath),
                    )
                }
            })
            .put("total", saved.size)

        val items = JSONArray().also { array ->
            saved.forEach { item ->
                array.put(
                    JSONObject()
                        .put("title", item.candidate.title.take(120))
                        .put("page_url", item.candidate.pageUrl)
                        .put("image_url", item.candidate.imageUrl)
                        .put("local_path", item.file.absolutePath)
                        .put("bytes", item.file.length()),
                )
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", saved.size)
            .put("items", items)
            .put("card", SiteCardEnvelope.encode(SITE_ID, card))
            .put(
                "note",
                "图片已下载到本地并显示在会话里；向用户描述图片内容时以 title 为依据，不要编造画面细节。",
            )
    }

    private fun fetchResultPage(query: String, count: Int): String {
        val url = buildString {
            append(ENDPOINT)
            append("?q=").append(java.net.URLEncoder.encode(query, "UTF-8"))
            append("&first=1&count=").append((count * 3).coerceAtMost(35))
            append("&mkt=zh-CN&adlt=off")
        }
        val response = transport.request(
            rawUrl = url,
            method = "GET",
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                "Accept" to "text/html,application/xhtml+xml",
                "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
            ),
        )
        if (response.status !in 200..299) {
            throw WebRequestException("IMAGE_SEARCH_HTTP_${response.status}", "搜索页返回 HTTP ${response.status}", response.status)
        }
        return String(response.bytes, Charsets.UTF_8)
    }

    /**
     * Bing 把每条结果塞在 `m="{...}"` 这个 HTML 属性里，JSON 经过实体转义。
     *
     * 不做通用 HTML 解析：这个属性是稳定的结构化数据，正则抓取比 DOM 遍历更抗改版。
     */
    private fun parseCandidates(html: String): List<Candidate> {
        val pattern = Regex("m=\"(\\{[^\"]{40,6000}\\})\"")
        return pattern.findAll(html).mapNotNull { match ->
            val raw = unescape(match.groupValues[1])
            runCatching { JSONObject(raw) }.getOrNull()
        }.mapNotNull { json ->
            val imageUrl = json.optString("murl").ifBlank { json.optString("turl") }
            if (imageUrl.isBlank() || !imageUrl.startsWith("http")) return@mapNotNull null
            val pageUrl = json.optString("purl")
            Candidate(
                title = json.optString("t").ifBlank { "图片" },
                imageUrl = imageUrl,
                pageUrl = pageUrl,
                sourceName = runCatching {
                    java.net.URI(pageUrl).host?.removePrefix("www.")
                }.getOrNull().orEmpty(),
            )
        }.distinctBy { it.imageUrl }.toList()
    }

    private fun download(candidate: Candidate, directory: File): File? = runCatching {
        val response = transport.request(
            rawUrl = candidate.imageUrl,
            method = "GET",
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                // 不少图站按 Referer 防盗链，带上来源页更像正常浏览。
                "Referer" to candidate.pageUrl.ifBlank { "https://www.bing.com/" },
                "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
            ),
            maxBytes = WebHttpTransport.MAX_RESPONSE_BYTES,
        )
        if (response.status !in 200..299 || response.bytes.isEmpty()) return null
        if (response.truncated) return null
        val mime = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mime != null && !mime.startsWith("image/")) return null
        val extension = when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            else -> "jpg"
        }
        val file = File(directory, "img_${System.currentTimeMillis()}_${candidate.imageUrl.hashCode()}.$extension")
        file.writeBytes(response.bytes)
        file
    }.getOrElse { failure ->
        AndroidAgentLogger.warnThrottled("image_search_download_failed") {
            "图片下载失败：${candidate.imageUrl.take(120)} -> ${failure.javaClass.simpleName}"
        }
        null
    }

    private fun unescape(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)

    private data class Candidate(
        val title: String,
        val imageUrl: String,
        val pageUrl: String,
        val sourceName: String,
    )

    private data class SavedImage(val candidate: Candidate, val file: File) {
        fun sizeLabel(): String = when {
            file.length() >= 1024 * 1024 -> "${file.length() / (1024 * 1024)} MB"
            else -> "${(file.length() / 1024).coerceAtLeast(1)} KB"
        }
    }

    private companion object {
        const val SITE_ID = "image_search"
        const val ENDPOINT = "https://www.bing.com/images/async"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"
        const val MAX_QUERY_CHARS = 200
        const val DEFAULT_COUNT = 6
        const val MAX_COUNT = 12
    }
}