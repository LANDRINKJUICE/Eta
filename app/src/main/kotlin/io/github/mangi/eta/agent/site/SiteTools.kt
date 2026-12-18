package io.github.mangi.eta.agent.site

import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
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
        "site_schema" -> schema()
        "site_set_secret" -> setSecret(args)
        else -> failure(name, "UNKNOWN_SITE_TOOL", "未知的站点工具")
    }

    /**
     * 设置一个站点的密钥（如哔咔的 api_key / api_secret / email / password）。
     *
     * 密钥单独存文件、永不进定义与模型上下文。模型在遇到"缺少密钥"时，向用户索取后调这里即可，
     * 用户不需要记住任何命令。
     */
    private fun setSecret(args: JSONObject): JSONObject {
        val id = args.optString("site").trim()
        val key = args.optString("key").trim()
        val value = args.optString("value")
        if (id.isEmpty() || key.isEmpty()) {
            return failure("site_set_secret", "INVALID_ARGUMENT", "site 和 key 都要给")
        }
        SiteCatalog.all(context).firstOrNull { it.id == id }
            ?: return failure("site_set_secret", "SITE_NOT_FOUND", "没有 id 为 $id 的站点")
        val merged = SiteRuntimeStore.loadSecrets(context, id).toMutableMap()
        // 传空值 = 清除这个密钥（备份恢复/换账号时需要；以前只能删站点重建）。
        if (value.isEmpty()) merged.remove(key) else merged[key] = value
        return runCatching {
            SiteRuntimeStore.saveSecrets(context, id, merged)
            JSONObject()
                .put("ok", true)
                .put("tool", "site_set_secret")
                .put("site", id)
                .put("key", key)
                .put(
                    "next",
                    if (value.isEmpty()) "已清除该密钥。"
                    else "已保存。再跑一次对应操作即可；密钥不会出现在站点定义或模型上下文里。",
                )
        }.getOrElse { error ->
            failure("site_set_secret", "SITE_SECRET_SAVE_FAILED", "保存密钥失败：${error.message ?: error.javaClass.simpleName}")
        }
    }

    /**
     * 站点定义手册：模型写 JSON 前先调这个，不用猜字段。
     *
     * 只有一份固定文本（[TEMPLATE_HINT]）+ 一份可用模板（[SITE_TEMPLATE]）+ 错误对照表，
     * 不引入任何新框架。手册和校验逻辑改的是同一处，避免文档和实现漂移。
     */
    private fun schema(): JSONObject = JSONObject()
        .put("ok", true)
        .put("tool", "site_schema")
        .put("spec_version", SiteSpec.VERSION)
        .put("engine", SiteSpec.ENGINE)
        // 字段表来自 SiteSpec（唯一真相来源），工具输出与实现不会漂移。
        .put("fields", SiteSpec.fields())
        .put("manual", TEMPLATE_HINT)
        .put("error_fixes", SiteSpec.errorCodes())
        .put("template", SITE_TEMPLATE)
        .put("examples", EXAMPLES)
        .put("pitfalls", PITFALLS)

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
                    .apply {
                        val warnings = SiteCardChecks.warnings(site)
                        if (warnings.isNotEmpty()) put("warnings", SiteCardChecks.toJson(warnings))
                    }
            },
            onFailure = { error -> invalidSite("site_update", error.message, (error as? SiteImportException)?.code) },
        )
    }

    private fun list(): JSONObject {
        val all = SiteCatalog.all(context)
        val sessions = SiteSessions.load(all, SiteAuthHealthRepository.expiredSiteIds(context))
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
                        // 卡片缺 link/image 这类"能导入但用起来缺东西"的定义，当场提示。
                        val warnings = SiteCardChecks.warnings(site)
                        if (warnings.isNotEmpty()) put("warnings", SiteCardChecks.toJson(warnings))
                    }
            },
            onFailure = { error -> invalidSite("site_add", error.message, (error as? SiteImportException)?.code) },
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
        // 删站点时把它的登录态与密钥一起清掉：否则同名站点再建回来会"继承"旧 token / 旧密码。
        SiteRuntimeStore.clearState(context, site.id)
        SiteRuntimeStore.clearSecrets(context, site.id)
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
    private fun invalidSite(
        tool: String,
        message: String?,
        code: String? = null,
    ): JSONObject {
        val raw = message ?: "站点定义不合法"
        // 解析期的字段错误用 `CODE|说明` 前缀带回专属 code，模型能按 code 直接查 error_fixes。
        val hasPrefix = raw.matches(Regex("""^SITE_[A-Z_]+\|.*"""))
        val actualCode = code ?: if (hasPrefix) raw.substringBefore("|") else "INVALID_SITE"
        return failure(tool, actualCode, if (hasPrefix) raw.substringAfter("|") else raw)
            .put("template", SITE_TEMPLATE)
            .put("template_hint", TEMPLATE_HINT)
    }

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
/**
 * 实测验证过的最小可用例子：每个都能直接 import 跑通。
 *
 * 放进来是因为模型只能看到 site_schema——文档在仓库里它读不到，
 * 光有字段表没有可抄的形状，写出来的东西照样跑不通。
 */
