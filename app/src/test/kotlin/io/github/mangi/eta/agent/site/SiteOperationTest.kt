package io.github.mangi.eta.agent.site

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

    private fun builtinSite() = SiteDefinition(
        id = "example",
        name = "示例",
        domains = listOf("example.com"),
        loginUrl = "https://example.com/login",
        loginCookie = "sess",
        referer = "https://example.com/",
    )
}