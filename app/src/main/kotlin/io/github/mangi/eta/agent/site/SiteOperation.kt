package io.github.mangi.eta.agent.site

import io.github.mangi.eta.agent.tool.AgentToolRequirements
import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点自己声明的能力：一个 operation 变成一个模型可调用的工具。
 *
 * 执行方式（`mode`）：
 * - `http`（默认）：带站点 cookie 直接请求接口；
 * - `page`：在该站点页面里发请求，自动获得 UA、TLS 指纹与页面自带的签名函数；
 * - `action`：不取数据，而是在页面里按 `steps` 点击/输入/读取（点赞、发帖这类写操作用它）。
 * 签名方式：`sign_expr`（表达式，推荐）或 `sign`（内置算法名）/ `page:<JS 表达式>`。
 */
internal data class SiteOperation(
    val siteId: String,
    val name: String,
    val title: String,
    val description: String,
    val writes: Boolean,
    val parametersJson: String,
    val request: SiteRequest,
    val extract: String,
    val card: JSONObject?,
    val modelText: String,
    /**
     * 自动翻页：声明页码参数与停止条件，一次调用就能取满 N 条。
     *
     * 没有这项时每页都得调用方手动传 page，"取前 50 条热搜"这种需求写不出来。
     * 格式：`{"param":"page","start":1,"max_pages":5,"until":"$.data.has_more=false"}`
     * 或 `"until": "$.data.list[0]"`（取到空数组即停）。
     */
    val pagination: JSONObject? = null,
    /** 接管的内置能力：web_search / fetch_url / search_images；空表示普通站点操作。 */
    val capability: String = "",
)

