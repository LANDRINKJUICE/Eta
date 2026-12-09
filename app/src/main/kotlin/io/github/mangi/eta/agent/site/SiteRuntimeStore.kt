package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import org.json.JSONObject

/**
 * 站点的"运行时状态"与"密钥"，两者都单独存文件，不进站点定义 JSON。
 *
 * 分开的原因：
 * - **捕获变量**（token、csrf…）是运行期产物，会过期、会变；定义应该是静态的。
 * - **密钥**（账号密码、apiKey）是敏感的，`site_read` 导出定义绝对不能带出去，
 *   模型上下文里也不能出现明文，只能通过 `${secret.x}` 间接引用。
 */
internal object SiteRuntimeStore {

    private const val STATE_DIR = "site-state"
    private const val SECRET_DIR = "site-secrets"

    // ---- 捕获变量（运行期） ----

    /** 读某站点已捕获的变量，附带写入时间（用于 TTL 判断）。 */
    fun loadState(context: Context, siteId: String): Pair<Map<String, String>, Long> {
        val file = stateFile(context, siteId)
        if (!file.isFile) return emptyMap<String, String>() to 0L
        val json = runCatching { JSONObject(file.readText()) }.getOrElse { error ->
            AndroidAgentLogger.warn("site state unreadable: $siteId -> ${error.message}")
            return emptyMap<String, String>() to 0L
        }
        val vars = json.optJSONObject("vars")?.let { obj ->
            buildMap { obj.keys().forEach { key -> put(key, obj.optString(key)) } }
        }.orEmpty()
        return vars to json.optLong("saved_at", 0L)
    }

    fun saveState(context: Context, siteId: String, vars: Map<String, String>) {
        if (vars.isEmpty()) return
        runCatching {
            val dir = directory(context, STATE_DIR)
            if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("无法创建状态目录")
            val json = JSONObject().put("saved_at", System.currentTimeMillis())
            json.put("vars", JSONObject().also { obj -> vars.forEach { (k, v) -> obj.put(k, v) } })
            stateFile(context, siteId).writeText(json.toString())
        }.onFailure { error ->
            // 存不下不致命（下次重新登录），但必须留痕，不能假装成功。
            AndroidAgentLogger.warn("site state save failed: $siteId -> ${error.message}")
        }
    }

    fun clearState(context: Context, siteId: String) {
        runCatching { stateFile(context, siteId).delete() }
    }

    // ---- 密钥（静态、敏感） ----

    fun loadSecrets(context: Context, siteId: String): Map<String, String> {
        val file = secretFile(context, siteId)
        if (!file.isFile) return emptyMap()
        val json = runCatching { JSONObject(file.readText()) }.getOrElse { error ->
            AndroidAgentLogger.warn("site secrets unreadable: $siteId -> ${error.message}")
            return emptyMap()
        }
        return buildMap { json.keys().forEach { key -> put(key, json.optString(key)) } }
    }

    /** 保存密钥；传空表示不覆盖（保留已有），要清空请用 [clearSecrets]。 */
    fun saveSecrets(context: Context, siteId: String, secrets: Map<String, String>) {
        SiteCatalog.invalidateCache()
        if (secrets.isEmpty()) return
        runCatching {
            val dir = directory(context, SECRET_DIR)
            if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("无法创建密钥目录")
            val existing = loadSecrets(context, siteId).toMutableMap()
            existing.putAll(secrets)
            val json = JSONObject().also { obj -> existing.forEach { (k, v) -> obj.put(k, v) } }
            secretFile(context, siteId).writeText(json.toString())
        }.onFailure { error ->
            AndroidAgentLogger.warn("site secrets save failed: $siteId -> ${error.message}")
            throw SiteImportException("密钥保存失败：${error.message}")
        }
    }

    fun clearSecrets(context: Context, siteId: String) {
        SiteCatalog.invalidateCache()
        runCatching { secretFile(context, siteId).delete() }
    }

    private fun directory(context: Context, name: String): File = File(context.filesDir, name)
    private fun stateFile(context: Context, siteId: String) = File(directory(context, STATE_DIR), "$siteId.json")
    private fun secretFile(context: Context, siteId: String) = File(directory(context, SECRET_DIR), "$siteId.json")
}
