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
                runCatching {
                    val site = parse(file.readText())
                    // 密钥单独存，读定义时贴回来；导出定义时永远不带。
                    site.copy(secrets = SiteRuntimeStore.loadSecrets(context, site.id))
                }.getOrElse { error ->
                    // 坏文件不能悄悄消失：留着文件、记日志，并在站点页/工具里报出来。
                    AndroidAgentLogger.warn(
                        "site file unreadable: ${file.name} -> ${error.message ?: error.javaClass.simpleName}",
                    )
                    null
                }
            }
            .sortedBy { it.name }
    }

    /**
     * 导入一份自定义站点；格式不对时把原因说清楚，不静默失败。
     *
     * id 与内置站点重名时**视为覆盖**（用户改内置站点走这条路），并把删除标记清掉——
     * 否则会出现"文件写了但站点被 removed 标记挡住"的诡异状态。
     */
    fun import(context: Context, raw: String): Result<SiteDefinition> = runCatching {
        val site = parse(raw)
        validateToolNames(context, site)
        // secrets 只在导入时读取并落到独立文件，定义本体不保存明文。
        readSecrets(context, raw, site.id)
        write(context, stripSecrets(raw), site)
        site.copy(secrets = SiteRuntimeStore.loadSecrets(context, site.id))
    }

    /** 工具名在"多站点合并后"必须唯一：重名会让其中一个操作永远调不到。 */
    private fun validateToolNames(context: Context, site: SiteDefinition) {
        val foreign = runCatching { SiteCatalog.all(context) }
            .getOrDefault(emptyList())
            .filter { it.id != site.id }
            .flatMap { it.operations }
            .map { it.toolName() }
            .toSet()
        val conflicts = site.operations
            .map { it.toolName() }
            .filter { it in foreign }
            .distinct()
        if (conflicts.isNotEmpty()) {
            val capabilityConflicts = conflicts.filter { it in SiteCapabilities.ALL }
            if (capabilityConflicts.isNotEmpty()) {
                throw SiteImportException(
                    "能力「${capabilityConflicts.joinToString("、")}」已被其它站点接管；" +
                        "同一个能力只能有一个来源，改掉 capability 或删掉原来的声明",
                    "SITE_CAPABILITY_CONFLICT",
                )
            }
            throw SiteImportException(
                "工具名与其它站点冲突：${conflicts.joinToString("、")}；改 tool_name 或 name 后再导入",
            )
        }
    }

    /** 把 JSON 里的 `secrets` 抽出来单独存，并从写盘的定义里删掉。 */
    private fun readSecrets(context: Context, raw: String, siteId: String) {
        val secrets = runCatching { JSONObject(raw).optJSONObject("secrets") }.getOrNull() ?: return
        val map = buildMap { secrets.keys().forEach { key -> put(key, secrets.optString(key)) } }
        if (map.isNotEmpty()) SiteRuntimeStore.saveSecrets(context, siteId, map)
    }

    private fun stripSecrets(raw: String): String = runCatching {
        val json = JSONObject(raw)
        if (!json.has("secrets")) return@runCatching raw
        json.remove("secrets")
        json.toString()
    }.getOrDefault(raw)

    /** 保存一份对内置站点的覆盖；与导入同一套校验。 */
    fun saveOverride(context: Context, raw: String): Result<SiteDefinition> = runCatching {
        val site = parse(raw)
        validateToolNames(context, site)
        if (SiteCatalog.byId(site.id) == null) {
            throw SiteImportException("「${site.id}」不是内置站点；自定义站点请用导入")
        }
        readSecrets(context, raw, site.id)
        write(context, stripSecrets(raw), site)
        site.copy(secrets = SiteRuntimeStore.loadSecrets(context, site.id))
    }

    private fun write(context: Context, raw: String, site: SiteDefinition) {
        SiteCatalog.invalidateCache()
        val dir = directory(context)
        if (!dir.isDirectory && !dir.mkdirs()) throw SiteImportException("无法创建站点目录")
        File(dir, site.id + FILE_SUFFIX).writeText(raw.trim())
        // 覆盖一个曾被删除的内置站点时，必须把删除标记清掉。
        File(dir, site.id + ".removed").takeIf { it.isFile }?.delete()
    }

    /**
     * 读磁盘上的原始定义；没有覆盖文件时返回 null。
     *
     * 改写定义要优先基于原始 JSON：按模型重新序列化会丢掉解析器还没建模的字段。
     */
    fun rawDefinition(context: Context, siteId: String): String? {
        val file = File(directory(context), siteId + FILE_SUFFIX)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()
    }

    /** 这个站点是否有一份用户覆盖文件（内置站点被改过时成立）。 */
    fun isOverridden(context: Context, siteId: String): Boolean =
        File(directory(context), siteId + FILE_SUFFIX).isFile

    fun remove(context: Context, siteId: String): Boolean {
        SiteCatalog.invalidateCache()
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

    /** 校验并解析；所有失败都带一句人话，直接显示给用户。公开给测试与 SiteJson 往返校验。 */
    internal fun parse(raw: String): SiteDefinition {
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
            auth = json.optJSONObject("auth")?.takeIf { it.length() > 0 },
        )
        val errors = mutableListOf<String>()
        val operations = SiteOperationParser.parse(base, json, errors)
        if (errors.isNotEmpty()) throw SiteImportException(errors.joinToString("；"))
        return base.copy(operations = operations)
    }
}

internal class SiteImportException(
    message: String,
    val code: String = "INVALID_SITE",
) : IllegalArgumentException(message)