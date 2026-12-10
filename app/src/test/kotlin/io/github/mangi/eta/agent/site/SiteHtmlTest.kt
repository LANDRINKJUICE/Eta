package io.github.mangi.eta.agent.site

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** HTML 提取：拆条、取字段、补相对地址、把「没拿到」写进 notes 或异常。 */
class SiteHtmlTest {
    private fun spec(json: String) = JSONObject(json)

    private fun failure(html: String, spec: JSONObject, baseUrl: String = "https://example.com/"): SiteHtmlException =
        assertThrows(SiteHtmlException::class.java) { SiteHtml.extract(html, spec, baseUrl) }

    @Test
    fun `extracts several items with several fields across newlines`() {
        val html = """
            <ul class="list">
              <li class="item">
                <a href="/p/1">第一条</a>
                <img src="//cdn.example.com/1.jpg">
              </li>
              <li class="item">
                <a href="/p/2">第二条</a>
                <img src="//cdn.example.com/2.jpg">
              </li>
            </ul>
        """.trimIndent()
        val result = SiteHtml.extract(
            html,
            spec(
                """{"items":"<li class=\"item\">(.*?)</li>",
                   "fields":{"title":"<a[^>]*>(.*?)</a>","link":"href=\"(.*?)\"","image":"src=\"(.*?)\""}}""",
            ),
            "https://example.com/news/",
        )

        assertEquals(2, result.items.length())
        assertEquals(2, result.notes.getInt("items_matched"))
        val first = result.items.getJSONObject(0)
        assertEquals("第一条", first.getString("title"))
        assertEquals("https://example.com/p/1", first.getString("link"))
        assertEquals("https://cdn.example.com/1.jpg", first.getString("image"))
        assertEquals("第二条", result.items.getJSONObject(1).getString("title"))
        // 字段齐全时这两个桶恒存在但是空对象：调用方不用判 key 在不在，只看长度
        assertEquals(0, result.notes.getJSONObject("fields_missing").length())
        assertEquals(0, result.notes.getJSONObject("empty_fields").length())
    }

