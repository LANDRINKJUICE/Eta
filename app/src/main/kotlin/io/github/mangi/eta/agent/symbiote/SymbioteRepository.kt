package io.github.mangi.eta.agent.symbiote

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 仓库 index.json 里的一条插件记录。 */
internal data class RepoPlugin(
    val id: String,
    val name: String,
    val version: String,
    val engine: String,
    val target: List<String>,
    val description: String,
    val download: String,
    val sha256: String?,
)

/**
 * GitHub 插件仓库协议。
 *
 * 仓库根目录放 `index.json`，结构：
 * ```
 * { "version": 1, "plugins": [ { "id", "name", "version", "engine", "target",
 *   "description", "download", "sha256" } ] }
 * ```
 * 插件 zip 放在 `download` 指向的相对路径。默认读 `main` 分支；
 * token 可选，只用于私有仓库和 GitHub 限速。
 */
internal object SymbioteRepository {
    private const val RAW_HOST = "raw.githubusercontent.com"
    private const val DEFAULT_BRANCH = "main"
    private const val MAX_INDEX_BYTES = 2L * 1024 * 1024
    private const val MAX_ZIP_BYTES = 16L * 1024 * 1024
    private val REPO_PATTERN = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

    /** 接受 `owner/repo` 或 `https://github.com/owner/repo`，返回 `owner/repo`。 */
    fun normalizeRepo(input: String): String? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        if (REPO_PATTERN.matches(trimmed)) return trimmed
        val url = runCatching { trimmed.toHttpUrl() }.getOrNull() ?: return null
        if (url.host != "github.com" && url.host != "www.github.com") return null
        val segments = url.pathSegments.filter { it.isNotBlank() }
        if (segments.size < 2) return null
        return "${segments[0]}/${segments[1]}"
    }

    fun fetchIndex(repo: String, token: String?): List<RepoPlugin> {
        val (owner, name) = splitRepo(repo)
        val url = rawUrl(owner, name, "index.json")
        val bytes = request(url, token, MAX_INDEX_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        val plugins = json.optJSONArray("plugins") ?: return emptyList()
        return buildList {
            for (index in 0 until plugins.length()) {
                val item = plugins.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val download = item.optString("download")
                if (id.isBlank() || download.isBlank()) continue
                add(
                    RepoPlugin(
                        id = id,
                        name = item.optString("name", id),
                        version = item.optString("version", "1.0.0"),
                        engine = item.optString("engine", SymbioteMeta.ENGINE_RULES),
                        target = item.optJSONArray("target").toStringList(),
                        description = item.optString("description"),
                        download = download,
                        sha256 = item.optString("sha256").takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
    }

    fun download(context: Context, repo: String, plugin: RepoPlugin, token: String?): File {
        val (owner, name) = splitRepo(repo)
        val url = rawUrl(owner, name, plugin.download.trimStart('/'))
        val dir = File(context.cacheDir, "symbiote-repo").apply { mkdirs() }
        val target = File(dir, "${plugin.id}-${plugin.version}.zip")
        val bytes = request(url, token, MAX_ZIP_BYTES)
        target.writeBytes(bytes)
        plugin.sha256?.let { expected ->
            val actual = sha256(target)
            if (!actual.equals(expected, ignoreCase = true)) {
                target.delete()
                error("SHA-256 不匹配")
            }
        }
        return target
    }

    private fun request(url: HttpUrl, token: String?, maxBytes: Long): ByteArray {
        val builder = Request.Builder().url(url)
        token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        return AgentHttpClient.client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) error("仓库返回 HTTP ${response.code}")
            val body = response.body ?: error("仓库无响应")
            if (body.contentLength() > maxBytes) error("响应超过大小限制")
            val bytes = body.bytes()
            if (bytes.size > maxBytes) error("响应超过大小限制")
            bytes
        }
    }

    private fun rawUrl(owner: String, name: String, path: String): HttpUrl =
        HttpUrl.Builder()
            .scheme("https")
            .host(RAW_HOST)
            .addPathSegment(owner)
            .addPathSegment(name)
            .addPathSegment(DEFAULT_BRANCH)
            .addPathSegments(path)
            .build()

    private fun splitRepo(repo: String): Pair<String, String> {
        val parts = repo.split('/', limit = 2)
        require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "仓库地址不合法: $repo"
        }
        return parts[0] to parts[1]
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                optString(index).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
