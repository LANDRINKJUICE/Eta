package io.github.mangi.eta.agent.site

import org.json.JSONObject

/**
 * 发请求前的"缺什么"检查。
 *
 * 关键设计：**签名变量不是调用参数**。
 * `sign_inputs` 的键（k / apiKey / apiSecret…）是给签名表达式用的变量名，
 * `headers` 里也可能直接引用它们（`"X-Sig": "${k}"`）。这些都不该被当成"缺参数"。
 *
 * 以前这段逻辑写在 Runner 里、还额外拿 sign_expr 的变量名去比参数表，
 * 结果 `sign_inputs:{k:"${secret.x}"}` 会被误报成"缺少参数 k"。
 * 现在把规则收敛到这里：只有"模板里引用了、但 values 与 sign_inputs 都没有"才算缺。
 */
internal object SitePrecheck {
    private val DERIVED_KEYS = setOf(
        "ts", "ts_ms", "nonce", "uuid", "method", "path", "origin", "host",
        "query_string", "body", "token", "i", "item",
    )

    /** 解析后的签名变量（供签名表达式使用）。 */
    fun resolveSignInputs(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
    ): Map<String, String> {
        val inputs = signInputsOf(operation, step)
        if (inputs.isEmpty()) return emptyMap()
        return inputs.mapValues { (_, template) -> Template.apply(template, values) }
    }

    /**
     * 签名变量自身的问题：引用了没有值的 secret/参数，或解析结果为空。
     *
     * 必须在算签名前拦下——否则会算出一个"看起来对"的签名照发，站点只回 401/403，很难查。
     * 注意：这里报的是"签名变量 k 引用了 secret.mykey"，不是"缺参数 k"。
     */
    fun signInputsProblem(
        operation: SiteOperation,
        step: JSONObject,
        values: Map<String, String>,
    ): String? {
        val inputs = signInputsOf(operation, step)
        if (inputs.isEmpty()) return null
        val brokenRefs = mutableListOf<String>()
        val blanks = mutableListOf<String>()
        inputs.forEach { (name, template) ->
            if (template.isBlank()) return@forEach
            val unresolved = Template.unresolved(template, values).filter { it !in DERIVED_KEYS }
            if (unresolved.isNotEmpty()) {
                brokenRefs += unresolved
                return@forEach
            }
            if (Template.apply(template, values).isEmpty()) blanks += name
        }
        if (brokenRefs.isEmpty() && blanks.isEmpty()) return null
        return buildString {
            if (brokenRefs.isNotEmpty()) {
                append("签名变量引用了没有值的：").append(brokenRefs.distinct().joinToString("、"))
                nearMiss(brokenRefs.filter { it.startsWith("secret.") }.map { it.removePrefix("secret.") }, values)
                    ?.let { append("；").append(it) }
                append("。检查 secrets / 参数是否提供了它。")
            }
            if (blanks.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                append("签名变量为空：").append(blanks.joinToString("、"))
                append("；对应 secret 可能被设成了空值。")
            }
        }
    }

    private fun signInputsOf(operation: SiteOperation, step: JSONObject): Map<String, String> {
        val objectValue = step.optJSONObject("sign_inputs")
        if (objectValue != null) {
            return buildMap { objectValue.keys().forEach { put(it, objectValue.optString(it)) } }
        }
        return operation.request.signInputs
    }

    /** 名字写错（大小写/下划线）提示：定义要 apiKey，你设的是 api_key。 */
    private fun nearMiss(wanted: List<String>, values: Map<String, String>): String? {
        if (wanted.isEmpty()) return null
        val available = values.keys.filter { it.startsWith("secret.") }.map { it.removePrefix("secret.") }
        val hits = wanted.mapNotNull { want ->
            val normalized = want.lowercase().replace("_", "")
            val hit = available.firstOrNull { it.lowercase().replace("_", "") == normalized && it != want }
            if (hit == null) null else "定义要「$want」，你设的是「$hit」"
        }.distinct()
        return if (hits.isEmpty()) null else "注意：" + hits.joinToString("；")
    }