    @Test
    fun `field missing in one item is counted and left out of that item`() {
        val html = """<li><a href="/a">A</a><img src="/i.jpg"></li><li><a href="/b">B</a></li>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"<li>(.*?)</li>","fields":{"title":"<a[^>]*>(.*?)</a>","image":"src=\"(.*?)\""}}"""),
            "https://example.com/",
        )

        assertEquals(2, result.items.length())
        assertTrue(result.items.getJSONObject(0).has("image"))
        // 缺字段不写进这条记录：写空串会变成「有这个字段但内容是空」，和「没这个字段」是两件事
        assertFalse(result.items.getJSONObject(1).has("image"))
        val missing = result.notes.getJSONObject("fields_missing")
        assertEquals(1, missing.getInt("image"))
        assertFalse(missing.has("title"))
    }

    @Test
    fun `relative urls are resolved and absolute urls stay untouched`() {
        val html = """<i>//cdn.example.com/a.jpg</i><i>/p/1</i><i>../img/x.png</i>""" +
            """<i>./same/x</i><i>https://other.com/y</i><i>http://other.com/y</i>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"<i>(.*?)</i>","fields":{"value":"^(.*)$"}}"""),
            "https://example.com/news/2024/list.html",
        )

        val values = (0 until result.items.length()).map { result.items.getJSONObject(it).getString("value") }
        assertEquals(
            listOf(
                "https://cdn.example.com/a.jpg",
                "https://example.com/p/1",
                // ../ 要吃掉一层目录，而不是原样拼在末尾
                "https://example.com/news/img/x.png",
                "https://example.com/news/2024/same/x",
                "https://other.com/y",
                "http://other.com/y",
            ),
            values,
        )
    }

    @Test
    fun `protocol relative urls inherit the page scheme`() {
        // CardText.clean 会把 // 硬写成 https；页面本身是 http 时那样图片就挂了
        val result = SiteHtml.extract(
            """<i>//cdn.example.com/a.jpg</i>""",
            spec("""{"items":"<i>(.*?)</i>","fields":{"image":"(.*)"}}"""),
            "http://example.com/list",
        )
        assertEquals("http://cdn.example.com/a.jpg", result.items.getJSONObject(0).getString("image"))
    }

    @Test
    fun `plain text is not treated as a relative path`() {
        val result = SiteHtml.extract(
            """<i>12月8日 光遇 季蜡位置</i>""",
            spec("""{"items":"<i>(.*?)</i>","fields":{"title":"(.*)"}}"""),
            "https://example.com/news/",
        )
        assertEquals("12月8日 光遇 季蜡位置", result.items.getJSONObject(0).getString("title"))
    }

    @Test
    fun `entities are decoded and leftover tags stripped`() {
        val result = SiteHtml.extract(
            """<i><em class="keyword">光遇</em> &amp; 季蜡 &lt;b&gt;粗&lt;/b&gt;</i>""",
            spec("""{"items":"<i>(.*?)</i>","fields":{"title":"(.*)"}}"""),
            "https://example.com/",
        )
        assertEquals("光遇 & 季蜡 粗", result.items.getJSONObject(0).getString("title"))
    }

    @Test
    fun `empty value after cleaning is written but counted`() {
        val html = """<i>   </i><i>有内容</i>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"<i>(.*?)</i>","fields":{"title":"(.*)"}}"""),
            "https://example.com/",
        )

        assertEquals("", result.items.getJSONObject(0).getString("title"))
        assertEquals(1, result.notes.getJSONObject("empty_fields").getInt("title"))
        assertEquals(0, result.notes.getJSONObject("fields_missing").length())
    }

    @Test
    fun `items matching nothing fails with a page sample`() {
        val html = "<div>登录后才能查看</div>"
        val error = failure(html, spec("""{"items":"<li>(.*?)</li>","fields":{"title":"(.*)"}}"""))

        assertEquals("SITE_HTML_NO_ITEMS", error.code)
        assertEquals("items_not_matched", error.detail.getString("reason"))
        assertEquals("<li>(.*?)</li>", error.detail.getString("regex"))
        assertEquals("regex", error.detail.getString("mode"))
        assertEquals(html.length, error.detail.getInt("html_length"))
        assertTrue(error.detail.getString("sample").contains("登录后才能查看"))
        assertTrue(error.message!!.contains("一条都没匹配到"))
    }

    @Test
    fun `missing or blank items is reported as a config problem not as a changed site`() {
        val absent = failure("<li>a</li>", spec("""{"fields":{"title":"(.*)"}}"""))
        assertEquals("SITE_HTML_NO_ITEMS", absent.code)
        assertEquals("items_not_configured", absent.detail.getString("reason"))
        assertTrue(absent.message!!.contains("没配"))

        val blank = failure("<li>a</li>", spec("""{"items":"","fields":{"title":"(.*)"}}"""))
        assertEquals("SITE_HTML_NO_ITEMS", blank.code)
        assertEquals("items_not_configured", blank.detail.getString("reason"))
    }

    @Test
    fun `json null items counts as not configured instead of a literal null regex`() {
        // 编辑站点时清空值会写成 JSON null，optString 给出的是字符串 "null"：
        // 那样会被当成一条合法正则，最后报成"没匹配到"，把配置问题说成站点改版
        val error = failure("<li>a</li>", spec("""{"items":null,"fields":{"title":"(.*)"}}"""))

        assertEquals("SITE_HTML_NO_ITEMS", error.code)
        assertEquals("items_not_configured", error.detail.getString("reason"))
        assertEquals("", error.detail.getString("regex"))
    }

    @Test
    fun `invalid field regex names the offending field`() {
        val error = failure("<li>a</li>", spec("""{"items":"<li>(.*?)</li>","fields":{"image":"re:([a-z"}}"""))

        assertEquals("SITE_HTML_BAD_REGEX", error.code)
        assertEquals("image", error.detail.getString("field"))
        assertEquals("([a-z", error.detail.getString("regex"))
        assertTrue(error.detail.getString("reason").isNotEmpty())
    }

    @Test
    fun `invalid items regex is reported as items`() {
        val error = failure("<li>a</li>", spec("""{"items":"<li>((.*?)</li>","fields":{"title":"(.*)"}}"""))

        assertEquals("SITE_HTML_BAD_REGEX", error.code)
        assertEquals("items", error.detail.getString("field"))
    }

    @Test
    fun `regex without capture group is rejected instead of silently matching nothing`() {
        // 没捕获组的正则多半也没括号，而没括号的值现在按选择器走，所以这两条得用 re: 显式标成正则
        val items = failure("<li>a</li>", spec("""{"items":"re:<li>.*?</li>","fields":{"title":"(.*)"}}"""))
        assertEquals("SITE_HTML_BAD_REGEX", items.code)
        assertEquals("items", items.detail.getString("field"))

        val field = failure("<li>a</li>", spec("""{"items":"<li>(.*?)</li>","fields":{"title":"re:.*"}}"""))
        assertEquals("SITE_HTML_BAD_REGEX", field.code)
        assertEquals("title", field.detail.getString("field"))

        // 空字段名就是空 key，下游按名字取不到，不能悄悄丢掉
        val blankName = failure("<li>a</li>", spec("""{"items":"<li>(.*?)</li>","fields":{"":"(.*)"}}"""))
        assertEquals("SITE_HTML_BAD_REGEX", blankName.code)
        assertTrue(blankName.detail.getString("reason").contains("字段名"))
    }

    @Test
    fun `fields not configured fails instead of returning empty objects`() {
        val error = failure("<li>a</li>", spec("""{"items":"<li>(.*?)</li>"}"""))

        assertEquals("SITE_HTML_NO_FIELDS", error.code)
        assertEquals("fields_not_configured", error.detail.getString("reason"))
    }

    @Test
    fun `resolve_links false keeps relative urls as they are`() {
        val result = SiteHtml.extract(
            """<i>/p/1</i><i>//cdn.example.com/a.jpg</i>""",
            spec("""{"items":"<i>(.*?)</i>","fields":{"value":"(.*)"},"resolve_links":false}"""),
            "https://example.com/news/",
        )

        assertEquals("/p/1", result.items.getJSONObject(0).getString("value"))
        // resolve_links 只管「要不要拼 baseUrl」；协议相对地址仍会被 CardText.clean 补成 https，
        // 那是卡片层依赖的既有行为，不归这个开关管
        assertEquals("https://cdn.example.com/a.jpg", result.items.getJSONObject(1).getString("value"))
        assertFalse(result.notes.has("resolve_links_skipped"))
    }

    @Test
    fun `unusable base url is reported instead of silently keeping relative paths`() {
        val result = SiteHtml.extract(
            """<i>/p/1</i>""",
            spec("""{"items":"<i>(.*?)</i>","fields":{"link":"(.*)"}}"""),
            "",
        )

        assertEquals("/p/1", result.items.getJSONObject(0).getString("link"))
        assertTrue(result.notes.has("resolve_links_skipped"))
        assertTrue(result.notes.getString("resolve_links_skipped").contains("baseUrl"))
    }

    @Test
    fun `page sample is truncated to two hundred characters`() {
        val html = "a".repeat(500)
        val error = failure(html, spec("""{"items":"<li>(.*?)</li>","fields":{"title":"(.*)"}}"""))
        assertEquals(500, error.detail.getInt("html_length"))
        assertEquals(200, error.detail.getString("sample").length)
    }

    @Test
    fun `selector items and fields take text and attributes`() {
        val html = """
            <table><tbody>
              <tr class="athing" id="1">
                <td class="title"><span class="titleline"><a href="/item?id=1">第一条</a></span></td>
                <td class="subtext"><span class="score">128 points</span></td>
              </tr>
              <tr class="athing" id="2">
                <td class="title"><span class="titleline"><a href="https://b.example/2">第二条</a></span></td>
                <td class="subtext"><span class="score">7 points</span></td>
              </tr>
            </tbody></table>
        """.trimIndent()
        val result = SiteHtml.extract(
            html,
            spec(
                """{"items":"tr.athing",
                   "fields":{"title":".titleline a","link":".titleline a@href","score":".score"},
                   "resolve_links":true}""",
            ),
            "https://news.ycombinator.com/",
        )

        assertEquals(2, result.items.length())
        assertEquals(2, result.notes.getInt("items_matched"))
        val first = result.items.getJSONObject(0)
        assertEquals("第一条", first.getString("title"))
        assertEquals("https://news.ycombinator.com/item?id=1", first.getString("link"))
        assertEquals("128 points", first.getString("score"))
        assertEquals("https://b.example/2", result.items.getJSONObject(1).getString("link"))
        assertEquals(0, result.notes.getJSONObject("fields_missing").length())
        assertEquals(0, result.notes.getJSONObject("empty_fields").length())
    }

    @Test
    fun `selector items can mix a forced regex field`() {
        // 必须放在 table 里：Jsoup 按 HTML 规范解析，表格外的裸 <tr> 会被丢掉（正则模式按字节匹配则不会）
        val html = """<table><tbody><tr class="athing"><td><span class="titleline"><a href="/x">标题</a></span></td>""" +
            """<td><span class="score">42 points</span></td></tr></tbody></table>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"tr.athing","fields":{"title":".titleline a","score":"re:>(\\d+) points<"}}"""),
            "https://example.com/",
        )

        val item = result.items.getJSONObject(0)
        assertEquals("标题", item.getString("title"))
        assertEquals("42", item.getString("score"))
        val mode = result.notes.getJSONObject("mode")
        assertEquals("selector", mode.getString("items"))
        assertEquals("selector", mode.getString("title"))
        assertEquals("regex", mode.getString("score"))
    }

    @Test
    fun `regex items can use a selector field on the captured fragment`() {
        val result = SiteHtml.extract(
            """<li><a href="/p/1">第一条</a><span class="score">9</span></li>""",
            spec("""{"items":"<li>(.*?)</li>","fields":{"title":"a","score":".score"}}"""),
            "https://example.com/",
        )

        assertEquals("第一条", result.items.getJSONObject(0).getString("title"))
        assertEquals("9", result.items.getJSONObject(0).getString("score"))
        assertEquals("regex", result.notes.getJSONObject("mode").getString("items"))
        assertEquals("selector", result.notes.getJSONObject("mode").getString("title"))
    }

    @Test
    fun `selector items matching nothing report the selector mode`() {
        val html = "<div>登录后才能查看</div>"
        val error = failure(html, spec("""{"items":"tr.athing","fields":{"title":".titleline a"}}"""))

        assertEquals("SITE_HTML_NO_ITEMS", error.code)
        assertEquals("items_not_matched", error.detail.getString("reason"))
        assertEquals("selector", error.detail.getString("mode"))
        assertEquals("tr.athing", error.detail.getString("selector"))
        // 选择器没命中时不该给 regex 键：那会把调用方引去改正则
        assertFalse(error.detail.has("regex"))
        assertEquals(html.length, error.detail.getInt("html_length"))
        assertTrue(error.detail.getString("sample").contains("登录后才能查看"))
    }

    @Test
    fun `invalid selector is reported as a selector problem`() {
        val items = failure("<tr>a</tr>", spec("""{"items":"tr[","fields":{"title":".a"}}"""))
        assertEquals("SITE_HTML_BAD_SELECTOR", items.code)
        assertEquals("items", items.detail.getString("field"))
        assertEquals("tr[", items.detail.getString("selector"))
        assertTrue(items.detail.getString("reason").isNotEmpty())
        assertTrue(items.message!!.contains("选择器"))

        val field = failure(
            """<tr class="a"><td class="b">x</td></tr>""",
            spec("""{"items":"tr.a","fields":{"title":".b:foo"}}"""),
        )
        assertEquals("SITE_HTML_BAD_SELECTOR", field.code)
        assertEquals("title", field.detail.getString("field"))
    }

    @Test
    fun `items cannot carry an attribute suffix`() {
        val error = failure("""<tr class="a"></tr>""", spec("""{"items":"tr.a@href","fields":{"title":"a"}}"""))

        assertEquals("SITE_HTML_BAD_SELECTOR", error.code)
        assertEquals("items", error.detail.getString("field"))
        assertTrue(error.message!!.contains("@href"))
    }

    @Test
    fun `a field named items can still take an attribute`() {
        // 字段名与条目槽同名不该改变规则：能取属性的是字段，不是那个名字
        val result = SiteHtml.extract(
            """<li class="row"><span class="count" data-count="7">7</span></li>""",
            spec("""{"items":"li.row","fields":{"items":".count@data-count"}}"""),
            "https://example.com/",
        )

        assertEquals("7", result.items.getJSONObject(0).getString("items"))
    }

    @Test
    fun `selector field that finds nothing counts as missing`() {
        val html = """<li class="item"><a href="/a">A</a></li>""" +
            """<li class="item"><a href="/b">B</a><span class="score">9</span></li>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"li.item","fields":{"title":"a","score":".score"}}"""),
            "https://example.com/",
        )

        assertFalse(result.items.getJSONObject(0).has("score"))
        assertEquals("9", result.items.getJSONObject(1).getString("score"))
        val missing = result.notes.getJSONObject("fields_missing")
        assertEquals(1, missing.getInt("score"))
        assertFalse(missing.has("title"))
    }

    @Test
    fun `missing attribute is missing while empty attribute is an empty field`() {
        val html = """<li><a href="">空</a></li><li><a>没有 href</a></li>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"li","fields":{"title":"a","link":"a@href"}}"""),
            "https://example.com/",
        )

        assertEquals("", result.items.getJSONObject(0).getString("link"))
        assertEquals(1, result.notes.getJSONObject("empty_fields").getInt("link"))
        assertFalse(result.items.getJSONObject(1).has("link"))
        assertEquals(1, result.notes.getJSONObject("fields_missing").getInt("link"))
    }

    @Test
    fun `attribute entities are decoded once and tags inside attributes survive`() {
        val html = """<li><a href="/search?q=Tom&amp;Jerry">ok</a></li>""" +
            """<li><a href="/x?q=&amp;lt;b&amp;gt;">tag</a></li>"""
        val result = SiteHtml.extract(
            html,
            spec("""{"items":"li","fields":{"link":"a@href"}}"""),
            "https://example.com/",
        )

        assertEquals("https://example.com/search?q=Tom&Jerry", result.items.getJSONObject(0).getString("link"))
        // 属性里的 &lt;b&gt; 是数据不是标签：解一次实体后原样留着，不能被当标签删掉
        assertEquals("https://example.com/x?q=&lt;b&gt;", result.items.getJSONObject(1).getString("link"))
    }

    @Test
    fun `class list change breaks a hardcoded regex but not a class selector`() {
        val before = """<table><tbody><tr class="athing"><td class="titleline"><a href="/1">第一条</a></td></tr></tbody></table>"""
        // HN 改版：class 从整值 "athing" 变成 "athing submission"
        val after = """<table><tbody><tr class="athing submission"><td class="titleline"><a href="/1">第一条</a></td></tr></tbody></table>"""
        val regexSpec = spec("""{"items":"<tr class=\"athing\">(.*?)</tr>","fields":{"title":"(.*)"}}""")
        val selectorSpec = spec("""{"items":"tr.athing","fields":{"title":".titleline a"}}""")
        val base = "https://news.ycombinator.com/"

        assertEquals(1, SiteHtml.extract(before, regexSpec, base).items.length())
        assertEquals(1, SiteHtml.extract(before, selectorSpec, base).items.length())

        val broken = failure(after, regexSpec, base)
        assertEquals("SITE_HTML_NO_ITEMS", broken.code)
        assertEquals("items_not_matched", broken.detail.getString("reason"))

        val stillWorks = SiteHtml.extract(after, selectorSpec, base)
        assertEquals(1, stillWorks.items.length())
        assertEquals("第一条", stillWorks.items.getJSONObject(0).getString("title"))
    }
}