internal data class SiteRequest(
    val mode: String,
    val page: String,
    val method: String,
    val url: String,
    val query: Map<String, String>,
    val body: String?,
    val contentType: String,
    val sign: String,
    /** 签名源模板（可用 ${arg}、${ts}、${nonce}、${path}）。 */
    val signSource: String = "",
    /** 签名结果放哪：`query:<名>` 或 `header:<名>`。 */
    val signTarget: String = "",
    /** hmac_* 需要的密钥（站点定义里给，不落到模型上下文）。 */
    val signSecret: String = "",
    /**
     * 自定义请求头。键值都支持模板，例如 `{"X-Csrf-Token": "${csrf}"}`。
     *
     * 很多站点把鉴权放在头里（token、版本号、设备标识），没有这项就只能覆盖公开接口。
     */
    val headers: Map<String, String> = emptyMap(),
    /** 请求体格式：`json`（默认）或 `form`（application/x-www-form-urlencoded）。 */
    val bodyFormat: String = "json",
    /**
     * 从页面提取 token 的 JS 表达式，例如 `localStorage.getItem('token')`。
     *
     * 很多站点（GitHub、Twitter、各类后台）浏览器 cookie 里没有鉴权 token，
     * 真正认的是 `Authorization` 头。有了这个字段，headers 里就能写 `${token}`。
     */
    val tokenSource: String = "",
    /** token 放到哪个请求头；留空则尝试 `Authorization`。 */
    val tokenHeader: String = "",
    /** token 前缀，例如 `Bearer `（注意末尾空格）。 */
    val tokenPrefix: String = "",
    /**
     * `mode=action` 时要执行的页面操作步骤。
     *
     * 每步是一个 `{"do":"navigate|click|type|wait_for_selector|get_text|get_readable", ...}` 对象，
     * 参数与 browser_use 同名：`url` / `selector` / `text` / `timeout_ms` / `max_chars`。
     * `writes` 的站点操作靠它实现；`request.page` 会自动先打开，不用手写 navigate。
     */
    val steps: List<JSONObject> = emptyList(),
    /**
     * 多步请求流程。非空时按顺序执行，最后一步的响应作为结果。
     *
     * 每步字段与 request 同名（method/url/query/body/headers/sign…），另加：
     * - `capture`: `{"变量名": "$.路径"}`，把响应里的值存进站点会话，后续步骤可用 `${变量名}`
     * - `expected_status`: 期望状态码数组，不符就当作失败
     */
    val flow: List<JSONObject> = emptyList(),
    /**
     * 签名表达式，例如 `md5(path + ts + nonce + method + apiKey)`。
     *
     * 比 sign/sign_source 更灵活：支持嵌套函数（md5(sha256(x))）与多参数（hmac_sha256(k, m)）。
     * 与 sign 二选一，sign_expr 优先。
     */
    val signExpr: String = "",
    /** 签名表达式里用到的额外常量，例如 `{"apiKey": "..."}`；也可以用 `${secret.x}`。 */
    val signInputs: Map<String, String> = emptyMap(),
    /** 签名细节：`{"nonce_length": 32, "ts_unit": "s"}`。 */
    val signOptions: JSONObject? = null,
    /** 单请求也要能捕获变量：`{"token": "$.data.token"}`（flow 步骤里叫 outputs，两者等价）。 */
    val capture: JSONObject? = null,
    /** 响应格式：`json`（默认）或 `text`（直接取正文，不做 JsonPath）。 */
    val resultFormat: String = "json",
    /** 结果形态：`card`（默认）｜`text`（提取结果当纯文本）｜`links`（标题 + 链接列表）。 */
    val output: String = "card",
    /** 覆盖工具名；留空用 `site_<站点>_<操作>`。 */
    val toolNameOverride: String = "",
    /** 失败重试次数（0–5）；默认 1，只对超时/网络错误生效。 */
    val retry: Int = 1,
    /** 单次请求超时毫秒；0 表示用默认 30 秒。 */
    val timeoutMs: Long = 0,
    /** 条件：为假时跳过（flow 步骤或单请求）。支持 `${v.x}`、`==`、`!=`、取反 `!`。 */
    val ifExpr: String = "",
    /** 循环：对"上一步响应"按路径取数组，逐个执行本步骤；元素用 `${it.字段}` 引用。 */
    val foreach: String = "",
    /** 循环元素前缀，默认 `it`。 */
    val foreachAs: String = "it",
    /** 从响应头取值到变量：`{"csrf":"x-csrf-token"}` → `${v.csrf}`。 */
    val captureHeaders: Map<String, String> = emptyMap(),
    /** HTML 结构化提取：`{items, fields, resolve_links}`；配了就不按 JSON 解析响应。 */
    val html: JSONObject? = null,
    /** 同一站点所有操作共用的限速（每分钟请求数）；0 表示不限。 */
    val rateLimitRpm: Int = 0,
    /** multipart 上传：`{fields: {名: 值}, files: {字段名: "arg:参数名"}}`；需配合 body_format=multipart。 */
    val upload: JSONObject? = null,
    /** `mode=external` 时要执行的命令（在 Linux 环境里跑），stdout 当 JSON 喂给后续管线。 */
    val command: String = "",
    /** 期望的状态码数组；不符就当失败。单请求写在 request 里也生效（flow 步骤各写各的）。 */
    val expectedStatus: JSONArray? = null,
    /** 成功判据表达式（与 success_criteria 等价）；单请求写在 request 里也生效。 */
    val successCriteria: String = "",
)

/** 工具名：`site_<站点>_<操作>`，只保留安全字符。 */
internal fun SiteOperation.toolName(): String {
    // capability 一旦声明，工具名就是能力名：模型侧看到的仍然是它熟悉的那几个工具。
    if (capability in SiteCapabilities.ALL) return capability
    val custom = request.toolNameOverride.trim()
    if (custom.matches(TOOL_NAME_PATTERN)) return custom
    val site = siteId.filter { it.isLetterOrDigit() || it == '_' }.take(16)
    val op = name.filter { it.isLetterOrDigit() || it == '_' }.take(24)
    return "site_${site}_$op"
}

internal val TOOL_NAME_PATTERN = Regex("^[a-z][a-z0-9_]{2,40}$")

/**
 * 声明了空数组等于没声明。
 *
 * 老定义文件与写回的定义都可能带 `steps: []` / `flow: []`；把它们当成错误，
 * 会让"读出定义 → 改一个字段 → 写回"整条链路对没有覆盖文件的内置站点必然失败。
 */
private fun JSONArray?.orNullIfEmpty(): JSONArray? = this?.takeIf { it.length() > 0 }

internal object SiteOperationParser {
    /**
     * 内置工具名全集，直接取 [AgentToolRequirements] 的登记表，不手写清单。
     *
     * 目录里的工具必须先登记才发布（AgentToolCatalog 走 AgentToolRequirements.project，
     * 没登记的名字会直接抛异常），所以这张表就是模型能看到的内置工具名的真相来源；
     * 手写清单一定会漏掉以后新加的工具。
     */
    private val builtinToolNames: Set<String> by lazy { AgentToolRequirements.toolNames }

