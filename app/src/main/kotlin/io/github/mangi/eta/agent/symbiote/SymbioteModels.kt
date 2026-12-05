package io.github.mangi.eta.agent.symbiote

import org.json.JSONArray
import org.json.JSONObject

/**
 * Symbiote 的静态元信息，来源于 manifest.json 或本地索引。
 *
 * 支持两种执行引擎：
 * - [ENGINE_RULES]：声明式 JSON 规则，零解释器，直接 hook；
 * - [ENGINE_BEANSHELL]：BeanShell 脚本，覆盖复杂逻辑，运行时解释执行。
 *
 * 这里刻意不依赖 Compose：模块进程（目标应用内）也会读取这些模型。
 */
internal data class SymbioteMeta(
    val id: String,
    val name: String,
    val version: String,
    val iconPath: String?,
    val target: List<String>,
    val engine: String = ENGINE_RULES,
    val rules: List<HookRule> = emptyList(),
    val script: String? = null,
    val description: String = "",
    val author: String = "",
) {
    companion object {
        const val ENGINE_RULES = "rules"
        const val ENGINE_BEANSHELL = "beanshell"
    }
}

/**
 * 单条声明式 hook 规则。
 *
 * [action] 决定拦截后的行为；当前版本只支持无条件规则。
 */
internal data class HookRule(
    val className: String,
    val methodName: String,
    val paramCount: Int = -1,
    val action: String = ACTION_RETURN_NULL,
    val value: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("class", className)
        .put("method", methodName)
        .put("paramCount", paramCount)
        .put("action", action)
        .apply { value?.let { put("value", it) } }

    companion object {
        const val ACTION_RETURN_NULL = "return_null"
        const val ACTION_RETURN_TRUE = "return_true"
        const val ACTION_RETURN_FALSE = "return_false"
        const val ACTION_RETURN_VALUE = "return_value"
        const val ACTION_SKIP = "skip"

        fun parse(json: JSONObject): HookRule? {
            val className = json.optString("class").takeIf { it.isNotBlank() } ?: return null
            val methodName = json.optString("method").takeIf { it.isNotBlank() } ?: return null
            return HookRule(
                className = className,
                methodName = methodName,
                paramCount = when (val raw = json.opt("paramCount")) {
                    is Int -> raw
                    is Number -> raw.toInt()
                    is String -> raw.toIntOrNull() ?: -1
                    else -> -1
                },
                action = json.optString("action", ACTION_RETURN_NULL),
                value = json.optString("value").takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * 运行时元信息：只保留模块进程真正需要的字段。
 *
 * 主进程写索引时把 manifest 里的 engine / rules / script 折叠进来，
 * 模块进程从 remote preferences 直接拿到，不需要访问 Eta 私有目录。
 */
internal data class SymbioteRuntimeMeta(
    val id: String,
    val engine: String = SymbioteMeta.ENGINE_RULES,
    val rules: List<HookRule> = emptyList(),
    val script: String? = null,
) {
    fun toJson(): JSONObject {
        val rulesJson = JSONArray()
        rules.forEach { rulesJson.put(it.toJson()) }
        return JSONObject()
            .put("id", id)
            .put("engine", engine)
            .put("rules", rulesJson)
            .apply { script?.let { put("script", it) } }
    }

    companion object {
        fun parse(json: JSONObject): SymbioteRuntimeMeta {
            val rules = mutableListOf<HookRule>()
            json.optJSONArray("rules")?.let { array ->
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    HookRule.parse(item)?.let(rules::add)
                }
            }
            return SymbioteRuntimeMeta(
                id = json.optString("id"),
                engine = json.optString("engine", SymbioteMeta.ENGINE_RULES),
                rules = rules,
                script = json.optString("script").takeIf { it.isNotBlank() },
            )
        }

        fun from(meta: SymbioteMeta): SymbioteRuntimeMeta = SymbioteRuntimeMeta(
            id = meta.id,
            engine = meta.engine,
            rules = meta.rules,
            script = meta.script,
        )
    }
}

/**
 * 本地索引：包名 -> 该包启用的 Symbiote id 列表，外加运行时元信息。
 *
 * 同一份 JSON 会写入两处：
 * 1. Eta 主进程私有目录 `files/symbiotes/index.json`，供 UI 与管理使用；
 * 2. libxposed remote preferences，供模块进程在目标应用内读取。
 *
 * 两边共用 [parse] / [toJson]，避免格式漂移。
 */
internal data class SymbioteIndex(
    val version: Int = CURRENT_VERSION,
    val entries: Map<String, List<String>> = emptyMap(),
    val runtimes: Map<String, SymbioteRuntimeMeta> = emptyMap(),
) {
    fun idsFor(packageName: String): List<String> = entries[packageName].orEmpty()

    fun hasAnyFor(packageName: String): Boolean = idsFor(packageName).isNotEmpty()

    fun runtimesFor(packageName: String): List<SymbioteRuntimeMeta> =
        idsFor(packageName).mapNotNull { runtimes[it] }

    fun withEntry(packageName: String, ids: List<String>): SymbioteIndex =
        copy(entries = entries + (packageName to ids))

    fun withoutEntry(packageName: String): SymbioteIndex =
        copy(entries = entries - packageName)

    fun withRuntimes(value: Map<String, SymbioteRuntimeMeta>): SymbioteIndex =
        copy(runtimes = value)

    fun toJson(): String {
        val entriesJson = JSONObject()
        entries.forEach { (packageName, ids) -> entriesJson.put(packageName, JSONArray(ids)) }
        val runtimesJson = JSONObject()
        runtimes.forEach { (id, runtime) -> runtimesJson.put(id, runtime.toJson()) }
        return JSONObject()
            .put("version", version)
            .put("entries", entriesJson)
            .put("runtimes", runtimesJson)
            .toString()
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val REMOTE_GROUP = "eta_symbiote"
        const val REMOTE_INDEX_KEY = "index"

        fun parse(raw: String?): SymbioteIndex {
            if (raw.isNullOrBlank()) return SymbioteIndex()
            return runCatching {
                val json = JSONObject(raw)
                val entries = mutableMapOf<String, List<String>>()
                json.optJSONObject("entries")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val array = obj.optJSONArray(key) ?: continue
                        entries[key] = buildList {
                            for (i in 0 until array.length()) {
                                array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }
                    }
                }
                val runtimes = mutableMapOf<String, SymbioteRuntimeMeta>()
                json.optJSONObject("runtimes")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val item = obj.optJSONObject(key) ?: continue
                        val parsed = SymbioteRuntimeMeta.parse(item)
                        runtimes[key] = if (parsed.id.isBlank()) parsed.copy(id = key) else parsed
                    }
                }
                SymbioteIndex(
                    version = json.optInt("version", CURRENT_VERSION),
                    entries = entries,
                    runtimes = runtimes,
                )
            }.getOrDefault(SymbioteIndex())
        }
    }
}
