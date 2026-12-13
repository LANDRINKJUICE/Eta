package io.github.mangi.eta.agent.site

import org.json.JSONArray
import org.json.JSONObject

/**
 * 站点定义的**规范**：字段表、版本、错误码。
 *
 * 这是唯一的"字段真相来源"——`site_schema` 工具直接返回这里的数据，
 * 不再让文档和实现各写一份（那样必然漂移，已经吃过亏）。
 * 加字段时只改这里 + 解析器，工具输出自动同步。
 *
 * 错误码同理：[ERROR_FIXES] 是"哪些 code 有文档"的唯一真相来源：
 * `site_schema` 的 error_fixes 与 [errorFix] 都从这里取，不再各写一份。
 * 引擎抛得出的每个 code 都要在这里有条目，单测用 [documentedErrorCodes] 把关。
 */
internal object SiteSpec {
    const val VERSION = 1

    /**
     * 引擎构建标记：每次改动站点引擎就 +1。
     *
     * 用来区分"代码没修好"和"手机装的还是旧包"——这两种情况以前分不清，
     * 导致同一个问题反复排查。site_schema 会返回它。
     */
    const val ENGINE = "site-2026-12-10.21"

    /** 搜图搜索页的非 2xx 码是拼出来的：`IMAGE_SEARCH_HTTP_` + 状态码，所以只能按前缀回退到模板码。 */
    private const val IMAGE_SEARCH_HTTP_PREFIX = "IMAGE_SEARCH_HTTP_"
    private const val IMAGE_SEARCH_HTTP_TEMPLATE = "IMAGE_SEARCH_HTTP_STATUS"