    fun missing(operation: SiteOperation, step: JSONObject, values: Map<String, String>): String? {
        val templates = mutableListOf<String>()
        templates += step.optString("url").ifBlank { operation.request.url }
        val query = step.optJSONObject("query")
        if (query != null) {
            query.keys().forEach { templates += query.optString(it) }
        } else {
            operation.request.query.values.forEach { templates += it }
        }
        templates += bodyTemplate(operation, step)
        templates += step.optString("sign_source").ifBlank { operation.request.signSource }
        step.optJSONObject("headers")?.let { headers ->
            headers.keys().forEach { templates += headers.optString(it) }
        }

        val signInputs = step.optJSONObject("sign_inputs")
            ?: JSONObject().also { obj -> operation.request.signInputs.forEach { (k, v) -> obj.put(k, v) } }
        val signInputKeys = signInputs.keys().asSequence().toSet()

        val templateMissing = templates
            .flatMap { Template.unresolved(it, values) }
            .filter { it !in DERIVED_KEYS && it !in signInputKeys }

        val secretNames = templates.flatMap { secretRefsIn(it) }.distinct()
        val secretMissing = secretNames.filter { values["secret.$it"] == null }.map { "secret.$it" }
        val secretBlank = secretNames.filter { values.containsKey("secret.$it") && values["secret.$it"].isNullOrEmpty() }

        val missing = (templateMissing + secretMissing).distinct()
        if (missing.isEmpty() && secretBlank.isEmpty()) return null

        val capturedMissing = missing.filter { it.startsWith("v.") }
        val others = missing.filterNot { it.startsWith("secret.") || it.startsWith("v.") }
        return buildString {
            if (capturedMissing.isNotEmpty()) {
                append("缺少上一步捕获的变量：").append(capturedMissing.joinToString("、"))
                    .append("；检查前面步骤的 outputs 是否提供了它。")
            }
            if (others.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                val required = SiteArguments.required(operation)
                val declared = SiteArguments.defaults(operation).keys + required
                val undeclared = others.filter { it !in declared && !it.startsWith("p.") }
                append("缺少参数：").append(others.joinToString("、")).append("。")
                if (required.isNotEmpty()) append("必填：").append(required.joinToString("、")).append("。")
                if (undeclared.isNotEmpty()) {
                    append("其中 ").append(undeclared.joinToString("、"))
                        .append(" 没在 parameters 里声明，检查定义是否漏写。")
                }
            }
            if (secretMissing.isNotEmpty() || secretBlank.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                if (secretMissing.isNotEmpty()) append("缺少密钥：").append(secretMissing.joinToString("、"))
                if (secretBlank.isNotEmpty()) {
                    if (secretMissing.isNotEmpty()) append("；")
                    append("密钥为空：").append(secretBlank.joinToString("、") { "secret.$it" })
                }
                append("。请向用户索取后调用 site_set_secret 设置（key 用不带 secret. 的名字）。")
                val wantedNames = (secretMissing + secretBlank.map { "secret.$it" }).map { it.removePrefix("secret.") }
                nearMiss(wantedNames, values)?.let { append(" ").append(it).append("。") }
            }
        }
    }

    private fun bodyTemplate(operation: SiteOperation, step: JSONObject): String {
        val stepBody = step.opt("body")?.takeIf { it != JSONObject.NULL }?.toString()
        return stepBody?.takeIf { it.isNotEmpty() && it != "null" } ?: operation.request.body.orEmpty()
    }

    private fun secretRefsIn(text: String): List<String> {
        val prefix = "\${secret."
        val names = mutableListOf<String>()
        var index = text.indexOf(prefix)
        while (index >= 0) {
            val start = index + prefix.length
            val end = text.indexOf('}', start)
            if (end < 0) break
            val name = text.substring(start, end)
            if (name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '_' }) names += name
            index = text.indexOf(prefix, end)
        }
        return names
    }
}
