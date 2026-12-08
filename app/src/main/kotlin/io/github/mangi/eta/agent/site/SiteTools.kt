package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点管理工具的执行器。
 *
 * 模型通过这四个工具管理站点，不碰数据库、不碰 cookie 库：
 * 列出、导入、开关、删除。站点内部能做什么，由站点自己声明的 operations 决定。
 */
internal class SiteTools(private val context: Context) {
    fun execute(name: String, args: JSONObject): JSONObject = when (name) {
        "site_list" -> list()
        "site_add" -> add(args)
        "site_set_enabled" -> setEnabled(args)
        "site_remove" -> remove(args)
        else -> failure(name, "UNKNOWN_SITE_TOOL", "未知的站点工具")
    }

    private fun list(): JSONObject {
        val all = SiteCatalog.all(context)
        val sessions = SiteSessions.load(all)
        val items = JSONArray()
        all.forEach { site ->
            items.put(
                JSONObject()
                    .put("id", site.id)
                    .put("name", site.name)
                    .put("domains", JSONArray(site.domains))
                    .put("enabled", SiteSettingsRepository.isEnabled(context, site.id))
                    .put("logged_in", sessions.isLoggedIn(site))
                    .put("builtin", site.builtin)
                    .put("login_url", site.loginUrl)
                    .put(
                        "tools",
                        JSONArray().also { list ->
                            site.operations.forEach { op ->
                                list.put(
                                    JSONObject()
                                        .put("tool", op.toolName())
                                        .put("title", op.title)
                                        .put("writes", op.writes),
                                )
                            }
                        },
                    ),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_list")
            .put("count", items.length())
            .put("sites", items)
            .apply {
                // 读 cookie 库失败、或磁盘上有坏站点文件，都要让模型知道，别让它以为"没登录"。
                sessions.readFailure()?.let { failure ->
                    put("login_state_error", "读取浏览器登录态失败：$failure（下面 logged_in 全是不可信的 false）")
                }
                val broken = SiteStore.broken(context)
                if (broken.isNotEmpty()) {
                    put(
                        "broken_files",
                        JSONArray().also { array ->
                            broken.forEach { (fileName, reason) ->
                                array.put(JSONObject().put("file", fileName).put("reason", reason))
                            }
                        },
                    )
                }
            }
    }

    private fun add(args: JSONObject): JSONObject {
        val raw = args.optString("json").trim()
        if (raw.isEmpty()) return failure("site_add", "INVALID_ARGUMENT", "缺少 json")
        return SiteStore.import(context, raw).fold(
            onSuccess = { site ->
                JSONObject()
                    .put("ok", true)
                    .put("tool", "site_add")
                    .put("id", site.id)
                    .put("name", site.name)
                    .put("enabled", SiteSettingsRepository.isEnabled(context, site.id))
                    .put(
                        "tools",
                        JSONArray().also { list ->
                            site.operations.forEach { op -> list.put(op.toolName()) }
                        },
                    )
                    .put(
                        "next",
                        if (site.operations.isEmpty()) {
                            "已导入并启用，但这份定义没有 operations，只有登录态可用于 fetch_url。" +
                                "要让 agent 能做具体操作，在 JSON 里加 operations 再重新导入。"
                        } else {
                            "已导入并启用，可用工具：${site.operations.joinToString { it.toolName() }}。" +
                                "登录态从浏览器读：让用户到站点页点这一行登录一次再调用。"
                        },
                    )
            },
            onFailure = { error -> failure("site_add", "INVALID_SITE", error.message ?: "站点定义不合法") },
        )
    }

    private fun setEnabled(args: JSONObject): JSONObject {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return failure("site_set_enabled", "INVALID_ARGUMENT", "缺少 id")
        val site = SiteCatalog.all(context).firstOrNull { it.id == id }
            ?: return failure("site_set_enabled", "SITE_NOT_FOUND", "没有 id 为 $id 的站点；先用 site_list 看有哪些")
        val enabled = args.optBoolean("enabled", true)
        if (!SiteSettingsRepository.setEnabled(context, site.id, enabled)) {
            return failure("site_set_enabled", "SITE_WRITE_FAILED", "开关没写进磁盘，站点状态没变；重试或检查存储权限")
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_set_enabled")
            .put("id", site.id)
            .put("enabled", enabled)
    }

    private fun remove(args: JSONObject): JSONObject {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return failure("site_remove", "INVALID_ARGUMENT", "缺少 id")
        val site = SiteCatalog.all(context).firstOrNull { it.id == id }
            ?: return failure("site_remove", "SITE_NOT_FOUND", "没有 id 为 $id 的站点")
        if (site.builtin) {
            return failure("site_remove", "SITE_BUILTIN", "内置站点不能删除；要停用它请用 site_set_enabled")
        }
        if (!SiteStore.remove(context, site.id)) {
            return failure("site_remove", "SITE_REMOVE_FAILED", "删除站点文件失败，请检查存储权限")
        }
        return JSONObject().put("ok", true).put("tool", "site_remove").put("id", site.id)
    }

    private fun failure(tool: String, code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("tool", tool).put("code", code).put("message", message)
}