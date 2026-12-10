package io.github.mangi.eta.agent.site

import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点定义的**规范**：字段表、版本、错误码。
 *
 * 这是唯一的"字段真相来源"——`site_schema` 工具直接返回这里的数据，
 * 不再让文档和实现各写一份（那样必然漂移，已经吃过亏）。
 * 加字段时只改这里 + 解析器，工具输出自动同步。
 */
internal object SiteSpec {
    const val VERSION = 1

    /**
     * 引擎构建标记：每次改动站点引擎就 +1。
     *
     * 用来区分"代码没修好"和"手机装的还是旧包"——这两种情况以前分不清，
     * 导致同一个问题反复排查。site_schema 会返回它。
     */
    const val ENGINE = "site-2026-12-10.13"

    fun fields(): JSONObject = JSONObject()
        .put("site", rows(
            row("eta_site", "int", true, "固定写 1"),
            row("id", "string", true, "小写字母/数字/短横线，2–40 位"),
            row("name", "string", true, "显示名"),
            row("domains", "string[]", true, "主域，例如 example.com"),
            row("login", "object", false, "{url, cookie}：登录页与登录 cookie 名"),
            row("http", "object", false, "{referer}：请求要带的来源页"),
            row("secrets", "object", false, "账号/密钥，单独存文件，永不导出、不进模型上下文"),
            row("auth", "object", false, "登录步骤（字段同 step），只跑一次并把 outputs 缓存"),
            row("operations", "object[]", true, "能力列表，每个变成一个工具"),
        ))
        .put("operation", rows(
            row("name", "string", true, "工具名后缀：site_<id>_<name>"),
            row("title", "string", false, "默认等于 name"),
            row("description", "string", false, "给模型看的说明"),
            row("writes", "bool", false, "标记写操作"),
            row("parameters", "object", false, "JSON Schema，调用时真的校验 type/minimum/maximum/required"),
            row("request", "object", false, "单请求配置；actions 用 mode=action"),
            row("steps", "object[]", false, "多步流程（推荐写这里，等价 request.flow）"),
            row("extract", "string", false, "JSON 路径：$.a.b、$.a[*]、$.a[0:20]，逗号可多取"),
            row(
                "card", "object", false,
                "卡片渲染；image_rewrite 改写图片地址；image_budget_mb / image_max_bytes / " +
                    "image_timeout_ms / image_wall_clock_ms / image_concurrency 调下载策略",
            ),
            row("model_text", "string", false, "摘要文本，可引用 $ 字段与 \${count}"),
            row("pagination", "object", false, "{param,start,max_pages,until}"),
        ))
        .put("request", rows(
            row("mode", "string", false, "http | page | action，默认 http"),
            row("method", "string", false, "GET/POST/PUT/PATCH/DELETE"),
            row("url", "string", false, "可用 \${p.x} 与 RESTful 的 {id}"),
            row("query", "object", false, "查询参数，值支持模板"),
            row("headers", "object", false, "值支持 \${p.x} / \${secret.x} / \${v.x}"),
            row("body", "object|string", false, "body_format=json 时为对象"),
            row("body_format", "string", false, "json（默认）| form"),
            row("content_type", "string", false, "默认 application/json"),
            row("sign", "string", false, "内置签名器名，或 page:<JS 表达式>"),
            row("sign_source", "string", false, "旧式签名源模板"),
            row("sign_target", "string", false, "query:名 或 header:名"),
            row("sign_expr", "string", false, "签名表达式，优先于 sign；支持 md5/sha/hmac 等与 + 嵌套"),
            row("sign_inputs", "object", false, "表达式额外变量，可引用 \${secret.x}"),
            row("sign_options", "object", false, "{nonce_length}"),
            row("token_source", "string", false, "secret:名字（推荐，零 JS）或页面 JS 表达式"),
            row("token_header", "string", false, "默认 Authorization"),
            row("token_prefix", "string", false, "例如 'token ' 或 'Bearer '"),
            row("flow", "object[]", false, "多步流程（等价 operation.steps）"),
            row("steps", "object[]", false, "mode=action 时的页面动作"),
            row("outputs", "object", false, "{变量名: $.路径}，别名 capture"),
            row("result_format", "string", false, "json（默认）| text：text 不做 JsonPath，正文直出"),
            row("output", "string", false, "card（默认）| text | links：结果怎么给模型"),
            row("tool_name", "string", false, "覆盖工具名，默认 site_<站点>_<操作>"),
            row("retry", "int", false, "失败重试次数 0–5，默认 1（只重试超时/网络错误）"),
            row("timeout_ms", "long", false, "单次请求超时毫秒，0=默认 30 秒"),
            row("if", "string", false, "条件为假时跳过；支持 ==、!=、前置 !、非空即真"),
            row(
                "foreach", "string", false,
                "逐个执行本步。`$.路径` 取上一步响应（只能写在 flow 里）；`arg:名字` 取调用参数里的 JSON 数组（单请求也能用）。" +
                    "元素用 \${it.字段} 引用，另可用 \${it_index} / \${it_count}",
            ),
            row("as", "string", false, "foreach 元素前缀，默认 it"),
            row(
                "capture_headers", "object", false,
                "{变量名: 响应头名}，如 {\"csrf\":\"x-csrf-token\"}；头名不分大小写，" +
                    "可取任意响应头；page 模式拿不到响应头，会在 capture_headers_missing 里注明",
            ),
            row("html", "object", false, "HTML 提取：{items: 正则, fields: {名: 正则}, resolve_links}；配了就不按 JSON 解析"),
            row(
                "rate_limit_rpm", "int", false,
                "同一站点所有操作共用的限速（每分钟请求数，0–600）；超限等待并返回 rate_limit.waited_ms。" +
                    "试跑与正式调用共用同一个窗口",
            ),
            row("upload", "object", false, "multipart 上传：{fields: {名: 值}, files: {字段名: \"arg:参数名\"}}，需配 body_format=multipart"),
        ))
        .put("step", rows(
            row("id", "string", false, "步骤名，报错时用来定位"),
            row("request", "object", false, "该步的请求字段（可嵌一层，解析时拍平）"),
            row("method", "string", false, "覆盖整条 request 的动词"),
            row("url", "string", false, "该步地址"),
            row("outputs", "object", false, "从响应取变量，供后续步骤用 \${v.名字}"),
            row("expected_status", "int[]", false, "期望状态码，如 [200,201]"),
            row("successCriteria", "object", false, "{status:[...], json:{'$.path':{not_empty:true|equals:'x'}}}"),
        ))