    fun fields(): JSONObject = JSONObject()
        .put("site", rows(
            row("eta_site", "int", true, "固定写 1；不是 1 导入直接失败"),
            row("id", "string", true, "小写字母开头，只能小写字母/数字/短横线，2–40 位"),
            row("name", "string", true, "显示名，不能为空"),
            row(
                "domains", "string[]", true,
                "主域数组，不能为空，每项形如 example.com（子域自动算同一个站点）；" +
                    "request.path 缺省时用 domains[0] 拼地址",
            ),
            row(
                "login", "object", false,
                "{url, cookie}：url 必须是 https（不写默认 https://<domains[0]>/）；" +
                    "cookie 是登录后才有的 cookie 名，留空=任意非空 cookie 即算已登录",
            ),
            row(
                "http", "object", false,
                "{referer}：请求要带的来源页，不写默认 https://<domains[0]>/；" +
                    "直连请求与卡片图片下载都会带（过防盗链）",
            ),
            row(
                "secrets", "object", false,
                "账号/密钥：导入时从定义里抽走单独存文件，永不导出、不进模型上下文；" +
                    "模板里用 \${secret.x} 引用，也可用 site_set_secret 设置",
            ),
            row(
                "auth", "object", false,
                "站点级登录步骤（字段同 step，见 auth 组）：调用任何操作前先跑一次并把 outputs 缓存；" +
                    "请求返回 401/403 会自动重登一次",
            ),
            row(
                "operations", "object[]", false,
                "能力列表，每个变成一个工具；不写也能导入，但模型没有可调用的站点工具（只剩登录态）",
            ),
        ))
        .put("operation", rows(
            row("name", "string", true, "小写字母开头，2–32 位小写字母/数字/下划线；工具名是 site_<id>_<name>"),
            row("title", "string", false, "默认等于 name"),
            row("description", "string", false, "给模型看的说明；不写时回退到 title"),
            row("writes", "bool", false, "标记写操作"),
            row(
                "parameters", "object", false,
                "JSON Schema，调用时真的校验 required/type/enum/minimum/maximum/minLength/maxLength" +
                    "（见 parameters 组）；default 会先填上再被实参覆盖",
            ),
            row("request", "object", false, "单请求配置（见 request 组）；mode=action 时页面动作写在 request.steps"),
            row(
                "steps", "object[]", false,
                "多步流程（推荐写这里；取法优先级 operation.steps > request.flow > request.steps）；" +
                    "mode=action 时不认它",
            ),
            row(
                "extract", "string", false,
                "JSON 路径：\$.a.b、\$.a[*]、\$.a[0:20]、\$.a.length；会先套模板（可写 \$.data.list[0:\${p.limit}]）；" +
                    "逗号可多取（多取时路径里不能带 [ ]）。正式位置在 operation，写在 request 里也认（operation 优先）",
            ),
            row(
                "card", "object", false,
                "卡片渲染（正式位置在 operation，写在 request 里也认）：" +
                    "{kind: list|gallery（默认 list；gallery 只出图、其余只出文字，写错不报错但会退化成文字）, " +
                    "title, subtitle, item:{title, subtitle, meta, link, image}（item 没有 link 时条目点不动，" +
                    "site_add/site_update 会在 warnings 里提示 SITE_CARD_LINK_MISSING）, " +
                    "image_rewrite:[{from: 正则, to: 替换}]（按顺序替换，正则无效只记日志）, " +
                    "image_budget_mb / image_max_bytes / image_timeout_ms / image_wall_clock_ms / image_concurrency 调下载策略}",
            ),
            row(
                "model_text", "string", false,
                "摘要文本（正式位置在 operation，写在 request 里也认）：可用 \${count}、\${status}、" +
                    "\${p.x}、\${v.x} 与内嵌 \$.路径（相对 extract 之后的结果，不是原始响应）；没有 \${item.x}",
            ),
            row(
                "pagination", "object", false,
                "自动翻页（正式位置在 operation，写在 request 里也认；空对象等于没配）：" +
                    "{param, start, max_pages(1–20，默认 5), until}；param 必须真的出现在 url/query/body 里，" +
                    "否则每页请求同一份数据、只取第 1 页并在 pagination_stop 说明；与 html 互斥",
            ),
            row(
                "html", "object", false,
                "HTML 提取（正式位置在 operation，写在 request 里也认）：" +
                    "{items: 条目取法, fields: {名: 取法}, resolve_links}；" +
                    "取法默认是 CSS 选择器（字段可带 @属性 后缀，如 .titleline a@href；items 不能带），" +
                    "值以 re: 开头或同时含 ( 和 ) 才按正则（第 1 个捕获组=一条记录/字段值）；" +
                    "配了就不按 JSON 解析；成功时 html_notes.mode 会写明每项实际走的是 selector 还是 regex；" +
                    "与 pagination、result_format=text 互斥",
            ),
            row(
                "result_format", "string", false,
                "json（默认）| text：text 不做 JsonPath、正文直出。正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "output", "string", false,
                "card（默认）| text | links：结果怎么给模型。正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "tool_name", "string", false,
                "覆盖工具名（默认 site_<站点>_<操作>），必须匹配 ^[a-z][a-z0-9_]{2,40}$ 且全站唯一。" +
                    "正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "capability", "string", false,
                "接管一个内置能力，取值只有 web_search / fetch_url / search_images（写别的值报 SITE_CAPABILITY_INVALID）。" +
                    "声明后这个操作的工具名直接就是能力名，不能再写 tool_name（两者互斥）；" +
                    "同一个能力全系统只能有一个声明者，第二个报 SITE_CAPABILITY_CONFLICT；" +
                    "有声明者时内置实现被遮蔽，没有声明者时照常走内置实现",
            ),
        ))
        .put("request", rows(
            row("mode", "string", false, "http | page | action | external，默认 http；写别的值导入就失败"),
            row("method", "string", false, "GET/POST/PUT/PATCH/DELETE；其它值发请求时报 INVALID_ARGUMENT"),
            row(
                "url", "string", false,
                "完整地址，可用 \${p.x} 与 RESTful 的 {id}；mode=action、external 或有 flow 时可以不写",
            ),
            row(
                "path", "string", false,
                "url 为空时拼 https://<domains[0]>/path（开头没有 / 会自动补）；" +
                    "mode=action、external 或有 flow 时不需要；" +
                    "注意模板里裸 \${path} 是引擎派生的 URL 路径，参数请写 \${p.path}",
            ),
            row(
                "page", "string", false,
                "mode=page 时从哪个页面发请求（必须是 https，否则 INVALID_PAGE）；不写回退 login.url。" +
                    "mode=action 时会自动先打开它；token_source 走页面 JS 时也用它",
            ),
            row("query", "object", false, "查询参数，值支持模板；步骤自己写了 query 就不继承这一份"),
            row(
                "headers", "object", false,
                "值支持 \${p.x} / \${secret.x} / \${v.x}；重定向到别的域名时，" +
                    "Authorization/Cookie/含 token|secret|key 的头会被丢掉",
            ),
            row("body", "object|string", false, "body_format=json 时为对象；写成 JSON null 会被当成没写"),
            row(
                "body_format", "string", false,
                "json（默认）| form（转成 a=1&b=2，Content-Type 自动换）| multipart（必须配 upload，否则导入失败）",
            ),
            row("content_type", "string", false, "默认 application/json；form 与 multipart 时由引擎接管"),
            row("sign", "string", false, "内置签名器名，或 page:<JS 表达式>（page 模式才有效）"),
            row("sign_source", "string", false, "旧式签名源模板"),
            row("sign_target", "string", false, "query:名 或 header:名；签名算出来但没写这里会报 SIGN_FAILED"),
            row(
                "sign_secret", "string", false,
                "hmac_* 的密钥；建议放站点顶层 secrets 并在 sign_inputs 里写 \${secret.x}，" +
                    "写在这里会明文进定义文件（site_read 只回 sign_secret_configured，不回值）",
            ),
            row("sign_expr", "string", false, "签名表达式，优先于 sign；支持 md5/sha/hmac 等与 + 嵌套"),
            row("sign_inputs", "object", false, "表达式额外变量，可引用 \${secret.x}；引用了没有值的密钥会报 SIGN_FAILED"),
            row(
                "sign_options", "object", false,
                "{nonce_length: 6–128，默认 16；ts_unit: 写 ms 时 \${ts} 用毫秒时间戳，默认秒}",
            ),
            row(
                "token_source", "string", false,
                "secret:名字（推荐，零 JS、不碰浏览器）或页面 JS 表达式（依赖浏览器，失败原因写在 token_missing/token_note）",
            ),
            row("token_header", "string", false, "默认 Authorization"),
            row("token_prefix", "string", false, "例如 'token ' 或 'Bearer '（注意末尾空格）"),
            row(
                "command", "string", false,
                "mode=external 要执行的命令：在 Linux 环境（容器 rootfs，cwd /workspace）里跑，" +
                    "stdout 当 JSON 喂给后续 extract / card / output；值支持模板；退出码 0 才算成功；" +
                    "超时默认 30 秒、上限 120 秒（timeout_ms）；stdout 超过 2MB 会被截断（截断后不是合法 JSON 会报 SITE_NOT_JSON）；" +
                    "mode=external 时必填（缺了导入就失败），其它模式不用",
            ),
            row("expected_status", "int[]", false, "期望状态码，如 [200,201]；不符报 SITE_STATUS_UNEXPECTED（单请求也生效）"),
            row(
                "successCriteria", "object", false,
                "成功判据（别名 success_criteria）；不通过报 SITE_ASSERT_FAILED（单请求也生效）",
            ),
            row("flow", "object[]", false, "多步流程（等价 operation.steps；mode=action 时不认）"),
            row("steps", "object[]", false, "mode=action 时的页面动作（见 action_step 组）；其它模式下等价 flow"),
            row(
                "outputs", "object", false,
                "{变量名: \$.路径}，别名 capture；单请求也能捕获，写进 \${v.名字}，" +
                    "但只能给 model_text/card 用（请求已经发出去了）；只有 auth 的 outputs 会持久化",
            ),
            row(
                "result_format", "string", false,
                "json（默认）| text：text 不做 JsonPath，正文直出（抓网页/纯文本接口）。" +
                    "正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "output", "string", false,
                "card（默认）| text | links：结果怎么给模型。正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "tool_name", "string", false,
                "覆盖工具名，默认 site_<站点>_<操作>。正式位置在 request，写在 operation 级也认（request 优先）",
            ),
            row(
                "retry", "int", false,
                "失败重试次数 0–5，默认 1（只重试 WEB_TIMEOUT/WEB_NETWORK_ERROR）；" +
                    "逐步可覆盖；page 模式、upload 与 external 不重试",
            ),
            row(
                "timeout_ms", "long", false,
                "单次请求超时毫秒 0–120000，0=默认 30 秒；逐步可覆盖；" +
                    "page 模式不生效（页面内固定 20 秒）；external 模式作为命令超时",
            ),
            row(
                "if", "string", false,
                "条件为假时跳过；支持 ==、!=、前置 !、非空即真（空串/false/0/null/{}/[] 都算假）。" +
                    "单请求跳过报 SITE_SKIPPED，flow 里跳过记进 trace",
            ),
            row(
                "foreach", "string", false,
                "逐个执行本步。`\$.路径` 取上一步响应（只能写在 flow 里）；`arg:名字` 取调用参数里的 JSON 数组（单请求也能用）。" +
                    "元素用 \${it.字段} 引用，另可用 \${it_index} / \${it_count}",
            ),
            row("as", "string", false, "foreach 元素前缀，默认 it；必须匹配 ^[a-z][a-z0-9_]{0,15}$"),
            row(
                "capture_headers", "object", false,
                "{变量名: 响应头名}，如 {\"csrf\":\"x-csrf-token\"}；变量名必须 ^[a-z][a-z0-9_]{0,15}$，" +
                    "头名不分大小写，可取任意响应头；page 模式拿不到响应头，会在 capture_headers_missing 里注明",
            ),
            row(
                "html", "object", false,
                "与 operation 级同名：正式位置在 operation（见 operation.html），写在这里也认（operation 优先）",
            ),
            row(
                "rate_limit_rpm", "int", false,
                "同一站点所有操作共用的限速（每分钟请求数，0–600）；超限等待并返回 rate_limit.waited_ms。" +
                    "试跑与正式调用共用同一个窗口",
            ),
            row(
                "upload", "object", false,
                "multipart 上传：{fields: {名: 值(支持模板)}, files: {字段名: \"arg:参数名\"}}，需配 body_format=multipart；" +
                    "只支持 mode=http；fields 与 files 不能同时为空；files 的值必须以 arg: 开头",
            ),
            row("extract", "string", false, "与 operation 级同名：正式位置在 operation，写在这里也认（operation 优先）"),
            row("card", "object", false, "与 operation 级同名：正式位置在 operation，写在这里也认（operation 优先）"),
            row("model_text", "string", false, "与 operation 级同名：正式位置在 operation，写在这里也认（operation 优先）"),
            row("pagination", "object", false, "与 operation 级同名：正式位置在 operation，写在这里也认（operation 优先）"),
        ))
        .put("step", rows(
            row("id", "string", false, "步骤名，报错时用来定位（失败信息会写「第 N 步（id）」）"),
            row("request", "object", false, "该步的请求字段（可嵌一层，解析时拍平）"),
            row("method", "string", false, "覆盖整条 request 的动词"),
            row(
                "url", "string", false,
                "该步地址；flow 的每一步都必须有 url（解析时校验，写漏导入就失败），运行时才会回退到 request.url",
            ),
            row(
                "mode", "string", false,
                "这一步走 http、page 还是 external（flow 里可逐步切；不写继承 request.mode）；" +
                    "action 模式的 steps 是页面动作，不看这个字段",
            ),
            row("query", "object", false, "该步查询参数；写了就不继承 request.query（auth 步骤永远不继承）"),
            row("headers", "object", false, "该步请求头，与 request.headers 叠加（同名以步骤的为准）"),
            row("body", "object|string", false, "该步请求体；不写用 request.body"),
            row("body_format", "string", false, "覆盖 request.body_format"),
            row("content_type", "string", false, "覆盖 request.content_type"),
            row("sign_expr", "string", false, "覆盖 request.sign_expr（步骤里写了就按步骤的算）"),
            row("sign", "string", false, "覆盖 request.sign"),
            row("sign_source", "string", false, "覆盖 request.sign_source"),
            row("sign_target", "string", false, "覆盖 request.sign_target"),
            row("sign_secret", "string", false, "覆盖 request.sign_secret"),
            row("sign_inputs", "object", false, "覆盖 request.sign_inputs"),
            row("sign_options", "object", false, "覆盖 request.sign_options（nonce_length / ts_unit 按步生效）"),
            row(
                "command", "string", false,
                "该步 mode=external 时要执行的命令（值支持模板，超时用该步的 timeout_ms）；" +
                    "注意 flow 的每一步仍必须有 url（解析器要求，external 步骤实际不发请求）",
            ),
            row("outputs", "object", false, "从响应取变量，供后续步骤用 \${v.名字}（别名 capture）；取不到报 SITE_OUTPUTS_MISSING"),
            row("capture", "object", false, "outputs 的别名（等价）；两个都写时以 outputs 为准"),
            row("capture_headers", "object", false, "该步捕获响应头到变量；头名不分大小写"),
            row("expected_status", "int[]", false, "期望状态码，如 [200,201]；不符报 SITE_STATUS_UNEXPECTED"),
            row(
                "successCriteria", "object", false,
                "{status:[...], json:{'\$.path':{not_empty:true|equals:'x'}}}（别名 success_criteria）；不通过报 SITE_ASSERT_FAILED",
            ),
            row("success_criteria", "object", false, "successCriteria 的别名（等价）"),
            row("if", "string", false, "这一步为假就跳过（记进 trace）；flow 里每步都可能被跳过，全跳过报 SITE_FLOW_SKIPPED"),
            row(
                "foreach", "string", false,
                "这一步按数组逐个执行（\$.路径 取上一步响应 / arg:名字 取调用参数），各次结果合并成一个数组",
            ),
            row("as", "string", false, "foreach 元素前缀，默认 it"),
            row("retry", "int", false, "该步重试次数，覆盖 request.retry"),
            row("timeout_ms", "long", false, "该步超时，覆盖 request.timeout_ms（直连 http 与 external 生效；page 模式不生效）"),
            row("upload", "object", false, "该步的 multipart 上传配置；只支持 mode=http"),
            row(
                "（operation 级字段）", "—", false,
                "html / extract / card / model_text / pagination / result_format / output / tool_name " +
                    "只在 operation 或 request 级生效，写在步骤里不生效也不报错；" +
                    "expected_status 与 successCriteria 写在 request 里对单请求同样生效",
            ),
        ))
        .put("action_step", rows(
            row(
                "do", "string", true,
                "动作名（必填，缺了报 SITE_STEP_INVALID；写错报 INVALID_ACTION）。可用：" +
                    "navigate / click / type / wait_for_selector / get_text / get_readable / find_elements / " +
                    "scroll / screenshot / get_page_info / go_back / go_forward / reload " +
                    "（read 不是合法动作）；site_fetch / site_eval 也能写，但站点里取数用 mode=page、取 token 用 token_source",
            ),
            row(
                "selector", "string", false,
                "CSS 选择器：click/type 必填其一（selector 或坐标），wait_for_selector 必填，" +
                    "get_text / find_elements / scroll 可省略（省略时读整页/滚整页）",
            ),
            row(
                "coordinate_x / coordinate_y", "int", false,
                "坐标点击，必须成对且为整数；站点 action 步骤里当前不可用" +
                    "（步骤的值会先被模板化成字符串，浏览器要求整数坐标 → INVALID_ARGUMENT），请改用 selector",
            ),
            row("text", "string", false, "type 要输入的文本（必填，缺了 INVALID_ARGUMENT）"),
            row("submit", "bool", false, "type 的可选项：true 时输入后提交表单（没有表单就发回车）；默认 false"),
            row(
                "url", "string", false,
                "navigate 的目标地址（必填）；request.page 存在且没有显式 navigate 时，引擎会自动先打开它",
            ),
            row("timeout_ms", "long", false, "navigate（500–25000，默认 25000）、wait_for_selector（500–30000，默认 5000）"),
            row("max_chars / offset", "int", false, "get_text / get_readable 的读取窗口：max_chars 256–12000（默认 8000），offset 0–200000"),
            row("direction / amount", "string/int", false, "scroll：direction 只能是 up 或 down（默认 down），amount 1–5000（默认 600）"),
            row("read_image", "bool", false, "screenshot：是否把图片一起带回来，默认 true"),
            row(
                "page_url / request_url / expression", "string", false,
                "只有 do=site_fetch / site_eval 才用：site_fetch 要 page_url(https) + request_url；" +
                    "site_eval 要 page_url(https) + expression",
            ),
            row(
                "（模板）", "—", false,
                "每一步的每个字段值都会先套模板（\${p.x} / \${secret.x} / \${v.x}），" +
                    "所以 selector / url / text 里能引用参数；值一律按字符串处理",
            ),
            row(
                "（读取结果）", "—", false,
                "只有 get_text / get_readable 的正文会进 data / preview（最多 6000 / 2000 字），" +
                    "其它动作只在 steps 里记一条 ok；任何一步失败就停下并带 failed_step",
            ),
        ))
        .put("auth", rows(
            row("mode", "string", false, "登录步骤走 http（默认）还是 page（登录页要跑 JS 才能过验证时用）"),
            row("method", "string", false, "登录请求动词，默认 GET"),
            row("url", "string", false, "登录接口地址；账号密码用 \${secret.x} 引用"),
            row("query", "object", false, "登录步骤不继承 operation 的 query，要带参数就写在这里"),
            row("headers", "object", false, "登录请求头，值支持模板"),
            row("body", "object|string", false, "登录请求体，字段名要和站点登录接口一致"),
            row("outputs", "object", false, "登录成功后要缓存的变量（别名 capture），之后用 \${v.名字} 引用；会持久化到站点会话"),
            row(
                "ttl_minutes", "long", false,
                "登录态缓存多久（分钟）；0 或不写=一直用缓存，直到请求返回 401/403 才清掉重登",
            ),
            row("expected_status", "int[]", false, "登录步骤的期望状态码；不符报 SITE_AUTH_FAILED"),
            row("successCriteria", "object", false, "登录步骤的断言（别名 success_criteria）；不通过报 SITE_AUTH_FAILED"),
        ))
        .put("parameters", rows(
            row("type", "string", false, "顶层固定 object；properties.<名>.type 可选 string/integer/number/boolean，调用时真的校验"),
            row("properties", "object", false, "参数表：每个参数可写 type / default / enum / minimum / maximum / minLength / maxLength / description"),
            row("required", "string[]", false, "必填参数名；既没传也没有 default 才算缺，报 SITE_ARGS_INVALID"),
            row("default", "any", false, "默认值：先填上再被实参覆盖；显式传 null 不会把默认值抹掉"),
            row("enum", "any[]", false, "只能取其中之一（按字符串比较），不符报 SITE_ARGS_INVALID"),
            row("minimum / maximum", "number", false, "数值范围（integer/number 生效）"),
            row("minLength / maxLength", "int", false, "字符串长度（按字符数，type=string 生效）"),
            row("description", "string", false, "给模型看的参数说明"),
            row("additionalProperties", "bool", false, "引擎不拦未声明的参数（只提示），写什么都一样"),
        ))
        .put("value_syntax", rows(
            row("\$.路径（整串）", "string", false, "整串就是一个路径时直接按 JsonPath 取值，不做文本处理（数字/布尔原样）；相对当前条目（card.item）或 extract 之后的结果（model_text）"),
            row("\$.路径（内嵌）", "string", false, "可嵌在文本里，如「热度 \$.hot_value」「排名 \$.position · 标签 \$.label」；路径里不能有空格"),
            row("\${item.字段}", "string", false, "等价于 \$.字段，可嵌在字符串中间（如 \${item.pic}@1280w.webp）；只在 card.item 与 output=links 里；model_text 里会对着整批结果取，通常取不到"),
            row("\${i}", "int", false, "当前条目下标（0 起）；只在 card.item 与 output=links 里"),
            row("\${item}", "string", false, "整条元素的字符串形式；只在 card.item 与 output=links 里"),
            row("\${count}", "int", false, "条目数（extract 是数组时是长度，否则 1）；只在 model_text 里"),
            row("\${status}", "int", false, "HTTP 状态码；只在 model_text 里（mode=action 恒为 ok）"),
            row("\${p.x} / \${secret.x} / \${v.x}", "string", false, "调用参数 / 密钥 / 捕获与派生；裸名 \${x} 也认，但会被同名派生量顶掉，参数请写 \${p.x}"),
            row("派生量", "string", false, "每步自动提供：ts(秒)、ts_ms、nonce、uuid、method、path(仅 URL 路径)、origin、host、query_string、body；裸名与 \${v.名字} 都可用"),
            row("card.title / card.subtitle", "string", false, "只能引用参数/密钥/捕获/派生量，没有 count / status / i / item；card.item 的值会过一遍清洗（剥 HTML 标签、解实体、// 开头补 https）"),
        ))

