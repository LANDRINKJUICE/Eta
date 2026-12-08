package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import org.json.JSONObject

/**
 * 自定义站点：一个站点一份 JSON，落在 `filesDir/sites/<id>.json`。
 *
 * 内置站点写在代码里，导入的站点写在文件里；两者在 [SiteCatalog.all] 里合成同一张表，
 * 后续的开关、cookie 读取、工具注入都不区分来源。
 */
internal object SiteStore {
    private const val DIRECTORY = "sites"
    private const val FILE_SUFFIX = ".json"

    fun load(context: Context): List<SiteDefinition> {
        val dir = directory(context)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { file -> file.isFile && file.name.endsWith(FILE_SUFFIX) }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { parse(file.readText()) }.getOrElse { error ->
                    // 坏文件不能悄悄消失：留着文件、记日志，并在站点页/工具里报出来。
                    AndroidAgentLogger.warn(
                        "site file unreadable: ${file.name} -> ${error.message ?: error.javaClass.simpleName}",
                    )
                    null
                }
            }
            .sortedBy { it.name }
    }

    /** 导入一份站点 JSON；格式不对时把原因说清楚，不静默失败。 */
    fun import(context: Context, raw: String): Result<SiteDefinition> = runCatching {
        val site = parse(raw)
        if (SiteCatalog.byId(site.id) != null) {
            throw SiteImportException("站点 id「${site.id}」与内置站点重名，换一个 id")
        }
        val dir = directory(context)
        if (!dir.isDirectory && !dir.mkdirs()) throw SiteImportException("无法创建站点目录")
        File(dir, site.id + FILE_SUFFIX).writeText(raw.trim())
        site
    }

    fun remove(context: Context, siteId: String): Boolean {
        val file = File(directory(context), siteId + FILE_SUFFIX)
        if (!file.isFile) return false
        return runCatching { file.delete() }.getOrElse { error ->
            AndroidAgentLogger.warn("site file delete failed: ${file.name} -> ${error.message}")
            false
        }
    }

    /** 读不出来的站点文件（文件名 + 原因），给界面和 site_list 报错用。 */
    fun broken(context: Context): List<Pair<String, String>> {
        val dir = directory(context)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { file -> file.isFile && file.name.endsWith(FILE_SUFFIX) }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { parse(file.readText()) }.exceptionOrNull()?.let { error ->
                    file.name to (error.message ?: error.javaClass.simpleName)
                }
            }
    }

    private fun directory(context: Context) = File(context.applicationContext.filesDir, DIRECTORY)

    /** 校验并解析；所有失败都带一句人话，直接显示给用户。 */
    private fun parse(raw: String): SiteDefinition {
        val json = runCatching { JSONObject(raw) }.getOrElse {
            throw SiteImportException("不是合法的 JSON")
        }
        if (json.optInt("eta_site", 0) != 1) throw SiteImportException("缺少 eta_site: 1")
        val id = json.optString("id").trim()
        if (!id.matches(Regex("^[a-z][a-z0-9-]{1,39}$"))) {
            throw SiteImportException("id 只能是小写字母、数字和短横线，2–40 位")
        }
        val name = json.optString("name").trim().ifEmpty { throw SiteImportException("缺少 name") }
        val domains = json.optJSONArray("domains")
            ?.let { array -> (0 until array.length()).map { array.optString(it).trim() } }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        if (domains.isEmpty()) throw SiteImportException("domains 不能为空")
        domains.forEach { domain ->
            if (!domain.matches(Regex("^[a-z0-9.-]+\\.[a-z]{2,}$"))) {
                throw SiteImportException("域名「$domain」不合法，只写主域，例如 example.com")
            }
        }
        val login = json.optJSONObject("login") ?: JSONObject()
        val loginUrl = login.optString("url").trim()
        if (loginUrl.isNotEmpty() && !loginUrl.startsWith("https://")) {
            throw SiteImportException("登录页必须是 https 地址")
        }
        val referer = json.optJSONObject("http")?.optString("referer")?.trim().orEmpty()
        val base = SiteDefinition(
            id = id,
            name = name,
            domains = domains,
            loginUrl = loginUrl.ifEmpty { "https://${domains.first()}/" },
            loginCookie = login.optString("cookie").trim(),
            referer = referer.ifEmpty { "https://${domains.first()}/" },
            builtin = false,
        )
        val errors = mutableListOf<String>()
        val operations = SiteOperationParser.parse(base, json, errors)
        if (errors.isNotEmpty()) throw SiteImportException(errors.joinToString("；"))
        return base.copy(operations = operations)
    }
}

internal class SiteImportException(message: String) : IllegalArgumentException(message)