    fun errorCodes(): JSONArray = JSONArray().apply {
        put(err("SITE_ARGS_MISSING", "缺参数/密钥/上一步捕获变量：按提示补 p.x / secret.x / 检查上一步 outputs"))
        put(err("SITE_ARGS_INVALID", "参数类型/范围不对：按提示改，范围来自 parameters"))
        put(err("SITE_OUTPUTS_MISSING", "outputs 路径在当前响应取不到：先用 dry_run/真跑看真实结构"))
        put(err("SITE_ASSERT_FAILED", "successCriteria 未通过：多半接口返回了错误结构（风控/未登录）"))
        put(err("SITE_STATUS_UNEXPECTED", "状态码不在 expected_status：接口可能改版或被拦"))
        put(err("SITE_AUTH_FAILED", "auth 登录失败：检查地址、账号密码、字段名"))
        put(err("SIGN_EXPR_INVALID", "sign_expr 语法/函数名错：可用函数见 manual 的【签名】"))
        put(err("SIGN_FAILED", "签名没算出来：检查 sign_source/sign_inputs 引用的变量是否有值"))
        put(err("SITE_URL_PLACEHOLDER", "URL 里 {xxx} 没替换：把对应参数写进 parameters 并传值"))
        put(err("SITE_CAPTCHA", "撞验证码/风控：别重试，调 present_to_user 交给用户"))
        put(err("SITE_NOT_JSON", "返回不是 JSON：多半登录页/风控页，先确认登录态"))
        put(err("INVALID_SITE", "定义格式不对：按 message 指出的字段改，template 有完整样例"))
    }

    private fun row(name: String, type: String, required: Boolean, desc: String): JSONObject =
        JSONObject().put("name", name).put("type", type).put("required", required).put("desc", desc)

    private fun rows(vararg items: JSONObject): JSONArray = JSONArray().also { array ->
        items.forEach { array.put(it) }
    }

    private fun err(code: String, fix: String): JSONObject =
        JSONObject().put("code", code).put("fix", fix)
}