    /** 解析失败返回 null 并把原因写进 [errors]，导入时一次性告诉用户。 */
    fun parse(site: SiteDefinition, json: JSONObject, errors: MutableList<String>): List<SiteOperation> {
        val array = json.optJSONArray("operations") ?: return emptyList()
        val result = mutableListOf<SiteOperation>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val name = item.optString("name").trim()
            if (!name.matches(Regex("^[a-z][a-z0-9_]{1,31}$"))) {
                errors += "operations[$index].name 只能是小写字母、数字和下划线"
                continue
            }
            val requestJson = item.optJSONObject("request") ?: JSONObject()
            val mode = requestJson.optString("mode", "http").lowercase()
            if (mode !in setOf("http", "page", "action", "external")) {
                errors += "operations[$index].request.mode 只能是 http、page、action 或 external"
                continue
            }
            // action 的 steps 是"页面动作"；其余模式的 steps 是"多步请求流程"。
            val actionSteps = if (mode == "action") requestJson.optJSONArray("steps").orNullIfEmpty() else null
            // 多步流程的取法：operation 顶层 steps（文档写法）> request.flow > request.steps。
            // 步骤里允许再嵌一层 request：{"id":"x","request":{"url":...},"outputs":{...}}。
            val rawFlow = if (mode == "action") null else (
                item.optJSONArray("steps").orNullIfEmpty()
                    ?: requestJson.optJSONArray("flow").orNullIfEmpty()
                    ?: requestJson.optJSONArray("steps").orNullIfEmpty()
                )
            val flow = rawFlow
                ?.let { array -> (0 until array.length()).mapNotNull { normalizeStep(array.optJSONObject(it)) } }
                .orEmpty()

            val url = requestJson.optString("url").trim()
            val path = requestJson.optString("path").trim()
            // action 靠 steps 干活；多步流程靠 flow 干活——这两种都不需要顶层 url。
            // external 靠 command 干活，不需要 url；action 靠 steps；多步流程靠 flow。
            val needsUrl = mode != "action" && mode != "external" && flow.isEmpty()
            if (needsUrl && url.isEmpty() && path.isEmpty()) {
                errors += "operations[$index] 缺少 request.url 或 request.path" +
                    "（多步流程请把 steps 写在 operation 顶层，或写在 request.flow）"
                continue
            }
            if (mode == "external") {
                val command = requestJson.optString("command", "").trim()
                if (command.isEmpty()) {
                    errors += "operations[$index] mode=external 必须在 request.command 里写要执行的命令"
                    continue
                }
            }
            if (mode == "action") {
                if (actionSteps == null || actionSteps.length() == 0) {
                    errors += "operations[$index] mode=action 必须在 request.steps 里写操作步骤"
                    continue
                }
                val badStep = (0 until actionSteps.length()).firstOrNull { position ->
                    val step = actionSteps.optJSONObject(position)
                    step == null || step.optString("do").isBlank()
                }
                if (badStep != null) {
                    errors += "operations[$index].request.steps[$badStep] 缺少 do（click/type/wait_for_selector/get_text/get_readable）"
                    continue
                }
            }
            // 空数组已经在上面当成"没声明"放行；走到这里说明数组非空但里面没有能用的步骤对象。
            if (rawFlow != null && flow.isEmpty()) {
                errors += "operations[$index] 的 steps 里没有可用的步骤（每一步都必须是对象）"
                continue
            }
            if (flow.isNotEmpty()) {
                val badFlow = flow.indexOfFirst { step -> step.optString("url").isBlank() }
                if (badFlow >= 0) {
                    errors += "operations[$index] 第 ${badFlow + 1} 步缺少 url" +
                        "（写在步骤里，或步骤的 request.url 里）"
                    continue
                }
            }
            val resultFormat = requestJson.optString("result_format", "")
                .ifBlank { item.optString("result_format", "json") }
                .lowercase()
            if (resultFormat !in setOf("json", "text")) {
                errors += "operations[$index].request.result_format 只能是 json 或 text"
                continue
            }
            val output = requestJson.optString("output", "")
                .ifBlank { item.optString("output", "card") }
                .lowercase()
            if (output !in setOf("card", "text", "links")) {
                errors += "operations[$index].request.output 只能是 card、text 或 links"
                continue
            }
            val retry = requestJson.optInt("retry", 1)
            if (retry !in 0..5) {
                errors += "operations[$index].request.retry 只能是 0–5"
                continue
            }
            val timeoutMs = requestJson.optLong("timeout_ms", 0L)
            if (timeoutMs < 0 || timeoutMs > 120_000) {
                errors += "operations[$index].request.timeout_ms 只能是 0–120000"
                continue
            }
            val foreachAs = requestJson.optString("as", "it").trim().ifBlank { "it" }
            if (!foreachAs.matches(Regex("^[a-z][a-z0-9_]{0,15}$"))) {
                errors += "operations[$index].request.as 只能是小写字母开头的变量名"
                continue
            }
            val headerCapture = requestJson.optJSONObject("capture_headers")
            if (headerCapture != null) {
                val badKey = headerCapture.keys().asSequence().firstOrNull {
                    !it.matches(Regex("^[a-z][a-z0-9_]{0,15}$"))
                }
                if (badKey != null) {
                    errors += "operations[$index].request.capture_headers 的变量名「$badKey」不合法（小写字母开头）"
                    continue
                }
                val blankValue = headerCapture.keys().asSequence().firstOrNull {
                    headerCapture.optString(it).isBlank()
                }
                if (blankValue != null) {
                    errors += "operations[$index].request.capture_headers「$blankValue」缺少响应头名字"
                    continue
                }
            }
            val htmlSpec = item.optJSONObject("html") ?: requestJson.optJSONObject("html")
            if ((item.has("html") || requestJson.has("html")) && htmlSpec == null) {
                errors += "operations[$index].html 必须是对象：{items, fields, resolve_links}"
                continue
            }
            if (htmlSpec != null && htmlSpec.optString("items").isBlank()) {
                errors += "operations[$index].html.items 必填：CSS 选择器（推荐）或 re: 正则（捕获组=一条记录）"
                continue
            }
            val rateLimitRpm = requestJson.optInt("rate_limit_rpm", 0)
            if (rateLimitRpm < 0 || rateLimitRpm > 600) {
                errors += "operations[$index].request.rate_limit_rpm 只能是 0–600"
                continue
            }
            val uploadSpec = requestJson.optJSONObject("upload")
            if (requestJson.has("upload") && uploadSpec == null) {
                errors += "operations[$index].request.upload 必须是对象：{fields, files}"
                continue
            }
            if (uploadSpec != null) {
                val bodyFormat = requestJson.optString("body_format", "json").lowercase()
                if (bodyFormat != "multipart") {
                    errors += "operations[$index].request.upload 需要同时写 body_format: \"multipart\""
                    continue
                }
                val hasFields = uploadSpec.optJSONObject("fields")?.length()?.let { it > 0 } == true
                val hasFiles = uploadSpec.optJSONObject("files")?.length()?.let { it > 0 } == true
                if (!hasFields && !hasFiles) {
                    errors += "operations[$index].request.upload 的 fields 与 files 不能同时为空"
                    continue
                }
                val badFile = uploadSpec.optJSONObject("files")?.keys()?.asSequence()
                    ?.firstOrNull { !uploadSpec.getJSONObject("files").optString(it).startsWith("arg:") }
                if (badFile != null) {
                    errors += "operations[$index].request.upload.files「$badFile」的值要写成 arg:参数名（本地文件路径）"
                    continue
                }
            }
            val capability = item.optString("capability", "").lowercase()
            if (capability.isNotEmpty() && capability !in SiteCapabilities.ALL) {
                errors += "SITE_CAPABILITY_INVALID|operations[$index].capability 只能是 web_search / fetch_url / search_images"
                continue
            }
            val customName = requestJson.optString("tool_name", "")
                .ifBlank { item.optString("tool_name", "") }
                .trim()
            if (capability.isNotEmpty() && customName.isNotEmpty()) {
                errors += "SITE_CAPABILITY_INVALID|operations[$index] 同时写了 capability 和 tool_name：capability 会直接把工具名设成能力名，两者互斥"
                continue
            }
            if (customName.isNotEmpty() && !customName.matches(TOOL_NAME_PATTERN)) {
                errors += "operations[$index].request.tool_name 只能是小写字母开头的 3–41 位小写字母/数字/下划线"
                continue
            }
            // 撞内置工具名：目录里会出现两份同名工具，而执行时永远命中内置实现，
            // 这份自定义操作就静默不可达了。
            if (customName.isNotEmpty() && customName in builtinToolNames) {
                errors += "operations[$index] 的 tool_name「$customName」与内置工具同名：" +
                    "内置工具由引擎注册，站点操作抢同一个名字只会在目录里出现两份，" +
                    "执行时永远命中内置实现，这份操作永远调不到；" +
                    "换一个不冲突的名字（建议 site_<站点>_<操作>）"
                continue
            }
            val signExpr = requestJson.optString("sign_expr", "").trim()
            if (signExpr.isNotEmpty()) {
                // 只做两件事：拦不认识的函数名、检查语法能否解析。
                // 变量名不在这里校验——它可能来自 capture / secret / 参数，导入时还看不到。
                val badFunc = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*\\(")
                    .findAll(signExpr)
                    .map { it.groupValues[1] }
                    .firstOrNull { it !in SignExpression.FUNCTIONS }
                if (badFunc != null) {
                    errors += "operations[$index].request.sign_expr 用了不认识的函数「$badFunc」；" +
                        "可用：${SignExpression.FUNCTIONS.joinToString("、")}"
                    continue
                }
                val syntaxError = runCatching { SignExpression.evaluate(signExpr, emptyMap()) }
                    .exceptionOrNull()
                if (syntaxError is SiteOperationException && syntaxError.code == "SIGN_EXPR_INVALID") {
                    errors += "operations[$index].request.sign_expr 语法有误：${syntaxError.message}"
                    continue
                }
            }
            val signName = requestJson.optString("sign", "").trim()
            if (signName.isNotEmpty() && !signName.startsWith("page:") && signName !in SiteSigners.knownNames) {
                errors += "operations[$index].request.sign「$signName」不认识；可用：${SiteSigners.knownNames.joinToString("、")} 或 page:<JS 表达式>"
                continue
            }
            val query = mutableMapOf<String, String>()
            requestJson.optJSONObject("query")?.let { q ->
                q.keys().forEach { key -> query[key] = q.optString(key) }
            }
            result += SiteOperation(
                siteId = site.id,
                name = name,
                title = item.optString("title").ifBlank { name },
                description = item.optString("description").ifBlank { item.optString("title").ifBlank { name } },
                writes = item.optBoolean("writes", false),
                parametersJson = (item.optJSONObject("parameters") ?: emptyObject()).toString(),
                request = SiteRequest(
                    mode = mode,
                    page = requestJson.optString("page").ifBlank { site.loginUrl },
                    method = requestJson.optString("method", "GET").uppercase(),
                    url = if (url.isNotEmpty()) {
                        url
                    } else {
                        val normalizedPath = if (path.startsWith("/")) path else "/$path"
                        "https://${site.domains.first()}$normalizedPath"
                    },
                    query = query,
                    // 编辑内置站点时 body 可能被写成 JSON null；optString 会得到字符串 "null"，
                    // 直接发出去就是一句字面量 null，必须显式排掉。
                    body = requestJson.opt("body")
                        ?.takeIf { it != JSONObject.NULL }
                        ?.toString()
                        ?.takeIf { it.isNotEmpty() && it != "null" },
                    contentType = requestJson.optString("content_type", "application/json"),
                    sign = requestJson.optString("sign", ""),
                    signSource = requestJson.optString("sign_source", ""),
                    signTarget = requestJson.optString("sign_target", ""),
                    signSecret = requestJson.optString("sign_secret", ""),
                    headers = requestJson.optJSONObject("headers")?.let { obj ->
                        buildMap {
                            obj.keys().forEach { key ->
                                val value = obj.optString(key)
                                if (key.isNotBlank() && value.isNotBlank()) put(key, value)
                            }
                        }
                    }.orEmpty(),
                    bodyFormat = requestJson.optString("body_format", "json").lowercase(),
                    tokenSource = requestJson.optString("token_source", ""),
                    tokenHeader = requestJson.optString("token_header", ""),
                    tokenPrefix = requestJson.optString("token_prefix", ""),
                    steps = actionSteps?.let { array ->
                        (0 until array.length()).mapNotNull { index -> array.optJSONObject(index) }
                    }.orEmpty(),
                    flow = flow,
                    signExpr = requestJson.optString("sign_expr", ""),
                    signInputs = requestJson.optJSONObject("sign_inputs")?.let { obj ->
                        buildMap {
                            obj.keys().forEach { key -> put(key, obj.optString(key)) }
                        }
                    }.orEmpty(),
                    signOptions = requestJson.optJSONObject("sign_options"),
                    capture = requestJson.optJSONObject("capture")
                        ?: requestJson.optJSONObject("outputs"),
                    resultFormat = requestJson.optString("result_format", "")
                        .ifBlank { item.optString("result_format", "json") }
                        .lowercase(),
                    output = requestJson.optString("output", "")
                        .ifBlank { item.optString("output", "card") }
                        .lowercase(),
                    toolNameOverride = requestJson.optString("tool_name", "")
                        .ifBlank { item.optString("tool_name", "") }
                        .trim(),
                    retry = requestJson.optInt("retry", 1).coerceIn(0, 5),
                    timeoutMs = requestJson.optLong("timeout_ms", 0L).coerceIn(0L, 120_000L),
                    ifExpr = requestJson.optString("if", "").trim(),
                    foreach = requestJson.optString("foreach", "").trim(),
                    foreachAs = requestJson.optString("as", "it").trim().ifBlank { "it" },
                    captureHeaders = requestJson.optJSONObject("capture_headers")?.let { obj ->
                        buildMap { obj.keys().forEach { key -> put(key, obj.optString(key)) } }
                    }.orEmpty(),
                    // html 与 model_text/extract/card 一样，正式位置在 operation 级，request 里也认。
                    html = item.optJSONObject("html") ?: requestJson.optJSONObject("html"),
                    rateLimitRpm = requestJson.optInt("rate_limit_rpm", 0).coerceIn(0, 600),
                    upload = requestJson.optJSONObject("upload"),
                    command = requestJson.optString("command", "").trim(),
                    expectedStatus = requestJson.optJSONArray("expected_status"),
                    successCriteria = requestJson.optString("successCriteria", "")
                        .ifBlank { requestJson.optString("success_criteria", "") }
                        .trim(),
                ),
                // 这几个字段正式位置在 operation 级；顺带接受写在 request 里的写法，
                // 否则字段位置写错时模型只会看到"摘要变成正文"，完全不知道是自己放错了层。
                extract = item.optString("extract", "").ifBlank { requestJson.optString("extract", "") },
                card = item.optJSONObject("card") ?: requestJson.optJSONObject("card"),
                modelText = item.optString("model_text", "")
                    .ifBlank { requestJson.optString("model_text", "") },
                pagination = (item.optJSONObject("pagination") ?: requestJson.optJSONObject("pagination"))
                    ?.takeIf { it.length() > 0 },
                capability = item.optString("capability", "").lowercase(),
            )
        }
        // 同站点内工具名必须唯一：重名会让后一个操作永远调不到。
        result.groupBy { it.toolName() }
            .filterValues { it.size > 1 }
            .keys
            .forEach { duplicate ->
                errors += "operations 里有重复的工具名「$duplicate」；两个操作会互相覆盖，改 name 或 tool_name"
            }
        return result
    }

