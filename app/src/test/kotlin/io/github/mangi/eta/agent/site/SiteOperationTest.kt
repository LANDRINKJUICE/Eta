package io.github.mangi.eta.agent.site

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 站点声明层里不依赖 Android 的部分：模板、JSON 路径、解析校验。 */
class SiteOperationTest {
    @Test
    fun `template reports unresolved keys instead of silently using empty strings`() {
        val values = mapOf("keyword" to "猫", "page" to "1")
        assertEquals(listOf("ts", "signature"), Template.unresolved("\${ts}-\${keyword}-\${signature}", values))
        assertEquals(emptyList<String>(), Template.unresolved("\${keyword}", values))
    }

    @Test
    fun `template apply substitutes known keys and blanks unknown ones`() {
        assertEquals("猫/1", Template.apply("\${keyword}/\${page}", mapOf("keyword" to "猫", "page" to "1")))
        assertEquals("x-", Template.apply("x-\${missing}", emptyMap()))
    }

    @Test
    fun `card text strips highlight tags and decodes entities`() {
        assertEquals(
            "12月8日 光遇 季蜡位置",
            CardText.clean("""12月8日 <em class="keyword">光遇</em> 季蜡位置"""),
        )
        assertEquals("A & B", CardText.clean("A &amp; B"))
        // 先解实体再剥标签：否则 &lt;em&gt; 会被原样显示
        assertEquals("标题", CardText.clean("&lt;em&gt;标题&lt;/em&gt;"))
        assertEquals("说 \"引号\"", CardText.clean("说 &quot;引号&quot;"))
    }

