package io.github.mangi.eta.agent.site

/**
 * 从站点定义里推导"需要配置哪些密钥"。
 *
 * 站点在 headers / body / sign_inputs / token_source 等处写 `${secret.名字}`，
 * 这里把出现的名字收集起来，详情页据此生成输入框——用户不用记、也不用知道字段叫什么。
 */
internal object SiteSecrets {
    // 注意：Android 的 ICU 正则不接受裸 `}`，收尾必须写 `\}`，否则构造就抛 PatternSyntaxException（进详情页闪退）。
    private val REFERENCE = Regex("""\$\{secret\.([A-Za-z0-9_]+)\}""")

    fun requiredKeys(site: SiteDefinition): List<String> {
        val found = linkedSetOf<String>()
        fun scan(text: String?) {
            if (text.isNullOrEmpty()) return
            REFERENCE.findAll(text).forEach { found += it.groupValues[1] }
        }
        scan(site.auth?.toString())
        site.operations.forEach { operation ->
            val request = operation.request
            scan(request.url)
            scan(request.body)
            scan(request.signSource)
            scan(request.signExpr)
            scan(request.tokenSource)
            request.query.values.forEach { scan(it) }
            request.headers.values.forEach { scan(it) }
            request.signInputs.values.forEach { scan(it) }
            request.flow.forEach { scan(it.toString()) }
            request.steps.forEach { scan(it.toString()) }
        }
        return found.toList()
    }
}