    /**
     * code → 修复建议。模型看的，也是"哪些 code 有文档"的唯一真相来源：
     * hintFor 与 site_schema 都从这里取，不再各写一份。
     *
     * 每条写清「为什么会这样」+「改哪里」。浏览器透传码每条都有条目（单测逐个查），
     * 但说明可以共用一套写法。
     *
     * mode=external 的失败码由 SiteExternalRunner 给出（`result.failureCode`），
     * 改动那边时要同步这里。
     *
     * IMAGE_* 是搜图工具（ImageSearchTools）的码，不属于站点引擎，但模型只有这一处能查到修复建议，
     * 所以一起登记：漏一条，模型对那个码就只能瞎猜。
     */
    private val ERROR_FIXES: Map<String, String> = mapOf(
        // ---- 站点层 ----
        "SITE_INTERNAL_ERROR" to "引擎没预料到的异常（不是定义写错）：先重试一次；仍复现就把 message 里的异常类名和 engine 版本报给用户，别改定义",
        "SITE_SKIPPED" to "单请求的 if 条件不成立，本次没发请求（不是故障）：要发请求就改 if 表达式或去掉 if",
        "SITE_DRY_RUN_FAILED" to "dry_run 拼第 N 步时抛了非站点异常（多半是定义里的值类型不对）：看 message 指出的字段；真跑一次会给出更具体的 code",
        "SITE_FLOW_SKIPPED" to "flow 的每一步都被 if 跳过，一条都没执行：检查每步的 if 和它依赖的 v.x / token 是否已拿到",
        "SITE_FLOW_EMPTY" to "flow/steps 里没有可用步骤：每一步都必须是对象；空的数组现在按没声明处理",
        "SITE_OUTPUTS_INVALID" to "要按 outputs 取值，但这一步的响应不是 JSON（登录页/风控页/HTML）：先确认登录态，或给这一步配 html 提取、改 result_format=text",
        "SITE_OUTPUTS_MISSING" to "outputs 的路径在这一步响应里取不到值：先用 site_test 看真实结构，再改 outputs（别名 capture）里的 \$.路径",
        "SITE_HTTP_ERROR" to "站点返回非 2xx 且不是 401/403/404/429：看 http_status 与 body_preview，接口多半改版或被拦；用 site_test 确认请求没拼错",
        "SITE_REQUEST_FAILED" to "请求层抛了引擎不认识的异常（或重试用尽后的兜底）：看 message 里的原因；确认 url/method 合法、参数与文件类型没写错",
        "SITE_ARGS_MISSING" to "模板引用了没有值的参数/密钥/上一步变量：按提示补 parameters 与实参、用 site_set_secret 补 secret.x、检查前面步骤的 outputs",
        "SITE_ARGS_INVALID" to "参数没通过 parameters 校验（required/type/enum/minimum/maximum/minLength/maxLength）：按 message 改实参，或放宽定义里的约束",
        "SITE_DISABLED" to "这个站点在「设置 → 工具 → 站点」里被关掉了：让用户打开开关，或调 site_set_enabled(id, true)",
        "SITE_NOT_FOUND" to "站点返回 404：接口路径变了，检查 request.url / request.path；先用 site_test 确认拼出来的地址",
        "SITE_LOGIN_REQUIRED" to "站点返回 401：没带上登录态——让用户到站点页登录一次，或检查 auth / token_source / headers 里的 Authorization",
        "SITE_FORBIDDEN" to "站点返回 403：登录态过期、缺 Referer/UA 或被风控；先看 site_list 的 logged_in，再用 site_test 对比请求头",
        "SITE_RATE_LIMITED" to "站点限流（HTTP 429 或 body 里 code=429）：等一会儿再试，或把 request.rate_limit_rpm 调小",
        "SITE_API_ERROR" to "HTTP 200 但 body 里的 code ≥ 400：站点返回了业务错误，看 api_code 与 message 改参数，或确认密钥/登录态",
        "SITE_CAPTCHA" to "返回的是验证/风控页而不是数据：别重试，调 present_to_user 让用户过验证后再调一次",
        "SITE_NOT_JSON" to "2xx 但响应不是 JSON（登录页/风控页/接口改版）：先确认登录态；要抓 HTML 就配 html 提取或 result_format=text",
        "SITE_EMPTY_BODY" to "站点返回了空内容：稍后重试或换接口；确认不是 method/参数让站点什么都不返回",
        "SITE_EXTRACT_MISSING" to "按 extract 的路径在响应里取不到字段：接口结构可能变了，用 site_test 看 preview 再改 extract（注意 extract 会先套模板）",
        "SITE_TOKEN_MISSING" to "定义里用了 \${token} 或 \${v.token} 但没取到值：检查 token_source（secret:名字 或页面 JS 表达式）与 auth.outputs，或直接在 headers 里写 \${secret.x}",
        "SITE_AUTH_FAILED" to "auth 登录步骤失败：看 message 里登录请求的原始错误，检查 auth 的 url / body 字段名与 secrets 里的账号密码",
        "SITE_ASSERT_FAILED" to "successCriteria 没通过（状态码或 \$.路径 的 not_empty/equals）：多半接口返回了错误结构，先用 site_test 看实际返回再改断言",
        "SITE_STATUS_UNEXPECTED" to "状态码不在 expected_status 里：接口改版或被拦；按 message 里的实际状态码与返回片段改 expected_status 或换接口",
        "SITE_URL_PLACEHOLDER" to "URL 里还有没替换的 {xxx}：把对应参数写进 parameters 并传值，或改用 \${p.名字} 的模板写法",
        "SITE_STEP_MISSING" to "mode=action 但 request.steps 是空的：在 request.steps 里写页面动作（每步要有 do）",
        "SITE_STEP_INVALID" to "action 步骤缺 do：每一步都要写 do（click / type / wait_for_selector / get_text / get_readable 等）",
        "SITE_STEP_FAILED" to "action 的某一步失败：看 failed_step 是第几步、step_code 是什么；选择器可能变了，或页面还没加载完（前面加一步 wait_for_selector）",
        // ---- capability ----
        "SITE_CAPABILITY_CONFLICT" to "同一个 capability 已经有声明者了（message 里写了 capability 名和已存在的站点/操作）：一个能力全系统只能有一个来源——要换来源就先删掉或改掉已存在的那份声明（site_list 找到它，site_remove 删除，或 site_update 去掉它的 capability）",
        // ---- 网页搜索 / 读取（内置、DeepSeek、自定义接口都会抛） ----
        "SEARCH_AUTH_REQUIRED" to "搜索后端没配密钥：到「联网能力 → 搜索」填 API Key，或用内置 DuckDuckGo",
        "SEARCH_AUTH_FAILED" to "搜索后端鉴权失败（401/403）：密钥错、过期或余额不足；换一把或换后端",
        "SEARCH_INSUFFICIENT_BALANCE" to "搜索后端余额不足：充值或换到内置/其它后端",
        "SEARCH_INVALID_REQUEST" to "搜索请求被后端拒绝（参数或路径不对）：照 message 里的字段改，别重试同一组参数",
        "SEARCH_CONFIG_INCOMPLETE" to "自定义搜索接口没填地址：先 action=set 配一份再切过去",
        "SEARCH_PARSE_FAILED" to "搜索响应解不开：resultsPath 与实际结构对不上，或后端返回的是验证页；用 status 看配置、用测试连接看原始响应",
        "SEARCH_CHALLENGE" to "搜索被要求人机验证：换关键词或换后端，别反复重试",
        "SEARCH_RATE_LIMITED" to "搜索被限流（429）：降频或换后端",
        "SEARCH_ENCODING_ERROR" to "搜索响应编码解不开：后端返回了非文本内容，检查接口地址",
        "SEARCH_RESPONSE_TOO_LARGE" to "搜索响应过大被截断：把 count 调小，或让接口只返回需要的字段",
        "WEB_AUTH_REQUIRED" to "读取接口没配密钥：到「联网能力 → 网页读取」填 API Key",
        "WEB_ACCESS_DENIED" to "读取被拒绝（401/403）：没登录、登录过期或站点风控；需要登录态的站点用站点接管",
        "WEB_NOT_FOUND" to "目标地址 404：核对 URL；站点接管时检查 request.url 与参数替换",
        "WEB_RATE_LIMITED" to "读取被限流（429）：降频或换接口",
        "WEB_HTTP_ERROR" to "读取返回非 2xx：看 http_status 与 message 里的状态码说明",
        "WEB_CONFIG_INCOMPLETE" to "自定义读取接口没填地址：先 action=set 配一份再切过去",
        "WEB_DOCUMENT_EXPIRED" to "document_id 不属于本次运行或已过期：重新用 url 读一次",
        "WEB_DECODE_LIMIT" to "响应解码超出上限：换接口或减少 max_chars",
        "WEB_INSUFFICIENT_BALANCE" to "读取后端余额不足：充值或换后端",
        "UNSUPPORTED_CONTENT_TYPE" to "响应类型不支持（不是文本/HTML/JSON）：该地址不是网页正文，换接口或改用 browser_use",
        "UNSUPPORTED_CHARSET" to "响应字符集不支持：换接口或让目标站返回 UTF-8",
        "BINARY_CONTENT" to "响应是二进制：这个地址不是网页，改用 read_image 或换个地址",
        "WEB_PARSE_FAILED" to "响应解析失败：content_field 与实际 JSON 结构对不上，或返回的不是 JSON；用测试连接看原始响应",
        "INVALID_CONTENT_OFFSET" to "offset_chars 不合法（落在代理项对中间或超出正文）：用返回值里的 next_offset_chars",
        "INVALID_CONTENT_RANGE" to "分页范围不合法：offset_chars 与 max_chars 要落在正文长度内，用返回值里的 next_offset_chars",
        "WEB_CONFIG_INVALID" to "自定义接口配置不对：看 message 里点名的字段与实际值；url 必须 http(s)，method 只能 GET/POST，请求头每行 Key: Value，字段名不能带空格或 [n]",
        "WEB_CONFIG_READ_FAILED" to "读取网页工具配置或密钥失败：message 说明原因，配置没有被改动",
        "WEB_CONFIG_UNWRITABLE" to "配置写盘失败：配置与密钥的落盘顺序是先配置后密钥，可能出现配置已写而密钥没写；按 message 再 set 一次补齐（带同一个 endpoint_id）",
        "WEB_CONFIG_TOOL_UNAVAILABLE" to "配置工具本身没能加载（初始化失败）；这是应用内部问题，重开应用后仍失败就反馈日志，不是你的参数写错",
        "WEB_CONFIG_FAILED" to "配置工具意外失败：看 message 与 stage 定位是读、校验还是写",
        "IMAGE_CONFIG_INCOMPLETE" to "自定义搜图接口没填 url：用 search_images_config action=set 填接口地址",
        "IMAGE_CONFIG_INVALID" to "自定义搜图配置无效：看 message 里点名的 resultsPath / 字段名与实际响应键名，改完再试",
        "IMAGE_BACKEND_UNSUPPORTED" to "搜图没有 DeepSeek 协议：把 imageBackend 改成 BUILTIN 或 CUSTOM",
        "IMAGE_SEARCH_FAILED" to "搜图请求失败：先用 stage 定位——request=请求没发出去或返回非 2xx，parse=响应解不开或不是预期结构；内层若给了更具体的码（WEB_TIMEOUT / WEB_NETWORK_ERROR / IMAGE_SEARCH_HTTP_<状态码>）会直接顶上来，按那个码改。内置后端 403/429 多为限流或风控，稍后重试或换关键词，别改配置。搜到 0 条不走这个码（那是 ok=true + reason=EMPTY）",
        "IMAGE_DOWNLOAD_FAILED" to "搜图解析到了图片地址，但 stage=download 时一张都没下载成功：图床多半有防盗链或地址已过期——先确认这些地址能在浏览器里直接打开；自定义接口就补 http.referer，别重试同一批地址。搜到 0 条不是这个码：那是 ok=true + reason=EMPTY",
        IMAGE_SEARCH_HTTP_TEMPLATE to "搜图把请求打到了搜索页，对方返回非 2xx：这是动态码 IMAGE_SEARCH_HTTP_<状态码>，状态码同时写在 http_status 与 message 里。403/429 多为限流或风控（稍后重试或换网络），401 看是否需要登录态；这是对方站点的问题，改自己的接口配置没用",
        "CAPABILITY_ARGUMENT_INVALID" to "能力工具参数不对：capability 只能是 web_search / fetch_url / search_images；bind 还要 site 与 operation",
        "SITE_CAPABILITY_BUILTIN" to "这个能力当前由内置实现提供（已不再返回：现在会直接试跑当前后端）",
        "SITE_CAPABILITY_FAILED" to "能力接管/解除失败：看 message 里的实际原因（站点不存在、操作不存在、定义写回失败）",
        "SITE_CAPABILITY_UNSAFE" to "该站点没有本地定义文件，改写会把源码里的 sign_secret 写进存储；先在站点页保存一次定义再接管",
        "UNKNOWN_TOOL" to "工具名不在目录里：如果是站点操作，检查 tool_name 是否拼错，或该站点已被删除",
        // ---- 卡片体检（site_add / site_update 的 warnings，不拦导入）----
        "SITE_CARD_LINK_MISSING" to "card.item 没有 link：卡片条目点了没反应。补一个指向详情的字段，例如 \"link\": \"\${item.html_url}\"；确实是纯展示卡片可以不管",
        "SITE_CARD_IMAGE_MISSING" to "kind=gallery 但 card.item 没有 image：这张卡会退化成纯文字。补 \"image\": \"\${item.封面字段}\"，或把 kind 改回 list",
        "SITE_CAPABILITY_INVALID" to "capability 取值非法，或和 tool_name 同时写了：取值只能是 web_search / fetch_url / search_images，按 message 里的实际值改；声明了 capability 就不写 tool_name（工具名已由能力名决定），两个只能留一个",
        // ---- external ----
        "SITE_EXTERNAL_EMPTY_COMMAND" to "mode=external 但这一步没写 command（或只有空白）：在 request.command（flow 步骤就写在步骤里）写要执行的命令；导入时缺 command 会被直接拦下",
        "SITE_EXTERNAL_UNAVAILABLE" to "外部执行环境不可用（Linux 环境没装好/rootfs 未就绪/proot 缺失/进程起不来）：让用户到「终端 → Linux 环境」安装或重新初始化环境后重试；不是站点定义写错",
        "SITE_EXTERNAL_TIMEOUT" to "命令超过 timeout_ms（默认 30 秒，上限 120 秒）还没结束，已被终止：调大 request.timeout_ms，或让命令少拉点数据（加 --limit / --playlist-end 之类）",
        "SITE_EXTERNAL_NOT_FOUND" to "命令不存在（exit=127 或 stderr 里有 not found）：message 里点名了缺的是哪个命令；在「终端 → Linux 环境」里装上（uv pip install / npm i），或换一条不依赖它的命令",
        "SITE_EXTERNAL_FAILED" to "命令跑完了但失败（非 0 退出码）：看 message 里的 exit 与 stderr 片段，按上游工具的报错改参数；stdout 超过 2MB 被截断也会在这里说明",
        // ---- foreach ----
        "SITE_FOREACH_NO_FLOW" to "foreach 写的是 \$.路径 但当前不是 flow 步骤（没有上一步响应）：把它放进 steps 的第二步起，或改成 arg:名字 从调用参数取数组",
        "SITE_FOREACH_ARG_MISSING" to "foreach「arg:名字」要的参数没传：调用时把该参数作为 JSON 数组字符串传进来",
        "SITE_FOREACH_ARG_NOT_ARRAY" to "foreach「arg:名字」取到的参数不是 JSON 数组：把参数值写成 JSON 数组字符串（如 [\"1\",\"2\"]）",
        "SITE_FOREACH_NO_SOURCE" to "foreach 用 \$.路径 但没有上一步的响应（或上一步不是 JSON）：把这一步放在 flow 的第二步或之后，或改用 arg:名字",
        "SITE_FOREACH_NOT_FOUND" to "按 foreach 的 \$.路径 在上一步响应里没找到数组：用 site_test 看上一步的真实结构再改路径",
        "SITE_FOREACH_NOT_ARRAY" to "foreach 的 \$.路径 取到的不是数组：路径要指向数组本身（去掉末尾的 [0] 之类）",
        "SITE_FOREACH_EMPTY" to "foreach 取到的数组是空的，没有可执行的条目：确认上一步/参数确实有数据；这不是定义错误，别重试",
        // ---- html ----
        "SITE_HTML_BAD_REGEX" to "html.items 或 html.fields 里的正则用不了（语法错/为空/没有捕获组/回溯过深）：看 detail.field 与 detail.regex，第 1 个捕获组才是要取的值；写正则请加 re: 前缀（不带括号的正则只能靠它）",
        "SITE_HTML_BAD_SELECTOR" to "html.items 或 html.fields 里的 CSS 选择器用不了（语法错/值为空/items 带了 @属性 后缀）：看 detail.selector 与 detail.reason，按选择器改；要写正则请加 re: 前缀",
        "SITE_HTML_NO_ITEMS" to "html.items 没配或一条都没匹配到：看 detail.reason（items_not_configured=没配，items_not_matched=页面里没有）与 detail.mode（selector/regex），对照 detail.sample 放宽取法",
        "SITE_HTML_NO_FIELDS" to "html.fields 没配：每条记录都会是空对象，补上 {字段名: 选择器或 re:正则}",
        "SITE_HTML_CONFLICT" to "html 与 result_format=text 互斥：html 已经把页面拆成字段，text 会把整页当正文——去掉其中一个",
        "SITE_HTML_PAGINATION_UNSUPPORTED" to "html 提取不支持自动翻页（第二页会按 JSON 解析）：去掉 pagination，或在 flow 里用 foreach 逐页取",
        // ---- upload ----
        "SITE_UPLOAD_PAGE_UNSUPPORTED" to "multipart 上传只支持 mode=http：改回 mode=http，或在 mode=action 的页面动作里上传",
        "SITE_UPLOAD_ARG_MISSING" to "upload.files 里「arg:参数名」对应的参数没传：调用时传本地文件路径（Android 侧路径，不是 /workspace/...）",
        "SITE_UPLOAD_FILE_MISSING" to "upload.files 指向的文件不存在：确认路径是 App 能读到的本地文件（如 /data/local/tmp/eta/...），别写 Linux 侧映射路径",
        "SITE_UPLOAD_FILE_UNREADABLE" to "文件存在但读不出来（权限/被占用）：换个能读的文件路径，或让用户重新导出文件",
        "SITE_UPLOAD_EMPTY" to "multipart 请求体里既没有 fields 也没有 files：upload 至少要写一个文本字段或一个文件",
        "SITE_UPLOAD_BAD_FIELD" to "upload.fields / upload.files 的字段名为空或含换行：字段名必须是合法的表单名（不能有换行）",
        "SITE_UPLOAD_BAD_FILENAME" to "上传的文件名为空或含换行：换个不含换行的文件名",
        "SITE_UPLOAD_BAD_CONTENT_TYPE" to "文件 part 的 Content-Type 为空或含换行：引擎按扩展名推断，正常不会触发；触发就换文件名",
        // ---- 签名 ----
        "SIGN_EXPR_INVALID" to "sign_expr 语法或函数名错：可用函数见 manual 的【签名】（md5/sha1/sha256/hmac_*/base64/hex/upper/lower/urlencode/substr/replace），按 message 改表达式",
        "SIGN_FAILED" to "签名没算出来：检查 sign_expr 引用的变量、sign_inputs 引用的 \${secret.x}、sign_source 模板是否有值，以及 sign_target 是否写成 query:名 / header:名",
        "SIGN_SECRET_MISSING" to "hmac_* 签名要的密钥是空的：把密钥放进站点顶层 secrets 并用 sign_inputs 引用（推荐），或写 request.sign_secret（会明文进定义文件）",
        "SIGN_FN_NOT_FOUND" to "mode=page 的 sign=page:表达式 在页面里找不到签名函数：站点改版了，改用内置签名器/sign_expr，或换接口",
        "SIGNER_UNSUPPORTED" to "request.sign 写的算法名不认识：可用 md5/md5_upper/sha1/sha256/sha256_upper/hmac_sha256/hmac_sha1/hmac_md5，或写 page:<JS 表达式>",
        // ---- page / 浏览器 ----
        "PAGE_RESULT_INVALID" to "页面内请求返回的不是可读 JSON：页面可能被重定向到登录/风控页；先确认 request.page 能正常打开",
        "PAGE_FETCH_FAILED" to "页面里发的 fetch 被拒绝（网络/跨域/站点拦截）：确认 request.page 与 request.url 同源且已登录；不行就改 mode=http",
        "PAGE_FETCH_TIMEOUT" to "页面内请求超时（默认 20 秒）：确认页面能正常打开、接口没被挂住；慢接口改用 mode=http 并配 timeout_ms",
        "BROWSER_UNAVAILABLE" to "浏览器还没准备好（已等 4 秒）：先在 App 里打开一次浏览器再重试；这个站点要在页面里执行请求",
        "INVALID_PAGE" to "request.page 不是 https 地址：浏览器只接受 https；改成 https:// 开头（不写则回退 login.url）",
        "NO_PAGE" to "当前没有打开的网页：mode=page / action 需要页面；给 request.page 写一个能打开的 https 页面，或先 navigate",
        "NAVIGATION_TIMEOUT" to "打开 request.page 超时（默认 25 秒）：页面太慢或打不开；换更轻的页面，或改用 mode=http",
        "NAVIGATION_SUPERSEDED" to "这次导航被更新的操作顶掉了：并发调用同一个站点导致的，重试一次即可",
        "NETWORK_ERROR" to "页面加载失败（网络/证书）：检查网络后重试；站点本身不可达就换接口",
        "RENDERER_GONE" to "网页渲染进程退出了（页面太重或崩了）：重试一次；反复崩就换更轻的页面或改 mode=http",
        "SCRIPT_TIMEOUT" to "页面脚本 8 秒没返回：页面卡死或脚本太重；加一步 wait_for_selector 等页面就绪，或改 mode=http",
        "SCRIPT_FAILED" to "页面脚本执行失败：message 会说明是选择器无效、目标元素不可见/被遮挡/不可操作/不可输入；按提示改 selector 或先滚动/等待",
        "ACTION_TIMEOUT" to "点击/输入后页面加载超过 10 秒：多半是提交后跳转慢；前面加 wait_for_selector，或把这一步拆成等待+读取",
        "ELEMENT_NOT_FOUND" to "wait_for_selector 等的元素在超时内没出现：选择器写错或页面还没加载完；调大 timeout_ms 或换选择器",
        "HISTORY_UNAVAILABLE" to "go_back / go_forward 没有可用的浏览记录：当前页面就是第一页；改用 navigate 直接跳",
        "BROWSER_NOT_INITIALIZED" to "浏览器会话还没初始化：先在 App 里打开一次浏览器；站点操作里对应的失败码是 BROWSER_UNAVAILABLE",
        "BROWSER_SESSION_CLOSED" to "浏览器会话已关闭：重新打开浏览器页再试",
        "BROWSER_DATA_CLEARING" to "正在清除浏览器数据：等清除完成后再重试",
        "BROWSER_ERROR" to "浏览器操作抛了未预料的异常：看 message；多为页面状态异常，重试一次或重新打开页面",
        "INVALID_ACTION" to "do 写的是浏览器不认识的动作：可用 navigate/click/type/wait_for_selector/get_text/get_readable/find_elements/scroll/screenshot/get_page_info/go_back/go_forward/reload（read 不是合法动作）",
        "CANCELLED" to "操作被取消（用户打断、浏览器被接管或会话重置）：不是定义错误，重新调用一次",
        "USER_CONTROL_ACTIVE" to "用户正在接管浏览器：等用户离开浏览器页面后再重试",
        "MAIN_THREAD_CALL" to "浏览器操作被放在主线程调用了：这是引擎内部问题，不是定义写错；重试一次，仍复现就报给用户",
        "MAIN_THREAD_TIMEOUT" to "浏览器主线程 8 秒没响应：页面太重卡住了；重试或换更轻的页面",
        "PAGE_NOT_LOADED" to "取 token 的页面没加载起来：看 message 里的实际地址与 readyState；检查 request.page / login.url 能不能打开",
        "PAGE_HOST_MISMATCH" to "取 token 时页面被重定向到了别的域名（多半是登录/风控页）：先在浏览器里登录这个站点再试",
        // ---- 传输层 ----
        "WEB_TIMEOUT" to "请求超时（默认 30 秒，request.timeout_ms 可调）：调大 timeout_ms，或确认站点没把请求挂住",
        "WEB_NETWORK_ERROR" to "网络层失败（连不上/证书/网络授权）：检查网络后重试；站点不可达就换接口",
        "WEB_PROTOCOL_ERROR" to "服务器返回了无法处理的 HTTP 响应：接口异常或被中间设备改写；换接口或改 mode=page",
        "WEB_REDIRECT_LOOP" to "重定向形成了循环（同一地址反复跳）：站点登录态有问题，检查 auth / cookie，或直接请求最终地址",
        "WEB_REDIRECT_LIMIT" to "重定向超过 5 次：站点在反复跳转（多半是登录/风控）；确认登录态，或改用 mode=page",
        "WEB_REDIRECT_INVALID" to "重定向响应缺 Location 或地址无效：站点返回了坏的重定向；换接口或改 mode=page",
        "WEB_CANCELLED" to "请求被取消（会话关闭或线程中断）：不是定义错误，重新调用一次",
        "INVALID_URL" to "拼出来的地址为空、过长、含非法字符或不是完整 http(s)：检查 url/path/query 模板替换后的结果",
        "URL_CREDENTIALS_UNSUPPORTED" to "地址里带了用户名或密码（https://user:pass@host）：把凭据移到 secrets 并用 headers 传",
        "INVALID_ARGUMENT" to "参数无效：method 不是 GET/POST/PUT/PATCH/DELETE、请求头名或值含非法字符、site_test 缺 site/operation，或 action 步骤缺 selector/text/坐标——按 message 改",
        // ---- 管理 / 试跑工具 ----
        "SITE_OPERATION_NOT_FOUND" to "站点里没有这个操作：先用 site_list 看可用工具；站点被删或定义改过就重新导入",
        "TEST_FAILED" to "试跑本身抛了异常（没进到引擎）：看 message；多为存储或浏览器会话问题，重试一次",
        "UNKNOWN_SITE_TOOL" to "调用的站点管理工具名不存在：可用 site_list / site_add / site_read / site_update / site_remove / site_restore / site_set_enabled / site_set_secret / site_schema / site_test",
        "SITE_SECRET_SAVE_FAILED" to "密钥没存进磁盘：检查存储权限后重试；别把密钥写进定义文件",
        "SITE_WRITE_FAILED" to "站点开关没落盘：检查存储权限后重试",
        "SITE_REMOVE_FAILED" to "删除失败，站点还在：检查存储权限后重试",
        "SITE_NOT_BUILTIN" to "site_restore 只能还原内置站点：自定义站点没有默认定义可还原",
        "SITE_RESTORE_FAILED" to "还原内置站点失败（覆盖文件或删除标记没删掉）：检查存储权限后重试",
        "INVALID_SITE" to "站点定义不合法：按 message 指出的字段改，随错误返回的 template 有完整样例",
    )