    @Test
    fun `card text turns protocol relative image urls into https`() {
        // bilibili 封面就是这种写法，不补协议下载会直接失败
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/a.jpg",
            CardText.clean("//i0.hdslb.com/bfs/archive/a.jpg"),
        )
        assertEquals("https://x.com/a.jpg", CardText.clean("https://x.com/a.jpg"))
        assertEquals("", CardText.clean(""))
    }

    @Test
    fun `item marker matches inline interpolation not only whole string`() {
        // bilibili 图床靠后缀出缩略图：{item.pic} 后面直接拼 @480w_270h_1c.webp
        val inline = "\${item.pic}@480w_270h_1c.webp"
        val match = Template.ITEM_MARKER.find(inline)
        assertTrue(match != null)
        assertEquals(".pic", match?.groupValues?.get(1))
        // 后缀必须留在匹配之外，否则会被当成路径的一部分
        assertEquals("@480w_270h_1c.webp", inline.removeRange(match!!.range))
        assertEquals(".title", Template.ITEM_MARKER.find("\${item.title}")?.groupValues?.get(1))
    }

    @Test
    fun `override replaces builtin definition wholesale`() {
        val builtin = listOf(site("bilibili", "哔哩哔哩"), site("pixiv", "pixiv"))
        // 用户改过的 bilibili：名字换了，说明是整份替换而不是字段合并
        val overridden = site("bilibili", "我改过的B站")
        val merged = SiteOverrides.merge(builtin, listOf(overridden), emptySet())
        assertEquals(listOf("bilibili", "pixiv"), merged.map { it.id })
        assertEquals("我改过的B站", merged.first { it.id == "bilibili" }.name)
        assertEquals("pixiv", merged.first { it.id == "pixiv" }.name)
    }

    @Test
    fun `removed builtin disappears from merged list`() {
        val builtin = listOf(site("bilibili", "哔哩哔哩"), site("pixiv", "pixiv"))
        val merged = SiteOverrides.merge(builtin, emptyList(), setOf("bilibili"))
        assertEquals(listOf("pixiv"), merged.map { it.id })
    }

    @Test
    fun `custom sites are appended and survive removal of builtins`() {
        val builtin = listOf(site("bilibili", "哔哩哔哩"))
        val custom = site("mysite", "自定义")
        val merged = SiteOverrides.merge(builtin, listOf(custom), setOf("bilibili"))
        // 删掉内置站点不影响自定义站点
        assertEquals(listOf("mysite"), merged.map { it.id })
    }

    @Test
    fun `encode then parse round trips a builtin definition`() {
        // 编辑内置站点靠这条链路：encode 出 JSON → 用户改 → parse 读回。
        // 任何一边加了字段另一边没跟上，都会在这里炸，而不是等用户保存时才发现。
        val original = SiteDefinition(
            id = "bilibili",
            name = "哔哩哔哩",
            domains = listOf("bilibili.com"),
            loginUrl = "https://passport.bilibili.com/login",
            loginCookie = "SESSDATA",
            referer = "https://www.bilibili.com/",
            operations = listOf(
                SiteOperation(
                    siteId = "bilibili",
                    name = "search_video",
                    title = "搜视频",
                    description = "搜索视频",
                    writes = false,
                    parametersJson = """{"type":"object","properties":{"keyword":{"type":"string"}}}""",
                    request = SiteRequest(
                        mode = "http",
                        page = "https://www.bilibili.com/",
                        method = "GET",
                        url = "https://api.bilibili.com/x/web-interface/wbi/search/type",
                        query = mapOf("keyword" to "\${keyword}"),
                        body = null,
                        contentType = "application/json",
                        sign = "",
                    ),
                    extract = "$.data.result[*]",
                    card = JSONObject("""{"kind":"gallery"}"""),
                    modelText = "找到 \${count} 条",
                ),
            ),
        )
        val parsed = SiteStore.parse(SiteJson.encode(original))
        assertEquals(original.id, parsed.id)
        assertEquals(original.name, parsed.name)
        assertEquals(original.domains, parsed.domains)
        assertEquals(original.loginCookie, parsed.loginCookie)
        assertEquals(original.referer, parsed.referer)
        assertEquals(1, parsed.operations.size)
        val op = parsed.operations.first()
        assertEquals("search_video", op.name)
        assertEquals(original.operations.first().request.url, op.request.url)
        assertEquals(original.operations.first().extract, op.extract)
        assertEquals(original.operations.first().request.query, op.request.query)
    }

    @Test
    fun `encode output parses back for every operation shape`() {
        // "读出定义 → 改一个字段 → 写回"以前必断：encode 无条件写 steps/flow 空数组，
        // 解析器把"声明了空数组"当错误，内置站点没有覆盖文件时每次都会踩到。
        fun request(mode: String, url: String) = SiteRequest(
            mode = mode,
            page = "https://demo.com/",
            method = "GET",
            url = url,
            query = emptyMap(),
            body = null,
            contentType = "application/json",
            sign = "",
        )
        fun operation(name: String, request: SiteRequest) = SiteOperation(
            siteId = "demo",
            name = name,
            title = name,
            description = name,
            writes = false,
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}""",
            request = request,
            extract = "${'$'}",
            card = null,
            modelText = "",
        )
        val site = SiteDefinition(
            id = "demo",
            name = "演示",
            domains = listOf("demo.com"),
            loginUrl = "https://demo.com/login",
            loginCookie = "sid",
            referer = "https://demo.com/",
            operations = listOf(
                operation("single", request("http", "https://demo.com/a")),
                operation(
                    "two_step",
                    request("http", "https://demo.com/list").copy(
                        flow = listOf(
                            JSONObject().put("id", "one").put("method", "GET").put("url", "https://demo.com/list"),
                            JSONObject().put("id", "two").put("method", "GET").put("url", "https://demo.com/detail"),
                        ),
                    ),
                ),
                operation(
                    "like",
                    request("action", "https://demo.com/item").copy(
                        steps = listOf(JSONObject().put("do", "click").put("selector", "#like")),
                    ),
                ),
                operation("plain", request("page", "https://demo.com/page")),
            ),
        )
        val raw = SiteJson.encode(site)
        val encoded = JSONObject(raw)
        val requests = (0 until encoded.getJSONArray("operations").length()).map { index ->
            encoded.getJSONArray("operations").getJSONObject(index).getJSONObject("request")
        }
        assertFalse(requests[0].has("steps"))
        assertFalse(requests[0].has("flow"))
        assertFalse(requests[3].has("steps"))
        assertFalse(requests[3].has("flow"))

        val parsed = SiteStore.parse(raw)
        assertEquals(4, parsed.operations.size)
        assertEquals("http", parsed.operations[0].request.mode)
        assertEquals(2, parsed.operations[1].request.flow.size)
        assertEquals(1, parsed.operations[2].request.steps.size)
        assertEquals("click", parsed.operations[2].request.steps.first().optString("do"))
        assertTrue(parsed.operations[3].request.steps.isEmpty())
        assertTrue(parsed.operations[3].request.flow.isEmpty())
    }

    @Test
    fun `declared empty steps and flow are treated as not declared`() {
        // 题面给的原文里 name 只有 1 位，会先被既有的 2–32 位规则拦下（与空数组无关）：
        // 这里同时钉死"不再报步骤错误"和"合法名字零错误"两件事。
        val given = JSONObject(
            """{"operations":[{"name":"x","request":{"mode":"http","url":"https://a.com","steps":[],"flow":[]}}]}""",
        )
        val errors = mutableListOf<String>()
        SiteOperationParser.parse(site("example", "示例"), given, errors)
        assertTrue("空数组不该报成步骤错误：$errors", errors.none { it.contains("steps") || it.contains("空数组") })
        assertTrue("1 位名字仍按既有规则拦：$errors", errors.any { it.contains("name") })

        val json = JSONObject(
            """{"operations":[{"name":"xx","request":{"mode":"http","url":"https://a.com","steps":[],"flow":[]}}]}""",
        )
        val validErrors = mutableListOf<String>()
        val parsed = SiteOperationParser.parse(site("example", "示例"), json, validErrors)
        assertEquals(emptyList<String>(), validErrors)
        assertEquals(1, parsed.size)
        assertTrue(parsed.first().request.steps.isEmpty())
        assertTrue(parsed.first().request.flow.isEmpty())

        // 完整写回路径同样要放行老文件里的空数组
        val full = SiteStore.parse(
            """{"eta_site":1,"id":"example","name":"示例","domains":["example.com"],
               "operations":[{"name":"xx","request":{"mode":"http","url":"https://a.com","steps":[],"flow":[]}}]}""",
        )
        assertEquals("xx", full.operations.single().name)
    }

    @Test
    fun `tool name colliding with a builtin tool is rejected`() {
        val errors = mutableListOf<String>()
        SiteOperationParser.parse(
            site("demo15", "演示15"),
            JSONObject(
                """{"operations":[{"name":"xx","request":{"mode":"http",
                   "url":"https://demo15.com/a","tool_name":"web_search"}}]}""",
            ),
            errors,
        )
        assertTrue(
            "必须点名冲突的工具名：$errors",
            errors.any { it.contains("web_search") && it.contains("内置工具") },
        )

        val error = runCatching {
            SiteStore.parse(
                """{"eta_site":1,"id":"demo15","name":"演示15","domains":["demo15.com"],
                   "operations":[{"name":"xx","request":{"mode":"http",
                   "url":"https://demo15.com/a","tool_name":"web_search"}}]}""",
            )
        }.exceptionOrNull()
        assertTrue(error is SiteImportException)
        assertTrue(error!!.message.orEmpty().contains("web_search"))
    }

    @Test
    fun `rewrite encode refuses to emit a plaintext sign secret`() {
        val site = site("secret_site", "密钥站点").copy(
            operations = listOf(
                SiteOperation(
                    siteId = "secret_site",
                    name = "signed",
                    title = "签名请求",
                    description = "签名请求",
                    writes = false,
                    parametersJson = """{"type":"object","properties":{}}""",
                    request = SiteRequest(
                        mode = "http",
                        page = "https://secret_site.com/",
                        method = "GET",
                        url = "https://secret_site.com/a",
                        query = emptyMap(),
                        body = null,
                        contentType = "application/json",
                        sign = "",
                        signSecret = "PLAINTEXT_SECRET",
                    ),
                    extract = "",
                    card = null,
                    modelText = "",
                ),
            ),
        )
        val error = runCatching { SiteJson.encodeForRewrite(site) }.exceptionOrNull()
        assertTrue(error is SiteImportException)
        assertTrue(error!!.message.orEmpty().contains("没有本地定义文件"))
        assertFalse(error.message.orEmpty().contains("PLAINTEXT_SECRET"))
        assertFalse(SiteJson.encode(site).contains("PLAINTEXT_SECRET"))
    }

    @Test
    fun `item marker compiles on strict regex engines`() {
        // 真实事故：模式末尾的 } 没转义，Java 能容忍、Android 的 ICU 直接抛
        // "Syntax error in regexp pattern near index 19"（模式长度正好 19），
        // 导致所有带 item 的 card 一用就崩。这里断言它至少能编译并正常匹配。
        val marker = Template.ITEM_MARKER
        assertTrue(marker.containsMatchIn("\${item.word}"))
        assertTrue(marker.containsMatchIn("\${item.pic}@480w.webp"))
        assertEquals(".word", marker.find("\${item.word}")?.groupValues?.get(1))
        assertFalse("普通变量不该被当成 item", marker.containsMatchIn("\${keyword}"))
    }

    @Test
    fun `json path supports slices so limit can actually truncate`() {
        val root = JSONObject(
            """{"data":{"list":[{"w":"a"},{"w":"b"},{"w":"c"},{"w":"d"}]}}""",
        )
        fun ids(path: String): List<String> {
            val result = JsonPath.select(root, path) as JSONArray
            return (0 until result.length()).map { result.optJSONObject(it).optString("w") }
        }
        assertEquals(listOf("a", "b"), ids("$.data.list[0:2]"))
        assertEquals(listOf("c", "d"), ids("$.data.list[2:]"))
        assertEquals(listOf("a", "b"), ids("$.data.list[:2]"))
        assertEquals(listOf("a", "b", "c", "d"), ids("$.data.list[*]"))
        // 越界不崩，按可用长度截断
        assertEquals(listOf("a", "b", "c", "d"), ids("$.data.list[0:99]"))
        assertEquals(emptyList<String>(), ids("$.data.list[9:20]"))
    }

    @Test
    fun `declared defaults are applied so optional params stop reporting missing`() {
        val operation = SiteOperation(
            siteId = "douyin",
            name = "hot",
            title = "热搜",
            description = "热搜榜",
            writes = false,
            parametersJson = """{"type":"object","properties":{"offset":{"type":"integer","default":0},"limit":{"type":"integer","default":20}},"required":["keyword"],"additionalProperties":false}""",
            request = SiteRequest(
                mode = "http",
                page = "https://example.com/",
                method = "GET",
                url = "https://example.com/api",
                query = emptyMap(),
                body = null,
                contentType = "application/json",
                sign = "",
            ),
            extract = "",
            card = null,
            modelText = "",
        )
        // site_test 只传 keyword，默认值必须被填上，否则会误报缺 offset/limit
        val values = SiteArguments.resolve(operation, JSONObject().put("keyword", "x"))
        assertEquals("0", values["offset"])
        assertEquals("20", values["limit"])
        assertEquals("x", values["keyword"])
        // 显式传参要覆盖默认值
        val overridden = SiteArguments.resolve(operation, JSONObject().put("limit", 5))
        assertEquals("5", overridden["limit"])
        assertEquals(setOf("keyword"), SiteArguments.required(operation))
    }

    @Test
    fun `schema constraints are actually enforced`() {
        val operation = SiteOperation(
            siteId = "douyin",
            name = "hot",
            title = "热搜",
            description = "热搜榜",
            writes = false,
            parametersJson = """{"type":"object","properties":{"limit":{"type":"integer","minimum":1,"maximum":50},"mode":{"type":"string","enum":["a","b"]}},"additionalProperties":false}""",
            request = SiteRequest(
                mode = "http",
                page = "https://example.com/",
                method = "GET",
                url = "https://example.com/api",
                query = emptyMap(),
                body = null,
                contentType = "application/json",
                sign = "",
            ),
            extract = "",
            card = null,
            modelText = "",
        )
        // 类型不对：之前 limit:"abc" 会直接放行
        assertTrue(SiteArguments.validate(operation, JSONObject().put("limit", "abc")) != null)
        // 超上限：之前 limit:100 也不拦
        assertTrue(SiteArguments.validate(operation, JSONObject().put("limit", 100)) != null)
        // 低于下限
        assertTrue(SiteArguments.validate(operation, JSONObject().put("limit", 0)) != null)
        // 非整数
        assertTrue(SiteArguments.validate(operation, JSONObject().put("limit", 1.5)) != null)
        // enum 之外
        assertTrue(SiteArguments.validate(operation, JSONObject().put("mode", "z")) != null)
        // 合法值通过
        assertNull(SiteArguments.validate(operation, JSONObject().put("limit", 20)))
        assertNull(SiteArguments.validate(operation, JSONObject().put("limit", "20")))
        assertNull(SiteArguments.validate(operation, JSONObject().put("mode", "a")))
    }

    @Test
    fun `inline json path inside text is substituted`() {
        // 自定义卡片最常见的写法："热度 $.hot_value"、"排名 $.position · 标签 $.label"。
        // 原来只认整串 $.xxx，这些会原样显示成字面量。
        val marker = Regex("""\$\.[A-Za-z0-9_\-]+(?:\.[A-Za-z0-9_\-]+|\[[^\]]{1,20}\])*""")
        fun paths(text: String) = marker.findAll(text).map { it.value }.toList()
        assertEquals(listOf("$.hot_value"), paths("热度 $.hot_value"))
        assertEquals(listOf("$.position", "$.label"), paths("排名 $.position · 标签 $.label"))
        assertEquals(listOf("$.author.name"), paths("$.author.name"))
        assertEquals(listOf("$.a[0]"), paths("$.a[0]"))
        assertEquals(listOf("$.a[0:5]"), paths("$.a[0:5]"))
        // 不完整的不算
        assertEquals(emptyList<String>(), paths("$."))
    }

    @Test
    fun `action mode is accepted and requires steps`() {
        val site = site("example", "示例")
        // mode=action 不需要 url，但必须有 steps；之前校验器只认 http/page，
        // 导致文档里写的写法根本导入不了。
        val ok = JSONObject(
            """{"operations":[{"name":"like","request":{"mode":"action",
               "page":"https://example.com/","steps":[{"do":"click","selector":"#like"}]}}]}""",
        )
        val okErrors = mutableListOf<String>()
        val parsed = SiteOperationParser.parse(site, ok, okErrors)
        assertEquals(emptyList<String>(), okErrors)
        assertEquals(1, parsed.size)
        assertEquals("action", parsed.first().request.mode)
        assertEquals(1, parsed.first().request.steps.size)

        // 没有 steps 必须报错，而不是默默导入一个跑不了的操作
        val missing = JSONObject("""{"operations":[{"name":"like","request":{"mode":"action"}}]}""")
        val missingErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, missing, missingErrors)
        assertTrue(missingErrors.any { it.contains("steps") })

        // 未知 mode 仍然要拒绝
        val bad = JSONObject("""{"operations":[{"name":"xx","request":{"mode":"teleport","url":"https://e.com"}}]}""")
        val badErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, bad, badErrors)
        assertTrue(badErrors.any { it.contains("http") })
    }

    @Test
    fun `json path length shorthand works for pagination until`() {
        val root = JSONObject("""{"data":{"list":[{"a":1},{"a":2}],"has_more":false}}""")
        assertEquals(2, JsonPath.select(root, "$.data.list.length"))
        assertEquals(2, JsonPath.select(root, "$.data.length"))
        // 用于 until 判断时能取到值，不会静默失效
        assertEquals(false, JsonPath.select(root, "$.data.has_more"))
    }

    @Test
    fun `sign expression computes real hashes`() {
        // 用真实哈希值固定行为，避免"看起来算了但结果不对"。
        assertEquals(
            "900150983cd24fb0d6963f7d28e17f72",
            SignExpression.evaluate("md5('abc')", emptyMap()),
        )
        assertEquals(
            "900150983cd24fb0d6963f7d28e17f72",
            SignExpression.evaluate("md5(\"abc\")", emptyMap()),
        )
        // 拼接 + 变量
        val vars = mapOf(
            "path" to "/comics",
            "ts" to "1699999999",
            "nonce" to "abcdef0123456789abcdef0123456789",
            "method" to "GET",
            "apiKey" to "KEY",
        )
        assertEquals(
            md5Hex("/comics1699999999abcdef0123456789abcdef0123456789GETKEY"),
            SignExpression.evaluate("md5(path + ts + nonce + method + apiKey)", vars),
        )
        // 嵌套函数与括号
        assertEquals(
            md5Hex(md5Hex("abc") + "x"),
            SignExpression.evaluate("md5(md5('abc') + 'x')", emptyMap()),
        )
        assertEquals("BCD", SignExpression.evaluate("upper(substr('abcdef', 1, 3))", emptyMap()))
        assertEquals("a_b_c", SignExpression.evaluate("replace('a-b-c', '-', '_')", emptyMap()))
        // 缺变量按空串处理，不抛异常（是否该报错交给 checkUnresolved）
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", SignExpression.evaluate("md5(payload)", emptyMap()))
    }

    @Test
    fun `sign expression rejects unknown function with clear code`() {
        val error = runCatching { SignExpression.evaluate("nope('x')", emptyMap()) }.exceptionOrNull()
        assertTrue(error is SiteOperationException)
        assertEquals("SIGN_EXPR_INVALID", (error as SiteOperationException).code)
    }

    @Test
    fun `parser accepts flow steps and rejects one without url`() {
        val site = site("example", "示例")
        val good = JSONObject(
            """{"operations":[{"name":"two_step","request":{"mode":"http",
               "url":"https://api.example.com/a",
               "flow":[{"id":"one","request":{"method":"GET","url":"https://api.example.com/a"},
                        "outputs":{"x":"${'$'}.data.x"}},
                       {"id":"two","request":{"method":"GET","url":"https://api.example.com/b"}}]}}]}""",
        )
        val errors = mutableListOf<String>()
        val parsed = SiteOperationParser.parse(site, good, errors)
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals(1, parsed.size)
        assertEquals(2, parsed.first().request.flow.size)

        val bad = JSONObject(
            """{"operations":[{"name":"broken","request":{"mode":"http","url":"https://e.com",
               "flow":[{"id":"one","request":{"method":"GET"}}]}}]}""",
        )
        val badErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, bad, badErrors)
        assertTrue("errors=$badErrors", badErrors.any { it.contains("url") })
    }

    private fun md5Hex(text: String): String =
        java.security.MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Test
    fun `card image rewrite comes from site json not code`() {
        // 站点知识写在 JSON 里；这条测试保证"pixiv 方形裁切"不会再回归。
        val rules = JSONArray(
            """[{"from":"/c/\\d+x\\d+_\\d+_[a-z0-9]+/","to":"/"},{"from":"_square1200","to":"_master1200"}]""",
        )
        val url = "https://i.pximg.net/c/250x250_80_a2/img-master/x_p0_square1200.jpg"
        assertEquals(
            "https://i.pximg.net/img-master/x_p0_master1200.jpg",
            CardImageRewrite.apply(rules, url),
        )
        // 没有规则、规则为空、正则写错，都必须原样返回而不是抛异常。
        assertEquals(url, CardImageRewrite.apply(null, url))
        assertEquals(url, CardImageRewrite.apply(JSONArray(), url))
        assertEquals(url, CardImageRewrite.apply(JSONArray("""[{"from":"([","to":"x"}]"""), url))
    }

    @Test
    fun `site json keeps auth pagination and flow through encode and parse`() {
        val raw = """
            {"eta_site":1,"id":"demo","name":"演示","domains":["example.com"],
             "auth":{"method":"POST","url":"https://example.com/login","outputs":{"token":"${'$'}.data.token"}},
             "operations":[{"name":"list","request":{"mode":"http","url":"https://example.com/a",
               "flow":[{"id":"one","request":{"method":"GET","url":"https://example.com/a"}}]},
               "pagination":{"param":"page","start":1,"max_pages":3}}]}
        """.trimIndent()
        val parsed = SiteStore.parse(raw)
        assertTrue(parsed.auth != null)
        assertEquals("POST", parsed.auth?.optString("method"))

        // 导出再导入，auth / pagination / flow 不能丢（否则编辑一次就悄悄降级）。
        val roundTrip = SiteStore.parse(SiteJson.encode(parsed))
        assertTrue(roundTrip.auth != null)
        assertEquals(1, roundTrip.operations.first().request.flow.size)
        assertTrue(roundTrip.operations.first().pagination != null)
    }

    @Test
    fun `top level steps with nested request is parsed as flow`() {
        // Eta 实测踩过的点：文档让把 steps 写在 operation 顶层、步骤里嵌 request，
        // 旧实现只认 request.flow，导致"顶层 steps 完全不执行"。这条防回归。
        val site = site("demo", "演示")
        val json = JSONObject(
            """{"operations":[{"name":"detail",
               "steps":[
                 {"id":"list","request":{"method":"GET","url":"https://e.com/list"},
                  "outputs":{"firstId":"${'$'}.items[0].id"}},
                 {"id":"detail","request":{"method":"GET","url":"https://e.com/item/${'$'}{v.firstId}"}}
               ],
               "extract":"${'$'}"}]}""",
        )
        val errors = mutableListOf<String>()
        val parsed = SiteOperationParser.parse(site, json, errors)
        assertTrue("errors=$errors", errors.isEmpty())
        val op = parsed.first()
        assertEquals(2, op.request.flow.size)
        // 内嵌 request 已被拍平：url/method 直接在步骤上
        assertEquals("https://e.com/list", op.request.flow[0].optString("url"))
        assertEquals("GET", op.request.flow[0].optString("method"))
        assertEquals("${'$'}.items[0].id", op.request.flow[0].optJSONObject("outputs")?.optString("firstId"))
    }

    @Test
    fun `header templates resolve secrets and params`() {
        // GitHub 这类固定 token：headers 里写 ${secret.gh_token} 必须真的替换成功，
        // 否则会带空 token 去请求，表现成 401，远端很难查。
        val resolved = TemplateMap.apply(
            mapOf(
                "Authorization" to "token ${'$'}{secret.gh_token}",
                "X-Client" to "v${'$'}{p.version}",
                "X-Plain" to "constant",
            ),
            mapOf("secret.gh_token" to "ghp_abc", "p.version" to "1"),
        )
        assertEquals("token ghp_abc", resolved["Authorization"])
        assertEquals("v1", resolved["X-Client"])
        assertEquals("constant", resolved["X-Plain"])
    }

    @Test
    fun `hmac signature expression matches real hmac`() {
        // 验收样例：哔咔的签名 = hmac_sha256(apiSecret, lower(path+ts+nonce+method+apiKey))。
        // 这里固定"表达式能算出与真实算法一致的值"，防止引擎改坏签名能力。
        val vars = mapOf(
            "path" to "auth/sign-in",
            "ts" to "1699999999",
            "nonce" to "abc123def456abc123def456abc12345",
            "method" to "POST",
            "apiKey" to "KEY123",
            "apiSecret" to "SECRET",
        )
        val expr = "hmac_sha256(apiSecret, lower(path + ts + nonce + method + apiKey))"
        val raw = ("auth/sign-in" + "1699999999" + "abc123def456abc123def456abc12345" + "POST" + "KEY123")
            .lowercase()
        val expected = javax.crypto.Mac.getInstance("HmacSHA256").run {
            init(javax.crypto.spec.SecretKeySpec("SECRET".toByteArray(), "HmacSHA256"))
            doFinal(raw.toByteArray()).joinToString("") { "%02x".format(it) }
        }
        assertEquals(expected, SignExpression.evaluate(expr, vars))
    }

    @Test
    fun `sign_inputs resolve secret then feed the expression`() {
        // 文档里反复挂着的 sign_inputs 问题：${secret.x} 必须先按密钥解析，再作为变量喂给签名表达式。
        // 这条把"解析 + 求值"整条链路固定住，防止再退化成"把 secret.x 当普通参数/空串"。
        val values = mapOf("path" to "/comics", "secret.apiKey" to "KEY123")
        val resolvedInputs = TemplateMap.apply(mapOf("apiKey" to "${'$'}{secret.apiKey}"), values)
        assertEquals("KEY123", resolvedInputs["apiKey"])
        val signature = SignExpression.evaluate("md5(path + apiKey)", values + resolvedInputs)
        val expected = java.security.MessageDigest.getInstance("MD5")
            .digest("/comicsKEY123".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, signature)
    }

    @Test
    fun `required secrets are discovered from a definition`() {
        // 详情页据此生成输入框：定义里出现过的 ${'$'}{secret.x} 都要能推导出来。
        val json = """{"eta_site":1,"id":"demo3","name":"演示3","domains":["demo3.com"],
          "auth":{"method":"POST","url":"https://demo3.com/login",
                  "headers":{"api-key":"${'$'}{secret.api_key}"},
                  "body":{"email":"${'$'}{secret.email}","password":"${'$'}{secret.password}"},
                  "outputs":{"token":"${'$'}.data.token"}},
          "operations":[{"name":"list","request":{"mode":"http","url":"https://demo3.com/list",
                  "headers":{"authorization":"${'$'}{v.token}"},
                  "sign_expr":"md5(path + apiSecret)",
                  "sign_inputs":{"apiSecret":"${'$'}{secret.api_secret}"},
                  "sign_target":"header:sign"}}]}"""
        val keys = SiteSecrets.requiredKeys(SiteStore.parse(json))
        assertTrue(keys.containsAll(listOf("api_key", "email", "password", "api_secret")))
    }

    // ---- 文档里反复出现的 sign_inputs 误报：这里逐条钉死 ----

    private fun stepOf(operation: SiteOperation): JSONObject = JSONObject().apply {
        put("url", operation.request.url)
        put("headers", JSONObject().also { obj -> operation.request.headers.forEach { (k, v) -> obj.put(k, v) } })
        put(
            "sign_inputs",
            JSONObject().also { obj -> operation.request.signInputs.forEach { (k, v) -> obj.put(k, v) } },
        )
        operation.request.body?.let { put("body", it) }
    }

    private fun signatureOperation(): SiteOperation {
        val site = site("demo", "演示")
        val json = JSONObject(
            """{"operations":[{"name":"sig","request":{"mode":"http","url":"https://demo.com/x",
               "headers":{"X-Sig":"${'$'}{k}"},
               "sign_expr":"md5(path + k)",
               "sign_inputs":{"k":"${'$'}{secret.mykey}"},
               "sign_target":"header:X-Sig"}}]}""",
        )
        val errors = mutableListOf<String>()
        val parsed = SiteOperationParser.parse(site, json, errors)
        assertTrue("errors=$errors", errors.isEmpty())
        return parsed.first()
    }

    @Test
    fun `sign_inputs variables are never reported as missing params`() {
        // 文档场景：sign_inputs 提供 k，header 里用 ${k}，sign_expr 用 k。
        // 以前会误报「缺少参数：k，其中 k 没在 parameters 里声明」。
        val operation = signatureOperation()
        val values = mapOf("path" to "/x", "secret.mykey" to "S")
        assertNull(SitePrecheck.missing(operation, stepOf(operation), values))
        assertNull(SitePrecheck.signInputsProblem(operation, stepOf(operation), values))
    }

    @Test
    fun `missing secret is reported as secret not param`() {
        val operation = signatureOperation()
        val message = SitePrecheck.signInputsProblem(operation, stepOf(operation), mapOf("path" to "/x")).orEmpty()
        assertTrue("应指出缺的密钥：$message", message.contains("secret.mykey"))
        assertFalse("不能把签名变量当缺参数：$message", message.contains("缺少参数：k"))
    }

    @Test
    fun `blank secret is reported as empty instead of silently sent`() {
        val operation = signatureOperation()
        val message = SitePrecheck.signInputsProblem(
            operation,
            stepOf(operation),
            mapOf("path" to "/x", "secret.mykey" to ""),
        ).orEmpty()
        assertTrue("空密钥必须报出来：$message", message.contains("签名变量为空"))
    }

    @Test
    fun `secret name near miss is hinted`() {
        // 定义要 apiKey，用户设的是 api_key：要直接说清是名字写错。
        val site = site("demo2", "演示2")
        val json = JSONObject(
            """{"operations":[{"name":"sig","request":{"mode":"http","url":"https://demo2.com/x",
               "headers":{"X-Sig":"${'$'}{apiKey}"},
               "sign_expr":"md5(path + apiKey)",
               "sign_inputs":{"apiKey":"${'$'}{secret.apiKey}"},
               "sign_target":"header:X-Sig"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        val message = SitePrecheck.signInputsProblem(
            operation,
            stepOf(operation),
            mapOf("path" to "/x", "secret.api_key" to "S"),
        ).orEmpty()
        assertTrue("应提示名字不一致：$message", message.contains("定义要「apiKey」，你设的是「api_key」"))
    }

    @Test
    fun `derived variables are available with v prefix too`() {
        // 手册写的是 ${v.ts} / ${v.nonce}，早期实现只给裸名 → 照文档写会拿到空串、签名算错。
        val values = mutableMapOf(
            "ts" to "1699999999",
            "nonce" to "abc123",
            "path" to "/comics",
            "method" to "GET",
            "body" to "{}",
        )
        SiteDerived.exposeAliases(values)
        assertEquals("1699999999", values["v.ts"])
        assertEquals("abc123", values["v.nonce"])
        assertEquals("/comics", values["v.path"])
        assertEquals("GET", values["v.method"])
        assertEquals("{}", values["v.body"])
        assertEquals("1699999999", Template.apply("${'$'}{v.ts}", values))
    }

    @Test
    fun `result format output and tool name are parsed`() {
        val site = site("demo4", "演示4")
        val json = JSONObject(
            """{"operations":[{"name":"read_page","request":{"mode":"http","url":"https://demo4.com/p",
               "result_format":"text","output":"links","tool_name":"web_read_page"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("text", operation.request.resultFormat)
        assertEquals("links", operation.request.output)
        assertEquals("web_read_page", operation.toolName())
    }

    @Test
    fun `invalid output is rejected`() {
        val site = site("demo5", "演示5")
        val json = JSONObject(
            """{"operations":[{"name":"xx","request":{"mode":"http","url":"https://demo5.com/p","output":"html"}}]}""",
        )
        val errors = mutableListOf<String>()
        SiteOperationParser.parse(site, json, errors)
        assertTrue(errors.any { it.contains("output") })
    }

    @Test
    fun `tool name works at operation level too`() {
        val site = site("demo8", "演示8")
        val json = JSONObject(
            """{"operations":[{"name":"tt","tool_name":"my_demo_tool",
               "request":{"mode":"http","url":"https://demo8.com/a"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("my_demo_tool", operation.toolName())
    }

    @Test
    fun `duplicate tool names are rejected`() {
        val site = site("demo6", "演示6")
        val json = JSONObject(
            """{"operations":[
               {"name":"aa","request":{"mode":"http","url":"https://demo6.com/a","tool_name":"same_name"}},
               {"name":"bb","request":{"mode":"http","url":"https://demo6.com/b","tool_name":"same_name"}}]}""",
        )
        val errors = mutableListOf<String>()
        SiteOperationParser.parse(site, json, errors)
        assertTrue(errors.any { it.contains("重复的工具名") })
    }

    @Test
    fun `foreach accepts arg source and is parsed`() {
        val site = site("demo12", "演示12")
        val json = JSONObject(
            """{"operations":[{"name":"ff","request":{"mode":"http","url":"https://demo12.com/a/${'$'}{it.id}",
               "foreach":"arg:ids"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("arg:ids", operation.request.foreach)
    }

    @Test
    fun `output and result_format also work at operation level`() {
        val site = site("demo11", "演示11")
        val json = JSONObject(
            """{"operations":[{"name":"oo","output":"links","result_format":"text",
               "request":{"mode":"http","url":"https://demo11.com/a"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("links", operation.request.output)
        assertEquals("text", operation.request.resultFormat)
    }

    @Test
    fun `capture_headers is parsed and validated`() {
        val site = site("demo10", "演示10")
        val json = JSONObject(
            """{"operations":[{"name":"hh","request":{"mode":"http","url":"https://demo10.com/a",
               "capture_headers":{"csrf":"x-csrf-token"}}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("x-csrf-token", operation.request.captureHeaders["csrf"])

        val bad = JSONObject(
            """{"operations":[{"name":"h2","request":{"mode":"http","url":"https://demo10.com/b",
               "capture_headers":{"BAD-KEY":"x"}}}]}""",
        )
        val badErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, bad, badErrors)
        assertTrue(badErrors.any { it.contains("capture_headers") })
    }

    @Test
    fun `operation level fields also work when written inside request`() {
        val site = site("demo9", "演示9")
        val json = JSONObject(
            """{"operations":[{"name":"tt","request":{"mode":"http","url":"https://demo9.com/a",
               "model_text":"抓到了 ${'$'}{count} 字"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("抓到了 ${'$'}{count} 字", operation.modelText)
    }

    @Test
    fun `flow control fields are parsed and bounded`() {
        val site = site("demo7", "演示7")
        val json = JSONObject(
            """{"operations":[{"name":"ctl","request":{"mode":"http","url":"https://demo7.com/a",
               "retry":2,"timeout_ms":5000,"if":"${'$'}{v.token} != ''","foreach":"$.data[*]",
               "as":"row"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = requireNotNull(SiteOperationParser.parse(site, json, errors).firstOrNull()) {
            "errors=$errors"
        }
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals(2, operation.request.retry)
        assertEquals(5000L, operation.request.timeoutMs)
        assertEquals("${'$'}{v.token} != ''", operation.request.ifExpr)
        assertEquals("$.data[*]", operation.request.foreach)
        assertEquals("row", operation.request.foreachAs)

        val bad = JSONObject(
            """{"operations":[{"name":"bad","request":{"mode":"http","url":"https://demo7.com/b","retry":9}}]}""",
        )
        val badErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, bad, badErrors)
        assertTrue(badErrors.any { it.contains("retry") })
    }

    @Test
    fun `json path selects nested fields and arrays`() {
        val root = JSONObject(
            """{"data":{"items":[{"t":"a"},{"t":"b"}]}}""",
        )
        val items = JsonPath.select(root, "$.data.items[*]") as JSONArray
        assertEquals(2, items.length())
        assertEquals("a", (items.opt(0) as JSONObject).optString("t"))
        assertEquals("b", (items.opt(1) as JSONObject).optString("t"))
        assertEquals("a", JsonPath.select(items.opt(0), "$.t"))
        assertNull(JsonPath.select(root, "$.data.missing"))
    }

    /**
     * 闭环一：引擎抛得出的每个失败码都必须有修复建议。
     *
     * 模型只能看 site_schema；没写进 ERROR_FIXES 的 code 等于"报了错但 AI 不知道怎么改"。
     * 扫描源码字面量而不是维护清单——清单会漂移，扫描不会。
     */
    @Test
    fun `every failure code thrown in the engine is documented`() {
        val prefixes = listOf(
            "SITE_", "WEB_", "SIGN_", "PAGE_", "BROWSER_", "TEST_", "INVALID_", "UNKNOWN_",
            "NAVIGATION_", "SCRIPT_", "ACTION_", "ELEMENT_", "USER_CONTROL_", "MAIN_THREAD_",
            "HTTP_", "URL_CREDENTIALS_",
        )
        val pattern = Regex(
            "\"((?:" + prefixes.joinToString("|") { Regex.escape(it) } + ")[A-Z0-9_]+|CANCELLED|NO_PAGE)\"",
        )
        // 扫站点引擎与网页工具会返回的 code：site（本引擎）、browser（page/action 透传）、
        // web（传输层 + 自定义接口 + 配置工具）。以前只扫 WebHttpTransport.kt，
        // 新增的 SEARCH_* / WEB_* / IMAGE_* 码就这样绕过了守卫。
        val root = File("src/main/kotlin/io/github/mangi/eta/agent")
        val files = (root.resolve("site").listFiles()?.toList().orEmpty() +
            root.resolve("browser").listFiles()?.toList().orEmpty() +
            root.resolve("web").listFiles()?.toList().orEmpty())
            .filter { it.isFile && it.extension == "kt" }
        assertTrue("没扫到源码，检查工作目录：${File(".").absolutePath}", files.size > 10)
        val thrown = files.flatMap { file -> pattern.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        val documented = SiteSpec.documentedErrorCodes()
        val missing = thrown - documented
        assertEquals(
            "这些失败码抛得出但 site_schema 没有修复建议（模型看到也不知道怎么改）：$missing",
            emptySet<String>(),
            missing,
        )
    }

    /**
     * 闭环二：解析器/步骤里读的每个字段都必须在字段表里。
     *
     * 字段表是模型写站点 JSON 的唯一依据；读了没写等于"引擎支持但 AI 不知道"。
     */
    @Test
    fun `every field the parser reads is in the field table`() {
        val fields = SiteSpec.fields()
        val documented = fields.keys().asSequence().flatMap { group ->
            val rows = fields.optJSONArray(group) ?: JSONArray()
            (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("name") }
        }.toSet()
        val parser = File("src/main/kotlin/io/github/mangi/eta/agent/site/SiteOperation.kt").readText()
        val runner = File("src/main/kotlin/io/github/mangi/eta/agent/site/SiteOperationRunner.kt").readText()
        // 解析器里的 item 是「operation JSON」；runner 里的 item 是「卡片条目」，
        // 同名不同物，所以 runner 只认 step / auth。
        val parserPattern = Regex(
            "\\b(requestJson|item)\\.(optString|optJSONObject|optJSONArray|optInt|optLong|optBoolean|optDouble|has)\\(\\s*\"([a-z_][a-z0-9_]*)\"",
        )
        val runnerPattern = Regex(
            "\\b(step|auth)\\.(optString|optJSONObject|optJSONArray|optInt|optLong|optBoolean|optDouble|has)\\(\\s*\"([a-z_][a-z0-9_]*)\"",
        )
        val read = (parserPattern.findAll(parser).map { it.groupValues[3] } +
            runnerPattern.findAll(runner).map { it.groupValues[3] }).toSet()
        assertTrue("没扫到字段读取，检查正则或文件路径", read.size > 20)
        val missing = read - documented
        assertEquals(
            "这些字段引擎会读但字段表没列（模型看不到，等于不支持）：$missing",
            emptySet<String>(),
            missing,
        )
    }

    @Test
    fun `capability sets tool name and rejects invalid combinations`() {
        val site = site("demo14", "演示14")
        val good = JSONObject(
            """{"operations":[{"name":"my_images","capability":"search_images",
               "request":{"mode":"http","url":"https://demo14.com/images"}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = SiteOperationParser.parse(site, good, errors).first()
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("search_images", operation.toolName())
        assertEquals("search_images", operation.capability)

        val both = JSONObject(
            """{"operations":[{"name":"xx","capability":"web_search",
               "tool_name":"my_search","request":{"mode":"http","url":"https://demo14.com/a"}}]}""",
        )
        val bothErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, both, bothErrors)
        assertTrue(bothErrors.any { it.contains("SITE_CAPABILITY_INVALID") })

        val bad = JSONObject(
            """{"operations":[{"name":"xx","capability":"nope",
               "request":{"mode":"http","url":"https://demo14.com/a"}}]}""",
        )
        val badErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, bad, badErrors)
        assertTrue(badErrors.any { it.contains("SITE_CAPABILITY_INVALID") })
    }

    @Test
    fun `external mode requires a command and needs no url`() {
        val site = site("demo13", "演示13")
        val good = JSONObject(
            """{"operations":[{"name":"ext","request":{"mode":"external",
               "command":"yt-dlp -J ${'$'}{p.url}","timeout_ms":20000}}]}""",
        )
        val errors = mutableListOf<String>()
        val operation = SiteOperationParser.parse(site, good, errors).first()
        assertTrue("errors=$errors", errors.isEmpty())
        assertEquals("external", operation.request.mode)
        assertEquals("yt-dlp -J ${'$'}{p.url}", operation.request.command)

        val missing = JSONObject(
            """{"operations":[{"name":"ext2","request":{"mode":"external"}}]}""",
        )
        val missingErrors = mutableListOf<String>()
        SiteOperationParser.parse(site, missing, missingErrors)
        assertTrue(missingErrors.any { it.contains("command") })
    }

    /** site_schema 里给模型抄的例子必须真的能解析，否则模型照抄就导入失败。 */
    @Test
    fun `schema examples stay parseable`() {
        val examples = EXAMPLES
        assertTrue("site_schema 至少要有 5 个例子", examples.length() >= 5)
        for (index in 0 until examples.length()) {
            val entry = examples.getJSONObject(index)
            val operation = entry.getJSONObject("operation")
            val errors = mutableListOf<String>()
            val parsed = SiteOperationParser.parse(
                site("example-${entry.getString("key")}", "示例"),
                JSONObject().put("operations", JSONArray().put(operation)),
                errors,
            )
            assertEquals("例子「${entry.getString("key")}」解析报错：$errors", emptyList<String>(), errors)
            assertEquals(1, parsed.size)
        }
    }

    /** html 例子的正则要真能在形似 HN 的片段上拆出条目，否则等于给了一个跑不通的样板。 */
    @Test
    fun `html example regex actually matches a realistic snippet`() {
        val htmlSpec = (0 until EXAMPLES.length())
            .map { EXAMPLES.getJSONObject(it) }
            .first { it.getString("key") == "html_list" }
            .getJSONObject("operation")
            .getJSONObject("html")
        val page = """
            <table><tbody>
            <tr class="athing submission" id="1"><td class="title"><span class="titleline"><a href="https://a.example/1">第一条</a></span></td></tr>
            <tr class="athing submission" id="2"><td class="title"><span class="titleline"><a href="https://a.example/2">第二条</a></span></td></tr>
            </tbody></table>
        """.trimIndent()
        val result = SiteHtml.extract(page, htmlSpec, "https://news.ycombinator.com/")
        assertEquals(2, result.notes.getInt("items_matched"))
        assertEquals("第一条", result.items.getJSONObject(0).getString("title"))
        assertEquals("https://a.example/1", result.items.getJSONObject(0).getString("link"))
    }

    /**
     * 文档里的三份示例必须能被解析器接受：文档和实现一旦漂移，
     * 用户照着抄就会导入失败，这条测试就是防漂移的锚。
     */
    @Test
    fun `documented examples stay parseable`() {
        val doc = File("../docs/站点示例.md")
        assertTrue("找不到 ${doc.absolutePath}；示例文档挪了位置就改这里的路径", doc.isFile)
        val text = doc.readText()
        val blocks = Regex("```json\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(text)
            .map { it.groupValues[1] }
            .toList()
        assertEquals("示例文档应当正好四份站点 JSON", 4, blocks.size)
        blocks.forEachIndexed { index, block ->
            val json = JSONObject(block)
            assertEquals("第 ${index + 1} 份示例的 eta_site 必须是 1", 1, json.optInt("eta_site"))
            assertTrue("第 ${index + 1} 份示例缺 id", json.optString("id").isNotBlank())
            assertTrue("第 ${index + 1} 份示例缺 domains", json.optJSONArray("domains")?.length()?.let { it > 0 } == true)
            val operations = json.optJSONArray("operations")
            assertTrue("第 ${index + 1} 份示例没有 operations", operations != null && operations.length() > 0)
            val errors = mutableListOf<String>()
            val parsed = SiteOperationParser.parse(
                site(json.getString("id"), json.getString("name")),
                json,
                errors,
            )
            assertEquals("第 ${index + 1} 份示例解析报错：$errors", emptyList<String>(), errors)
            assertTrue("第 ${index + 1} 份示例解析后没有操作", parsed.isNotEmpty())
        }
    }

    private fun site(id: String, name: String) = SiteDefinition(
        id = id,
        name = name,
        domains = listOf("$id.com"),
        loginUrl = "https://$id.com/login",
        loginCookie = "sid",
        referer = "https://$id.com/",
    )

    @Test
    fun `parser rejects unknown signer at import time`() {
        val site = builtinSite()
        val errors = mutableListOf<String>()
        SiteOperationParser.parse(
            site,
            JSONObject(
                """
                {"operations":[{
                  "name":"search",
                  "request":{"mode":"http","method":"GET","url":"https://api.example.com/s","sign":"nope"}
                }]}
                """.trimIndent(),
            ),
            errors,
        )
        assertTrue(errors.any { it.contains("nope") })
    }

    @Test
    fun `parser builds operations with normalized path and signer fields`() {
        val site = builtinSite()
        val errors = mutableListOf<String>()
        val operations = SiteOperationParser.parse(
            site,
            JSONObject(
                """
                {"operations":[{
                  "name":"search",
                  "title":"搜索",
                  "writes":false,
                  "parameters":{"type":"object","properties":{"kw":{"type":"string"}}},
                  "request":{"mode":"http","method":"get","path":"api/list","query":{"q":"${'$'}{kw}"}},
                  "extract":"${'$'}.data.items[*]"
                }]}
                """.trimIndent(),
            ),
            errors,
        )
        assertTrue(errors.isEmpty())
        assertEquals(1, operations.size)
        val operation = operations.single()
        assertEquals("https://example.com/api/list", operation.request.url)
        assertEquals("GET", operation.request.method)
        assertEquals("site_example_search", operation.toolName())
    }

    @Test
    fun `card checks flag missing link and gallery without image`() {
        val site = builtinSite()
        val errors = mutableListOf<String>()
        val operations = SiteOperationParser.parse(
            site,
            JSONObject(
                """
                {"operations":[
                  {"name":"plain","request":{"mode":"http","url":"https://api.example.com/a"},
                   "card":{"kind":"list","item":{"title":"${'$'}{item.t}"}}},
                  {"name":"gallery","request":{"mode":"http","url":"https://api.example.com/b"},
                   "card":{"kind":"gallery","item":{"title":"${'$'}{item.t}","image":"${'$'}{item.i}","link":"${'$'}{item.u}"}}},
                  {"name":"ok","request":{"mode":"http","url":"https://api.example.com/c"},
                   "card":{"kind":"list","item":{"title":"${'$'}{item.t}","link":"${'$'}{item.u}"}}}
                ]}
                """.trimIndent(),
            ),
            errors,
        )
        assertTrue("errors=$errors", errors.isEmpty())
        val warnings = SiteCardChecks.warnings(site.copy(operations = operations))
        // plain 缺 link；gallery 有 image 不报缺图；ok 什么都不报。
        assertEquals(1, warnings.count { it.code == "SITE_CARD_LINK_MISSING" })
        assertEquals(1, warnings.count { it.operation == "plain" && it.code == "SITE_CARD_LINK_MISSING" })
        assertEquals(0, warnings.count { it.code == "SITE_CARD_IMAGE_MISSING" })
        assertEquals(0, warnings.count { it.operation == "ok" })
    }

    @Test
    fun `card checks flag gallery card without image field`() {
        val site = builtinSite()
        val errors = mutableListOf<String>()
        val operations = SiteOperationParser.parse(
            site,
            JSONObject(
                """
                {"operations":[
                  {"name":"broken","request":{"mode":"http","url":"https://api.example.com/a"},
                   "card":{"kind":"gallery","item":{"title":"${'$'}{item.t}","link":"${'$'}{item.u}"}}}
                ]}
                """.trimIndent(),
            ),
            errors,
        )
        assertTrue("errors=$errors", errors.isEmpty())
        val warnings = SiteCardChecks.warnings(site.copy(operations = operations))
        assertEquals(listOf("SITE_CARD_IMAGE_MISSING"), warnings.map { it.code })
    }

    private fun builtinSite() = SiteDefinition(
        id = "example",
        name = "示例",
        domains = listOf("example.com"),
        loginUrl = "https://example.com/login",
        loginCookie = "sess",
        referer = "https://example.com/",
    )
}
