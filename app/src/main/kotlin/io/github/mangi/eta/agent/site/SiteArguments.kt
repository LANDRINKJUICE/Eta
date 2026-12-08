package io.github.mangi.eta.agent.site

import org.json.JSONObject

/**
 * 把"操作定义里的参数默认值"和"调用方实际传的参数"合成一张取值表。
 *
 * 为什么单独抽出来：界面试跑、模型调用、`site_test` 三条路径都必须得到同样的结果。
 * 之前默认值只在 Runner 里填，`site_test` 传空参数就直接报 `SITE_ARGS_MISSING`——
 * 定义里写着可选，实际却必填，这是最容易让人踩坑的那种不一致。
 */
internal object SiteArguments {
    /** 按定义填默认值，再被 args 覆盖。解析不出 properties 时只返回 args。 */
    fun resolve(operation: SiteOperation, args: JSONObject): MutableMap<String, String> {
        val values = mutableMapOf<String, String>()
        defaults(operation).forEach { (key, value) -> values[key] = value }
        args.keys().forEach { key ->
            // 显式传 null 不能把默认值抹成字符串 "null"。
            if (args.opt(key) != JSONObject.NULL) values[key] = args.optString(key)
        }
        return values
    }

    /** 定义里声明的默认值；没有就返回空表。 */
    fun defaults(operation: SiteOperation): Map<String, String> {
        val properties = runCatching {
            JSONObject(operation.parametersJson).optJSONObject("properties")
        }.getOrNull() ?: return emptyMap()
        val result = mutableMapOf<String, String>()
        properties.keys().forEach { key ->
            val property = properties.optJSONObject(key) ?: return@forEach
            val default = property.opt("default")
            if (default != null && default != JSONObject.NULL) result[key] = default.toString()
        }
        return result
    }

    /** 定义里声明为必填的参数名；用于在缺参时给出"哪些是必填"的对照。 */
    fun required(operation: SiteOperation): Set<String> = runCatching {
        // 用 return@runCatching：非局部 return 会让 lambda 的返回类型和 Result 冲突。
        val array = JSONObject(operation.parametersJson).optJSONArray("required")
            ?: return@runCatching emptySet<String>()
        (0 until array.length())
            .mapNotNull { array.optString(it).takeIf { name -> name.isNotBlank() } }
            .toSet()
    }.getOrDefault(emptySet())

    /**
     * 按 JSON Schema 校验参数，返回第一处不合格的说明（合格返回 null）。
     *
     * 为什么必须有：schema 里写着 `type: integer` / `minimum: 1` / `maximum: 50`，
     * 但之前完全没被执行——`limit: "abc"`、`limit: 100` 都能照发出去，
     * 站点那边要么报个看不懂的 400，要么静默返回错误的数据。
     * 声明了约束就要执行，否则 schema 只是装饰。
     */
    fun validate(operation: SiteOperation, args: JSONObject): String? {
        val properties = runCatching {
            JSONObject(operation.parametersJson).optJSONObject("properties")
        }.getOrNull() ?: return null
        val required = required(operation)
        val defaults = defaults(operation)

        // 必填：既没传也没有默认值才算缺。
        required.forEach { name ->
            val provided = args.has(name) && args.opt(name) != JSONObject.NULL
            if (!provided && name !in defaults) return "缺少必填参数「$name」"
        }

        for (name in args.keys()) {
            val raw = args.opt(name)
            if (raw == JSONObject.NULL) continue
            val property = properties.optJSONObject(name)
            // 定义里没声明的参数：只提示，不拦。站点可能靠额外参数透传。
            if (property == null) continue
            val error = checkOne(name, raw, property)
            if (error != null) return error
        }
        return null
    }

    /** 单个参数的校验：type / enum / minimum / maximum / minLength / maxLength。 */
    private fun checkOne(name: String, raw: Any, property: JSONObject): String? {
        val type = property.optString("type")
        when (type) {
            "integer", "number" -> {
                val number = when (raw) {
                    is Int, is Long -> (raw as Number).toDouble()
                    is Double, is Float -> (raw as Number).toDouble()
                    is String -> raw.trim().toDoubleOrNull()
                    else -> null
                } ?: return "参数「$name」应为数字，当前是「$raw」"
                if (type == "integer" && number % 1.0 != 0.0) {
                    return "参数「$name」应为整数，当前是「$raw」"
                }
                if (property.has("minimum") && number < property.optDouble("minimum")) {
                    return "参数「$name」不能小于 ${property.optDouble("minimum")}，当前是「$raw」"
                }
                if (property.has("maximum") && number > property.optDouble("maximum")) {
                    return "参数「$name」不能大于 ${property.optDouble("maximum")}，当前是「$raw」"
                }
            }
            "boolean" -> {
                val text = raw.toString().lowercase()
                if (text !in setOf("true", "false")) return "参数「$name」应为 true 或 false，当前是「$raw」"
            }
            "string" -> {
                val text = raw.toString()
                if (property.has("minLength") && text.length < property.optInt("minLength")) {
                    return "参数「$name」长度不能小于 ${property.optInt("minLength")}"
                }
                if (property.has("maxLength") && text.length > property.optInt("maxLength")) {
                    return "参数「$name」长度不能大于 ${property.optInt("maxLength")}，当前 ${text.length} 个字符"
                }
            }
        }
        property.optJSONArray("enum")?.let { allowed ->
            val values = (0 until allowed.length()).map { allowed.optString(it) }
            if (raw.toString() !in values) {
                return "参数「$name」只能是 ${values.joinToString("、")}，当前是「$raw」"
            }
        }
        return null
    }
}