internal val EXAMPLES = JSONArray(
    """
    [
      {
        "key": "html_list",
        "use": "没有 JSON 接口的网页：正则把页面拆成数组",
        "operation": {
          "name": "html_list",
          "title": "网页列表",
          "description": "正则拆条目",
          "request": {"mode": "http", "method": "GET", "url": "https://news.ycombinator.com/"},
          "html": {
            "items": "<tr class=\"athing[^\"]*\"[^>]*>(.*?)</tr>",
            "fields": {
              "title": "class=\"titleline\"[^>]*>\\s*<a[^>]*>(.*?)</a>",
              "link": "class=\"titleline\"[^>]*>\\s*<a href=\"(.*?)\""
            },
            "resolve_links": true
          },
          "card": {"kind": "list", "item": {"title": "${'$'}{item.title}", "link": "${'$'}{item.link}"}},
          "model_text": "共 ${'$'}{count} 条"
        }
      },
      {
        "key": "upload_file",
        "use": "multipart 上传本地文件（文本字段在 form、文件在 files）",
        "operation": {
          "name": "upload_file",
          "title": "上传文件",
          "description": "multipart 上传",
          "writes": true,
          "parameters": {
            "type": "object",
            "properties": {"path": {"type": "string"}, "nick": {"type": "string", "default": "eta"}},
            "required": ["path"]
          },
          "request": {
            "mode": "http", "method": "POST", "url": "https://httpbin.org/post",
            "body_format": "multipart",
            "upload": {"fields": {"nickname": "${'$'}{p.nick}"}, "files": {"avatar": "arg:path"}}
          },
          "extract": "$",
          "model_text": "文件：$.files，字段：$.form"
        }
      },
      {
        "key": "foreach_arg",
        "use": "对调用参数里的数组逐个请求（单请求也能循环）",
        "operation": {
          "name": "batch_detail",
          "title": "批量取详情",
          "description": "逐个请求",
          "parameters": {
            "type": "object",
            "properties": {"ids": {"type": "string", "description": "JSON 数组字符串"}},
            "required": ["ids"]
          },
          "request": {
            "mode": "http", "method": "GET",
            "url": "https://api.github.com/repos/${'$'}{it}",
            "foreach": "arg:ids"
          },
          "extract": "$[*]",
          "model_text": "共 ${'$'}{count} 个"
        }
      },
      {
        "key": "capture_headers",
        "use": "把响应头取成变量，后续步骤引用",
        "operation": {
          "name": "csrf_flow",
          "title": "取响应头再请求",
          "description": "两步 flow",
          "request": {
            "mode": "http",
            "flow": [
              {"id": "first", "method": "GET", "url": "https://httpbin.org/response-headers",
               "query": {"x-csrf-token": "abc123"},
               "capture_headers": {"csrf": "x-csrf-token"}},
              {"id": "second", "method": "GET", "url": "https://httpbin.org/get",
               "query": {"csrf": "${'$'}{v.csrf}"}}
            ]
          },
          "extract": "$",
          "model_text": "第二步带上的 csrf=$.args.csrf"
        }
      },
      {
        "key": "external_ytdlp",
        "use": "跑成熟上游（yt-dlp）：站点规则交给上游维护，我们只接管输出",
        "operation": {
          "name": "video_info",
          "title": "视频信息",
          "description": "用容器里的 yt-dlp 取视频元数据",
          "writes": false,
          "parameters": {"type": "object", "properties": {"url": {"type": "string"}}, "required": ["url"]},
          "request": {
            "mode": "external",
            "command": "yt-dlp -J --no-playlist '${'$'}{p.url}'",
            "timeout_ms": 60000
          },
          "extract": "$",
          "card": {
            "kind": "gallery",
            "item": {"title": "${'$'}{item.title}", "image": "${'$'}{item.thumbnail}", "link": "${'$'}{item.webpage_url}"}
          },
          "model_text": "视频：$.title"
        }
      },
      {
        "key": "rate_limit",
        "use": "站点限速 + 重试 + 超时",
        "operation": {
          "name": "limited_search",
          "title": "限速搜索",
          "description": "每分钟最多 20 次",
          "parameters": {
            "type": "object",
            "properties": {"keyword": {"type": "string"}},
            "required": ["keyword"]
          },
          "request": {
            "mode": "http", "method": "GET",
            "url": "https://api.github.com/search/repositories",
            "query": {"q": "${'$'}{keyword}"},
            "rate_limit_rpm": 20, "retry": 2, "timeout_ms": 8000
          },
          "extract": "$.items[*]",
          "model_text": "共 ${'$'}{count} 个"
        }
      },
      {
        "key": "capability_image",
        "use": "自定义搜图：接管内置 search_images，不用改设置页",
        "operation": {
          "name": "my_images",
          "title": "我的搜图",
          "description": "按关键词搜图，接管内置 search_images",
          "capability": "search_images",
          "parameters": {"type":"object","properties":{"query":{"type":"string"}},"required":["query"]},
          "request": {"mode":"http","method":"GET","url":"https://api.example.com/images","query":{"q":"${'$'}{p.query}"}},
          "extract": "${'$'}.data[*]",
          "card": {"kind":"gallery","item":{"title":"${'$'}{item.title}","image":"${'$'}{item.url}","link":"${'$'}{item.page}"}},
          "model_text": "共 ${'$'}{count} 张"
        }
      }
    ]
    """.trimIndent(),
)

