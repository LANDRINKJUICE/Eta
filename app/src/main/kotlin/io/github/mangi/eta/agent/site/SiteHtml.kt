package io.github.mangi.eta.agent.site

import java.util.regex.PatternSyntaxException
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Evaluator
import org.jsoup.select.QueryParser
import org.jsoup.select.Selector

/** 提取失败：`code` 给调用方分流，`detail` 带现场（哪个字段、哪条选择器/正则、页面开头）。 */
internal class SiteHtmlException(
    val code: String,
    message: String,
    val detail: JSONObject = JSONObject(),
) : IllegalArgumentException(message)

/** `items` 交给下游的 extract / card / output；`notes` 是诊断信息，成功时也一定给。 */
internal data class SiteHtmlResult(
    val items: JSONArray,
    val notes: JSONObject,
)

/**
 * 纯网页站点的 HTML 提取：把「列表页 HTML」变成引擎后面那套 extract / card / output 能直接吃的 JSON 数组。
 *
 * 站点声明长这样（选择器是主推写法）：
 * ```
 * "html": {
 *   "items": "tr.athing",
 *   "fields": { "title": ".titleline a", "link": ".titleline a@href" },
 *   "resolve_links": true
 * }
 * ```
 * 老的纯正则写法照样能用：`"items": "<li class=\"item\">(.*?)</li>"`，第 1 个捕获组是一条记录。
 *
 * ## 选择器还是正则（只看值本身，不猜）
 * 1. 值以 `re:` 开头 → 正则（显式标注：出错时按正则报，例如 `re:>(\d+) points<`）；
 * 2. 值同时含 `(` 和 `)` → 正则（兼容历史写法，现有站点 JSON 与文档示例全是这种）；
 * 3. 其余 → CSS 选择器。
 *
 * 代价是带括号的伪类（`:nth-child(2)`、`:not(.x)`）会被判成正则。notes 里的 `mode` 会写明每一项
 * 实际走的是哪条路，判错时能一眼看出来。
 *
 * 字段值：`@href` / `@src` / `@data-xxx` 后缀取属性，没有后缀取元素文本（`Element.text()`，自动压空白）。
 * 字段选择器在**条目元素内部**找（Jsoup 的 `select` 连元素自己一起算）。
 *
 * ## 混合用法
 * - 选择器条目 + `re:` 字段：正则跑在条目的内部 HTML 上（`Element.html()`，与正则条目的捕获组同口径）。
 *   那是 Jsoup 规范化后的 HTML（属性统一双引号、实体转义），不是原始字节。
 * - 正则条目 + 选择器字段：捕获组那段 HTML 会被解析成片段再选。
 *
 * 这里是纯函数：不碰 Android API、不读文件、不发请求，单测直接跑在 JVM 上。
 *
 * ## 失败（都带 code，不笼统报「解析失败」）
 * - [CODE_BAD_SELECTOR] `{"field":"items"|字段名,"selector":"…","reason":"Jsoup 异常信息"}`——
 *   选择器语法错、值为空，或 `items` 带了 `@属性` 后缀。**不复用 [CODE_BAD_REGEX]**：那会让调用方
 *   以为该去改正则，方向就错了。`selector` 是去掉 `@属性` 后真正交给 Jsoup 的那段。
 * - [CODE_BAD_REGEX] `{"field":…,"regex":…,"reason":…}`——正则语法错、正则为空、或**没有捕获组**
 *   （没捕获组就拿不到值，放过去只会变成「每条都缺这个字段」）。
 * - [CODE_NO_ITEMS] `{"reason":"items_not_configured"|"items_not_matched","html_length":N,"sample":"前 200 字"}`；
 *   `items_not_matched` 另有 `mode`，并按模式只给 `selector` 或 `regex` 之一（回显站点写的那段值）。
 *   `html.items` 没配（缺失、空串、JSON null）与「配了但一条都没命中」是两种完全不同的故障
 *   （前者是站点定义写错，后者是站点改版或写法写错），所以共用这个 code 但用 `reason` 区分，
 *   异常 message 里也分别写明。**调用方靠 `reason` 分流，别只看 code。**
 * - [CODE_NO_FIELDS] `{"reason":"fields_not_configured","items":…,"items_mode":…}`——
 *   `fields` 缺失或空。此时每条记录都是 `{}`，卡片上是一片空白，不能当成功返回。
 *
 * ## notes（成功也一定给，不静默）
 * ```
 * { "items_matched": 12,
 *   "mode": {"items": "selector", "title": "selector", "score": "regex"},  // 每项实际走的模式
 *   "fields_missing": {"image": 3},   // 该字段在多少条记录里没取到（只列非零的）
 *   "empty_fields": {"title": 2},     // 取到了但清洗后是空串（同样只列非零的）
 *   "resolve_links_skipped": "…" }    // 只在 resolve_links 要开但 baseUrl 不是绝对地址时出现
 * ```
 * `fields_missing` / `empty_fields` 恒存在（没命中时是空对象），`mode` 恒存在（至少含 `items`），
 * 调用方不用判 key 在不在。
 * 取到了但清洗后为空的字段**照样写进 JSON**（值是 `""`）：这个字段确实存在，只是页面里没内容，
 * 删掉它会让下游分不清「没有这个字段」和「字段是空的」。
 *
 * ## 已知取舍
 * - 正则模式下 `items` 与所有 `fields` 都按 `DOT_MATCHES_ALL` 编译，`.` 能跨行（列表项几乎都是多行的）。
 * - 相对地址只补「像地址」的写法（`//`、`/`、`./`、`../`）。字段里也有纯文本（标题、作者），
 *   一律当相对路径拼会把「12月8日 光遇」变成 `https://example.com/news/12月8日 光遇`。
 * - `resolve_links:false` 只关掉「拼 baseUrl」这一步；`//cdn/x.jpg` 仍会被补成 `https:`，
 *   那是卡片层依赖的既有行为，不归这个开关管。
 * - 选择器取属性时不跑 [CardText.clean]：Jsoup 在 `attr()` 时已经解过实体，再解一次会把
 *   `&amp;lt;b&amp;gt;` 变成 `<b>` 再当标签删掉；属性里也没有标签可剥。
 * - 选择器模式按 HTML 规范建树，正则模式按字节匹配：表格外的裸 `<tr>`、`<td>` 会被 Jsoup 丢掉
 *   （浏览器也一样），这类不合法页面只能继续用正则。
 * - 选择器字段没取到（元素没命中、或属性不存在）计入 `fields_missing`；取到了但是空串
 *   （`<a href="">`）计入 `empty_fields` 并照样写进 JSON。
 * - JVM 正则没有超时。灾难性回溯只能靠站点定义作者写对（别把 `(.*)*` 这种嵌套量词放进 `items`）；
 *   引擎侧只能做三件事：`DOT_MATCHES_ALL`、单次 `findAll` 扫描、把回溯导致的 `StackOverflowError`
 *   转成 [CODE_BAD_REGEX]——否则表现是进程直接崩，什么都查不到。
 */
