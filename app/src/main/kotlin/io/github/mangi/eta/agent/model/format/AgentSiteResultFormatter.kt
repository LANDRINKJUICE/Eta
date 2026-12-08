package io.github.mangi.eta.agent.model.format

import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import org.json.JSONObject

/**
 * 站点工具的结果摘要。
 *
 * 目标是"扫一眼就知道发生了什么"：哪个站点、哪个操作、几条结果、HTTP 状态。
 * 失败时把 code 和 message 一起带上——模型和用户都靠这两项定位问题。
 */
internal object AgentSiteResultFormatter {
    fun summarize(toolName: String, json: JSONObject): String? {
        if (!toolName.startsWith("site_")) return null
        return when (toolName) {
            "site_list" -> summarizeList(json)
            "site_add" -> summarizeAdd(json)
            "site_set_enabled" -> summarizeToggle(json)
            "site_remove" -> summarizeRemove(json)
            "site_test" -> summarizeTest(json)
            else -> summarizeOperation(json)
        }
    }

    private fun summarizeList(json: JSONObject): String {
        val count = json.optInt("count", 0)
        val loggedIn = json.optJSONArray("sites")?.let { sites ->
            (0 until sites.length()).count { index ->
                sites.optJSONObject(index)?.optBoolean("logged_in", false) == true
            }
        } ?: 0
        val base = AppStrings.get(
            R.string.trace_site_listed,
            "共 %1\$d 个站点，%2\$d 个已登录",
            count,
            loggedIn,
        )
        val broken = json.optJSONArray("broken_files")?.length() ?: 0
        val readError = json.optString("login_state_error")
        return buildList {
            add(base)
            if (broken > 0) add(AppStrings.get(R.string.trace_site_broken_files, "%1\$d 个文件有问题", broken))
            if (readError.isNotBlank()) add(AppStrings.get(R.string.trace_site_login_unreadable, "登录态读取失败"))
        }.joinToString(" · ")
    }

    private fun summarizeAdd(json: JSONObject): String {
        val name = json.optString("name").ifBlank { json.optString("id") }
        val tools = json.optJSONArray("tools")?.length() ?: 0
        return AppStrings.get(R.string.trace_site_added, "已添加站点 %1\$s（%2\$d 个能力）", name, tools)
    }

    private fun summarizeToggle(json: JSONObject): String {
        val id = json.optString("id")
        val enabled = json.optBoolean("enabled", false)
        return AppStrings.get(
            if (enabled) R.string.trace_site_enabled else R.string.trace_site_disabled,
            if (enabled) "已启用 %1\$s" else "已停用 %1\$s",
            id,
        )
    }

    private fun summarizeRemove(json: JSONObject): String =
        AppStrings.get(R.string.trace_site_removed, "已删除站点 %1\$s", json.optString("id"))

    private fun summarizeTest(json: JSONObject): String {
        val site = json.optString("site")
        val operation = json.optString("operation")
        val status = json.optInt("http_status", 0)
        val text = json.optString("model_text")
        return buildList {
            add(AppStrings.get(R.string.trace_site_tested, "试跑 %1\$s · %2\$s", site, operation))
            if (status > 0) add("HTTP $status")
            if (text.isNotBlank()) add(text.take(80))
        }.joinToString(" · ")
    }

    private fun summarizeOperation(json: JSONObject): String {
        val site = json.optString("site")
        val operation = json.optString("operation")
        val status = json.optInt("http_status", 0)
        val count = countOf(json.opt("data"))
        return buildList {
            add(
                AppStrings.get(
                    R.string.trace_site_operation,
                    "%1\$s · %2\$s",
                    site,
                    operation,
                ),
            )
            if (count >= 0) add(AppStrings.get(R.string.trace_site_items, "%1\$d 条", count))
            if (status > 0) add("HTTP $status")
            if (json.optBoolean("empty_result", false)) {
                add(AppStrings.get(R.string.trace_site_empty, "结果为空"))
            }
        }.joinToString(" · ")
    }

    /** `data` 是字符串化的 JSON 片段；数不出来时返回 -1，不硬报 0 条。 */
    private fun countOf(data: Any?): Int {
        val raw = data?.toString()?.trim().orEmpty()
        if (raw.isEmpty() || raw == "null") return -1
        return runCatching {
            when (raw.first()) {
                '[' -> org.json.JSONArray(raw).length()
                '{' -> 1
                else -> -1
            }
        }.getOrDefault(-1)
    }
}