    /**
     * 给模型看的修复建议；没有文档的 code 返回 null。
     *
     * `IMAGE_SEARCH_HTTP_<状态码>` 是运行时拼出来的（状态码在消息里），字面量登记不了每一条，
     * 所以按前缀回退到模板码那条建议——否则模型拿到的正好是唯一没有修复建议的那个码。
     */
    fun errorFix(code: String): String? =
        ERROR_FIXES[code]
            ?: if (code.startsWith(IMAGE_SEARCH_HTTP_PREFIX)) ERROR_FIXES[IMAGE_SEARCH_HTTP_TEMPLATE] else null

    /** 已写文档的 code 全集（单测用它保证"抛得出的 code 都有文档"）。 */
    fun documentedErrorCodes(): Set<String> = ERROR_FIXES.keys

    fun errorCodes(): JSONArray = JSONArray().apply {
        ERROR_FIXES.forEach { (code, fix) -> put(err(code, fix)) }
    }

    private fun row(name: String, type: String, required: Boolean, desc: String): JSONObject =
        JSONObject().put("name", name).put("type", type).put("required", required).put("desc", desc)

    private fun rows(vararg items: JSONObject): JSONArray = JSONArray().also { array ->
        items.forEach { array.put(it) }
    }

    private fun err(code: String, fix: String): JSONObject =
        JSONObject().put("code", code).put("fix", fix)
}
