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
        "site_read" -> read(args)
        "site_update" -> update(args)
        "site_restore" -> restore(args)
        else -> failure(name, "UNKNOWN_SITE_TOOL", "未知的站点工具")
    }

    /** 把一个站点导出成可编辑的 JSON，内置站点也能读——这是"改内置接口"的起点。 */
    private fun read(args: JSONObject): JSONObject {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return failure("site_read", "INVALID_ARGUMENT", "缺少 id")
        val site = SiteCatalog.all(context).firstOrNull { it.id == id }
            ?: return failure("site_read", "SITE_NOT_FOUND", "没有 id 为 $id 的站点；先用 site_list 看有哪些")
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_read")
            .put("id", site.id)
            .put("builtin", site.builtin)
            .put("overridden", SiteStore.isOverridden(context, site.id))
            .put("json", SiteJson.encode(site))
            .put(
                "next",
                "改完把整份 JSON 交给 site_update 写回。内置站点会被这份定义覆盖；" +
                    "想还原用 site_restore。",
            )
    }

    /** 写回一份站点定义：内置站点走覆盖，自定义站点走更新，都是同一套校验。 */
    private fun update(args: JSONObject): JSONObject {
        val raw = args.optString("json").trim()
        if (raw.isEmpty()) return failure("site_update", "INVALID_ARGUMENT", "缺少 json")
        return SiteStore.import(context, raw).fold(
            onSuccess = { site ->
                val builtin = SiteCatalog.byId(site.id) != null
                JSONObject()
                    .put("ok", true)
                    .put("tool", "site_update")
                    .put("id", site.id)
                    .put("name", site.name)
                    .put("builtin", builtin)
                    .put("overridden", builtin)
                    .put(
                        "tools",
                        JSONArray().also { list ->
                            site.operations.forEach { op -> list.put(op.toolName()) }
                        },
                    )
                    .put(
                        "next",
                        if (builtin) {
                            "已用这份定义覆盖内置站点「${site.name}」。站点工具已按新定义重新生成，" +
                                "建议先 site_test 试跑一次确认能取到数据。"
                        } else {
                            "已更新自定义站点「${site.name}」。建议先 site_test 试跑一次。"
                        },
                    )
            },
            onFailure = { error -> invalidSite("site_update", error.message) },
        )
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
                    // 内置站点被用户改过：模型据此知道"这份定义不是代码里那份"。
                    .put("overridden", site.builtin && SiteStore.isOverridden(context, site.id))
                    .put("login_url", site.loginUrl)
                    // cookie 名写错时给一句提示，否则界面只显示未登录，用户不知道是自己填错了。
                    .apply { sessions.loginHint(site)?.let { put("login_hint", it) } }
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
                                "要让 agent 能做具体操作，在 JSON 里加 operations 再重新导入；" +
                                "template 字段给了可直接改的完整示例（含 request/extract/card 的写法）。"
                        } else {
                            "已导入并启用，可用工具：${site.operations.joinToString { it.toolName() }}。" +
                                "登录态从浏览器读：让用户到站点页点这一行登录一次再调用。"
                        },
                    )
                    .apply {
                        // 无论成功还是失败都给模板：自定义站点最常见的下一步就是
                        // "再补一个 operation"，手边有现成写法就不用去翻源码。
                        put("template", SITE_TEMPLATE)
                        put("template_hint", TEMPLATE_HINT)
                    }
            },
            onFailure = { error -> invalidSite("site_add", error.message) },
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
        val removed = if (site.builtin) {
            // 内置站点删的是"出现权"：写一条删除标记，下次启动不会再冒出来。
            SiteOverrides.removeBuiltin(context, site.id)
        } else {
            SiteStore.remove(context, site.id)
        }
        if (!removed) {
            return failure("site_remove", "SITE_REMOVE_FAILED", "删除失败，站点还在；检查存储权限后重试")
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_remove")
            .put("id", site.id)
            .put("builtin", site.builtin)
            .put(
                "next",
                if (site.builtin) {
                    "已删除内置站点「${site.name}」，重启也不会再出现。想恢复用 site_restore。"
                } else {
                    "已删除自定义站点「${site.name}」。"
                },
            )
    }

    /**
     * 还原一个内置站点：清掉删除标记与覆盖文件，回到代码里那份定义。
     *
     * 这是"改坏了怎么办"的退路——没有它，用户改错一份 JSON 就只能清数据。
     */
    private fun restore(args: JSONObject): JSONObject {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return failure("site_restore", "INVALID_ARGUMENT", "缺少 id")
        val builtin = SiteCatalog.byId(id)
            ?: return failure("site_restore", "SITE_NOT_BUILTIN", "「$id」不是内置站点，没有可还原的默认定义")
        // 覆盖文件先删（否则恢复出来仍是改过的那份），再删删除标记。
        if (SiteStore.isOverridden(context, id)) {
            if (!SiteStore.remove(context, id)) {
                return failure("site_restore", "SITE_RESTORE_FAILED", "删除覆盖文件失败，请检查存储权限")
            }
        }
        if (!SiteOverrides.restoreBuiltin(context, id)) {
            return failure("site_restore", "SITE_RESTORE_FAILED", "清除删除标记失败，请检查存储权限")
        }
        return JSONObject()
            .put("ok", true)
            .put("tool", "site_restore")
            .put("id", id)
            .put("name", builtin.name)
            .put("tools", JSONArray().also { list -> builtin.operations.forEach { list.put(it.toolName()) } })
            .put("next", "已还原为内置默认定义「${builtin.name}」。")
    }

    /**
     * 站点定义不合法：除了指出错在哪，还要给一份能直接改的最小模板。
     *
     * 之前只回一句"不合法"，导入站点得去翻源码才知道 operations 长什么样。
     */
    private fun invalidSite(tool: String, message: String?): JSONObject = failure(
        tool,
        "INVALID_SITE",
        message ?: "站点定义不合法",
    ).put("template", SITE_TEMPLATE).put("template_hint", TEMPLATE_HINT)

    private fun failure(tool: String, code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("tool", tool).put("code", code).put("message", message)
}