internal object SiteHtml {
    const val CODE_BAD_REGEX = "SITE_HTML_BAD_REGEX"
    const val CODE_BAD_SELECTOR = "SITE_HTML_BAD_SELECTOR"
    const val CODE_NO_ITEMS = "SITE_HTML_NO_ITEMS"
    const val CODE_NO_FIELDS = "SITE_HTML_NO_FIELDS"

    /** 失败详情里带多少字 HTML 原文：够看出是空页、登录墙还是改版，又不至于把整页塞进日志。 */
    private const val SAMPLE_CHARS = 200

    private const val REASON_ITEMS_NOT_CONFIGURED = "items_not_configured"
    private const val REASON_ITEMS_NOT_MATCHED = "items_not_matched"
    private const val REASON_FIELDS_NOT_CONFIGURED = "fields_not_configured"

    /** 显式标正则：判错方向时（例如 `.*`）靠它把错误指向正则，而不是让调用方去改选择器。 */
    private const val REGEX_PREFIX = "re:"
    private const val SELECTOR_PREFIX = "css:"
    private const val MODE_SELECTOR = "selector"
    private const val MODE_REGEX = "regex"

    /** 属性名的合法形状：`@` 后面不是一整个属性名时整段都当选择器，别把 `a[href*="@"]` 拆坏。 */
    private val ATTRIBUTE_NAME = Regex("[A-Za-z_:][-A-Za-z0-9_:.]*")

    private val ABSOLUTE_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")