    /** 把"步骤里嵌 request"的写法拍平，Runner 只认扁平字段。 */
    private fun normalizeStep(step: JSONObject?): JSONObject? {
        if (step == null) return null
        val flat = JSONObject()
        step.optJSONObject("request")?.let { inner ->
            inner.keys().forEach { key -> flat.put(key, inner.opt(key)) }
        }
        step.keys().forEach { key ->
            if (key != "request") flat.put(key, step.opt(key))
        }
        return flat
    }

    private fun emptyObject(): JSONObject =
        JSONObject().put("type", "object").put("properties", JSONObject()).put("additionalProperties", false)
}

/** 极简 JSON 路径：`$.a.b`、`$.a[*]`、`$[*]`、`$.a[0]`。 */
internal object JsonPath {
    fun select(root: Any?, path: String): Any? {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed == "$") return root
        if (!trimmed.startsWith("$")) return null
        var current: Any? = root
        var index = 1
        while (index < trimmed.length) {
            when (trimmed[index]) {
                '.' -> {
                    val end = trimmed.indexOfFirst(index + 1) { it == '.' || it == '[' }
                    val key = trimmed.substring(index + 1, end)
                    // `.length` 是数组长度的简写：翻页的停止条件常写 $.data.list.length=0，
                    // 不支持的话会静默取不到值，until 永远不生效。
                    current = when {
                        key == "length" -> when (val node = current) {
                            is JSONArray -> node.length()
                            is JSONObject -> node.length()
                            is String -> node.length
                            else -> null
                        }
                        else -> (current as? JSONObject)?.opt(key)
                    }
                    index = end
                }
                '[' -> {
                    val close = trimmed.indexOf(']', index)
                    if (close < 0) return null
                    val token = trimmed.substring(index + 1, close)
                    current = when {
                        token == "*" -> current
                        // 切片 [0:20] / [5:] / [:10]：让 `limit` 这类参数真正能截断结果，
                        // 否则定义里写了 limit 也只是个摆设。
                        ':' in token -> slice(current, token) ?: return null
                        else -> {
                            val arrayIndex = token.toIntOrNull() ?: return null
                            (current as? JSONArray)?.opt(arrayIndex)
                        }
                    }
                    index = close + 1
                }
                else -> index++
            }
        }
        return current
    }

    /** `[start:end]` 切片，任一端可省略。start 越界返回空数组而不是 null（调用方当"没有结果"处理）。 */
    private fun slice(source: Any?, token: String): JSONArray? {
        val array = source as? JSONArray ?: return null
        val parts = token.split(':')
        if (parts.size != 2) return null
        val start = parts[0].trim().toIntOrNull() ?: 0
        val end = parts[1].trim().toIntOrNull() ?: array.length()
        if (start < 0 || end < 0) return null
        val from = start.coerceAtMost(array.length())
        val to = end.coerceAtMost(array.length()).coerceAtLeast(from)
        val result = JSONArray()
        for (position in from until to) result.put(array.opt(position))
        return result
    }

    private fun String.indexOfFirst(from: Int, predicate: (Char) -> Boolean): Int {
        for (position in from until length) if (predicate(this[position])) return position
        return length
    }
}