/**
 * 最小可用站点模板：导入失败时随错误一起返回。
 *
 * 放这里而不是文档里，是因为模型/用户出错时只看到工具结果——模板必须就在那条结果里。
 */
private val SITE_TEMPLATE = JSONObject(
    """
    {
      "eta_site": 1,
      "id": "mysite",
      "name": "我的站点",
      "domains": ["example.com"],
      "login": {"url": "https://example.com/login", "cookie": "SESSION"},
      "http": {"referer": "https://example.com/"},
      "operations": [
        {
          "name": "hot_list",
          "title": "热搜榜",
          "description": "取公开热搜榜",
          "writes": false,
          "parameters": {"type": "object", "properties": {}, "additionalProperties": false},
          "request": {
            "mode": "http",
            "method": "GET",
            "url": "https://example.com/api/hot",
            "query": {}
          },
          "extract": "${'$'}.data.list[*]",
          "card": {
            "kind": "list",
            "title": "热搜榜",
            "item": {"title": "${'$'}{item.word}", "meta": "${'$'}{item.hot}"}
          },
          "model_text": "共 ${'$'}{count} 条"
        },
        {
          "name": "search_paged",
          "title": "搜索（自动翻页）",
          "description": "按关键词搜索，自动翻到 3 页",
          "parameters": {
            "type": "object",
            "properties": {
              "keyword": {"type": "string"},
              "page": {"type": "integer", "default": 1}
            },
            "required": ["keyword"]
          },
          "request": {
            "mode": "http",
            "method": "GET",
            "url": "https://example.com/api/search",
            "query": {"q": "${'$'}{keyword}", "page": "${'$'}{page}"}
          },
          "pagination": {"param": "page", "start": 1, "max_pages": 3,
                         "until": "${'$'}.data.has_more=false"},
          "extract": "${'$'}.data.list[*]",
          "card": {"kind": "list", "item": {"title": "${'$'}{item.title}"}}
        },
        {
          "name": "me",
          "title": "我的资料（需要 token）",
          "description": "从页面取 token 后带 Authorization 请求",
          "request": {
            "mode": "http",
            "method": "GET",
            "url": "https://example.com/api/me",
            "token_source": "localStorage.getItem('token')",
            "token_header": "Authorization",
            "token_prefix": "Bearer ",
            "headers": {"X-Token-Probe": "${'$'}{token}"}
          },
          "extract": "${'$'}.data"
        },
        {
          "name": "like",
          "title": "点赞（页面操作）",
          "description": "在页面里点按钮，等提示出现后读文本",
          "writes": true,
          "parameters": {"type": "object", "properties": {"id": {"type": "string"}}, "required": ["id"]},
          "request": {
            "mode": "action",
            "page": "https://example.com/item/${'$'}{id}",
            "steps": [
              {"do": "wait_for_selector", "selector": "#like", "timeout_ms": 5000},
              {"do": "click", "selector": "#like"},
              {"do": "wait_for_selector", "selector": ".toast", "timeout_ms": 5000},
              {"do": "get_text", "max_chars": 300}
            ]
          }
        }
      ]
    }
    """.trimIndent(),
)

/**
 * 模板字段说明：导入失败与"没有 operations"时共用同一份。
 *
 * 用 `val` 而不是 `const val`：文本里要出现 `${参数}` 这种字面量，
 * const 只接受编译期常量，无法容纳转义后的模板语法。
 */
private val TEMPLATE_HINT = """
    把 template 里的字段换成你的站点：domains 只写主域；operations 每条会变成一个工具 site_<id>_<name>。
    request 支持：
      mode=http 直接请求接口 / mode=page 在站点页面里发请求（自动带 UA、TLS 指纹、页面签名函数）
      method 任意 GET/POST/PUT/PATCH/DELETE；body 写 JSON，body_format=form 时自动转表单
      url 里可用 ${'$'}{参数} 或 RESTful 的 {id} 占位
      headers 自定义请求头（鉴权 token、版本号、设备标识都放这里，值支持 ${'$'}{参数}）
      query 查询参数；sign / sign_source / sign_target 用于签名接口
    extract 支持 $.a.b、$.a[*]、$.a[0:20]（切片），逗号分隔可一次取多个字段
    card 里用 ${'$'}{item.字段名} 或 $.字段名 取当前条目（可嵌在中文里，如 "热度 $.hot_value"）
    parameters 里写 type / minimum / maximum / enum，调用时会真的校验
    writes=true 标记写操作（点赞、发帖、改设置），只读档位下会被拦。
    cookies 由浏览器登录态自动带上，不需要在定义里写。

    需要 API token 时（GitHub、Twitter 这类 cookie 里没有鉴权的站点）：
      token_source 写 JS 表达式，如 localStorage.getItem('token')
      token_header 默认 Authorization；token_prefix 如 "Bearer "（注意末尾空格）
      然后 headers 里写 ${'$'}{token} 就能引用
    一次取多页：pagination {"param":"page","start":1,"max_pages":5,"until":"${'$'}.data.has_more=false"}
    写操作（点赞/关注/发帖）用 mode=action + steps：
      [{"do":"click","selector":"#like"},
       {"do":"wait_for_selector","selector":".toast","timeout_ms":5000},
       {"do":"get_text","max_chars":400}]
""".trimIndent()
