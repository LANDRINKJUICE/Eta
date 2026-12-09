package io.github.mangi.eta.agent.site

/**
 * 引擎每步自动提供的派生变量。
 *
 * 关键：**裸名和 `v.` 前缀必须同时存在**。
 * 手册里写的是 `${v.ts}` / `${v.nonce}` / `${v.path}`，而早期实现只写了裸名 `${ts}`，
 * 照文档写的站点会拿到空串——签名算出个错值，站点只回 401/403，极难查。
 * 这里统一把裸名镜像成 `v.*`，两种写法都成立。
 */
internal object SiteDerived {
    val NAMES = listOf(
        "ts", "ts_ms", "uuid", "nonce", "method",
        "path", "origin", "host", "query_string", "body",
    )

    fun exposeAliases(values: MutableMap<String, String>) {
        NAMES.forEach { key ->
            values[key]?.let { values["v.$key"] = it }
        }
    }
}