/**
 * `${name}` 模板替换。
 *
 * [apply] 找不到的值替换成空串（用于标题这类展示文本，缺了不致命）；
 * [unresolved] 列出模板里引用了但 values 里没有的键——请求参数用它做前置校验，
 * 免得把空值悄悄发出去，最后只收到一个看不懂的 400。
 */
internal object Template {
    fun unresolved(template: String, values: Map<String, String>): List<String> {
        if (template.isBlank()) return emptyList()
        val marker = '$' + "{"
        val missing = mutableListOf<String>()
        var index = 0
        while (true) {
            val start = template.indexOf(marker, index)
            if (start < 0) break
            val end = template.indexOf('}', start)
            if (end < 0) break
            val key = template.substring(start + 2, end).trim()
            if (key.isNotEmpty() && !values.containsKey(key) && key !in missing) missing += key
            index = end + 1
        }
        return missing
    }

    /** `${item.x}` 匹配（含内嵌在字符串中间的情况）。 */
    val ITEM_MARKER = Regex("\\$\\{item((?:\\.[^}]*)?)\\}")

    fun apply(template: String, values: Map<String, String>): String {
        val marker = '$' + "{"
        if (!template.contains(marker)) return template
        val builder = StringBuilder(template.length)
        var index = 0
        while (index < template.length) {
            val start = template.indexOf(marker, index)
            if (start < 0) {
                builder.append(template, index, template.length)
                break
            }
            builder.append(template, index, start)
            val end = template.indexOf('}', start)
            if (end < 0) {
                builder.append(template, start, template.length)
                break
            }
            val key = template.substring(start + 2, end).trim()
            builder.append(values[key].orEmpty())
            index = end + 1
        }
        return builder.toString()
    }
}

/**
 * 卡片文本清洗。接口返回的字符串有三种常见污染，都必须在这里处理掉：
 * - 搜索结果标题带 `<em class="keyword">` 高亮标签；
 * - 封面是协议相对写法 `//i0.hdslb.com/...`，不补协议下载不了；
 * - `&amp;` / `&quot;` 之类的转义实体会原样显示给用户。
 */
internal object CardText {
    private val TAG = Regex("<[^>]{1,200}>")

    fun clean(value: String): String {
        if (value.isEmpty()) return value
        var text = value
        if (text.startsWith("//")) text = "https:$text"
        // 先解实体再剥标签：&lt;em&gt; 解完才该被当标签处理；&amp; 放最后，避免二次解码。
        if ('&' in text) {
            text = text.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
        }
        if ('<' in text && '>' in text) text = text.replace(TAG, "")
        return text.trim()
    }
}