/** 实测踩过的坑：写之前先看，能省一轮试错。 */
private val PITFALLS = JSONArray(
    """
    [
      {"trap": "foreach 元素是字符串数组时用 ${'$'}{it.id}", "right": "字符串直接用 ${'$'}{it}；元素是对象才用 ${'$'}{it.字段}"},
      {"trap": "上传后只看 $.files 找文本字段", "right": "文本字段在 $.form，文件在 $.files"},
      {"trap": "参数写在 required 里却期望 foreach/upload 的专属错误", "right": "缺参先报 SITE_ARGS_INVALID（参数校验更早）；想验专属 code 就把参数从 required 去掉"},
      {"trap": "HTML 正则写死 class=\"athing\" 这类整值", "right": "站点改版就失效；先看 SITE_HTML_NO_ITEMS 的 detail.sample 再放宽正则"},
      {"trap": "page 模式用 capture_headers", "right": "page 模式在页面里发请求，拿不到响应头；要用就改 mode=http"},
      {"trap": "上传路径写 /workspace/ 或 /android/...", "right": "那是 Linux 侧路径；App 侧用 Android 能读的本地路径（如 /storage/emulated/0/...），否则报 SITE_UPLOAD_FILE_MISSING"},
      {"trap": "html 与 pagination 或 result_format=text 同时配", "right": "互斥，分别报 SITE_HTML_PAGINATION_UNSUPPORTED / SITE_HTML_CONFLICT"},
      {"trap": "参数用裸名 ${'$'}{keyword}", "right": "裸名会被派生量（path/method/body/host/ts/nonce/token/i/item 等）顶掉；参数一律写 ${'$'}{p.keyword}"},
      {"trap": "action 步骤写 do:read", "right": "read 会自动当成 get_readable；浏览器只认 click/type/wait_for_selector/get_text/get_readable 等"},
      {"trap": "action 步骤的坐标/数量写成字符串", "right": "数值必须写数字（coordinate_x: 100），写成字符串会 INVALID_ARGUMENT"},
      {"trap": "html 选择器带括号（:not(.x) / :nth-child(2)）被当成正则", "right": "加 css: 前缀强制按选择器；正则用 re: 前缀"},
      {"trap": "html 选择器抓不到表格外的裸 <tr>", "right": "Jsoup 按 HTML 规范建树，表格外的裸 tr 会被丢弃；确认页面结构，或改用 re: 正则"},
      {"trap": "单请求写 expected_status / successCriteria 以为不生效", "right": "现在 request 级也生效；不通过报 SITE_STATUS_UNEXPECTED / SITE_ASSERT_FAILED"},
      {"trap": "mode=external 的命令里把参数裸着放进 shell", "right": "参数加单引号：'${'$'}{p.url}'，防止 & ? 空格被 shell 解释"},
      {"trap": "extract 取单个对象（\"$\" / \"$.data\"）配 card 以为没反应", "right": "单对象会当成一条渲染（引擎自动包成数组）；card 没写 item 模板时返回 card_note 说明原因"},
      {"trap": "mode=external 但容器里没装上游工具", "right": "先在 Linux 环境装：`uv pip install yt-dlp`（Python）或 `npm i -g rsshub`（Node）；报 SITE_EXTERNAL_NOT_FOUND 就是没装"},
      {"trap": "同时写 capability 和 tool_name", "right": "两者互斥，报 SITE_CAPABILITY_INVALID；声明了 capability 就删掉 tool_name，工具名由能力名决定"},
      {"trap": "两个站点都声明同一个 capability", "right": "报 SITE_CAPABILITY_CONFLICT；一个能力只能有一个来源，先删掉或改掉已存在的那份声明"}
    ]
    """.trimIndent(),
)

