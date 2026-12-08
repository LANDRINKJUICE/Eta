package io.github.mangi.eta.agent.site

/**
 * 批量做 `${x}` 模板替换（请求头、query 这种"一组键值都要替换"的场景）。
 *
 * 单独抽出来是为了能被单测覆盖：`${secret.xxx}` 这类密钥引用必须真的替换成功，
 * 否则表现为"头里带了空 token，站点 401"，远端很难查。
 */
internal object TemplateMap {
    fun apply(templates: Map<String, String>, values: Map<String, String>): Map<String, String> =
        templates.mapValues { (_, raw) -> Template.apply(raw, values) }
}
