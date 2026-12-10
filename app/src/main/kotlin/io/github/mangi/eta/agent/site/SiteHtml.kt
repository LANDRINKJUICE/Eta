package io.github.mangi.eta.agent.site

import java.util.regex.PatternSyntaxException
import org.json.JSONArray
import org.json.JSONObject

/** 提取失败：`code` 给调用方分流，`detail` 带现场（哪个字段、哪条正则、页面开头）。 */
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
 * 站点声明长这样：
 * ```
 * "html": {
 *   "items": "<正则，第 1 个捕获组是一条记录>",
 *   "fields": { "title": "<正则，第 1 个捕获组是字段值>", "link": "…", "image": "…" },
 *   "resolve_links": true
 * }
 * ```
 *
 * 这里是纯函数：不碰 Android API、不读文件、不发请求，单测直接跑在 JVM 上。
 *
 * ## 失败（都带 code，不笼统报「解析失败」）
 * - [CODE_BAD_REGEX] `{"field":"items"|字段名,"regex":"…","reason":"…"}`——
 *   正则语法错、正则为空、或**没有捕获组**（没捕获组就拿不到值，放过去只会变成「每条都缺这个字段」）。
 * - [CODE_NO_ITEMS] `{"reason":"items_not_configured"|"items_not_matched","regex":"…","html_length":N,"sample":"前 200 字"}`。
 *   `html.items` 没配（缺失、空串、JSON null）与「配了但一条都没匹配到」是两种完全不同的故障
 *   （前者是站点定义写错，后者是站点改版或正则写错），所以共用这个 code 但用 `reason` 区分，
 *   异常 message 里也分别写明。**调用方靠 `reason` 分流，别只看 code。**
 * - [CODE_NO_FIELDS] `{"reason":"fields_not_configured","items_regex":"…"}`——
 *   `fields` 缺失或空。此时每条记录都是 `{}`，卡片上是一片空白，不能当成功返回。
 *
 * ## notes（成功也一定给，不静默）
 * ```
 * { "items_matched": 12,
 *   "fields_missing": {"image": 3},   // 该字段在多少条记录里没匹配到（只列非零的）
 *   "empty_fields": {"title": 2},     // 匹配到了但清洗后是空串（同样只列非零的）
 *   "resolve_links_skipped": "…" }    // 只在 resolve_links 要开但 baseUrl 不是绝对地址时出现
 * ```
 * `fields_missing` / `empty_fields` 恒存在（没命中时是空对象），调用方不用判 key 在不在。
 * 匹配到但清洗后为空的字段**照样写进 JSON**（值是 `""`）：这个字段确实存在，只是页面里没内容，
 * 删掉它会让下游分不清「没有这个字段」和「字段是空的」。
 *
 * ## 已知取舍
 * - `items` 与所有 `fields` 都按 `DOT_MATCHES_ALL` 编译，`.` 能跨行（列表项几乎都是多行的）。
 * - 相对地址只补「像地址」的写法（`//`、`/`、`./`、`../`）。字段里也有纯文本（标题、作者），
 *   一律当相对路径拼会把「12月8日 光遇」变成 `https://example.com/news/12月8日 光遇`。
 * - `resolve_links:false` 只关掉「拼 baseUrl」这一步；`//cdn/x.jpg` 仍会被 [CardText.clean]
 *   补成 `https:`，那是卡片层依赖的既有行为，不归这个开关管。
 * - JVM 正则没有超时。灾难性回溯只能靠站点定义作者写对（别把 `(.*)*` 这种嵌套量词放进 `items`）；
 *   引擎侧只能做三件事：`DOT_MATCHES_ALL`、单次 `findAll` 扫描、把回溯导致的 `StackOverflowError`
 *   转成 [CODE_BAD_REGEX]——否则表现是进程直接崩，什么都查不到。
 */
internal object SiteHtml {
    const val CODE_BAD_REGEX = "SITE_HTML_BAD_REGEX"
    const val CODE_NO_ITEMS = "SITE_HTML_NO_ITEMS"
    const val CODE_NO_FIELDS = "SITE_HTML_NO_FIELDS"

    /** 失败详情里带多少字 HTML 原文：够看出是空页、登录墙还是改版，又不至于把整页塞进日志。 */
    private const val SAMPLE_CHARS = 200

    private const val REASON_ITEMS_NOT_CONFIGURED = "items_not_configured"
    private const val REASON_ITEMS_NOT_MATCHED = "items_not_matched"
    private const val REASON_FIELDS_NOT_CONFIGURED = "fields_not_configured"

    private val ABSOLUTE_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")

    fun extract(html: String, spec: JSONObject, baseUrl: String): SiteHtmlResult {
        val itemsPattern = rawText(spec, "items").trim()
        val fields = spec.optJSONObject("fields") ?: JSONObject()
        val fieldNames = fields.keys().asSequence().toList()
        if (itemsPattern.isBlank()) {
            throw SiteHtmlException(
                CODE_NO_ITEMS,
                "html.items 没配（缺失或空串）：纯网页站点必须给出「一条记录」的正则，" +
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
        // 先把所有正则编译完：站点定义写错要立刻报，不能等翻到真有数据的那一页才炸。
        val itemsRegex = compile(itemsPattern, "items")
        val fieldRegexes = fieldNames.map { name -> name to compile(rawText(fields, name), name) }

        if (fieldRegexes.isEmpty()) {
            throw SiteHtmlException(
                CODE_NO_FIELDS,
                "html.fields 没配：只拆出记录但没有字段正则，每条记录都是空对象",
                JSONObject()
                    .put("reason", REASON_FIELDS_NOT_CONFIGURED)
                    .put("items_regex", itemsPattern),
            )
        }

        val records = mutableListOf<String>()
        try {
            for (match in itemsRegex.findAll(html)) records += match.groupValues[1]
        } catch (overflow: StackOverflowError) {
            throw backtracking("items", itemsPattern)
        }
        if (records.isEmpty()) {
            throw SiteHtmlException(
                CODE_NO_ITEMS,
                "html.items 在 ${html.length} 字的 HTML 里一条都没匹配到：正则「$itemsPattern」" +
                    "（站点改版、需要登录、或正则写错；页面开头见 detail.sample）",
                JSONObject()
                    .put("reason", REASON_ITEMS_NOT_MATCHED)
                    .put("regex", itemsPattern)
                    .put("html_length", html.length)
                    .put("sample", sample(html)),
            )
        }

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
            for ((name, regex) in fieldRegexes) {
                val value = findGroup(regex, record, name)
                if (value == null) {
                    bump(missing, name)
                    continue
                }
                val cleaned = fieldValue(value, base)
                if (cleaned.isEmpty()) bump(empty, name)
                item.put(name, cleaned)
            }
            items.put(item)
        }
        notes.put("fields_missing", missing)
        notes.put("empty_fields", empty)
        return SiteHtmlResult(items = items, notes = notes)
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

    /**
     * 先补协议再清洗。
     *
     * [CardText.clean] 会把 `//cdn/x.jpg` 硬写成 `https:`；页面本身是 http 时图片就挂了，
     * 所以协议相对的地址先用页面自己的协议补全，再交给 clean 去解实体、剥标签。
     */
    private fun fieldValue(raw: String, base: BaseUrl?): String {
        val seeded = if (base != null && raw.startsWith("//")) "${base.scheme}:$raw" else raw
        val cleaned = CardText.clean(seeded)
        return base?.resolve(cleaned) ?: cleaned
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