private val TEMPLATE_HINT = """
站点 = 一份 JSON。每个 operation 会变成一个工具 site_<id>_<name>。
变量命名空间：${'$'}{p.x} 调用参数、${'$'}{secret.x} 密钥、${'$'}{v.x} 捕获/派生、${'$'}{item.x} 卡片当前条目。

【流程控制】
  retry: 0–5，失败重试次数（只重试超时/网络错误，默认 1 次）
  timeout_ms: 单次请求超时，0=默认 30 秒
  if: 条件，为假则跳过。支持 `${'$'}{v.x}`、`==`、`!=`、前置 `!`、非空即真
  foreach: 逐个执行本步。`$.路径` 取上一步响应（flow 专用）；`arg:名字` 取调用参数里的 JSON 数组（单请求也能用）
           元素用 `${'$'}{it.字段}` 引用，另可用 `${'$'}{it_index}` / `${'$'}{it_count}`
  as: 循环元素前缀，默认 it

【会话与响应头】
  站点登录后，http 请求会自动带上该站点的 cookie（只限站点声明的域名）
  capture_headers: {"csrf":"x-csrf-token"} —— 把响应头取进 ${'$'}{v.csrf}，供后续步骤用

【HTML 提取 / 限速 / 上传】
  html: {items: 正则(捕获组=一条记录), fields: {名: 正则}, resolve_links}
        配了就不按 JSON 解析响应，产出数组后照常走 extract / card / output
  rate_limit_rpm: 0–600，同一站点所有操作共用；超限会等待，返回里带 rate_limit.waited_ms
  upload: {fields: {名: 值}, files: {字段名: "arg:参数名"}}，需同时写 body_format: "multipart"
          files 的参数值是本地文件路径；只支持 mode=http

【结果形态】
  result_format: json（默认）| text —— text 时响应不当 JSON 解析，正文直出（抓网页/纯文本接口）
  output: card（默认）| text | links —— 卡片 / 纯文本 / 标题+链接列表
  tool_name: 覆盖生成的工具名（默认 site_<站点>_<操作>）

【自定义内置能力】
  操作里写 "capability": "web_search" | "fetch_url" | "search_images"，这个操作就接管对应的内置能力，工具名直接就是能力名。
  声明了 capability 就不能再写 tool_name（两者互斥，报 SITE_CAPABILITY_INVALID）。
  同一个能力全系统只能有一个声明者，第二个报 SITE_CAPABILITY_CONFLICT；没有声明者时照常走内置实现。

【单请求】
  request.mode = http（直接请求）| page（在站点页面里请求，自带 UA/指纹/页面签名函数）
  method 任意 GET/POST/PUT/PATCH/DELETE；url 可用 ${'$'}{p.x} 或 RESTful 的 {id}
  query / headers / body；body_format = json（默认）| form
  extract：$.a.b、$.a[*]、$.a[0:20]（切片），逗号分隔可取多个字段

【登录 + 拿 token（哔咔这类）】
  "auth": {"method":"POST","url":"https://api.x.com/auth/sign-in",
           "body":{"email":"${'$'}{secret.email}","password":"${'$'}{secret.password}"},
           "outputs":{"token":"${'$'}.data.token"}, "ttl_minutes":1440}
  之后任何请求用 ${'$'}{v.token} 或 headers 里 "authorization":"${'$'}{v.token}"。
  账号密码写在站点顶层的 "secrets":{"email":"...","password":"..."}，不会导出、不会进模型上下文。
  token 过期或请求 401 会自动重登一次。

【多步流程（列表→详情、先查 id 再取）】
  steps 写在 operation 顶层（推荐；也可写 request.flow），步骤里可再嵌一层 request：
  "steps":[
    {"id":"list","request":{"method":"GET","url":"...","query":{"page":"${'$'}{p.page}"}},
     "outputs":{"firstId":"${'$'}.data.list[0].id"},
     "successCriteria":{"status":[200],"json":{"${'$'}.data.list[*]":{"not_empty":true}}}},
    {"id":"detail","request":{"method":"GET","url":".../item/${'$'}{v.firstId}"}}
  ]
  最后一步的响应作为结果。每步可选 outputs（=capture）、successCriteria（断言）、expected_status。

【签名】
  简单：sign_expr 一行表达式，支持 md5/sha1/sha256/hmac_*/base64/hex/upper/lower/urlencode/substr/replace 与 +、嵌套：
    "sign_expr": "md5(path + ts + nonce + method + apiKey)",
    "sign_inputs": {"apiKey": "${'$'}{secret.apiKey}"},
    "sign_target": "header:signature",
    "sign_options": {"nonce_length": 32}
  可用派生变量：${'$'}{v.ts}（秒）、${'$'}{v.ts_ms}、${'$'}{v.nonce}、${'$'}{v.uuid}、${'$'}{v.method}、
    ${'$'}{v.path}（仅路径）、${'$'}{v.origin}、${'$'}{v.query_string}、${'$'}{v.body}
  复杂混淆（a_bogus、x-s）：用 mode=page 交给页面自己的 JS（request.sign = "page:表达式"）。

【分页】
  "pagination": {"param":"page","start":1,"max_pages":5,"until":"${'$'}.data.has_more=false"}
  也可 until 只给路径（取到空/false/0 就停）；数组长度用 ${'$'}.data.list.length。

【图片/媒体】
  配图下载参数也在卡片里，不用改源码：image_budget_mb / image_max_bytes /
  image_timeout_ms / image_wall_clock_ms / image_concurrency（不写用默认值）
  card.image_rewrite 用正则改写地址，站点相关知识写在 JSON 里而不是代码里：
    "image_rewrite":[{"from":"/c/\\d+x\\d+/","to":"/"},{"from":"_square1200","to":"_master1200"}]

【交互（点赞/关注/发帖）】
  request.mode = "action"，request.page 会自动打开，然后按 steps 执行：
    [{"do":"wait_for_selector","selector":"#like","timeout_ms":5000},
     {"do":"click","selector":"#like"},
     {"do":"get_text","max_chars":300}]
  可用 do：navigate / click / type / wait_for_selector / get_text / get_readable。

【固定 token（GitHub PAT / 各种 apiKey）——首选，零 JS】
  把 token 写进顶层 secrets，然后 headers 直接引用，确定性最高：
    "secrets": {"gh_token": "ghp_xxx"},
    "request": {"headers": {"Authorization": "token ${'$'}{secret.gh_token}"}}
  也可以用 token_source 统一表达（内部同样走 secrets，不碰浏览器）：
    "token_source": "secret:gh_token", "token_header": "Authorization", "token_prefix": "token "

【页面里的 token（必须从站点页面 JS 取，较少见）】
  token_source 写 JS 表达式（如 localStorage.getItem('token')），headers 里用 ${'$'}{token} 或 ${'$'}{v.token}。
  注意：这条路径依赖浏览器加载页面，失败会返回 PAGE_NOT_LOADED / PAGE_HOST_MISMATCH 并带实际地址；
  能用固定 token 就别用它。

【别名与优先级（避免写错）】
  outputs 与 capture 等价；successCriteria 与 success_criteria 等价（推荐前者）。
  同时写了 sign_expr 和 sign 时，sign_expr 生效。
  步骤里的 method / body_format / content_type 会覆盖整条 request 的同名字段。

【其它】
  parameters 写 type/minimum/maximum/enum，调用时真的校验；writes=true 标记写操作。
  cookies 由浏览器登录态按域名自动带上，不用在定义里写。
  所有失败都会带 code + 具体原因（哪一步、哪个字段、当前值），不会静默。

【失败时怎么读（别只说"失败了"，把字段原样贴出来）】
  必有：code、stage（precheck|sign|url|auth|http|assert|outputs|extract）、message、hint。
  可能带：token_missing、pagination_stop、until_warning、api_code、http_status、body_preview、pages_fetched。
  这些就是排错依据：stage 说明卡在哪一层，message 说明缺什么/期望什么，hint 是下一步动作。

【密钥怎么配（模型自己做，用户不用记命令）】
  任何操作报"缺少密钥 secret.xxx"时：先向用户索取该值，再调 site_set_secret(site, key, value)，然后重试。
  key 用不带 secret. 的名字（secret.api_key → key=api_key）。密钥单独存文件，不进定义、不进模型上下文。

【怎么调式（重要，省得反复改）】
  1) site_test {dry_run:true}：不发网络，只返回每步最终 URL/头/body/签名 → 先确认拼对了；
  2) site_test {}：真跑一次，看状态码/条数/preview；
  3) site_test {trace:true}：真跑并逐步记录，最后看哪一步、捕获到了什么。
  失败信息里有 code（SITE_ARGS_MISSING / SITE_OUTPUTS_MISSING / SIGN_FAILED / SITE_STATUS_UNEXPECTED…），
  对着 site_schema 的 error_fixes 改对应字段即可，不需要改代码。
""".trimIndent()

