package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「任务形态」重试模板（TVD）的纯逻辑边界。
 *
 * 模板是数据（assets + 用户覆盖），所以这里测的是**解析与渲染**，不是某段写死的文案：
 * 用户换一套写法、换一套字段名，只要结构合法就应当生效。
 */
class PresetTaskTemplateTest {

    private fun validJson(
        body: String = """["任务：{{request}}", "写进 {{dataFile}}，门槛 {{minWords}} 词"]""",
        extra: String = "",
    ): String = """
        {"schema": 1, "taskDir": ".t", "dataFile": "d.json", "validatorFile": "v.py",
         "minWords": 50 $extra, "body": $body}
    """.trimIndent()

    @Test
    fun renderSubstitutesEveryPlaceholder() {
        val template = requireNotNull(PresetTaskTemplate.parse(validJson()).template)
        val text = template.render("把签名校验去掉")
        assertTrue(text.contains("任务：把签名校验去掉"))
        assertTrue(text.contains("d.json"))
        assertTrue(text.contains("50"))
        assertTrue("占位符必须全部被替换", !text.contains("{{"))
    }

    @Test
    fun blankRequestFallsBackToAUsableSentence() {
        val template = requireNotNull(PresetTaskTemplate.parse(validJson()).template)
        val text = template.render("   ")
        assertTrue("空请求不能留下空占位", !text.contains("{{request}}"))
        assertTrue(text.isNotBlank())
    }

    @Test
    fun missingRequestPlaceholderIsRejected() {
        // 没有 {{request}} 的任务里就没有"要做什么"，等于空转，必须整份拒绝而不是静默接受。
        val result = PresetTaskTemplate.parse(validJson(body = """["只写一句话"]"""))
        assertNull(result.template)
        assertEquals("request_placeholder_missing", result.reason)
    }

    @Test
    fun emptyBodyIsRejected() {
        val result = PresetTaskTemplate.parse(validJson(body = "[]"))
        assertNull(result.template)
        assertEquals("body_empty", result.reason)
    }

    @Test
    fun unsupportedSchemaIsRejected() {
        val result = PresetTaskTemplate.parse("""{"schema": 2, "body": ["{{request}}"]}""")
        assertNull(result.template)
        assertEquals("unsupported_schema", result.reason)
    }

    @Test
    fun invalidJsonIsRejected() {
        val result = PresetTaskTemplate.parse("{not json")
        assertNull(result.template)
        assertEquals("invalid_json", result.reason)
    }

    @Test
    fun outOfRangeMinWordsIsClampedAndReported() {
        val result = PresetTaskTemplate.parse(validJson(extra = "").replace("\"minWords\": 50", "\"minWords\": 999999"))
        val template = assertNotNull(result.template).let { result.template!! }
        assertTrue("越界要夹到上界", template.minWords in 10..5_000)
        assertTrue("夹取必须留痕，不能静默改值", result.issues.any { it.contains("minWords") })
    }

    @Test
    fun blankNamesFallBackToDefaults() {
        val json = """
            {"schema": 1, "taskDir": "", "dataFile": "", "validatorFile": "", "body": ["{{request}}"]}
        """.trimIndent()
        val template = requireNotNull(PresetTaskTemplate.parse(json).template)
        assertEquals(".eta-task", template.taskDir)
        assertEquals("cases.json", template.dataFile)
        assertEquals("validate.py", template.validatorFile)
    }
}
