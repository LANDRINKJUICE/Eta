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
}