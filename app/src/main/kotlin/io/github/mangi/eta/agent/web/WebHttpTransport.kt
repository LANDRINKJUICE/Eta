package io.github.mangi.eta.agent.web

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale

internal class WebRequestException(val code: String, message: String, val status: Int? = null) : IOException(message)

internal data class WebHttpResponse(
    val requestedUrl: String,
    val finalUrl: String,
    val status: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val truncated: Boolean,
    /** 只挑诊断用的响应头：限流、鉴权挑战，帮助判断 403 是限流还是没带登录态。 */
    val diagnosticHeaders: Map<String, String> = emptyMap(),
    /**
     * 全部响应头（键统一小写）。
     *
     * 站点的 capture_headers 要按名字取任意头（X-CSRF-Token 之类），
     * 只给诊断白名单的话永远取不到——这是"响应里明明有这个头却报没捕获"的根因。
     */
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 网页请求通道。默认匿名（CookieJar.NO_COOKIES）；需要复用登录态时由调用方传入
 * 一次 run 冻结的 cookie 来源，关闭只取消本次运行拥有的请求。
 */
internal class WebHttpTransport(
    baseClient: OkHttpClient,
    cookieJar: CookieJar = CookieJar.NO_COOKIES,
) : Closeable {
    private fun allHeaders(response: okhttp3.Response): Map<String, String> =
        response.headers.toMap().entries.associate { (key, value) -> key.lowercase() to value }

    private fun diagnosticHeaders(response: okhttp3.Response): Map<String, String> = buildMap {
        response.header("WWW-Authenticate")?.let { put("www-authenticate", it.take(200)) }
        response.header("Retry-After")?.let { put("retry-after", it) }
        response.header("X-RateLimit-Remaining")?.let { put("ratelimit-remaining", it) }
        response.header("X-RateLimit-Limit")?.let { put("ratelimit-limit", it) }
        response.header("X-RateLimit-Reset")?.let { put("ratelimit-reset", it) }
    }

    private val client = baseClient.newBuilder()
        .cookieJar(cookieJar)
        .cache(null)
        .authenticator(okhttp3.Authenticator.NONE)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val closed = AtomicBoolean(false)
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    fun ensureActive() {
        if (closed.get() || Thread.currentThread().isInterrupted) throw WebRequestException("WEB_CANCELLED", "网页请求已取消")
    }

    fun get(rawUrl: String, maxBytes: Int = MAX_RESPONSE_BYTES): WebHttpResponse =
        request(rawUrl = rawUrl, method = "GET", maxBytes = maxBytes)

    fun get(
        rawUrl: String,
        headers: Map<String, String>,
        maxBytes: Int = MAX_RESPONSE_BYTES,
    ): WebHttpResponse =
        request(rawUrl = rawUrl, method = "GET", headers = headers, maxBytes = maxBytes)

    fun request(
        rawUrl: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String? = null,
        maxBytes: Int = MAX_RESPONSE_BYTES,
        timeoutMs: Long = 0,
    ): WebHttpResponse {
        require(maxBytes in 1..MAX_IMAGE_BYTES)
        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        if (normalizedMethod !in SUPPORTED_METHODS) {
            throw WebRequestException("INVALID_ARGUMENT", "仅支持 GET/POST/PUT/PATCH/DELETE 请求方式")
        }
        val initial = validateUrl(rawUrl)
        var url = initial
        var currentMethod = normalizedMethod
        var currentBody = if (normalizedMethod in METHODS_WITH_BODY) body ?: byteArrayOf() else null
        val visited = hashSetOf<String>()
        val deadline = System.nanoTime() + if (timeoutMs > 0) {
            TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        } else {
            TimeUnit.SECONDS.toNanos(30)
        }
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            ensureActive()
            if (!visited.add("$currentMethod:${url}")) throw WebRequestException("WEB_REDIRECT_LOOP", "网页重定向形成循环")
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) throw WebRequestException("WEB_TIMEOUT", "网页请求超时")
            val sameOrigin = url.scheme == initial.scheme && url.host == initial.host && url.port == initial.port
            val requestBuilder = Request.Builder().url(url)
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Accept", DEFAULT_ACCEPT)
            headers.forEach { (rawName, rawValue) ->
                val name = rawName.trim()
                val value = rawValue.trim()
                if (name.isEmpty()) return@forEach
                validateHeader(name, value)
                if (!sameOrigin && isSensitiveHeader(name)) return@forEach
                requestBuilder.header(name, value)
            }
            if (currentMethod in METHODS_WITH_BODY) {
                val mediaType = (contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull()
                requestBuilder.method(currentMethod, (currentBody ?: byteArrayOf()).toRequestBody(mediaType))
            } else {
                requestBuilder.method(currentMethod, null)
            }
            val request = requestBuilder.build()
            val call = client.newCall(request)
            call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            activeCalls += call
            if (closed.get()) call.cancel()
            try {
                call.execute().use { response ->
                    ensureActive()
                    if (response.code in REDIRECT_STATUS) {
                        if (redirectCount == MAX_REDIRECTS) throw WebRequestException("WEB_REDIRECT_LIMIT", "网页重定向次数超过限制")
                        val location = response.header("Location")
                            ?: throw WebRequestException("WEB_REDIRECT_INVALID", "网页重定向缺少目标地址")
                        val resolved = url.resolve(location)
                            ?: throw WebRequestException("WEB_REDIRECT_INVALID", "网页重定向地址无效")
                        url = validateUrl(resolved.toString())
                        if (response.code in setOf(301, 302, 303) && currentMethod != "GET" && currentMethod != "HEAD") {
                            currentMethod = "GET"
                            currentBody = null
                        }
                    } else {
                        val status = response.code
                        // 错误响应不读取正文，避免认证信息和服务器回显进入日志或错误说明。
                        if (!response.isSuccessful) {
                            // 失败也要留一小段正文：403/429 的原因通常只写在 body 里，
                            // 全丢掉就只能猜。截断到 512 字节，足够看出"限流/未登录/风控"。
                            val preview = response.body?.let { body ->
                                runCatching {
                                    body.byteStream().use { input ->
                                        val buffer = ByteArray(512)
                                        val read = input.read(buffer)
                                        if (read > 0) buffer.copyOf(read) else byteArrayOf()
                                    }
                                }.getOrDefault(byteArrayOf())
                            } ?: byteArrayOf()
                            return WebHttpResponse(
                                initial.toString(),
                                url.toString(),
                                status,
                                response.header("Content-Type"),
                                preview,
                                false,
                                diagnosticHeaders(response),
                                allHeaders(response),
                            )
                        }
                        val responseBody = response.body
                        val output = ByteArrayOutputStream(minOf(maxBytes, 16_384))
                        var truncated = false
                        responseBody.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                ensureActive()
                                val capacity = maxBytes - output.size()
                                val count = input.read(buffer, 0, minOf(buffer.size, capacity + 1))
                                if (count < 0) break
                                if (count > capacity) {
                                    output.write(buffer, 0, capacity)
                                    truncated = true
                                    break
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        ensureActive()
                        return WebHttpResponse(
                            initial.toString(),
                            url.toString(),
                            status,
                            response.header("Content-Type"),
                            output.toByteArray(),
                            truncated,
                            diagnosticHeaders(response),
                            allHeaders(response),
                        )
                    }
                }
            } catch (failure: WebRequestException) {
                throw failure
            } catch (_: InterruptedIOException) {
                ensureActive()
                throw WebRequestException("WEB_TIMEOUT", "网页连接或读取超时")
            } catch (_: ProtocolException) {
                ensureActive()
                throw WebRequestException("WEB_PROTOCOL_ERROR", "服务器返回了无法处理的 HTTP 响应")
            } catch (_: IOException) {
                ensureActive()
                throw WebRequestException("WEB_NETWORK_ERROR", "无法完成网页请求，请检查网络、证书及相关网络授权")
            } finally {
                activeCalls -= call
            }
        }
        throw WebRequestException("WEB_REDIRECT_LIMIT", "网页重定向次数超过限制")
    }

    override fun close() {
        closed.set(true)
        activeCalls.forEach(Call::cancel)
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

        /**
         * 图片下载上限（单独放宽）。
         *
         * 正文接口 2MB 足够；但图片超过 2MB 会被截断，截断后解码失败，
         * 那张图就直接丢了——这是"超清图经常下载失败"的主因。
         */
        const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        private val SUPPORTED_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
        private val METHODS_WITH_BODY = setOf("POST", "PUT", "PATCH")
        private const val MAX_REDIRECTS = 5
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Eta/1.0 Mobile Safari/537.36"
        private const val DEFAULT_ACCEPT =
            "text/html,application/xhtml+xml,text/plain,text/markdown,application/json;q=0.9,*/*;q=0.1"
        private val REDIRECT_STATUS = setOf(301, 302, 303, 307, 308)

        fun validateUrl(raw: String): HttpUrl {
            if (raw.isBlank() || raw.length > 8192 || raw.any { it.isISOControl() }) {
                throw WebRequestException("INVALID_URL", "网址为空、过长或包含无效字符")
            }
            val url = raw.toHttpUrlOrNull() ?: throw WebRequestException("INVALID_URL", "只支持完整的 HTTP(S) 网址")
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
                throw WebRequestException("URL_CREDENTIALS_UNSUPPORTED", "此工具不接受包含用户名或密码的网址")
            }
            return url.newBuilder().fragment(null).build().also {
                if (it.toString().length > 8192) throw WebRequestException("INVALID_URL", "编码后的网址超过长度限制")
            }
        }

        private fun validateHeader(name: String, value: String) {
            if (name.length > 128 || value.length > 4096 ||
                name.any { it.isISOControl() || it == ':' || it.isWhitespace() } ||
                value.any { it == '\r' || it == '\n' || it == '\u0000' }
            ) {
                throw WebRequestException("INVALID_ARGUMENT", "请求头名称或值包含无效字符")
            }
        }

        private fun isSensitiveHeader(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower == "authorization" || lower == "proxy-authorization" ||
                lower == "cookie" || lower == "x-api-key" || lower == "api-key" ||
                lower.contains("token") || lower.contains("secret") || lower.contains("key")
        }
    }
}