    fun extract(html: String, spec: JSONObject, baseUrl: String): SiteHtmlResult {
        val itemsValue = rawText(spec, "items").trim()
        val fields = spec.optJSONObject("fields") ?: JSONObject()
        val fieldNames = fields.keys().asSequence().toList()
        if (itemsValue.isBlank()) {
            throw SiteHtmlException(
                CODE_NO_ITEMS,
                "html.items 没配（缺失或空串）：纯网页站点必须给出「一条记录」的选择器（或 re: 正则），" +
                    "否则列表页拆不出条目，只会得到一个空数组",
                JSONObject()
                    .put("reason", REASON_ITEMS_NOT_CONFIGURED)
                    .put("regex", "")
                    .put("html_length", html.length)
                    .put("sample", sample(html)),
            )
        }
        // 字段名就是输出 JSON 的 key：空的 key 没法被下游按名字取，直接报配置错误比悄悄丢掉这个字段好。
        val blankField = fieldNames.firstOrNull { it.isBlank() }
        if (blankField != null) {
            throw badRegex("(空字段名)", rawText(fields, blankField), "字段名就是输出 JSON 的 key，不能为空")
        }
        // 先把所有取法编译/解析完：站点定义写错要立刻报，不能等翻到真有数据的那一页才炸。
        val itemsPlan = expressionFor("items", itemsValue, allowAttribute = false)
        val fieldPlans = fieldNames.map {
            FieldPlan(it, expressionFor(it, rawText(fields, it), allowAttribute = true))
        }

        if (fieldPlans.isEmpty()) {
            throw SiteHtmlException(
                CODE_NO_FIELDS,
                "html.fields 没配：只拆出记录但没有字段选择器，每条记录都是空对象",
                JSONObject()
                    .put("reason", REASON_FIELDS_NOT_CONFIGURED)
                    .put("items", itemsPlan.expression)
                    .put("items_mode", itemsPlan.mode),
            )
        }

        val records = when (val plan = itemsPlan) {
            is RegexExpression -> regexRecords(plan, html)
            is SelectorExpression -> selectAll(Jsoup.parse(html), plan, "items").map { Record(it, "") }
        }
        if (records.isEmpty()) throw noItems(itemsPlan, html)

        val resolveLinks = spec.optBoolean("resolve_links", true)
        val base = if (resolveLinks) BaseUrl.parse(baseUrl) else null
        val notes = JSONObject().put("items_matched", records.size)
        val missing = JSONObject()
        val empty = JSONObject()
        if (resolveLinks && base == null) {
            // 相对地址补不全必须说出来：否则卡片上是一串 /_next/image?url=… 这种根本下载不了的路径。
            notes.put("resolve_links_skipped", "baseUrl 不是绝对 http(s) 地址：$baseUrl")
        }

        val items = JSONArray()
        for (record in records) {
            val item = JSONObject()
            for (plan in fieldPlans) {
                val value = readField(plan, record, base)
                if (value == null) {
                    bump(missing, plan.name)
                    continue
                }
                if (value.isEmpty()) bump(empty, plan.name)
                item.put(plan.name, value)
            }
            items.put(item)
        }
        notes.put("mode", modes(itemsPlan, fieldPlans))
        notes.put("fields_missing", missing)
        notes.put("empty_fields", empty)
        return SiteHtmlResult(items = items, notes = notes)
    }

