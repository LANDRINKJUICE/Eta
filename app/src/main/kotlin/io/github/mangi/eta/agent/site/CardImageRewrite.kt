package io.github.mangi.eta.agent.site

import io.github.mangi.eta.core.AndroidAgentLogger
import org.json.JSONArray

/**
 * 按卡片声明的 `image_rewrite` 规则改写图片地址。
 *
 * 站点知识不写进源码：pixiv 的 `_square1200 → _master1200`、去 `/c/.../` 前缀这类，
 * 都写在站点 JSON 里；引擎只做"按正则替换"这一件通用的事。
 *
 * 单独抽成对象是为了**能被单测覆盖**（纯函数、不依赖 Android/网络），
 * 这样"图片被裁切"这类问题修一次就有回归保护。
 */
internal object CardImageRewrite {
    fun apply(rules: JSONArray?, url: String): String {
        if (rules == null || rules.length() == 0) return url
        var result = url
        for (index in 0 until rules.length()) {
            val rule = rules.optJSONObject(index) ?: continue
            val from = rule.optString("from")
            if (from.isEmpty()) continue
            val to = rule.optString("to")
            result = runCatching { result.replace(Regex(from), to) }.getOrElse { error ->
                // 规则写错不致命（保留原 URL），但必须留痕，否则表现为"图片没变化"查不出来。
                AndroidAgentLogger.warnThrottled("site_image_rewrite") {
                    "image_rewrite 第 ${index + 1} 条正则无效：$from -> ${error.message}"
                }
                result
            }
        }
        return result
    }
}
