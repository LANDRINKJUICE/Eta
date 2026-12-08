package io.github.mangi.eta.agent.site

/**
 * 从站点定义里推导"需要配置哪些密钥"。
 *
 * 站点在 headers / body / sign_inputs / token_source 等处写 `${secret.名字}`，
 * 这里把出现的名字收集起来，详情页据此生成输入框——用户不用记、也不用知道字段叫什么。
 *
 * 用纯字符串扫描而不是正则：Android 的 ICU 正则对裸 `}` 很挑剔，构造即抛异常会把详情页搞崩。
 * 这里没有正则，就不会有这种坑。
 */
internal object SiteSecrets {
    private const val PREFIX = "\${secret."

    fun requiredKeys(site: SiteDefinition): List<String> {
        val found = linkedSetOf<String>()
        fun scan(text: String?) {
            if (text.isNullOrEmpty()) return
            var index = text.indexOf(PREFIX)
            while (index >= 0) {
                val start = index + PREFIX.length
                val end = text.indexOf('}', start)
                if (end < 0) break
                val name = text.substring(start, end)
                if (name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '_' }) {
                    found += name
                }
                index = text.indexOf(PREFIX, end)
            }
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