    /**
     * 把站点里写的一个值变成可执行的取法。
     *
     * 空值直接报错：它既不是选择器也不是正则，放过去只会变成「每条都缺这个字段」，
     * 而调用方会以为站点改版了。
     */
    private fun expressionFor(field: String, value: String, allowAttribute: Boolean): Expression {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) throw blankExpression(field)
        return if (modeOf(trimmed) == MODE_REGEX) {
            val pattern = trimmed.removePrefix(REGEX_PREFIX).trim()
            RegexExpression(pattern, compile(pattern, field))
        } else {
            selectorExpression(field, trimmed.removePrefix(SELECTOR_PREFIX).trim(), allowAttribute)
        }
    }

    /**
     * 选择器 vs 正则：只看值本身，同一个值永远落到同一个模式——模型改一个字不该让模式悄悄翻转。
     *
     * `re:` 是显式逃生门（正则里没有括号时只能靠它）；含一对括号则沿用历史写法
     * （现有站点 JSON 与文档示例全是这种），不要求改写。
     */
    private fun modeOf(value: String): String {
        if (value.startsWith(REGEX_PREFIX)) return MODE_REGEX
        // `css:` 是给带括号的选择器用的逃生门：`:not(.x)` / `:nth-child(2)` 含括号，
        // 不加前缀会被误判成正则，报 BAD_REGEX 让人去改一个根本不是正则的东西。
        if (value.startsWith(SELECTOR_PREFIX)) return MODE_SELECTOR
        if ('(' in value && ')' in value) return MODE_REGEX
        return MODE_SELECTOR
    }

    /**
     * 选择器 + 可选的 `@属性` 后缀。
     *
     * 只在 `@` 后面是一整个合法属性名时才拆：选择器里合法出现的 `@`（`a[href*="@"]`）不能被当成后缀。
     * `allowAttribute` 按「条目槽/字段槽」传，不按字段名判断——字段名叫 `items` 也照样能取属性。
     */
    private fun selectorExpression(field: String, value: String, allowAttribute: Boolean): SelectorExpression {
        val at = value.lastIndexOf('@')
        val hasAttribute = at > 0 && ATTRIBUTE_NAME.matches(value.substring(at + 1))
        val selector = if (hasAttribute) value.substring(0, at).trim() else value
        val attribute = if (hasAttribute) value.substring(at + 1) else null
        if (!allowAttribute && attribute != null) {
            throw badSelector(field, selector, "items 要的是条目元素本身，不能带 @$attribute 后缀；属性在 fields 里取")
        }
        val evaluator = guardedSelect(field, selector) { QueryParser.parse(selector) }
        return SelectorExpression(selector, evaluator, attribute)
    }

    /**
     * Jsoup 的选择器语法错统一转成 [CODE_BAD_SELECTOR]：让调用方知道该去改选择器，
     * 而不是按 [CODE_BAD_REGEX] 去改正则——那是完全不同的修法。
     */
    private fun <T> guardedSelect(field: String, expression: String, select: () -> T): T = try {
        select()
    } catch (error: IllegalStateException) {
        throw badSelector(field, expression, error.message ?: "Jsoup 拒绝了这段选择器")
    } catch (overflow: StackOverflowError) {
        throw badSelector(field, expression, "选择器嵌套过深导致栈溢出")
    }

    private fun regexRecords(plan: RegexExpression, html: String): List<Record> {
        val records = mutableListOf<Record>()
        try {
            for (match in plan.regex.findAll(html)) records += Record(null, match.groupValues[1])
        } catch (overflow: StackOverflowError) {
            throw backtracking("items", plan.regex.pattern)
        }
        return records
    }

    private fun selectAll(root: Element, plan: SelectorExpression, field: String): List<Element> =
        guardedSelect(field, plan.expression) { Selector.select(plan.evaluator, root) }

    private fun readField(plan: FieldPlan, record: Record, base: BaseUrl?): String? =
        when (val expression = plan.expression) {
            is RegexExpression -> findGroup(expression.regex, record.html, plan.name)?.let { textValue(it, base) }
            is SelectorExpression -> readSelector(record.node, expression, plan.name)?.let { raw ->
                if (expression.attribute == null) textValue(raw, base) else attributeValue(raw, base)
            }
        }

    private fun readSelector(record: Element, plan: SelectorExpression, field: String): String? {
        val target = selectAll(record, plan, field).firstOrNull() ?: return null
        val attribute = plan.attribute ?: return target.text()
        // 属性不存在与「属性是空串」是两件事：前者是页面没给这个值，后者给了但是空的。
        return if (target.hasAttr(attribute)) target.attr(attribute) else null
    }

    /**
     * 文本字段：先补协议再清洗。
     *
     * [CardText.clean] 会把 `//cdn/x.jpg` 硬写成 `https:`；页面本身是 http 时图片就挂了，
     * 所以协议相对的地址先用页面自己的协议补全，再交给 clean 去解实体、剥标签。
     */
    private fun textValue(raw: String, base: BaseUrl?): String {
        val seeded = if (base != null && raw.startsWith("//")) "${base.scheme}:$raw" else raw
        val cleaned = CardText.clean(seeded)
        return base?.resolve(cleaned) ?: cleaned
    }

    /**
     * 属性字段：不跑 [CardText.clean]。
     *
     * Jsoup 在 `attr()` 时已经解过实体，再解一次会把 `&amp;lt;b&amp;gt;` 变成 `<b>` 再当标签删掉；
     * 属性里本来也没有标签可剥。这里只补 clean 里那条卡片层依赖的协议相对地址规则。
     */
    private fun attributeValue(raw: String, base: BaseUrl?): String {
        val trimmed = raw.trim()
        val seeded = if (base != null && trimmed.startsWith("//")) "${base.scheme}:$trimmed" else trimmed
        val withScheme = if (seeded.startsWith("//")) "https:$seeded" else seeded
        return base?.resolve(withScheme) ?: withScheme
    }

    private fun compile(pattern: String, field: String): Regex {
        if (pattern.isBlank()) throw badRegex(field, pattern, "正则为空")
        val regex = try {
            Regex(pattern, RegexOption.DOT_MATCHES_ALL)
        } catch (error: PatternSyntaxException) {
            throw badRegex(field, pattern, error.message ?: "正则语法错误")
        } catch (error: IllegalArgumentException) {
            // Kotlin 的 Regex 在不同版本上对编译失败可能再包一层，两种都收下。
            throw badRegex(field, pattern, error.message ?: "正则语法错误")
        }
        if (captureGroupCount(pattern) < 1) {
            throw badRegex(field, pattern, "没有捕获组：第 1 个捕获组才是要取的值")
        }
        return regex
    }

    /**
     * 数捕获组。自己扫而不是调 `Pattern.groupCount()`：后者在本工程的编译目标上解析不到，
     * 而空串探测又不可靠（很多正则不匹配空串，会把有捕获组的正则误判成没有）。
     */
    private fun captureGroupCount(pattern: String): Int {
        var count = 0
        var index = 0
        var inClass = false
        while (index < pattern.length) {
            when (pattern[index]) {
                '\\' -> index++
                ']' -> if (inClass) inClass = false
                '[' -> if (!inClass) inClass = true
                '(' -> if (!inClass) {
                    val next = pattern.getOrNull(index + 1)
                    if (next != '?') {
                        count++
                    } else if (pattern.startsWith("(?<", index) &&
                        !pattern.startsWith("(?<=", index) &&
                        !pattern.startsWith("(?<!", index)
                    ) {
                        count++ // 命名捕获组
                    }
                }
                else -> Unit
            }
            index++
        }
        return count
    }

    private fun findGroup(regex: Regex, record: String, field: String): String? = try {
        regex.find(record)?.groupValues?.getOrNull(1)
    } catch (overflow: StackOverflowError) {
        throw backtracking(field, regex.pattern)
    }

    private fun bump(counter: JSONObject, key: String) {
        counter.put(key, counter.optInt(key, 0) + 1)
    }

    /**
     * 编辑站点时把值清空会写成 JSON `null`，而 `optString` 会给出字符串 `"null"`——
     * 当正则用只会静默匹配不到，所以这里把 null 还原成空串，让"没配"和"配了个 null"都走同一条报错。
     */
    private fun rawText(source: JSONObject, key: String): String {
        val value = source.opt(key) ?: return ""
        if (value == JSONObject.NULL) return ""
        return value.toString()
    }

    private fun sample(html: String): String {
        if (html.length <= SAMPLE_CHARS) return html
        // 截断点落在代理对中间会切出半个字符，org.json 会把它原样写进 detail。
        val end = if (Character.isHighSurrogate(html[SAMPLE_CHARS - 1])) SAMPLE_CHARS - 1 else SAMPLE_CHARS
        return html.substring(0, end)
    }

    /** 每项实际走的模式：站点 JSON 里混用两种写法时，这是唯一能看出「为什么这条没取到」的线索。 */
    private fun modes(items: Expression, fields: List<FieldPlan>): JSONObject {
        val byMode = JSONObject().put("items", items.mode)
        for (field in fields) byMode.put(field.name, field.expression.mode)
        return byMode
    }

    /** 详情里回显站点写的那段值，名字随模式变：看到 `regex` 才会去改正则，看到 `selector` 才会去改选择器。 */
    private fun expressionKey(mode: String) = if (mode == MODE_REGEX) "regex" else "selector"

    private fun noItems(plan: Expression, html: String): SiteHtmlException {
        val label = if (plan.mode == MODE_REGEX) "正则" else "选择器"
        return SiteHtmlException(
            CODE_NO_ITEMS,
            "html.items 在 ${html.length} 字的 HTML 里一条都没匹配到：$label「${plan.expression}」" +
                "（站点改版、需要登录、或${label}写错；页面开头见 detail.sample）",
            JSONObject()
                .put("reason", REASON_ITEMS_NOT_MATCHED)
                .put("mode", plan.mode)
                .put(expressionKey(plan.mode), plan.expression)
                .put("html_length", html.length)
                .put("sample", sample(html)),
        )
    }

    private fun blankExpression(field: String) = SiteHtmlException(
        CODE_BAD_SELECTOR,
        "html 里「$field」是空值：这里要写 CSS 选择器（例如 .titleline a、.titleline a@href），" +
            "要写正则请加 re: 前缀；带括号的选择器（如 :not(.x)）请加 css: 前缀",
        JSONObject().put("field", field).put("selector", "").put("reason", "值为空"),
    )

    private fun badSelector(field: String, selector: String, reason: String) = SiteHtmlException(
        CODE_BAD_SELECTOR,
        "html 里「$field」的选择器用不了：$reason（选择器：$selector）——" +
            "这段按 CSS 选择器解析，别按正则改；要写正则请加 re: 前缀；带括号的选择器请加 css: 前缀",
        JSONObject().put("field", field).put("selector", selector).put("reason", reason),
    )

    private fun badRegex(field: String, regex: String, reason: String) = SiteHtmlException(
        CODE_BAD_REGEX,
        "html 里「$field」的正则用不了：$reason（正则：$regex）",
        JSONObject().put("field", field).put("regex", regex).put("reason", reason),
    )

    private fun backtracking(field: String, regex: String) = badRegex(
        field,
        regex,
        "回溯过深导致栈溢出，换个不带嵌套量词的正则（例如把 (.*)* 改成 (.*?)）",
    )

    /** 站点里写的一个取法：正则取第 1 个捕获组，选择器取文本或某个属性。 */
    private sealed interface Expression {
        val mode: String

        /** 真正被解析的那段：正则去掉 `re:` 前缀，选择器去掉 `@属性` 后缀。报错回显它，模型才改得动。 */
        val expression: String
    }

    private class RegexExpression(
        override val expression: String,
        val regex: Regex,
    ) : Expression {
        override val mode: String = MODE_REGEX
    }

    private class SelectorExpression(
        override val expression: String,
        val evaluator: Evaluator,
        val attribute: String?,
    ) : Expression {
        override val mode: String = MODE_SELECTOR
    }

    private class FieldPlan(val name: String, val expression: Expression)

    /**
     * 一条记录。选择器模式留着元素本身（字段选择器直接在它上面跑，不用回写 HTML）；
     * 正则模式只有捕获组那段 HTML。两边都按需转换：纯选择器站点不必为每个条目白跑一次 `html()`，
     * 纯正则站点也不必白建一个文档。
     */
    private class Record(private val element: Element?, private val capturedHtml: String) {
        val node: Element by lazy { element ?: Jsoup.parseBodyFragment(capturedHtml).body() }
        val html: String by lazy { element?.html() ?: capturedHtml }
    }

    /**
     * 相对地址补全。
     *
     * 手写而不用 `java.net.URI`：页面里的 href 经常带空格、中文、没转义的 `[`，
     * URI 构造函数直接抛异常，而这些地址在浏览器里是能用的。
     */
    private data class BaseUrl(val scheme: String, val authority: String, val path: String) {
        val origin: String get() = "$scheme://$authority"

        /** 不像地址的值原样返回：字段里还有标题这类纯文本。 */
        fun resolve(reference: String): String {
            if (reference.isEmpty()) return reference
            if (reference.startsWith("//")) return "$scheme:$reference"
            if (ABSOLUTE_SCHEME.containsMatchIn(reference)) return reference
            if (reference.startsWith("/")) return origin + reference
            if (!reference.startsWith("./") && !reference.startsWith("../")) return reference
            val cut = reference.indexOfFirst { it == '?' || it == '#' }
            val relativePath = if (cut < 0) reference else reference.substring(0, cut)
            val tail = if (cut < 0) "" else reference.substring(cut)
            return origin + normalize(path.substring(0, path.lastIndexOf('/') + 1) + relativePath) + tail
        }

        companion object {
            fun parse(url: String): BaseUrl? {
                val trimmed = url.trim()
                val separator = trimmed.indexOf("://")
                if (separator <= 0) return null
                val scheme = trimmed.substring(0, separator).lowercase()
                if (scheme != "http" && scheme != "https") return null
                val rest = trimmed.substring(separator + 3)
                val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
                val authority = if (authorityEnd < 0) rest else rest.substring(0, authorityEnd)
                if (authority.isEmpty()) return null
                val path = if (authorityEnd < 0) {
                    "/"
                } else {
                    rest.substring(authorityEnd).substringBefore('?').substringBefore('#').ifEmpty { "/" }
                }
                return BaseUrl(scheme, authority, path)
            }

            private fun normalize(path: String): String {
                val segments = ArrayDeque<String>()
                for (segment in path.split('/')) {
                    when (segment) {
                        "", "." -> Unit
                        ".." -> if (segments.isNotEmpty()) segments.removeLast()
                        else -> segments.addLast(segment)
                    }
                }
                return "/" + segments.joinToString("/")
            }
        }
    }
}
